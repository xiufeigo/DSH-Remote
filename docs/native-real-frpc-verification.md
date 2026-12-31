# Native Android 真实 frpc 远端验收（2026-12-28）

> 状态：完整隔离 DSH 0.4.0-rc.1 Host + 本仓库 Gateway + 真实 frps/frpc STCP。不是 adb reverse，不是假 DSH。真实模型凭据仍被剥离，因此本页证明连接、读写 admission、事件与恢复，不宣称模型回复成功。

## 拓扑

### Android 17 平板

```text
Android visitor frpc (127.0.0.1:18443)
  → LAN 192.168.5.235 隔离 frps
  → Host 侧 frpc STCP
  → 隔离 Gateway（随机回环端口）
  → 完整 DSH 0.4.0-rc.1 Host（随机回环端口）
```

### Android Studio 模拟器

```text
Pixel_10 AVD / emulator-5554 / API 37 / x86_64
Android visitor frpc (127.0.0.1:18443)
  → 10.0.2.2 隔离 frps（Host 绑定 127.0.0.1）
  → Host 侧 frpc STCP
  → 隔离 Gateway + 完整 DSH 0.4.0-rc.1 Host
```

两种拓扑全程 `adb reverse --list` 为空。Host、Gateway、frps 配置和 DSH_HOME 均在 `Temp/opencode/native-real-frpc-*` 隔离目录，PC 端不使用 18443，不读取真实 `~/.dsh` 或真实 `~/.dsh-remote` 配置。

## 可重复 fixture

`scripts/native-android-real-frpc-fixture.mjs` 启动完整 Host、Gateway、Host frpc 与独立 frps，并创建一个空白真实会话。输出 JSON 含访客测试密钥，只能放在 scratch/私有存储。

平板/LAN：

```powershell
node scripts/native-android-real-frpc-fixture.mjs `
  --host <隔离完整0.4 Host> --frp-bin-dir <frp 0.61.1目录> `
  --server-addr 192.168.5.235 --output scratch\native-real-frpc-lan.json
```

Android Studio 模拟器：

```powershell
node scripts/native-android-real-frpc-fixture.mjs `
  --host <隔离完整0.4 Host> --frp-bin-dir <frp 0.61.1目录> `
  --server-addr 127.0.0.1 --visitor-addr 10.0.2.2 `
  --output scratch\native-real-frpc-emulator.json
```

`NativeTunnelFixtureActivity` 只存在独立 debug 包。通过 `run-as` stdin 私有文件 seed 现有 ProfileStore/CertPin，删除文件后启动 MainActivity；MainActivity 启动真实访客 frpc 并用访客密钥登录。密钥不进入 adb 命令行。随后 Native Activity 无参数复用隧道配置、设备 Cookie 和 pin。

向 `<output>.control` 写入 `drop-frps` 会停止并在 1.5 秒后重启隔离 frps；`<output>.events.jsonl` 记录实际停止/重启证据。

## x86_64 模拟器 frpc

AVD 虽有 ARM 翻译，安装器仍选择 x86_64 nativeLibraryDir，因此补入官方 `frp_0.61.1_linux_amd64.tar.gz` 的 frpc 作为忽略目录 `android/jniLibs/x86_64/libfrpc.so`。

- 官方校验文件：`frp_sha256_checksums.txt`
- 实测压缩包 SHA-256：`bff260b68ca7b1461182a46c4f34e9709ba32764eed30a15dd94ac97f50a2c40`
- x86_64 frpc 在 API 37 AVD 实际执行成功，日志有 `login to server success` 与 `start visitor success`。

## 已通过的设备验收

平板与模拟器均完成：

1. MainActivity 启动真实 visitor，设备 18443 监听，WebView 登录成功。
2. Native 列表无参数恢复 ProfileStore/Cookie/CertPin，显示真实 Host 会话。
3. 空白真实会话进入 Native 空时间线，SSE 为 LIVE。
4. Android 发出该会话第一条 prompt：Host inbox 受理、草稿清空、权威时间线出现提交文本。
5. Native cancel 获 Host 受理。
6. 实际停止并重启 frps 后，SSE 恢复 LIVE，权威 prompt 仍在。
7. Native 详情回退现有 MainActivity WebView，隧道继续可用。
8. 无 adb reverse、无进程死亡或新增 AndroidRuntime 错误。

模拟器额外验证新建会话 UI：

- New → 输入远程 `workspace/child` → Create。
- Host create 受理，刷新后出现 child 工作区卡片。
- 点击卡片进入空白 LIVE 时间线。

2026-12-28 最终 launcher 复核另完成：

- 从原 `MainActivity` 启动真实 visitor、登录并等待官方文档 READY 后，自动进入 `NativeSessionsActivity`，不是 adb 直接打开 Native。
- 真实 Host `workspace` 卡片进入 Native LIVE 空时间线，模型/权限与 Composer 正常。
- Native WebView 按钮发出一次性强制回退 action，MainActivity 稳定停留 5 秒，未自动弹回 Native。
- 全程 `adb reverse --list` 为空，AndroidRuntime 错误为 0；证据 `scratch/native-launcher-settings-r2-20261228/real-stcp-*`。

## 证据

未入库 scratch 证据：

- `scratch/native-real-frpc-clean-20261228/`：平板 list/LIVE/prompt/cancel/frps restart/WebView。
- `scratch/native-real-frpc-emulator-20261228/`：AVD x86_64 frpc、list/LIVE/prompt/cancel/frps restart/WebView。
- `scratch/native-real-frpc-emulator-create-20261228/`：AVD 新建会话。

临时 fixture 已停止，测试 App 已 force-stop；AVD 保留运行供后续测试。所有测试密钥随 fixture 停止失效。

## 仍需验收

- 真实模型 turn、真实模型触发的审批/user-questions，以及 Web/Native 并发一致性。协议夹具中的 user-questions/plan review 已通过，但不等于真实模型触发场景。
- 插件自定义 Host 设置工作流；Room 可重建列表/时间线缓存、授权工作区文件下载、通用 autoGenerate 设置深页、附件上传、图片预览/保存与真实 Host receipt/prompt/图片读取已在独立集成中通过。
- release Gradle 构建与默认 Native 门闩已实现并做三变体验证；正式发布签名仍需由 release 工作流使用仓库密钥产出，本机隔离验收不触碰真实发布密钥。
