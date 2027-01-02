package com.xiufeigo.dshremote;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collection;

/**
 * frpc visitor 子进程托管：写 toml → exec 打包在 jniLibs 里的 libfrpc.so
 * （安装时被系统解压到 nativeLibraryDir，Android 允许执行该目录，不允许执行 filesDir）。
 *
 * 崩溃自动重启（指数退避至 60s）；日志进 logcat（tag dshr-frpc）。
 * stop() 会等到进程真正退出，避免 18443 仍被旧进程占用、新 visitor 起不来。
 */
public class FrpcManager {

	private static final String TAG = "dshr-frpc";

	/**
	 * T23-B：frpc 就绪日志的进程级回调。主 Activity 在等隧道就绪期间注册它，
	 * 命中就绪关键字时立刻唤醒一次端口探测，而不是死等下一个 tick。
	 * <p>
	 * 【日志只是提前触发探测的信号，端口能不能连仍是唯一判据】——frp 的日志文案会随
	 * 版本/语言漂移，所以这里绝不放行任何连接，判定逻辑一行都不在这里。
	 * <p>
	 * 静态字段持有 Activity，必须由注册方在 finally / onDestroy 里置回 null
	 * （见 MainActivity.waitAndOpen）。
	 */
	private static volatile Runnable readyListener;

	/** 注册/注销就绪回调（传 null 注销）。 */
	public static void setReadyListener(Runnable listener) {
		readyListener = listener;
	}

	private final File workDir;
	private final File binFile;
	private final String confName;
	private ChildProcess process;
	private volatile boolean stopping = false;
	private volatile boolean visitorsListening = false;
	private volatile int startEpoch = 0;
	private Thread watcher;
	private volatile long backoffMs = 1000;
	private volatile long processStartedAt = 0;
	/** 崩溃重启时重新向调用方要 toml，好让粘性回落写进下一次进程，而不是把旧文件再跑一遍。 */
	private TomlSource managedSource;
	private String launchedToml;

	/** 一组访客的 toml。返回空串表示这组不该再拉起。 */
	public interface TomlSource {
		String toml();
		String strategy();
	}

	public FrpcManager(Context context) {
		this(context, "frpc-visitor.toml");
	}

	/**
	 * @param confName 配置文件名。会话里切到另一条隧道时，备用进程必须写另一份 toml，
	 *                 不能和正在给当前页用的那份互相覆盖。
	 */
	public FrpcManager(Context context, String confName) {
		workDir = context.getFilesDir();
		binFile = new File(context.getApplicationInfo().nativeLibraryDir, "libfrpc.so");
		this.confName = (confName == null || confName.isEmpty()) ? "frpc-visitor.toml" : confName;
	}

	/** frpc 二进制是否存在（APK 里没打包 libfrpc.so 时给出可读错误）。 */
	public boolean binaryAvailable() {
		return binFile.exists() && binFile.canExecute();
	}

	public boolean isVisitorsListening() {
		return visitorsListening && !stopping && isProcessAlive(process);
	}

	public synchronized void start(final VisitorConfig cfg) {
		managedSource = null;
		launchToml(cfg.toToml(), cfg.effectiveStrategy(), cfg, true);
	}

	/**
	 * 按调用方现算的 toml 启动。崩溃后续跑时再问一次 {@link TomlSource}，
	 * 同一份文本已经在跑就由 {@link #matchesRunning} 告诉调用方别重启。
	 */
	public synchronized void startManaged(TomlSource source) {
		managedSource = source;
		String toml = source == null ? "" : source.toml();
		String strategy = source == null ? VisitorConfig.STRATEGY_P2P : source.strategy();
		if (toml == null || toml.isEmpty()) {
			stop();
			return;
		}
		launchToml(toml, strategy, null, true);
	}

	public synchronized boolean matchesRunning(String toml) {
		return toml != null && toml.equals(launchedToml) && !stopping && isProcessAlive(process);
	}

	/** 立即重启当前受管 frpc 子进程并重置退避（用于网络切换或上游失联自愈）。 */
	public synchronized void restartNow() {
		if (stopping || managedSource == null) return;
		String toml = managedSource.toml();
		String strategy = managedSource.strategy();
		if (toml == null || toml.isEmpty()) return;
		launchToml(toml, strategy, null, true);
	}

	/**
	 * 同一份 toml 的崩溃退避还挂在这个对象上（进程还在，或看门狗还在睡）。
	 * 同步访客集时不要换一个新的 FrpcManager，否则退避会被清成 1 秒。
	 */
	public synchronized boolean retainsBackoff(String toml) {
		boolean watcherAlive = watcher != null && watcher.isAlive();
		return managedSource != null && !stopping && toml != null && toml.equals(launchedToml)
			&& (isProcessAlive(process) || watcherAlive);
	}

	private void launchToml(String toml, String strategy, VisitorConfig single, boolean resetBackoff) {
		long alive = processStartedAt > 0L ? System.currentTimeMillis() - processStartedAt : 0L;
		stopLocked();
		if (resetBackoff || alive >= 60_000L) backoffMs = 1000L;
		stopping = false;
		visitorsListening = false;
		final int epoch = startEpoch;
		launchedToml = toml;
		if (!binaryAvailable()) {
			log("frpc 二进制缺失：" + binFile.getAbsolutePath());
			return;
		}
		try {
			File conf = new File(workDir, confName);
			OutputStream os = new FileOutputStream(conf);
			os.write(toml.getBytes(StandardCharsets.UTF_8));
			os.close();
			// T104：本次 frpc 生效的打洞策略 + 路径判定归零。
			// 必须在 exec 之前置位：下一行起的任意日志都归属这一次的档位，
			// 否则"切档后的第一条日志"会被算到上一档的判定里（诊断行说谎）。
			TunnelPath.reset(strategy == null || strategy.isEmpty()
				? VisitorConfig.STRATEGY_P2P : strategy);

			process = ChildProcess.start(binFile.getAbsolutePath(), "-c", conf.getAbsolutePath());
			processStartedAt = System.currentTimeMillis();
			log("frpc 启动：-c " + conf.getName());
			pump(process, epoch);
			if (single != null) watch(single, epoch);
			else watchManaged(epoch);
		} catch (Exception e) {
			log("frpc 启动失败：" + e.getMessage());
		}
	}

	private void pump(final ChildProcess p, final int epoch) {
		Thread t = new Thread(() -> {
			try (BufferedReader reader = p.output) {
				String line;
				// 每次 pump（= 每次 frpc 启动）只发一次就绪信号，避免刷屏；
				// 崩溃重启后重新 pump，仍能再次触发。
				boolean signaled = false;
				boolean wiped = false;
				while ((line = reader.readLine()) != null) {
					log(line);
					if (stopping || epoch != startEpoch) continue;
					if (!wiped && epoch == startEpoch) {
						wiped = true;
						wipeConf();
					}
					// T104：认"这次到底走了哪条路"的判据只可能是 frpc 自己的话
					// （打洞成功 / 5s 超时回退），所以每一行都喂给判定器；
					// 它只认那两条原文，其余行原样忽略，绝不放行任何连接。
					TunnelPath.observe(line);
					Boolean listeningTransition = TunnelReady.observeVisitorListeningTransition(line);
					if (Boolean.TRUE.equals(listeningTransition)) {
						visitorsListening = true;
						notifyReady();
					} else if (Boolean.FALSE.equals(listeningTransition)) {
						visitorsListening = false;
					}
					if (!signaled && TunnelReady.isReadyLine(line)) {
						signaled = true;
						log("frpc 就绪信号：" + TunnelReady.readyKeywordOf(line)
							+ "（仅用于提前触发端口探测，判据仍是端口可连）");
						notifyReady();
					}
				}
			} catch (java.io.IOException e) {
				if (!stopping && epoch == startEpoch) Log.w(TAG, "读取 frpc 日志失败", e);
			}
		}, "frpc-log");
		t.setDaemon(true);
		t.start();
	}

	private static void notifyReady() {
		Runnable listener = readyListener;
		if (listener == null) return;
		try {
			listener.run();
		} catch (Exception ignored) {
		}
	}

	private void watch(final VisitorConfig cfg, final int epoch) {
		final ChildProcess p = process;
		if (p == null) return;
		watcher = new Thread(() -> {
			try {
				int code = p.waitFor();
				if (stopping || epoch != startEpoch) return;
				long alive = processStartedAt > 0L ? System.currentTimeMillis() - processStartedAt : 0L;
				boolean stable = alive >= 60_000L;
				if (stable) backoffMs = 1000L;
				log("frpc 退出 code=" + code + "，" + backoffMs + "ms 后重启");
				Thread.sleep(backoffMs);
				if (stopping || epoch != startEpoch) return;
				if (!stable) backoffMs = Math.min(backoffMs * 2, 60000);
				restartIfCurrent(cfg, epoch);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}, "frpc-watch");
		watcher.setDaemon(true);
		watcher.start();
	}

	private synchronized void restartIfCurrent(final VisitorConfig cfg, final int epoch) {
		if (stopping || epoch != startEpoch) return;
		launchToml(cfg.toToml(), cfg.effectiveStrategy(), cfg, false);
	}

	private void watchManaged(final int epoch) {
		final ChildProcess p = process;
		if (p == null) return;
		watcher = new Thread(() -> {
			try {
				int code = p.waitFor();
				if (stopping || epoch != startEpoch) return;
				long alive = processStartedAt > 0L ? System.currentTimeMillis() - processStartedAt : 0L;
				boolean stable = alive >= 60_000L;
				if (stable) backoffMs = 1000L;
				log("frpc 退出 code=" + code + "，" + backoffMs + "ms 后重启");
				Thread.sleep(backoffMs);
				if (stopping || epoch != startEpoch) return;
				if (!stable) backoffMs = Math.min(backoffMs * 2, 60000);
				restartManaged(epoch);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}, "frpc-watch");
		watcher.setDaemon(true);
		watcher.start();
	}

	private synchronized void restartManaged(final int epoch) {
		if (stopping || epoch != startEpoch) return;
		TomlSource source = managedSource;
		if (source == null) return;
		String toml;
		String strategy;
		try {
			toml = source.toml();
			strategy = source.strategy();
		} catch (Exception e) {
			log("frpc 重读配置失败：" + e.getMessage());
			return;
		}
		if (toml == null || toml.isEmpty()) return;
		launchToml(toml, strategy, null, false);
	}

	public synchronized void stop() {
		backoffMs = 1000L;
		managedSource = null;
		launchedToml = null;
		stopLocked();
	}

	private void stopLocked() {
		stopping = true;
		visitorsListening = false;
		startEpoch += 1;
		Thread w = watcher;
		watcher = null;
		if (w != null && w != Thread.currentThread()) w.interrupt();
		ChildProcess p = process;
		if (p != null) {
			try { p.stop(); }
			catch (java.io.IOException e) { throw new IllegalStateException("frpc 停止失败，保留进程状态", e); }
			process = null;
		}
		wipeConf();
	}

	private void wipeConf() {
		File conf = new File(workDir, confName);
		try {
			if (!conf.exists()) return;
			long size = conf.length();
			if (size > 0) {
				byte[] zeros = new byte[(int) Math.min(size, 65536)];
				OutputStream os = new FileOutputStream(conf);
				os.write(zeros);
				os.close();
			}
			if (!conf.delete() && conf.exists()) Log.w(TAG, "未能删除 " + conf.getName());
		} catch (Exception e) {
			Log.w(TAG, "清理隧道配置失败：" + e.getMessage());
		}
	}

	/** 删掉已经不在当前分组里的 frpc-fleet-*.toml。 */
	public static void wipeOrphanFleetFiles(Context context, Collection<String> keepNames) {
		File dir = context.getFilesDir();
		File[] files = dir.listFiles();
		if (files == null) return;
		for (File file : files) {
			String name = file.getName();
			if (!name.startsWith("frpc-fleet-") || !name.endsWith(".toml")) continue;
			if (keepNames != null && keepNames.contains(name)) continue;
			try {
				long size = file.length();
				if (size > 0) {
					byte[] zeros = new byte[(int) Math.min(size, 65536)];
					OutputStream os = new FileOutputStream(file);
					os.write(zeros);
					os.close();
				}
			} catch (Exception ignored) {
			}
			if (!file.delete() && file.exists()) Log.w(TAG, "未能删除残留配置 " + name);
		}
	}

	private static boolean isProcessAlive(ChildProcess p) {
		return p != null && p.isAlive();
	}

	private void log(String line) {
		Log.i(TAG, line);
	}

}
