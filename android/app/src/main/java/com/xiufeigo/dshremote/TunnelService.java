package com.xiufeigo.dshremote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 隧道前台服务：保活 frpc visitor（stcp/xtcp）。
 * 配置从 SharedPreferences 读取；MainActivity 负责写入并 startForegroundService。
 * 启停 frpc 放在后台线程，避免主线程等进程退出导致 ANR。
 *
 * FGS 类型：specialUse（AND-02）。dataSync 在 Android 14+ 有累计时长限制、
 * 系统可随时杀，不适合长时隧道代理；用途在 Manifest 的 property 里声明。
 *
 * 通知：只有智能体正在跑时才显示，内容是会话标题和当前这条会话。
 * 没有会话时不留通知。startForegroundService 的 5 秒契约仍要先兑现一次，
 * 兑现后立刻撤掉，避免空闲时在通知栏留下「DSH Remote」。
 * 会话通知带「断开」操作（AND-02），不进 App 即可停隧道；另有「连接设置」操作（D6 ②），
 * 给平板档（hook 关闭、页面上没有长按鲸鱼入口）补一个运行中进连接设置页的入口。
 */
public class TunnelService extends Service {

	/** 通知「断开」操作（AND-02）。 */
	public static final String ACTION_STOP = "com.xiufeigo.dshremote.action.STOP_TUNNEL";
	/** 会话内切隧道：新访客已经画好，停掉旧进程并接管备用进程。 */
	public static final String ACTION_COMMIT_OVERLAP = "com.xiufeigo.dshremote.action.COMMIT_OVERLAP";
	/** 会话内切隧道失败：停掉备用进程，正在服务当前页的那条不动。 */
	public static final String ACTION_ABORT_OVERLAP = "com.xiufeigo.dshremote.action.ABORT_OVERLAP";
	/** 按已保存的配置组重写 frpc：同一台 frps 上的访客进同一个进程。 */
	public static final String ACTION_SYNC = "com.xiufeigo.dshremote.action.SYNC_FLEET";
	public static final String EXTRA_FLEET_SCOPE = "dshr_fleet_scope";
	public static final String EXTRA_SYNC_TOKEN = "dshr_sync_token";
	static final String EXTRA_STAGING_PROFILE = "dshr_staging_profile";
	public static final String SCOPE_FULL = "full";
	public static final String SCOPE_ACTIVE = "active";
	/** 新增：会话页挂载/离开时只切前台状态，不碰隧道进程（T138）。 */
	public static final String ACTION_SESSION_ATTACH = "com.xiufeigo.dshremote.action.SESSION_ATTACH";
	/** {@link #ACTION_SESSION_ATTACH} 的载荷：true = 会话页在屏上。 */
	public static final String EXTRA_SESSION_ATTACHED = "dshr_session_attached";
	/** 为 true 时在访客监听异常或疑似卡死时强制重启对应 frpc 进程。 */
	public static final String EXTRA_REPAIR_UNHEALTHY = "dshr_repair_unhealthy";
	/** 当前这台，加上同一台 frps 上的其他服务器。 */
	public static final String SCOPE_SAME_FRPS = "same-frps";
	/** MainActivity 传入协商后的本地绑定端口（AND-07）；缺省时服务侧自行协商。 */
	public static final String EXTRA_BIND_PORT = "dshr_bind_port";
	/** 为 true 时另起一个 frpc，不停当前这条。当前页继续用旧端口，直到交接。 */
	public static final String EXTRA_OVERLAP = "dshr_overlap";
	private static final String TAG = "dshr-svc";
	public static final String KEY_STICKY_RELAY_CACHE = "t113_sticky_relay_cache_v1";

	private static final String CHANNEL_SESSION = "session_progress";
	private static final String CHANNEL_KEEP = "tunnel_keep";
	private static final int NOTIFICATION_ID = 1;

	private static volatile TunnelService instance;
	private static volatile boolean sessionRunning;
	/**
	 * T138：会话页是否**挂在本机**（已连上 DSH 会话文档，不一定在生成）。
	 *
	 * <p><b>为什么需要它与 {@link #sessionRunning} 分开</b>：改前只有"智能体正在跑时才占前台服务"，
	 * 空闲时 {@link #publishForeground()} 会 {@link #leaveForeground()}。掉出前台服务之后进程
	 * 变成 cached app，Android 12+ 的 cached app freezer 会把它**整体冻结**（WebView 与内嵌
	 * frpc 一起冻）。用户切后台再回来看到"重新连接"且很慢，就是这条链：
	 * <ol>
	 *   <li>进程被冻结 ⇒ WebView 不再回 DSH mux 的 PING；DSH 服务端
	 *       {@code MAX_MISSED_HEARTBEATS = 2} × {@code websocketHeartbeatIntervalMs = 2000}
	 *       ⇒ **约 6 秒**后 {@code socket.terminate()} 掐掉 mux；</li>
	 *   <li>同一冻结也冻住 frpc 子进程 ⇒ 与 frps 的控制连接被心跳超时踢掉，
	 *       回前台要重新登录 + 重新打洞（失败还要等 {@code fallbackTimeoutMs} 回退中转）。</li>
	 * </ol>
	 * 而 DSH 客户端只会因 {@code close} 或浏览器 {@code online/offline} 重连，退避首跳虽只要
	 * 250–500ms，但**隧道重建**那一段是秒级的 ⇒ 观感就是"慢"。
	 *
	 * <p>⇒ 只要会话页还挂着，就把前台服务占住（静音 min 渠道，见 {@link #buildNotification()}），
	 * 进程不进 cached 集合，frpc 与 WebView 都不被冻结。离开会话页 / 停隧道 / 用户断开时清掉。
	 *
	 * <p>{@code volatile}：写在主线程（Activity 的 UI 状态机），读在 Service 的主线程回调里。
	 */
	private static volatile boolean sessionAttached;
	// The WebView launcher can finish *after* Native has attached. Each owner
	// may only release its own hold, regardless of the Activity teardown order.
	private static volatile boolean nativeSessionAttached;
	// Survive TunnelService onDestroy so a START_STICKY restart does not lose foreground keepalive.
	private static final java.util.concurrent.atomic.AtomicBoolean NATIVE_PRIMARY_ATTACHED =
		new java.util.concurrent.atomic.AtomicBoolean(false);
	private static final java.util.concurrent.atomic.AtomicBoolean NATIVE_DETAIL_ATTACHED =
		new java.util.concurrent.atomic.AtomicBoolean(false);
	private static volatile int userStopGeneration;
	private static final java.util.concurrent.atomic.AtomicInteger SYNC_SEQ = new java.util.concurrent.atomic.AtomicInteger();
	private static volatile int completedSyncToken;
	private static final Object SYNC_WAIT_LOCK = new Object();

	public static int issueSyncToken() {
		return SYNC_SEQ.incrementAndGet();
	}

	private static void completeSyncToken(int token) {
		if (token <= 0) return;
		synchronized (SYNC_WAIT_LOCK) {
			if (token > completedSyncToken) completedSyncToken = token;
			SYNC_WAIT_LOCK.notifyAll();
		}
	}

	public static boolean awaitSync(int token, long timeoutMs) {
		if (token <= 0) return true;
		long deadline = System.currentTimeMillis() + Math.max(0L, timeoutMs);
		synchronized (SYNC_WAIT_LOCK) {
			while (completedSyncToken < token) {
				long remaining = deadline - System.currentTimeMillis();
				if (remaining <= 0L) return false;
				try {
					SYNC_WAIT_LOCK.wait(remaining);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return false;
				}
			}
			return true;
		}
	}

	public static int userStopGeneration() {
		return userStopGeneration;
	}

	/** Native starts the real visitor via ACTION_SYNC, never an empty WebView service. */
	public static void setNativeSessionAttached(boolean attached) {
		NATIVE_PRIMARY_ATTACHED.set(attached);
		if (nativeSessionAttached == attached) return;
		nativeSessionAttached = attached;
		TunnelService svc = instance;
		if (svc != null) svc.publishForeground();
	}

	/** Independent foreground keepalive hold for NativeSessionDetailActivity. */
	public static void setNativeDetailAttached(boolean attached) {
		boolean prev = NATIVE_DETAIL_ATTACHED.getAndSet(attached);
		if (prev == attached) return;
		TunnelService svc = instance;
		if (svc != null) svc.publishForeground();
	}
	/** 当前是否正处于前台服务。空闲且无会话时为 false，通知也已撤掉。 */
	private boolean holdingForeground;
	private static volatile String sessionTitle = "";
	private static volatile String sessionText = "";

	// 跨 Service 实例串行：旧实例释放端口/清理文件后，新实例才能启动同名访客。
	private static final ExecutorService PROCESS_QUEUE = Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "frpc-service");
		thread.setDaemon(true);
		return thread;
	});
	private final Object frpcLock = new Object();
	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private FrpcManager frpc;
	/** 会话内切隧道时先并行拉起的访客。交接前当前页仍走 {@link #frpc}。 */
	private FrpcManager pendingFrpc;
	private VisitorConfig pendingCfg;
	private volatile boolean overlapStarting;
	private volatile boolean pendingShouldPromote;
	private volatile boolean pendingShouldDiscard;
	/** 粘性回落改写 cfg.strategy 之前的用户档位。交接落盘用它，避免把「暂时中转」写成用户选择。 */
	private String pendingUserStrategy;

	private ConnectivityManager connectivity;
	private ConnectivityManager.NetworkCallback networkCallback;
	/** 当前活动配置，重叠交接时用于持久化端口；托管进程的重启配置由 TomlSource 现算。 */
	private volatile VisitorConfig runningCfg;
	/** 同一台 frps 一个进程。key 是地址、端口和登录密钥。 */
	private final Map<String, FrpcManager> fleet = new LinkedHashMap<>();
	private volatile int fleetGeneration;
	private long lastForceRepairRestartAt = 0L;
	private String lastOnlineNetworkId = "";
	/** 待切换的访客仅在本进程存活，重启只恢复已提交的配置。 */
	private volatile String stagingProfileId;

	public static boolean isRunning() {
		return instance != null;
	}

	public static boolean isAnyFleetVisitorListening() {
		TunnelService svc = instance;
		if (svc == null) return false;
		try {
			SharedPreferences prefs = svc.getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
			ProfileStore.Profile active = ProfileStore.getActive(prefs);
			synchronized (svc.frpcLock) {
				if (active != null && active.isValid()) {
					FrpcManager manager = svc.fleet.get(VisitorFleet.frpsKey(active));
					if (manager != null) return manager.isVisitorsListening();
				}
				return svc.frpc != null && svc.frpc.isVisitorsListening();
			}
		} catch (Exception e) {
			return false;
		}
	}

	public static void updateSessionNotice(Context ctx, String title, String text, boolean running) {
		sessionTitle = title == null ? "" : title.trim();
		sessionText = text == null ? "" : text.trim();
		sessionRunning = running;
		TunnelService svc = instance;
		if (svc == null || ctx == null) return;
		svc.publishForeground();
	}

	/**
	 * T138：会话页挂上/离开本机时调用 —— 决定"空闲也要不要占住前台服务"。
	 *
	 * <p>{@code true} = 已连上 DSH 会话文档：占住前台服务（静音 min 渠道），
	 * 让进程留在前台服务集合里，不被 cached app freezer 冻结，于是 DSH mux 的
	 * 2s PING 一直有人回、frpc 也不会被上级心跳踢掉。
	 * {@code false} = 离开会话页 / 停隧道 / 断开：回到改前的行为（空闲不留通知）。
	 *
	 * <p>只切前台状态，**不碰 frpc 进程**：会话在、隧道就还在，这是既有语义。
	 */
	public static void setSessionAttached(Context ctx, boolean attached) {
		boolean changed = sessionAttached != attached;
		sessionAttached = attached;
		TunnelService svc = instance;
		if (!changed || ctx == null) return;
		Log.i(TAG, "T138 会话页挂载=" + attached + "（空闲也保持前台服务=" + attached + "）");
		if (svc != null) {
			svc.publishForeground();
			return;
		}
		// 服务还没起来（直连节点不跑隧道，改前这个服务根本不存在）⇒ 起一个空壳：
		// 它不读配置、不同步 fleet、不跑 frpc，只为把进程留在前台服务集合里。
		if (!attached) return;
		Intent svcIntent = new Intent(ctx, TunnelService.class);
		svcIntent.setAction(ACTION_SESSION_ATTACH);
		svcIntent.putExtra(EXTRA_SESSION_ATTACHED, true);
		try {
			if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(svcIntent);
			else ctx.startService(svcIntent);
		} catch (Exception e) {
			Log.w(TAG, "T138 保活服务启动失败（按原行为继续）：" + e);
		}
	}

	@Override
	public void onCreate() {
		super.onCreate();
		instance = this;
		TunnelPath.setStickyListener(this::persistVisitorSticky);
		NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
		if (nm != null && Build.VERSION.SDK_INT >= 26) {
			NotificationChannel session = new NotificationChannel(
				CHANNEL_SESSION, "会话进度", NotificationManager.IMPORTANCE_LOW);
			session.setDescription("智能体正在工作时显示当前会话");
			session.setShowBadge(false);
			session.enableLights(false);
			session.enableVibration(false);
			session.setSound(null, null);
			nm.createNotificationChannel(session);

			NotificationChannel keep = new NotificationChannel(
				CHANNEL_KEEP, "后台保活", NotificationManager.IMPORTANCE_MIN);
			keep.setDescription("仅用于满足系统的前台服务契约，没有会话时会立刻撤掉");
			keep.setShowBadge(false);
			keep.enableLights(false);
			keep.enableVibration(false);
			keep.setSound(null, null);
			keep.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
			nm.createNotificationChannel(keep);
		}
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		// AND-02：通知「断开」操作，不进 App 直接停隧道。
		// 早停同样走 stopSelfHonoringForegroundContract，覆盖尚未
		// publishForeground 的启动时序（见该方法注释）。
		if (intent != null && ACTION_STOP.equals(intent.getAction())) {
			userStopGeneration++;
			NATIVE_PRIMARY_ATTACHED.set(false);
			NATIVE_DETAIL_ATTACHED.set(false);
			nativeSessionAttached = false;
			Log.i(TAG, "收到通知断开操作，停止隧道");
			stopSelfHonoringForegroundContract();
			return START_NOT_STICKY;
		}
		if (intent != null && ACTION_COMMIT_OVERLAP.equals(intent.getAction())) {
			if (frpc == null && pendingFrpc == null && !overlapStarting) {
				stopSelf();
				return START_NOT_STICKY;
			}
			commitOverlap();
			return START_STICKY;
		}
		if (intent != null && ACTION_ABORT_OVERLAP.equals(intent.getAction())) {
			abortOverlap();
			if (frpc == null && pendingFrpc == null && !overlapStarting) {
				stopSelf();
				return START_NOT_STICKY;
			}
			return START_STICKY;
		}
		// T138：会话页挂载/离开。**只切前台状态**，不读配置、不同步 fleet、不碰 frpc。
		// 直连节点（不经过隧道）也会走这条：那时服务里没有任何 frpc，
		// 存在的唯一目的就是把进程留在前台服务集合里，避免被 cached-app freezer 冻结。
		if (intent != null && ACTION_SESSION_ATTACH.equals(intent.getAction())) {
			sessionAttached = intent.getBooleanExtra(EXTRA_SESSION_ATTACHED, false);
			publishForeground();
			// 会话页走了、又没有 frpc、也没配过任何隧道 ⇒ 这个壳再无存在意义，干净退出
			// （否则它会以"空壳"永久占着一条静音通知）。**判据里必须有 hasAnyTunnelProfile**：
			// 配过隧道时这个服务可能马上要被 syncFleet 接手，先退掉会丢掉它的生命周期。
			if (!sessionAttached && !nativeSessionAttached && !sessionRunning
				&& frpc == null && pendingFrpc == null && !overlapStarting
				&& !hasAnyTunnelProfile()) {
				stopSelfHonoringForegroundContract();
				return START_NOT_STICKY;
			}
			return START_STICKY;
		}
		SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
		ProfileStore.migrateLegacy(prefs);
		String scope;
		if (intent != null && ACTION_SYNC.equals(intent.getAction())) {
			scope = intent.getStringExtra(EXTRA_FLEET_SCOPE);
		} else if (intent == null) {
			scope = prefs.getString(ProfileStore.KEY_FLEET_SCOPE, SCOPE_SAME_FRPS);
		} else {
			scope = SCOPE_SAME_FRPS;
		}
		stagingProfileId = intent == null ? null : intent.getStringExtra(EXTRA_STAGING_PROFILE);
		final int syncToken = intent == null ? 0 : intent.getIntExtra(EXTRA_SYNC_TOKEN, 0);
		final boolean repairUnhealthy = intent != null && intent.getBooleanExtra(EXTRA_REPAIR_UNHEALTHY, false);
		syncFleet(canonicalScope(scope, prefs), syncToken, repairUnhealthy);
		return START_STICKY;
	}

	/** 是否配置过任何可用的隧道配置组（决定空壳保活服务该不该继续留着）。 */
	private boolean hasAnyTunnelProfile() {
		try {
			for (ProfileStore.Profile profile : ProfileStore.list(
				getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE))) {
				if (profile.isValid() && !ProfileStore.tunnelUnavailable(profile)) return true;
			}
		} catch (Exception e) {
			Log.w(TAG, "T138 读取配置组失败（按无配置处理）：" + e);
		}
		return false;
	}

	/** 旧的「全部中转」在这个开关打开时收成同一台 frps，关掉时只留当前这台。 */
	private static String canonicalScope(String scope, SharedPreferences prefs) {
		if (SCOPE_ACTIVE.equals(scope)) return SCOPE_ACTIVE;
		if (SCOPE_SAME_FRPS.equals(scope)) return SCOPE_SAME_FRPS;
		return ProfileStore.preconnectSameFrps(prefs) ? SCOPE_SAME_FRPS : SCOPE_ACTIVE;
	}

	/**
	 * 把已保存的隧道收成若干 frpc 进程：同一台 frps 的访客写进同一份 toml。
	 * 文本没变并且进程还活着时不重启，避免切服务器时把当前页的连接掐掉。
	 */
	private void syncFleet(final String scope, final int syncToken, final boolean repairUnhealthy) {
		publishForeground();
		final int generation = ++fleetGeneration;
		getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit()
			.putString(ProfileStore.KEY_FLEET_SCOPE, scope).apply();
		PROCESS_QUEUE.execute(() -> {
			try {
				synchronized (frpcLock) {
					if (generation != fleetGeneration || instance != TunnelService.this) return;
					noteStickyOnSync();
					String curNet = networkId();
					if (!"none".equals(curNet)) lastOnlineNetworkId = curNet;
					SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
					List<ProfileStore.Profile> profiles = ProfileStore.list(prefs);
					String activeId = ProfileStore.getActiveId(prefs);
					int preferred = activeId.equals(prefs.getString(ProfileStore.KEY_TUNNEL_PROFILE, ""))
						? prefs.getInt(ProfileStore.KEY_BOUND_PORT, 0) : 0;
					if (VisitorFleet.assignPorts(profiles, activeId, preferred)) {
						ProfileStore.saveAll(prefs, profiles);
					}
					ProfileStore.Profile active = null;
					for (ProfileStore.Profile profile : profiles) {
						if (profile.id.equals(activeId)) active = profile;
					}
					if (active != null && active.bindPort > 0) {
						runningCfg = active.toVisitorConfig();
						prefs.edit()
							.putInt(ProfileStore.KEY_BOUND_PORT, active.bindPort)
							.putString(ProfileStore.KEY_TUNNEL_PROFILE, active.id)
							.putString(ProfileStore.KEY_TUNNEL_STRATEGY, ProfileStore.effectiveStrategy(active))
							.apply();
					}
					List<VisitorFleet.Group> groups = groupsFor(profiles, activeId, scope);
					Log.i(TAG, "访客集 " + scope + "：" + groups.size() + " 个 frpc 进程");
					if (groups.isEmpty()) {
						stopFleetLocked();
						FrpcManager.wipeOrphanFleetFiles(TunnelService.this, new ArrayList<String>());
						mainHandler.post(() -> {
							if (generation == fleetGeneration && instance == TunnelService.this) {
								stopSelfHonoringForegroundContract();
							}
						});
						return;
					}
					if (frpc != null) {
						frpc.stop();
						frpc = null;
					}
					if (pendingFrpc != null) {
						pendingFrpc.stop();
						pendingFrpc = null;
					}
					List<String> keep = new ArrayList<>();
					for (VisitorFleet.Group group : groups) {
						keep.add(group.key);
						FrpcManager existing = fleet.get(group.key);
						boolean forceRepair = false;
						if (repairUnhealthy && existing != null) {
							if (!existing.isVisitorsListening()) {
								forceRepair = true;
							} else if (System.currentTimeMillis() - lastForceRepairRestartAt >= 15_000L) {
								forceRepair = true;
								lastForceRepairRestartAt = System.currentTimeMillis();
							}
						}
						if (forceRepair) {
							Log.i(TAG, "自愈重启访客组：" + group.key);
							existing.restartNow();
							continue;
						}
						if (existing != null && existing.matchesRunning(group.toml)) continue;
						if (existing != null && existing.retainsBackoff(group.toml)) continue;
						if (existing != null) existing.stop();
						FrpcManager manager = new FrpcManager(TunnelService.this, group.fileName);
						final String key = group.key;
						manager.startManaged(new FrpcManager.TomlSource() {
							@Override public String toml() { return tomlFor(key); }
							@Override public String strategy() { return strategyFor(key); }
						});
						fleet.put(group.key, manager);
					}
					Iterator<Map.Entry<String, FrpcManager>> it = fleet.entrySet().iterator();
					while (it.hasNext()) {
						Map.Entry<String, FrpcManager> entry = it.next();
						if (keep.contains(entry.getKey())) continue;
						entry.getValue().stop();
						it.remove();
					}
					java.util.ArrayList<String> keepNames = new java.util.ArrayList<>();
					for (VisitorFleet.Group group : groups) keepNames.add(group.fileName);
					FrpcManager.wipeOrphanFleetFiles(TunnelService.this, keepNames);
				}
			} finally {
				completeSyncToken(syncToken);
			}
		});
		watchTunnelEnvironment();
	}

	/** 粘性作用域在写 toml 之前先对一次，换网络后这次同步会重新试打洞。 */
	private void noteStickyOnSync() {
		try {
			String netId = networkId();
			String ctx = stickyContext(netId);
			boolean ctxChanged = TunnelPath.noteStickyContext(ctx);
			Log.i(TAG, "T113 网络身份=" + netId + " 粘性作用域=" + ctx
				+ (ctxChanged ? "（上下文变化 ⇒ 已清零：" + TunnelPath.stickyResetReason() + "）" : "（未变化）")
				+ " 连续打洞失败=" + TunnelPath.holeFailStreak() + " 粘住中转=" + TunnelPath.stickyRelay());
		} catch (Exception e) {
			Log.w(TAG, "T113 粘性判定失败（按用户档位原样启动）：" + e);
		}
	}

	private String tomlFor(String key) {
		VisitorFleet.Group group = groupFor(key);
		return group == null ? "" : group.toml;
	}

	private String strategyFor(String key) {
		VisitorFleet.Group group = groupFor(key);
		return group == null ? VisitorConfig.STRATEGY_P2P : group.strategy;
	}

	private VisitorFleet.Group groupFor(String key) {
		SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
		String scope = canonicalScope(prefs.getString(ProfileStore.KEY_FLEET_SCOPE, SCOPE_SAME_FRPS), prefs);
		for (VisitorFleet.Group group : groupsFor(
			ProfileStore.list(prefs), ProfileStore.getActiveId(prefs), scope)) {
			if (group.key.equals(key)) return group;
		}
		return null;
	}

	private void persistVisitorSticky(String visitorName, boolean sticky) {
		try {
			SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
			ProfileStore.Profile active = ProfileStore.getActive(prefs);
			if (active == null || !active.isValid()) return;
			String netId = networkId();
			String frpsKey = VisitorFleet.frpsKey(active);
			String raw = prefs.getString(KEY_STICKY_RELAY_CACHE, "");
			String updated = TunnelPath.updatePersistedStickyVisitors(
				raw, netId, frpsKey, visitorName, sticky, System.currentTimeMillis());
			prefs.edit().putString(KEY_STICKY_RELAY_CACHE, updated).apply();
		} catch (Exception e) {
			Log.w(TAG, "T113 持久化粘性状态失败：" + e);
		}
	}

	private List<VisitorFleet.Group> groupsFor(List<ProfileStore.Profile> profiles, String activeId, String scope) {
		SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
		java.util.Set<String> stickyNames = new java.util.LinkedHashSet<>(TunnelPath.stickyVisitors());
		ProfileStore.Profile active = null;
		for (ProfileStore.Profile p : profiles) {
			if (p != null && activeId != null && activeId.equals(p.id)) {
				active = p;
				break;
			}
		}
		if (active != null && active.isValid()) {
			String raw = prefs.getString(KEY_STICKY_RELAY_CACHE, "");
			if (raw != null && !raw.isEmpty()) {
				stickyNames.addAll(TunnelPath.loadPersistedStickyVisitors(
					raw, networkId(), VisitorFleet.frpsKey(active), System.currentTimeMillis()));
			}
		}
		boolean globalSticky = TunnelPath.stickyRelay() && TunnelPath.stickyVisitors().isEmpty();
		return VisitorFleet.forSession(profiles, activeId, stagingProfileId, SCOPE_SAME_FRPS.equals(scope),
			globalSticky, stickyNames);
	}

	private void stopFleetLocked() {
		for (FrpcManager manager : fleet.values()) manager.stop();
		fleet.clear();
		if (frpc != null) {
			frpc.stop();
			frpc = null;
		}
		if (pendingFrpc != null) {
			pendingFrpc.stop();
			pendingFrpc = null;
		}
	}

	/** 备用访客。当前 frpc 继续跑，直到 {@link #commitOverlap()}。 */
	private void startOverlapped(final VisitorConfig cfg, final String userStrategy) {
		PROCESS_QUEUE.execute(() -> {
			if (instance != TunnelService.this) return;
			synchronized (frpcLock) {
				pendingShouldPromote = false;
				pendingShouldDiscard = false;
				overlapStarting = true;
				pendingCfg = cfg;
				pendingUserStrategy = userStrategy;
			}
			Log.i(TAG, "重叠切换：备用隧道端口 " + cfg.bindPort + "，当前隧道保持");
			FrpcManager next = new FrpcManager(TunnelService.this, "frpc-visitor-pending.toml");
			next.start(cfg);
			synchronized (frpcLock) {
				overlapStarting = false;
				if (pendingShouldDiscard) {
					next.stop();
					pendingFrpc = null;
					pendingCfg = null;
					pendingUserStrategy = null;
					pendingShouldDiscard = false;
					Log.i(TAG, "重叠切换已取消，备用隧道已停");
					return;
				}
				if (pendingFrpc != null && pendingFrpc != next) pendingFrpc.stop();
				pendingFrpc = next;
				if (pendingShouldPromote) {
					promoteLocked();
					pendingShouldPromote = false;
				}
			}
		});
	}

	private void commitOverlap() {
		PROCESS_QUEUE.execute(() -> {
			if (instance != TunnelService.this) return;
			synchronized (frpcLock) {
				pendingShouldDiscard = false;
				if (pendingFrpc != null) {
					pendingShouldPromote = false;
					promoteLocked();
				} else {
					// 进程还在启动：等它把自己放进 pendingFrpc 后再交接，避免先停掉当前隧道。
					pendingShouldPromote = true;
				}
			}
		});
	}

	private void abortOverlap() {
		PROCESS_QUEUE.execute(() -> {
			if (instance != TunnelService.this) return;
			synchronized (frpcLock) {
				pendingShouldPromote = false;
				if (pendingFrpc != null) {
					pendingFrpc.stop();
					pendingFrpc = null;
					pendingCfg = null;
					pendingUserStrategy = null;
					pendingShouldDiscard = false;
					Log.i(TAG, "重叠切换已取消，备用隧道已停");
				} else {
					pendingShouldDiscard = true;
				}
			}
		});
	}

	/** 调用方持有 {@link #frpcLock}。停旧进程可能要等它退出，不要在主线程调用。 */
	private void promoteLocked() {
		FrpcManager old = frpc;
		if (pendingFrpc != null) {
			frpc = pendingFrpc;
			pendingFrpc = null;
		}
		if (pendingCfg != null) {
			runningCfg = pendingCfg;
			persistRunningTunnel();
			pendingCfg = null;
		}
		Log.i(TAG, "重叠切换交接：当前隧道改为端口 "
			+ (runningCfg == null ? "?" : runningCfg.bindPort));
		if (old != null && old != frpc) old.stop();
	}

	private void persistRunningTunnel() {
		VisitorConfig cfg = runningCfg;
		if (cfg == null) return;
		SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
		ProfileStore.Profile active = ProfileStore.getActive(prefs);
		String id = active == null || active.id == null ? "" : active.id;
		String strategy = pendingUserStrategy != null && !pendingUserStrategy.isEmpty()
			? pendingUserStrategy : cfg.effectiveStrategy();
		pendingUserStrategy = null;
		prefs.edit()
			.putInt(ProfileStore.KEY_BOUND_PORT, cfg.bindPort)
			.putString(ProfileStore.KEY_TUNNEL_PROFILE, id)
			.putString(ProfileStore.KEY_TUNNEL_STRATEGY, strategy)
			.apply();
	}

	/** 网络事件只更新粘性作用域；存活的 frpc 不重启，重启时由 TomlSource 读取粘性策略。 */
	private void watchTunnelEnvironment() {
		if (networkCallback != null) return;
		connectivity = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
		if (connectivity == null) throw new IllegalStateException("系统网络服务不可用");
		networkCallback = new ConnectivityManager.NetworkCallback() {
			@Override public void onAvailable(Network network) { networkChanged(); }
			@Override public void onLost(Network network) { networkChanged(); }
			@Override public void onLinkPropertiesChanged(Network network, LinkProperties properties) {
				networkChanged();
			}
		};
		// 包含 VPN 和无互联网的局域网；仍以网卡地址快照判定身份，避免能力变化误清零。
		connectivity.registerNetworkCallback(new NetworkRequest.Builder().clearCapabilities().build(), networkCallback);
	}

	private void networkChanged() {
		PROCESS_QUEUE.execute(() -> {
			if (instance != TunnelService.this) return;
			synchronized (frpcLock) {
				noteStickyOnSync();
				String curNet = networkId();
				if ("none".equals(curNet)) {
					lastOnlineNetworkId = "none";
					return;
				}
				if (!curNet.isEmpty() && !curNet.equals(lastOnlineNetworkId)) {
					String prev = lastOnlineNetworkId;
					lastOnlineNetworkId = curNet;
					if (!prev.isEmpty()) {
						Log.i(TAG, "网络切换恢复 (" + prev + " -> " + curNet + ")，立即重连 frpc");
						for (FrpcManager manager : fleet.values()) {
							if (manager != null) manager.restartNow();
						}
					}
				}
			}
		});
	}

	/**
	 * T113：“网络身份”字符串 —— 粘性回落的作用域判据之一。
	 *
	 * <p>只在后台处理网络事件或同步配置时计算：接口名 + 地址集合，排除回环、未启用的接口。
	 *
	 * <p>能测到的"换网络"：Wi-Fi↔流量（wlan0 出现/消失、rmnet_* 出现）、飞行模式（全部消失 ⇒ none）、
	 * 换 Wi-Fi/换 AP（wlan0 的 IP 变）、VPN 起停（tun0 出现/消失）。
	 * **测不到的**：同一接口上 IP 不变而公网出口变化的场景（如运营商侧 NAT 重排）——如实标注。
	 */
	private String networkId() {
		try {
			java.util.TreeMap<String, String> ifaces = new java.util.TreeMap<>();
			java.util.Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
			if (en != null) {
				while (en.hasMoreElements()) {
					NetworkInterface ni = en.nextElement();
					if (ni == null || ni.isLoopback()) continue;
					boolean up;
					try {
						up = ni.isUp();
					} catch (Exception e) {
						up = true;
					}
					if (!up) continue;
					java.util.List<InterfaceAddress> list = ni.getInterfaceAddresses();
					java.util.TreeSet<String> sorted = new java.util.TreeSet<>();
					if (list != null) {
						for (InterfaceAddress ia : list) {
							if (ia == null || ia.getAddress() == null) continue;
							String host = ia.getAddress().getHostAddress();
							if (host == null) continue;
							// 链路本地/回环一律不参与身份（jitter 会让"网络没变"看起来变了）。
							String bare = host.split("%", 2)[0];
							if (bare.startsWith("127.") || bare.startsWith("169.254.") || bare.equals("::1") || bare.startsWith("fe80:")) continue;
							sorted.add(bare + "/" + ia.getNetworkPrefixLength());
						}
					}
					ifaces.put(ni.getName(), sorted.toString());
				}
			}
			if (ifaces.isEmpty()) return "none";
			StringBuilder b = new StringBuilder();
			for (java.util.Map.Entry<String, String> e : ifaces.entrySet()) {
				b.append(e.getKey()).append('=').append(e.getValue()).append(';');
			}
			return b.toString();
		} catch (Throwable e) {
			return "unknown";
		}
	}

	/** T113：粘性作用域 = 网络身份 | 访客集或单机键。sameFrps 下同中转切机不再误清粘性。 */
	private String stickyContext(String netId) {
		String scopeKey = "fleet:|" + VisitorConfig.STRATEGY_P2P;
		try {
			SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
			boolean sameFrps = SCOPE_SAME_FRPS.equals(
				canonicalScope(prefs.getString(ProfileStore.KEY_FLEET_SCOPE, SCOPE_SAME_FRPS), prefs));
			scopeKey = VisitorFleet.stickyScopeKey(ProfileStore.list(prefs), ProfileStore.getActiveId(prefs), sameFrps);
		} catch (Exception ignored) {
		}
		return netId + "|" + scopeKey;
	}

	private void publishForeground() {
		if (instance != this) return;
		if (Looper.myLooper() != Looper.getMainLooper()) {
			mainHandler.post(this::publishForeground);
			return;
		}
		// T138：生成中就占前台（会话渠道，带标题/正文/按钮）；
		// 空闲但**会话页还挂着**也占前台 —— 只是走静音 min 渠道、不带按钮。
		// 后者是"切后台回来不重连"的关键：离开前台服务集合 = 进 cached 集合 = 被冻结。
		if (sessionRunning) {
			enterForeground(buildNotification());
			return;
		}
		if (sessionAttached) {
			enterForeground(buildNotification());
			return;
		}
		if (nativeSessionAttached || NATIVE_PRIMARY_ATTACHED.get() || NATIVE_DETAIL_ATTACHED.get()) {
			enterForeground(buildNotification());
			return;
		}
		// 空闲且没有会话页：不留通知。若这次由 startForegroundService 拉起且还没进过前台，
		// 必须先 startForeground，否则约 5 秒后系统会杀掉服务；随后立刻撤掉。
		// 这条临时通知不带按钮，Android 12+ 会推迟显示，撤掉时通常还没出现。
		if (!holdingForeground) enterForeground(buildNotification());
		leaveForeground();
	}

	private void enterForeground(Notification notification) {
		try {
			if (Build.VERSION.SDK_INT >= 34) {
				// AND-02：Android 14+ 以 specialUse 类型启动（与 Manifest 声明一致）。
				// dataSync 有累计时长限制（默认 6 小时内系统可杀），不适合长时隧道。
				startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
			} else {
				startForeground(NOTIFICATION_ID, notification);
			}
			holdingForeground = true;
		} catch (Exception e) {
			Log.w(TAG, "进入前台失败：" + e);
		}
	}

	private void leaveForeground() {
		stopForegroundCompat();
		holdingForeground = false;
		NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
		if (nm != null) nm.cancel(NOTIFICATION_ID);
	}

	/**
	 * AND-01：早停路径退出前必须满足 startForegroundService 的 5 秒契约——
	 * 本次启动若经 startForegroundService() 拉起，却从未调 startForeground()
	 * 就 stopSelf()，Android 8+ 会抛 "did not then call Service.startForeground()"。
	 * 单纯 stopForeground 无法补上该契约（从未进过前台时解除是空操作），
	 * 因此还没进前台时先补一次 startForeground，再撤掉通知并退出。
	 */
	private void stopSelfHonoringForegroundContract() {
		if (Build.VERSION.SDK_INT >= 26 && !holdingForeground) {
			enterForeground(buildNotification());
		}
		leaveForeground();
		stopSelf();
	}

	/**
	 * AND-01：退出前必须先解除前台状态。若本次启动经由 startForegroundService()
	 * 而未调用 startForeground() 就 stopSelf()，Android 8+ 会抛
	 * "did not then call Service.startForeground()"。
	 */
	private void stopForegroundCompat() {
		if (Build.VERSION.SDK_INT >= 24) {
			stopForeground(STOP_FOREGROUND_REMOVE);
		} else {
			stopForeground(true);
		}
	}

	private Notification buildNotification() {
		boolean running = sessionRunning;
		String channel = running ? CHANNEL_SESSION : CHANNEL_KEEP;
		Notification.Builder b;
		if (Build.VERSION.SDK_INT >= 26) {
			b = new Notification.Builder(this, channel);
		} else {
			b = new Notification.Builder(this);
			b.setPriority(running ? Notification.PRIORITY_LOW : Notification.PRIORITY_MIN);
		}
		b.setSmallIcon(R.drawable.ic_stat_tunnel)
			.setOngoing(running)
			.setOnlyAlertOnce(true)
			.setShowWhen(running)
			.setContentIntent(launchIntent());
		if (running && Build.VERSION.SDK_INT >= 31) {
			b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
		}
		if (Build.VERSION.SDK_INT >= 21) {
			b.setVisibility(running ? Notification.VISIBILITY_PRIVATE : Notification.VISIBILITY_SECRET);
			if (running) {
				b.setCategory(Notification.CATEGORY_PROGRESS);
				Notification.Builder pub = Build.VERSION.SDK_INT >= 26
					? new Notification.Builder(this, channel)
					: new Notification.Builder(this);
				pub.setSmallIcon(R.drawable.ic_stat_tunnel)
					.setContentTitle("DSH Remote")
					.setContentText("会话进行中");
				b.setPublicVersion(pub.build());
			}
		}
		// 静音由渠道保证（onCreate 里两渠道均 setSound(null,null)、无振动无灯光）。
		// framework Notification.Builder 没有 setSilent(boolean)——那是 androidx 的 API。

		if (running) {
			String title = sessionTitle.length() > 0 ? clip(sessionTitle, 64) : "DSH 会话";
			String text = sessionText.length() > 0 ? clip(sessionText, 160) : "正在生成…";
			b.setContentTitle(title).setContentText(text);
			if (Build.VERSION.SDK_INT >= 16) {
				b.setStyle(new Notification.BigTextStyle().bigText(text));
			}
			// AND-02：通知直达「断开」，不必先进 App 再停隧道。
			// 按钮只加在会话通知上。空闲那条临时通知若带按钮，系统会立刻展示。
			b.addAction(new Notification.Action.Builder(
				R.drawable.ic_stat_tunnel, "断开", stopIntent()).build());
			// D6 ②：通知直达「连接设置」。平板档不装移动 hook，页面上没有长按鲸鱼入口，
			// 这里是运行中进连接设置页的进程外入口；点它不碰隧道，只切 MainActivity 的界面。
			b.addAction(new Notification.Action.Builder(
				R.drawable.ic_stat_tunnel, "连接设置", settingsIntent()).build());
		} else {
			b.setContentTitle("DSH Remote").setContentText("");
		}
		return b.build();
	}

	private PendingIntent launchIntent() {
		Intent launch = new Intent(this, MainActivity.class);
		launch.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
		int flags = PendingIntent.FLAG_UPDATE_CURRENT;
		if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
		return PendingIntent.getActivity(this, 0, launch, flags);
	}

	private PendingIntent stopIntent() {
		Intent stop = new Intent(this, TunnelService.class);
		stop.setAction(ACTION_STOP);
		int flags = PendingIntent.FLAG_UPDATE_CURRENT;
		if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
		return PendingIntent.getService(this, 1, stop, flags);
	}

	/**
	 * D6 ②：通知「连接设置」动作。requestCode 2 与内容点(0)、断开(1) 相互独立——
	 * PendingIntent 的相等性不含 action，三个 requestCode 撞车会互相覆盖成同一个。
	 * 目标是 MainActivity 而非本服务，因此点它不会走 onStartCommand，不影响隧道生命周期。
	 */
	private PendingIntent settingsIntent() {
		Intent open = new Intent(this, MainActivity.class);
		open.setAction(MainActivity.ACTION_OPEN_SETTINGS);
		open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
		int flags = PendingIntent.FLAG_UPDATE_CURRENT;
		if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
		return PendingIntent.getActivity(this, 2, open, flags);
	}

	private static String clip(String text, int max) {
		if (text == null) return "";
		String t = text.trim();
		if (t.length() <= max) return t;
		return t.substring(0, Math.max(1, max - 1)) + "…";
	}

	@Override
	public void onDestroy() {
		if (instance == this) {
			TunnelPath.setStickyListener(null);
			instance = null;
			sessionRunning = false;
			sessionTitle = "";
			sessionText = "";
			// T138：会话挂载位必须跟着实例一起清。它是 static，服务若被系统/用户停掉而
			// 页面还挂着，这个 true 会活到下一实例 —— 那时可能没有任何 uiState 跃迁来
			// 重新校准，服务就会拿上一轮的值当真相。清成 false 后由
			// MainActivity.onResume 的 reassertSessionAttachment() 重新挂上（每条回前台
			// 路径都会经过它，且幂等）。
			sessionAttached = false;
			nativeSessionAttached = false;
		}
		fleetGeneration += 1;
		completeSyncToken(SYNC_SEQ.get());
		if (networkCallback != null) {
			connectivity.unregisterNetworkCallback(networkCallback);
			networkCallback = null;
		}
		// T104：隧道停止 ⇒ 路径判定一起清掉，诊断行回落「隧道未启动（无法判定）」，
		// 绝不把上一档的「打洞成功/回退中转」留在屏上冒充这一次。
		// T113：TunnelPath.clear() **不清**粘性回落状态（同一前台会话内"断开→再连接"不再白等一遍），
		// 粘性的清零只由 noteStickyContext（网络/配置组/策略变化）与 App 进程退出负责。
		PROCESS_QUEUE.execute(() -> {
			synchronized (frpcLock) {
				pendingShouldPromote = false;
				pendingShouldDiscard = true;
				pendingCfg = null;
				pendingUserStrategy = null;
				runningCfg = null;
				stopFleetLocked();
				TunnelPath.clear();
			}
		});
		super.onDestroy();
	}

	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}
}
