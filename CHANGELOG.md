# 变更日志与技术演进记录 (Changelog & Technical Postmortems)

本文档归档 DSH-Remote 历次版本迭代的用户可感知变化、缺陷定位根因分析（RCA）及技术实测台账。

---

## v2027.102.2（2027-01-02）Android 冷启动提速、静置断连自愈与强度滑块气泡无缝循环

本版将桌面插件、配套网关和 Android App 的版本号一并升级到 `2027.102.2`（`versionCode 27010202`）。

- **修复 Android 静置后隧道断开且无法自动重连（需杀后台才恢复）**：
  - `TunnelService` 改为跨实例保留 `NATIVE_PRIMARY_ATTACHED` / `NATIVE_DETAIL_ATTACHED`（仅 `ACTION_STOP` 清空），防止 `START_STICKY` 重建丢保活被冻结；`networkChanged()` 在网络切回在线或切换网卡后立即调用 `FrpcManager.restartNow()`；`syncFleet` 支持 `EXTRA_REPAIR_UNHEALTHY`（带 15s 节流）重启疑似卡死的访客进程。
  - `TunnelReady.observeVisitorListeningTransition` 在 `heartbeat timeout`、`listener closed`、`try to connect to server`、`login to server failed` 时将 `FrpcManager.visitorsListening` 复位为 `false`。
  - `NativeConnectionController` 新增 `repairTunnelIfNeeded` 并加固 `recoverForeground`（识别访客失活与 `bindPort=0`）；`NativeSessionsViewModel` 与 `NativeTimelineViewModel` 补齐后台超过 20s 唤醒后的连接池清理与刷新、指数退避自动重连、`running` 超过 120s 唤醒重连及重连当前服务器按钮修复；`NativeSessionDetailActivity` 独立持有保活与回前台/刷新修复。
  - Shift-Left 门禁：将 `TunnelReadyTest` 与跨平台化 `test-foreground-keepalive.ps1` 接入 `android/test-cache-session.ps1`，新增 `NativeIdleTunnelRecoveryTest`（4 例）及 `scripts/test-fix-regressions.mjs` 契约守门。
- **消除模型推理强度滑块最高档气泡循环断层**：补齐 `DshReasoningEffortSlider` 极光态粒子在周期首尾（`0.87..1.00..0.06` 跨斜向高光带区间）的环形分布并补充环形间距回归单测，使气泡连续流动不再出现周期性空白间隔。
- **Android 启动连接提速（开屏缓存直出 + 真实建连免冗余预探与按访客粘性中转）**：
  - 按 `(networkId, frpsKey, visitorName)` 隔离并持久化 `xtcp` 打洞失败粘性中转记录（TTL 6 小时），修复同 `frps` 进程里 `EasyNAT` 兄弟机打洞成功误清慢机连续失败计数导致冷启动反复空等 `800ms` 超时的问题。
  - 新增 `SharedPreferences` 单服务器设备 Cookie 镜像与异步 `CookieManager` 同步（冷启动零 `WebViewFactory` / `libwebviewchromium.so` 加载），在已知证书指纹与设备 Cookie 时跳过裸 `Socket`、`NativeTlsInspector` 与 `GET /__dsh_remote__/login` 三次串行预探（遇证书变更或 `401` 时自动单次回退校验/重登）。
  - 补齐 `NativeWorkspaceState` Room 持久化缓存（沿用 `native_read_cache` 表无 schema 升级），冷启动直接以 SWR 模式渲染完整工作区与会话列表（连接中显示琥珀色状态点）；首屏并行发起 `session/list` 与 `workspace/follow` WebSocket，并将账号/控制项/预设/插件目录延后至首屏就绪后复用热连接。
  - 新增 `VisitorFleetTest.perVisitorStickyIsolationAndPersistence`、`NativeReadCacheTest` 工作区缓存编解码单测与 `NativeServerSwitchingAndManagerTest` 冷启动快路径及证书轮换恢复单测。

## v2027.102.1（2027-01-02）修复 Android 同 frps 多服务器切换与连接管理刷新

本版将桌面插件、配套网关和 Android App 的版本号一并升级到 `2027.102.1`（`versionCode 27010201`）。

- **修复 Android 同 `frp server` 多服务器切换加载不出会话**：
  - 根因 1：所有隧道共享 `127.0.0.1` 的 Android `CookieManager`，切到同 `frps` 的另一台隧道时直接复用前一台的 `dr_device_*` Cookie，跳过自动登录并触发 `401 unpaired-device`；现改为通过 `GET /__dsh_remote__/login` 核验当前网关真实会话归属（同步精确区分 `302 -> /__dsh_remote__/pair` 配对模式），失效或非本机 Cookie 时自动用本机访客密钥换票。
  - 根因 2：`NativeGatewayAuthClient.submitAuth` 异步 `setCookie` 未等待主线程回调即读取旧 Cookie 并丢失新签发的 `Set-Cookie`，且 `NativeSessionsActivity.onPause()` 未落盘 Cookie；现改为等待主线程回调 + `flush()` 并保序合并新旧设备 Cookie（不丢失同机兄弟隧道凭据），同时统一复用 `device_login_name`。
  - 根因 3：`TunnelService.syncFleet` 异步重启竞态与 `stickyContext` 在 `SCOPE_SAME_FRPS` 下拼接单机 `active.id` 误清 `stickyRelay`；现新增 `VisitorFleet.stickyScopeKey`（同中转按组键）与 `ACTION_SYNC` 完成栅栏 `EXTRA_SYNC_TOKEN`/`awaitSync`。
  - 同族修复：`unauthenticated` 时自动重登一次并保留「服务器管理…」按钮直达管理页；左栏加载失败时不再虚假显示「暂无会话」而给出重试/重登入口；切出 `Ready` 时清理旧服务器 `ViewModelStore` 停止残留连接。
- **修复 Android「连接与服务器」增删改后列表不刷新与同中转编辑串台**：
  - `NativeConnectionController` 暴露响应式 `serversState`（监听 `SharedPreferences` 并在每次变更后同步刷新），`NativeSessionsActivity` 全面改用 `collectAsState()` 驱动管理页、侧边栏切换器与平板设置弹窗，删除失效的 `refreshTick`；
  - 保存接口返回精确 `NativeServerSaveResult.Saved(kind, id)`，消除编辑同 `frps` 首台服务器点「保存并连接」时误连末台的 `lastOrNull` 缺陷；管理页隧道表单补齐连接策略、隧道名校验及「保存 / 保存并连接」双按钮，删除当前服务器后自动切换或回退初始设置并清理证书指纹。
- **添加隧道表单改为占位底值而非预填默认文本**：管理页与弹窗在新增隧道时，「控制端口」与「隧道名」初始为空，以灰色占位底值展示默认值 `7000` 和 `dsh-remote`（修正弹窗旧文案「留空使用默认 dsh」）；留空保存自动回退默认值，非空非法端口仍报错，编辑已有服务器仍回填已保存值。
- **Shift-Left 回归防线**：
  - 移除 `ProfileStore.java` 对 `android.text.TextUtils` 的唯一 Android 依赖，新增 `NativeServerSwitchingAndManagerTest`（基于双 `SSLServerSocket` 模拟网关 + RFC 6265 主机维度异步 CookieJar，覆盖同 `frps` 往返切换、旧版 `dr_device`、粘性作用域稳定性、配对 302 判定与 `serversState` 响应式增删改）；
  - `.github/workflows/android.yml` 接入 `:app:testDebugUnitTest`，`android/test-cache-session.ps1` 补入 `VisitorFleetTest` 与 `T113FallbackStickyTest`，`scripts/test-fix-regressions.mjs` 新增响应式列表、精确保存 ID 与 CI 单测门禁回归检查。
- **文档整理**：重构精简根 `README.md`（置顶非官方声明、对齐 Kotlin 原生 Android 端与 `0.4.1` 插件规范）并同步更新 `AGENTS.md` 门禁说明。

## v2027.101.2（2027-01-01）插件严格对齐 DSH 0.4.1 插件规范

本版将桌面插件、配套网关和 Android App 的版本号一并升级到 `2027.101.2`（`versionCode 27010102`）。

- **插件配置只留在插件详情页**：标准组合包的配置页是「插件 → 已安装 → dsh-remote-plugin → 设置」上的 `plugins.bundle.config`。去掉全局「设置」里多挂的 `settings.section`（`DSH Remote`），避免同一份表单出现两处。
- **插件严格对齐 DSH 0.4.1 插件规范**：`package.json` 补齐 `engines.dsh: ^0.4.1-alpha.1`、`./locale/*.json`、`./icon` 导出与 `README.md`、`icon.svg`、`locale/en.json`、`locale/zh.json` 打包清单；界面文案改走 `ctx.locale` 双语字典；卡片样式移除 0.4.1 不存在的主题变量与硬编码色值；`lib/client.js` 重建后只注册 `plugins.bundle.config`。
- **插件 sourcemap 与 Linux CI 对齐**：Windows 构建会把源码 CRLF 写进 `client.js.map` 的 `sourcesContent`。构建后统一成 LF，避免 Ubuntu 上 bundle 同步检查失败。

## v2027.101.1（2027-01-01）修复插件设置页空白，并让 1–9 月版本号保持合法 semver

本版将桌面插件、配套网关和 Android App 一并升级到 `2027.101.1`。在 GitHub Release 下载 `dsh-remote-plugin-2027.101.1.zip` 和 `dsh-remote-2027.101.1.apk`。

- **修复插件设置页空白**：浏览器半边发现 UI 扩展时把 `ctx.slots.subscribe` 拆成裸函数调用，0.4.1 `SlotRegistry.subscribe` 读取 `this._core` 失败，激活抛错后槽位注册被回滚。现改为方法调用，插件详情「设置」和全局「DSH Remote」可重新挂上表单。
- **1–9 月版本号去掉月日前导零**：`2027.0101.1` 不是合法 semver，pnpm/DSH 会拒绝安装。现改为 `2027.101.1` 这种写法；10–12 月仍为四位月日，如 `2026.1231.1`。

## v2026.1231.1（2026-12-31）Kotlin 原生 Android 工作台，插件与 APK 同步升级

本版将桌面插件、配套网关和 Android App 一并升级到 `2026.1231.1`（原发布号 `20261231.1`）。在 GitHub Release 下载 `dsh-remote-plugin-2026.1231.1.zip` 和 `dsh-remote-2026.1231.1.apk`。

- **版本号改为合法 semver `{YYYY}.{MMDD}.{发布次数}`**：当前版本由二段式 `20261231.1` 对齐为 `2026.1231.1`。`scripts/version.mjs` 的 `ver` / `ver:bump` / `check` / `next` 只产出三段式；仍可读旧二段式 `YYYYMMDD.N` 与更早的 harness 基线标签。Android `versionName` 跟随新版本号，`versionCode` 仍按 `YYMMDDNN` 计算，`2026.1231.1` 与原 `20261231.1` 同为 `26123101`。
- **插件对齐 DSH 0.4.1-alpha.1 配置契约**：浏览器半边只向仍存在的 `plugins.bundle.config`（key 为包名 `dsh-remote-plugin`）和 `settings.section` 注册，等槽位声明后再挂表单；去掉已删除的 `settings.plugin.item` / `settings.plugins.tab` 以及 `@deepseek-ai/dsh-client-ui-settings-plugins`。注册失败不再吞掉。宿主半边改为可选 `settings.configure({ auto: false })`，配置仍走 `/dsh-remote/config` 与 `~/.dsh-remote`。
- **Android 包名改为 `com.xiufeigo.dshremote`**：正式包 `applicationId` / `namespace`、源码包路径、FileProvider authority 与 debug 并存包 `com.xiufeigo.dshremote.debug` 一并切换。这是安装身份变化，已安装的 `top.d1studio.dshremote` 不会被当成同一应用覆盖升级。

  - **设计 token 快照校验（2026-12-31）**：`pnpm test:design-tokens` 在 Linux CI 上按内容比对，忽略 Git 检出造成的 CRLF/LF 差异，避免 Windows 工作区通过、Ubuntu 失败。

  - **Android 工作区下载（2026-12-31）**：文件树、搜索结果和预览页可直接下载原文件，支持进度与取消。按会话权限分块读取，完整校验后由系统选择保存位置；单文件上限 32 MiB。

  - **Android 后台恢复（2026-12-31）**：修复启动页退出导致原生隧道丢失前台保活、锁屏或切后台后对话持续加载的问题。回到前台检查当前隧道，按需恢复会话订阅；首次消息超时后显示重试入口，保留已有消息和草稿。

  - **Android 推理强度选择器（2026-12-31）**：最高档白色气泡随流光向右起伏，滑块直接跟随手指，松手吸附到最近档位。切换档位时提示行高度保持不变，移除左上闪电和右上重置按钮。点击模型名仍可切换模型。

  - **Android 账号头像（2026-12-31）**：展开和折叠的左栏、手机与平板设置页显示账号头像。图片缺失或加载失败时显示账号图标，重新进入可重试；图片和带签名的地址仅在内存中复用。

  - **Android 插件主题与手机状态栏（2026-12-31）**：学习、右栏扩展和插件配置等内嵌页面使用 App 选择的深浅色与正文字号，单独调整外观时保留当前页面。手机状态栏背景随页面和左侧抽屉延伸；在学习页打开抽屉时，系统返回优先关栏。[修复与测试方案](docs/android-plugin-theme-status-plan.md)

  - **Android 手机左侧栏（2026-12-31）**：在首页和会话从左边缘右滑可拖开侧栏，短拖松手回弹，快速滑动或拖过半宽可展开，向左滑动可收起。保留菜单按钮、遮罩和系统返回。部分小米设备的中下部边缘仍由系统返回占用，可从左上部起滑，或在左边缘稍作停留再右滑。

  - **Android 手机软键盘（2026-12-31）**：窄屏布局随键盘调整可用高度，避免键盘遮住会话输入框、首页发送工具栏和连接表单操作；保留平板三栏原有高度策略。

  - **Android 原生对齐第一批（2026-12-31）**：支持继续向前翻阅超过 500 条的历史，保留末尾工具记录；展示直连会话显式交付的文件并支持预览和保存。时间线与输入框共用逐层加权进度，任务组可折叠，报告显示用户待办。排队编辑等待确认，失败保留文本；搜索和采样异常单独提示。分栏按栏打开文件、时间线和消息诊断，主界面内按服务器和会话暂存布局；关闭终端实例失败时保留重试入口。详见 [修复计划](docs/android-dsh-parity-repair-plan.md) 和 [测试计划](docs/android-dsh-parity-test-plan.md)。

  - **Android 原生右侧栏（2026-12-31）**：首次展开只显示「开始」，固定在各栏首位。工作区文件按需加载，收起重开保留选中项，关闭最后一个工具后回到「开始」。引导页提供文件、终端及 Shell 选择、浏览器、时间线、会话数据诊断和更多工具；支持宽屏双栏。原生诊断读取已加载的会话消息，支持按轮次分组和定位。

  - **平板会话调宽与轮次导航（2026-12-31）**：右侧栏拖动时按实际宽度重排会话，松手后保存宽度。会话列表从底部锚点排版，已贴底时换行、侧栏开合与流式更新均跟随末尾，向上翻阅时不会强制回底。左侧横线改为圆点，按住滑动或悬停预览问题、回复、轮次和时间，点按或松手跳转，移除只显示前 24 轮的限制。直连模式下，加载更早消息遇到单页响应过大时自动缩小分页重试，保留原有响应大小限制。

  - **平板 `>=768dp` 设置页 1:1 官方 `0.4.1-alpha.1` 双栏弹窗、底部贴近小白条与右侧栏高刷流畅度优化（2026-12-30）**：
    - **平板设置内联双栏弹窗与防未登录闪烁**：新增 `NativeTabletSettingsModal.kt`、`NativeModelsSettingsSection.kt` 与 `NativeAccountSnapshotCache.kt`（磁盘持久化已登录账号快照消除打开设置时的「未登录」闪烁）；平板 `>=768dp` 在 `NativeSessionsActivity` 内渲染 `824×800 R28` 官方双栏弹窗（仅展示已配置模型提供商、内联 `ProviderEditor`、虚线 `+ 添加模型提供商` 与休眠目录搜索下拉、`辅助模型`、居中字号步进器、内置单列+自定义双列等高会话模式卡与 `高级设置` 内联开关浮层）；手机 `<768dp` 保持独立 `NativeSettingsActivity`。
    - **底部边框贴近手势小白条与右侧栏 144Hz/120Hz 满帧滑动**：`DshTheme.kt` / `DshComponents.kt` 新增 `tabletGestureBottomTrim` 精细收窄手势导航底边距（真机 `3200×2136` 实测底边框下移至 `y = 2102..2104`，距 `y = 2112..2123` 小白条 `7px` 零重叠）；新增 `NativeDisplayRefreshSupport.kt` 为三大 Native Activity 请求同分辨率峰值刷新率（`144Hz`）；通过 `@Immutable` 状态标注、`NativeWorkspaceShellScreen` 局部订阅 `activeTimelineStateFlow`、右栏空闲预热与屏外 `(maxW, 0)` 预置（配 `clearAndSetSemantics` 零无障碍泄漏）及 `GraphicsLayerScope.translationX` GPU 位移，消除展开/收起逐帧重排（真机预热切换展开/收起各 22/22 帧稳定锁定 HyperOS 系统上限 `120Hz` `gap = 8.3ms`）。

  - **版本号规则迁移为 `{YYYYMMDD}.{发布次数}`（`20261230.1`，`versionCode 26123001`）**：
    - `scripts/version.mjs`、`scripts/test-version.mjs` 与 `docs/versioning.md`：启用按日期与当日发布次数的版本号格式（默认 `Asia/Shanghai` 当天，同日 `.1 → .2 .. .99`、跨日自动重置 `.1`，Android `versionCode` 按 `YYMMDDNN` 严格递增并高于全部历史 `0.x` APK）；保留历史 `v0.*` Git 标签解析以防降级/撞号，并将根 `package.json` 的 `dshVersion` 解耦为上游基线元数据（更新至 `0.4.1-alpha.1`），支持 `--date` 与 `--dsh` 参数。
    - 执行 `pnpm ver:bump --date 20261230 --dsh 0.4.1-alpha.1` 同步更新三个 `package.json` 与 `docs/versioning.md`。

  - **Android APP `0.4.1-alpha.1` 1:1 界面与交互复核修复（2026-12-30）**：
    - **设置页消除登录态闪烁并补齐 `会话模式` 专页**：`NativeSettingsActivity` / `NativeSettingsViewModel` 透传已登录账号初值并将 `refresh()` 改为并发加载，消除打开「设置」时的「未登录 DeepSeek 账号」闪烁；新增「Harness 设置 → 会话模式」专页（`内置` / `自定义` 分组、`新任务默认` / `内置` / `自定义` 徽章、等宽 ID、完整多行描述、「模式说明 / 如何使用」指南弹窗、「查看配置」YAML 预览与「让 Agent 创建会话模式」入口）；「通用设置 → 默认会话模式」改为跳转专页避免 5 项分段控件截断；「会话默认权限」在宿主启用 `auto-review` 时补齐 `自动 EXP` 并接入高风险确认弹窗。
    - **全量中文化 `0.4.1-alpha.1` 宿主设置命名空间**：`内置工具与插件参数 → 高级配置` 及详情页标题补齐 25+ 项中文映射（如 `agent-team`、`web-search-deepseek`、`system-prompt`、`mcp-manager`、`shortcuts`、`auto-review`、`timeline` 等），并保留原命名空间副标便于排查。
    - **`PresetPicker` 分组、`AgentPresetComposerSeat`、侧栏 `更多` 与 `AccountNoticeStack`**：Hero 与输入栏预设菜单按 `内置` / `自定义` 分组并对齐官方 `0.4.1-alpha.1` 逐字中文描述；可切换会话模式时隐藏顶栏标签并改用输入栏左侧 `AgentPresetComposerSeat`（附可关闭/输入自动让位的「开始对话前可以切换模式」提示），锁定后顶栏点击展示模式描述浮层；左侧栏新增 `更多` 菜单（支持固定/取消固定、浏览更多插件、创建你的插件），会话菜单与右侧栏 `开始` 页同步插件发现与创建入口；左侧栏账号上方接入 `AccountNoticeStack` 通知卡（过滤过期 `displayUntil` 并支持 `actions` 与关闭）；`自动权限模式` 插件详情移除重复组件开关并接入 `ReviewSettings`（「安全调用无需审查」），`dsh-remote-plugin` 补充友好显示名「DSH Remote 远程网关」。

  - **Android APP 全面适配 DeepSeek Harness `0.4.1-alpha.1`（向后兼容 `0.4.0-rc.1`，2026-12-30）**：
    - **会话模式（Agent Presets）**：接入 `agentPresets/list`、`agentPresets/select` 与 `agentPresetSelectable` / `agent-preset/selected`；默认跟随宿主 `isDefault`（`0.4.1-alpha.1` 下为 `ptc`「智能体模式」，`0.4.0-rc.1` 下仍兼容「标准模式」），并在 Hero、空会话顶栏与「设置 → 通用设置 → 默认会话模式」动态展示官方中文名称与描述（`ptc` 智能体模式 / `chat` 聊天模式 / `standard` 传统模式 / `minimal` 极简模式）。
    - **`auto` 自动权限（实验）与 `autoReview` 审查盾标**：解析 `PresetOption.requiresConfirmation`，为 `auto` 档位提供 `EXP` 徽章与官方确认弹窗（「确认启用自动权限（实验）？」、Token 成本提示与风险确认开关）；解析 `autoReview` 投影与 `AUTO_REVIEW_*` 工具错误码，在工具行右侧展示盾标/斜杠盾标及「已拒绝 / 已停止 / 失败」胶囊。
    - **`inbox` / `admitting` 投影与 `QueueDock`**：解析拆分后的 `inbox`（`next-step` / `next-turn`）与 `admitting` 投影，接入 `session/updateQueue`（编辑/移除/插话）与 `session/resumeQueue`；在输入栏上方展示可折叠排队消息面板，并在 `user/message` 落盘前衔接渲染 `admitting` 用户气泡。
    - **安装目录工作区保护弹窗**：`workspace/create` 遇 `workspace/installation-directory` 错误时弹出官方确认弹窗，确认后携带 `acceptInstallationDirectory: true` 重试。
    - **右侧栏文档预览升级**：`.txt` 统一走粘性行号 `CodeViewer`（移除单独无行号纯文本模式）；新增 `officeKit/render` 服务端 PDF 渲染接入与内置 `PdfRenderer` 分页/缩放预览（支持 `.pdf`），并提供纯 JVM `NativeOfficePreviewParser` 对 `.docx` / `.xlsx` / `.pptx` 进行本地 Markdown 兜底预览。
    - **分支按钮、官方失败文案与账号通知**：已中断回合或空文本回复隐藏底栏分支按钮；对齐 `0.4.1-alpha.1` `FAILURE_RULES` 全部错误码中文提示（含 `ACCOUNT_SIGN_IN_REQUIRED` 接口地址提示）；接入 `accountNotifications/getNotifications` 并在「DeepSeek 账号」卡片内展示账号通知。
    - 新增 `Dsh041AdaptationTest.kt` 覆盖预设解析、投影、`autoReview`、`QueueDock` 与 Office 兜底提取单测。

  - **桌面插件与网关适配 DeepSeek Harness `0.4.1-alpha.1`（2026-12-30）**：
    - `packages/plugin/package.json` 与 `packages/plugin/src/client/index.tsx`（及重建产物 `packages/plugin/lib/client.js` / `.map`）：适配 `0.4.x / 0.4.1-alpha.1` 移除 `@deepseek-ai/dsh-client-ui-settings-plugins` 后的新配置槽位——在保留 `0.1.x`/`0.2.x` 双槽位的同时新增 `plugins.bundle.config`（`key: 'dsh-remote-plugin'`）与 `settings.section`（`id: 'dsh-remote'`，`order: 90`），专页内直接展开表单，并补充 `dsh.client.inject` 依赖。
    - `packages/plugin/lib/index.js`：`settings.configure({ auto: true })` 返回清理函数时交由 `ctx.effect` 托管，适配 Cordis `4.3.1-alpha.1` Fiber 生命周期与热重载防重入。
    - `packages/plugin/scripts/install.mjs` 与 `packages/plugin/scripts/lifecycle.mjs`：优先探测官方 `DeepSeek Harness` 的 `resources/runtime/primary-runtime/runtime.json`（`desktopVersion`）记录宿主版本；对含 `dsh.profile.bundles` 的 `0.4.x+` Profile 自动同步 `package.json` 的 `dependencies["dsh-remote-plugin"]`（`link:`）与 `dsh.profile.bundles`、做来源归属安全校验，并清理 `cordis.patch.yml` 中重复的 `- insert: dsh-remote-plugin`（避免 `PluginManager` 报 `unaddressable`）。
    - `packages/gateway/src/upstream.ts`：Windows 回环监听进程探测新增 `DeepSeek Harness.exe` 及安装路径匹配。
    - 同步更新 `scripts/test-client-bundle.mjs`、`scripts/test-install-lifecycle.mjs` 与 `docs/plugin-install.md`。

  - **复核 12 项 1:1 官方 `0.4.0-rc.1` 差异全量修复（2026-12-30）**：
    - **P0 协议与对话内容**：`DshDirectWireParser.kt` 修复 `contextPressure`（`projectedTokens`/`pressureTokens`/`contextWindow`）与对象形态 `contextBreakdown`（`systemTokens`/`toolsTokens`/`messageTokens`），恢复底部 `[○ X%]` 上下文占用环与真实构成浮层；`DshDirectSessionApi.kt` + `DshDirectWireParser.kt` 修复 `credentials/describe` 返回 map 结构解析、采集自定义 `apiKeyEnv` 并按 64 个分批请求，解决「模型与 API 密钥」误报未配置；`NativeConversationPane.kt` 改按原始时序交错渲染 `TurnProcess` 中间说明与工具行并使用 `NativeMarkdownView`；`NativeToolCards.kt` 识别 `run_code`/`execute_code`（`执行代码`）等工具；`NativeMarkdown.kt`/`NativeMarkdownView.kt`/`DshDirectSessionApi.kt` 支持绝对路径 Markdown 图片经 `/api/file` 降采样渲染（并遵循同源同路径 `302` 版本重定向）；`NativeSessionGrouping.kt` + `NativeSidebarPane.kt` 实装 `WORKSPACE_TREE` 层级缩进分组。
    - **P1/P2 视觉与交互精修**：`NativePluginManagerPane.kt` 引入官方 `HIDDEN_BUNDLES`/`DESKTOP_ONLY_BUNDLES`/`EXPERIMENTAL_BUNDLES` 过滤（移除核心底座包泄漏与硬编码内置列表，并对 `dsh-meter` 单组件设置去重）；`NativeComposerDock.kt` 重做 `LazyColumn` 模型列表（`360dp` 上限、打开自动滚到当前选中模型、移除重胶囊分组头）、加实 `TaskDock` 下方渐隐遮罩并改用白底浮卡阴影；`NativeConversationPane.kt` 增加 `__bottom_anchor__` 与 `stickToBottom` 修复打开会话未贴底问题；`NativeWorkspaceFilesScreen.kt` + `NativeTimelineViewModel.kt` 移除 `文件` 标签与路径栏间多余横线、改轻量无底 `×`、对齐顶栏按钮并接入 `zh-CN` `Collator` 自然排序；`NativeSidebarPane.kt` 修正深色 `+ 新会话` 底色与底部账号 `x=110px` 对齐；`NativeSettingsScreen.kt` 统一「仅可查看」文案；`DshComponents.kt` 柔和紧凑玻璃搜索框聚焦描边；`NativeTimelineViewModel.kt` 后台额度刷新单次偶发失败保留上次有效读数。

  - **22 项 1:1 官方 `0.4.0-rc.1` 视觉与交互深度对齐完成并通过真机四项硬性门禁（2026-12-30）**：
    - **对话 / Hero / 工具 / Markdown / 输入栏**：`NativeToolCardView.kt` 对齐 `24dp` 无框披露行（展开前置 `DshChevronUpIcon`、`2×2dp` 圆点、运行态 `DshTextShimmer`、`4dp` 外缩进）；`NativeMarkdownView.kt` 去除代码块/表格多余分隔线与表头底色；`NativeConversationPane.kt` 对齐已结束回合 `TurnProcess`、运行尾部 `DshRunningWhaleTail`、回复底栏 `-6dp` 视觉对齐 + `本轮用量` 液态玻璃浮层、用户气泡 `16×10dp` 内边距、Hero `标准模式`/`聊天模式` 与顶部 `预览版` 等宽徽章、标签宽度下划线及 `showCodeWorkView` 开关；`NativeComposerDock.kt` 新增 `pendingPrompt` 核对横幅、`36dp R12` `TaskDock` + `DshSegmentedTaskProgressBar`（修复与输入栏间的 `8dp` 透明透字缝隙，改为羽化/实色底衬）及 `-32dp` 缩进 `任务` 面板。
    - **左侧栏（42dp 像素对齐实测）与右侧栏（`文件` / `时间线` / `开始` / `CodeViewer` / `卡顿采样`）**：`NativeSidebarPane.kt` 合并单鲸鱼 `56dp` 折叠轨、3 段 `视图选项`、5 态 `StateDot`、内联展开搜索、删除工作区确认弹窗与无顶线 `AccountMenu`；`NativeSessionGrouping.kt` 修复 `sortMode=RECENT` 下工作区排序并统一 `displayTitle` 回退为「未命名」；`NativeWorkspaceFilesScreen.kt` 开放关闭 `时间线` 标签（`任务树` | `报告` 实测渲染 `备案网站快速上线 56%` 等真实任务树）、移除 `DIAGNOSTICS` 页改为右下角 `34dp (◔)` 液态玻璃 `卡顿采样` 浮层、底对齐 `38dp` dockkit 标签栏与安静单 `开始` 页、长按标签菜单、`文件` 头 `[🗂️ | ⌄]` 菜单、`PathLabel`、`FILE_PREVIEW` 查看器下拉 + 粘性行号 `CodeViewer` + 捏合缩放图片。
    - **插件 / 自动化任务 / 设置 / 宿主设置**：`NativePluginManagerPane.kt` 重构 `52dp` `我的` | `发现` 下划线顶栏、分裂 `+ 添加插件 | ▾`、无折叠分组头、`36dp` 彩色图标、超 6 项折叠、默认不自动选中（`管理和配置你的插件`）、堆叠详情头与 `设置` | `概述` | `版本信息` 下划线子标签（`dsh-meter` Sub2API/New API 识别卡移入 `设置`），以及 `自动化任务` 居中 `680dp` 全原生页（移除网页视图跳转、4 筛选胶囊 + `清空已结束`、8 条官方推荐模板与 `TaskDetail` 规则/运行记录）；`NativeHostSettingsScreen.kt` 中文化标题、移除 `概览` 工程卡/裸错误码/网页视图菜单并新增「恢复默认」；`NativeSettingsScreen.kt` / `NativeSettingsViewModel.kt` 补齐钱包拆分（`充值余额`/`赠金余额`）与外链、退出确认弹窗、`通用设置`（终端字号、`显示代码工作视图`、默认预设/权限/繁忙发送、Session Log 内联开关、当前版本）及 `模型与 API 密钥`（置顶「添加自定义服务商」、`DeepSeek 账号` 显式显示「已登录账号」、`deepseek-official` 推导 `DEEPSEEK_API_KEY`、`辅助模型` 入口）。
    - **验证与真机门禁 1–4（Xiaomi `25091RP04C`，API 37，真实 `8.138.19.15`，未开 `nativeApi` BFF，证据见 `scratch/device-verify/*.png`）**：`check-native-design-tokens.mjs --strict-literals`（58 文件 0 违规）、`pnpm typecheck`、`pnpm smoke`（21/21）、`pnpm test:fixes`（19/19）、`:app:testDebugUnitTest`（118/118，0 失败/0 错误）、三变体构建 + `:app:lintVitalRelease` 及 `release-unsigned` DEX 审计（`totalLen=24288180 GlassDemoActivity=0 NativeTunnelFixtureActivity=0`）全绿。真机：`uiautomator dump` 实测左侧栏全部文本左边界锁定 `x=110px`；桌面图标冷启动直进 `NativeSessionsActivity`；根页 `BACK` 回 `com.miui.home`，桌面图标与最近任务重开均留守 `NativeSessionsActivity`；`logcat` 0 fatal / 0 ANR；全部关键屏幕经高分截图肉眼复核。

  - **左侧栏 1:1 官方 `0.4.0-rc.1` 垂直对齐、排版与相对时间格式修复（2026-12-29，待真机连回 `8.138.19.15` 完成坐标与截图复核）**：
    - `DshTheme.kt` 新增左侧栏官方对齐 token（`sidebarInlinePadding=8dp`、`sidebarControlOuterInset=12dp`、`sidebarRowOuterInset=11dp`、`sidebarRowInnerStartPad=9dp`、`sidebarRowInnerEndPad=8dp`、`sidebarHeaderStartPad=16dp`、`sidebarSectionStartPad=20dp`、`sidebarLabelGap=6dp`、`sidebarOverflowTitleStartPad=31dp`、`sidebarOverflowRowHeight=28dp`、`sidebarFooterRowHeight=44dp`、`sidebarFooterTriggerPad=6dp`）。
    - `NativeSidebarPane.kt` / `NativeServerPickerUi.kt` / `NativeSessionGrouping.kt` 统一服务器名、`插件`、`自动化任务`、工作区标题、会话标题与「展开其余 N 个会话」左对齐轴至 `42dp`，前置 `16dp` 图标/状态槽位统一至 `20..36dp`；移除会话行多余的 `treeIndentStep`（`12dp`）与选中行常驻 `...` 按钮（改为长按弹出液态玻璃菜单，折叠工作区支持长按、展开态显示 `...`/`+`），使右侧时间对齐同一右边界并改为官方 `分钟`/`小时`/`天`/`个月`/`年` 格式（复用 `parseSessionUpdatedAt`）；工作区与活跃会话标题统一为 `32dp` 行高、`14sp/20sp` Regular 主色（归档为 `labelCaption`），展开且含当前会话的工作区文件夹图标使用 `stateBusinessPrimary`。
    - 已完成自动化验证：`check-native-design-tokens.mjs --strict-literals`（58 文件 0 违规）、`:app:testDebugUnitTest`（113/113）、三变体构建 + `:app:lintVitalRelease`、`release-unsigned` DEX 审计（`DEX_COUNT=2 GlassDemoActivity=0 NativeTunnelFixtureActivity=0`）及 `adb install -r` 桌面图标冷启动直进 `NativeSessionsActivity`；**未完成**：`8.138.19.15` 电脑端 `xiufeigo-stcp` 隧道监听在复测期间掉线（`Connection reset`），Gate 2–4 真机 XML 像素坐标与高分截图复核待网关恢复后补测。

  - **搜索框默认收起、门户级 Kimi 液态玻璃浮层、1:1 工作区/归档分组与 `0.4.0-rc.1` 右栏文件树对齐（2026-12-29）**：
    - **全界面搜索框默认收起（点击 `🔍` 展开）**：`NativeSidebarPane.kt`（左侧会话搜索）、`NativeWorkspaceFilesScreen.kt`（右栏 `文件` 搜索）、`NativePluginManagerPane.kt`（`插件` 顶栏 `🔍` 联动 `我的` 与 `发现`）及 `NativeTrajectoryTab.kt`（`轨迹` 筛选行 `🔍`）均默认隐藏搜索框，仅点击 `🔍` 时展开并自动聚焦（`DshComponents.kt` `DshTextField` 新增 `focusRequester`），配 `×` 一键清空关闭与 `BackHandler` 逐级收起。
    - **同窗口门户级 Kimi 液态玻璃浮层（`DshPopoverPortalHost`）**：在 `DshComponents.kt` 新增 `DshPopoverPortalHost` / `LocalDshPopoverPortal`，挂载于 `DshTabletShellFrame` 最外层（严格位于所有 `.glassBackdropSource(...)` 子树之外，零 HWUI `RenderNode` 环路），将 `DshAnchoredPopover`（含底部 `会话统计`、`Token 用量`、`上下文窗口`、`dsh-meter` 额度明细及权限/模型浮层）从跨窗口 `Popup` 升级为同窗口 `G1`/`G2` 液态玻璃（`glassInputTint` + 凸面折射 + 双层菲涅尔高光边 + 严格外晕）；`NativeComposerDock.kt` 增加底部柔和渐隐底衬消除滚动正文与遥测数字叠字，`NativeQuotaMeter.kt` 修复标题行双权重截断（完整显示 `Sub2API · openai 额度限制`）。
    - **1:1 `ui-workspace` 工作区与归档会话收敛**：`NativeModels.kt` / `DshDirectWireParser.kt` / `NativeSessionsViewModel.kt` 为 `NativeWorkspaceState` 增加 `ready` 门禁与 `workspace/follow`、`session/follow` 2 秒断流重试；重写 `NativeSessionGrouping.kt` 对齐官方 `groupByWorkspace()` 与 `default-workspace.ts`——仅以 `workspaceState.items` 生成目录组（绝不从历史 `session.cwd` 复活电脑端已关闭的工作区），未归属且未归档会话收敛至末尾单一 `未分组`（隐藏 `...`/`+`），UUID `default-workspace` 本地化为 `默认工作区`，组内按置顶与更新时间降序排列；`NativeSidebarPane.kt` 使用 `SharedPreferences("dsh_workspace_view_v5")` 持久化展开态且默认全部折叠（新增 `NativeSessionGroupingTest.kt` 回归单测）。
    - **1:1 `0.4.0-rc.1` 右侧栏与原地展开 `文件` 树**：重写 `NativeWorkspaceFilesScreen.kt`、`NativeTimelineViewModel.kt`、`DshIcons.kt` 与 `DshTheme.kt` 对齐 `ui-dockkit` + `ui-sidebar-right` + `ui-sidebar-files`——`38dp` 动态多文件标签栏（`时间线` | 已打开文件预览标签 `[图标 文件名 ×]` | `[🟡📁 文件 ×]` + `+` | `[⛶]` `[◨]`）+ `38dp` `<PathLabel>` + `[↻]` + `[🔍]` 顶栏（共 `76dp` 与会话顶栏发丝线齐平，移除非官方 `上级目录`、默认搜索框与字节列）、`22dp` 缩进原地展开/收起目录树、对齐 `Intl.Collator({ numeric: true, sensitivity: 'base' })` 的字符游标自然排序（`crack-cm-hash.py` 排在 `crack-cm-hash2.py` 前，新增 `NativeWorkspaceFileTreeTest.kt`）、官方彩色文件类型徽章（`JS`/`TS`/`JSON`/`PY`/`SH`/`PS1`/`MD`/`HTML`/`CSV`/`PDF`/`PNG` 等）、紧凑 `[预览 | 源码]` Markdown 预览/Shiki 代码/图片字节预览，以及右下角悬浮 `32dp` `(◔)` 诊断圆钮。
    - **验证与真机门禁 1–4（Xiaomi `25091RP04C`，API 37，真实 `8.138.19.15`，证据见 `scratch/r7-verify/r7-*.png`）**：`check-native-design-tokens.mjs --strict-literals`（58 文件 0 违规）、`pnpm typecheck`、`pnpm smoke`（21/21）、`pnpm test:fixes`（19/19）、`:app:testDebugUnitTest`（113/113）、三变体构建 + `:app:lintVitalRelease` 与 `release-unsigned` DEX 审计（`DEX_COUNT=2 GlassDemoActivity=0 NativeTunnelFixtureActivity=0`）全绿；真机桌面图标冷启动直进 `NativeSessionsActivity`（`r7-04-cold-clean.png`）、底部遥测与额度液态玻璃浮层（`r7-05-stats-glass.png`、`r7-05b-tokens-glass.png`、`r7-13-quota-fulltitle.png`）、右栏 `文件` 1:1 树形展开与多标签预览（`r7-06b-files-fullscreen.png`、`r7-07a-tree-expanded.png`、`r7-07b-multitab.png`、`r7-09-files-search.png`、`r7-11-files-sort-bottom.png`、`r7-12-md-preview-header.png`）、根页 `BACK` 回桌面后图标与最近任务重开留守 Kotlin 且展开态持久化（`r7-10-reopen-persisted.png`），0 fatal / 0 ANR。

  - **纯 Kotlin 交互式终端（方案 B）、网关 CDP 真·远程浏览器、1:1 输入框/阅读列对齐与纯 API Key `dsh-meter` 接入（2026-12-29）**：
    - **纯 Kotlin 交互式远程终端（方案 B）**：重写 `NativeAnsiTerminalBuffer.kt` 支持 CJK 双宽/零宽组合字符、代理对、字符集状态、DEC 私有模式（含 alt-screen 与 bracketed paste）、SGR 16/256/RGB 背景/反显/斜体/下划线与 `resize`；`DshInteractiveTerminalViewport` 使用 `bgBase`/`labelPrimary` Canvas 网格、闪烁光标、滚动回看拖拽与「回到底部」浮层、无底部聊天输入框的精简触控按键条，以及 `16` 空格哨兵 + `DshImeBridgeBuffer` 稳定前缀差分隐藏输入桥（修复小米搜狗输入法突发按键重复字符 `eccho`/`PLAANB`）。
    - **网关 Headless Chromium CDP 真·远程浏览器**：新增 `packages/gateway/src/remote-browser.ts`（`/__dshr_browser__/ws` 与 `/__dshr_browser__/status`，避开 cloud `edge` 的 `/__dsh_remote__/` 丢弃前缀）及 `wsframe.ts` 服务端帧编码，拦截危险协议与自身回环端口并保持 `localhost:3000`/内网可达；`NativeRemoteBrowser.kt` 与 `NativeRightSidebarTabs.kt` 完全移除本地 `WebView`，并在建连 WS 前预探 `/__dshr_browser__/status`，对未重启旧网关（404 / 非 JSON / 握手 EOF）统一展示中文「服务端网关尚未加载远程浏览器通道」提示卡片，绝不暴露原始 URL 或英文异常。
    - **1:1 `0.4.0-rc.1` 输入框与对话阅读列对齐**：修复 `NativeComposerDock.kt` 与 `NativeConversationPane.kt` `NativeHeroPane` 中 `Spacer(weight(1f))` + `NativeModelEffortControl(weight(1f, fill = false))` 的双权重挤压截断问题；恢复官方 `32dp` `selectorBg` 圆形 `+`、`buttonInfoFill`/`labelOnColor` 蓝色发送按钮、窄屏权限胶囊折叠、`880dp` 消息列 / `912dp` 输入栏居中对齐（`TurnNavigator` 改为外层 `Alignment.CenterStart` 浮层不偏移中心轴）及选中标签 `stateBusinessPrimary` 蓝色下划线。
    - **纯 API Key `dsh-meter` 原生接入**：新增 `NativeQuotaMeter.kt` 并在 `NativeTimelineViewModel.kt` / `NativeComposerDock.kt` 接入 `/plugins/dsh-meter/quota` 实时查询与 3 分钟轮询（仅 404/不可用时隐藏，瞬时异常返回错误状态不永久锁死），于底部遥测栏并排展示余量圆环/余额（`¥`/`$`）与毛玻璃明细浮层；`NativeSessionsViewModel.kt` 与 `NativePluginManagerPane.kt` 在 `插件 → 额度仪表` 顶部接入 Sub2API / New API 自建网关自动识别与手动指定/取消卡片，并清理 README 中的 `<br>` 与原始 `<img>` 标签。
    - **验证与真机门禁 1–4（Xiaomi `25091RP04C`，API 37，真实 `8.138.19.15`，证据见 `scratch/native-1to1-audit-20261229/r6-*.png`）**：`check-native-design-tokens.mjs --strict-literals`（58 文件 0 违规）、`pnpm typecheck`、`pnpm smoke`（21/21）、`pnpm test:fixes`（19/19）、`pnpm test:routes`（23/23）、`pnpm test:security`（23/23）、`test-native-api`（20/20）、`test-remote-browser`（1/1）、`:app:testDebugUnitTest`（109/109，含 `NativeAnsiTerminalBufferTest` 7/7）、`:glass-spike:testDebugUnitTest`（12/12）、三变体构建 + `:app:lintVitalRelease` 与 `release-unsigned` DEX 审计（`DEX count=2 GlassDemoActivity=0 NativeTunnelFixtureActivity=0`）全绿。真机复核：Gate 1 桌面图标冷启动直进 `NativeSessionsActivity`（`r6-01-hero.png`）；Gate 2 `GPT-6.3 规则体检与迁移` 底部显示实时 `$1379.70` 与毛玻璃余额浮层（`r6-02-quota-dock.png`、`r6-02b-quota-popover.png`），窄中栏下模型名完整右对齐无截断，纯 Kotlin 终端直输 `echo DSH_PLANB_OK` 精确输出 `DSH_PLANB_OK`（`r6-03-terminal-exact.png`），远端浏览器旧网关展示中文重启提示卡（`r6-04-browser-card.png`），`插件 → 额度仪表` 实时识别 `sensorsdata`/`openai` 为 `Sub2API · 自动`（`r5-06b-dsh-meter.png`、`r6-05-dsh-meter-clean.png`）；Gate 3 根页 `BACK` 回 `com.miui.home`，桌面图标与最近任务重开均留守 `NativeSessionsActivity`（`r6-06-reopen.png`），0 fatal / 0 ANR。

  - **Kimi 级液态玻璃重做、GPT 式推理强度滑块、原生终端/浏览器与双栏插件工作台（2026-12-29）**：
    - **协议与模型切换修复**：修复 `packages/gateway/src/native-api.ts` 与 `DshDirectWireParser.kt` 读取 `0.4.0-rc.1` `values.modelSelection.next`（替代旧 `pending`）解决切模型后回弹问题；新增 `JSONArray`/空返回 RPC 支持（`pluginManager/*`、`pluginMarket/*`、`schedule/catalog`、`terminal/*`）与 `/api/remote.mux` `terminal/attach` 双向帧；按官方顺序优先排列 `DeepSeek 账号` 与 `DeepSeek API`。
    - **GPT 式自适应推理强度滑块、精简模型面板与居中遥测栏**：新增 `DshReasoningEffortSlider`（常规档位为蓝底刻度圆点 + 白色圆形滑块；最右最高档为动态蓝紫流光极光 + 闪烁星点，紫色标题与「使用额度消耗更快」提示，触发胶囊 `shapes.pill` 同步紫色最高档）；点击模型名进入无边框内联 `搜索模型...` + 胶囊分组头单行列表；底部遥测条（轮/步/速度、Token/缓存命中）水平居中并配双列键值统计浮层及底部渐隐遮罩；`glassMenuFrostedFill` 与无背景毛玻璃浮层提纯防透字。
    - **Kimi 级液态玻璃（`G1`/`G2`）光学重做**：修复全部 `.glassBackdropSource(...)` 与 `.background(...)` 顺序颠倒导致的预乘发灰问题；`GlassSurface`/`GlassLens` 改用不透明底色清理 `lensLayer`；`GlassAgsSource.kt` 重写为解析圆角法线 `sdRoundBoxGrad` + 反预乘采样 `sampleUnpremul` + 凸面弯月形边缘折射（`0dp` 顶栏取消硬折射并加底边渐变羽化）；`DshComponents.kt` 新增严格外绘的 `dshGlassOuterHalo`（`ClipOp.Difference` 零阴影渗入内部）与双层白色菲涅尔高光边（`glassOuterContour` + `1dp` 内高光）；移除左侧栏整块 `0dp` 灰玻璃顶板，`搜索会话…` 与 `搜索插件…` 改为悬浮 `R20` 晶体胶囊。
    - **原生右栏终端、内置浏览器与双栏插件/自动化工作台**：新增 `NativeAnsiTerminalBuffer.kt`（纯 Kotlin VT100/ANSI 状态机）与 `NativeRightSidebarTabs.kt`（右栏 `终端` 直连远程 shell 与快捷键栏，右栏 `浏览器` 内联 `WebView` 加载 HTTP(S) 并自动提取会话链接，点击不再跳出至 `MainActivity` WebView）；重构 `NativePluginManagerPane.kt` 为官方 `我的 | 发现` 双栏主从工作台（`已安装`、`内置`、`实验性`、base64 图标解码、清理空锚点 `<a id="..."></a>` 与支持 `NativeMarkdownDivider` 的 README、组件开关、`+ 添加插件` 弹窗）及真实 `schedule/catalog` `自动化任务`。
    - **验证与真机门禁 1–4（Xiaomi `25091RP04C`，API 37，真实 `8.138.19.15`，证据见 `scratch/native-1to1-audit-20261229/`）**：`pnpm typecheck`、`pnpm smoke`（21/21）、`pnpm test:fixes`（19/19）、`pnpm test:specialization-toggle`（4/4）、`--strict-literals`（56 文件 0 违规）、Gradle 三变体构建 + `:app:lintVitalRelease`、JUnit 全绿、`release` DEX 隔离（2 个 dex，`GlassDemoActivity=0`/`NativeTunnelFixtureActivity=0`）。真机桌面图标冷启动直进 `NativeSessionsActivity` → 模型切换与 `DeepSeek-V4.1-Flash Max` 持久化无回弹、紫光星空 `Max` 滑块、浅/深色 Kimi 级液态玻璃、`cmd.exe` 终端实测 `echo DSH_NATIVE_OK`、内联浏览器渲染 `https://example.com/`、12 个真实已安装插件与干净 README → 根页 `KEYCODE_BACK` 回 `com.miui.home`，桌面图标与最近任务重开均留守 `NativeSessionsActivity`。

  - **DeepSeek Harness `0.4.0-rc.1` 1:1 前端、交互与特化层全面对齐（2026-12-29）**：
    - **DesignSystem 与官方矢量图标**：`extract-official-04-tokens.mjs` 增补 17 个语义 token（共 470 tokens / 155 aliases）；`DshTheme.kt` 接入明暗主题系统状态/导航栏图标反色、`DshOfficial04Tokens` 排版与间距尺寸（含 `popoverAboveComposerOffset`、`modalFormWidth=440dp`）；`DshIcons.kt` 全量对齐官方 `0.4.0-rc.1` SVG 路径；`DshComponents.kt` 补齐 `DshChipButton`（`secondaryLabel` 防截断）、`DshSegmentedControl`、`DshAnchoredPopover`、`DshModalDialog`（修复 `widthIn` 顺序避免宽屏拉满）、`DshMenuRow`/`DshMenuDivider`、`DshTabletShellFrame`（排除 IME 避免顶起三栏）。
    - **协议与状态层升级**：`DshDirectWireParser.kt` 与 `DshDirectSessionApi.kt` 对齐 `session/follow` 单 WS 流式快照（`activate: true, assistantStream: true`）、`assistant-stream` 增量草稿、`tool/call`/`tool/result` 元数据、`turn/start`/`turn/end`、`session/title`、`workspace/follow`、`workspaceFiles/read`（修复参数名 `options` → `range`）、`workspaceFiles/search`、`messageFeedback`、`account/*`、`plugins/*` 与 `directoryPicker/createDirectory`；`NativeSessionGrouping.kt` 移植 `distinguishingPathSuffixes()` 并修复同路径会话重复分组；`NativeToolCards.kt` 修复 `mergeNativeToolMessages()` 合并已完成 `tool/result` 状态/正文/附件（消除历史工具卡误显「运行中」）。
    - **统一工作台壳、对话/轨迹/统计、右栏与特化层精修**：
      - 手机/平板统一至 `NativeWorkspaceShellScreen`（`NativeSidebarPane`、`NativeServerPickerUi`、`NativeDirectoryPickerDialog`、`NativePluginManagerPane`）；修复平板展开态重复「打开侧边栏」按钮、去掉空闲历史会话假绿色未读点与底栏长余额挤压用户名。
      - 新增 `NativeConversationPane`（居中 Hero 双行 R28 输入框、`对话 | 轨迹 | 统计` 标签、768dp 居中阅读列与 flush-right 顶栏、官方单回合折叠 `已完成，用时…` + 单底栏操作、Markdown `<...>` 链接/行内代码芯片）、`NativeTrajectoryTab`（预览去 Markdown 符号、合并完成态）、`NativeStatsTab`（无上限快照时隐藏 `0 / 0 tok` 进度条）与 `NativeComposerDock`（居中 800dp 输入栏、防重叠抬高浮层、`+`/权限/模型与思考强度浮层、单 `32dp` 主动作槽位含流式 `■` 停止与 `排队`/`插话`）。
      - `NativeWorkspaceFilesScreen` 支持多标签（`开始`/`工作区文件`/源码与 Markdown 预览/`时间线`/`诊断`）；`NativeSettingsScreen`（`SV-05`）收敛为三大可读分组（`DeepSeek 账号`/`Harness 设置`/`DSH Remote 客户端`），余额格式化为两位小数（`¥52.88`）并明确「系统权限：已开启」。
      - WebView 特化层（`mobile-web.js` → `res/raw/mobile.js`、`tokens.snapshot.json` 754 条）与 `MainActivity.java` 修复：排除 `#dshr-server-picker` 等触发自动关抽屉、限定设置详情页去双层卡至 `:has(section, [data-slot="settings.general.group"])`、新增 `__dshrKimiCloseLeftSidebar()` 修复 Kimi 手机返回键收左抽屉、同步 `localStorage['dsh.sessions.current']` 跨视图打开同一会话。
    - **全量验证与真机 4 项硬性门禁（Xiaomi `25091RP04C`，API 37，真实 `8.138.19.15`，未开启 `nativeApi` BFF，证据见 `scratch/native-1to1-audit-20261229/`）**：
      - 自动化：`pnpm typecheck`、核心 19 项 `pnpm` 套件（`failed=0`）、`test-ws-keepalive`（30/30）、`test-resume-recovery`（15/15）、`test:design-tokens`（754）、`test:design-tokens:04`（470/155）、`--strict-literals`（54 文件 0/0/0/0）、`test:specialization-toggle`（4/4）、`test-kimi-ui.mjs`、`test:mobile`、`test:official-shell`、`test:terminal`（11/11）全绿；Gradle 三变体构建 + JUnit + `release` DEX 隔离（`hits=0`）全绿。
      - 真机门禁 1–4：桌面图标冷启动直进 `NativeSessionsActivity`（零 WebView）→ 连接真实 `8.138.19.15`（Hero、会话、折叠回合、Markdown 表格与行内代码、工具展开、轨迹、统计、右栏 `_cf_verify.ps1` Shiki 代码预览、居中 `SV-06` 编辑弹窗与目录选择器、抬高模型/权限浮层、`SV-05` 设置、浅/深色切换与白色状态栏图标、新会话真实流式 `深度求索中···` + `■` → `已完成，用时 3.3 秒` + `OK` + `↑`）→ 打开 WebView 兼容视图同会话单次返回回 Kotlin，根页返回桌面，桌面图标与最近任务重开恒留守 Kotlin。
      - 已知小观察项：新建会话后 `session/title` 自动更新了聊天顶栏标题（`OK Confirmation`），但左侧栏对应行仍短暂显示创建时的工作区名（`周二周会`）直至列表刷新。

  - **Kotlin-First 根启动、直连 DSH 协议、原生连接管理、中文与图标重构及验收红线固化（2026-12-29）**：
    - **永久验收红线与硬性门禁**：在 `AGENTS.md`、`docs/kotlin-native-visual-alignment.md`（§5.0）与 `docs/kotlin-native-onboarding.md`（§5）固化反绕行红线（禁止用隔离夹具、开启实验 `nativeApi.enabled=true` 或 `adb am start` 冒充真机验收；禁止静态脚本替代肉眼审稿）及 4 条硬性完成门禁。
    - **直连 DSH `/api/*` + `WS /api/remote.mux` 与混合回退**：新增 `DshDirectWireParser.kt`、`DshDirectSessionApi.kt` 与 `HybridNativeSessionApi.kt`（仅在 `/api/*` 返回 `upstream-rpc-unavailable` HTTP 404 时回退 BFF）；修复 `NativeApiClient.kt` 与 `NativeLaunchGate.java` 接受裸 `dr_device` Cookie 并输出无尾斜杠 RFC `Origin`；解析层补齐 DSH `0.4.0-rc.1` `assistant/message` `tool-call` content block 元数据提取（缓存上限 512），实时与快照 `tool/result` 自动继承工具名与参数（不再显示裸 `Tool <stdout>`）。
    - **Kotlin-First 启动与原生连接管理**：`NativeSessionsActivity` 设为 `singleTask` 主入口（移除 debug `excludeFromRecents`），根页返回键调用 `moveTaskToBack(true)`，桌面图标重开恒停留在 Kotlin；`MainActivity` 仅在显式 `ACTION_OPEN_WEBVIEW` 时渲染 WebView 兼容岛。新增 `NativeTlsInspector.kt`、`NativeGatewayAuthClient.kt`、`NativeConnectionController.kt` 与 `NativeConnectionScreens.kt`，在 Kotlin 内完成隧道拉起、`CertPin` TOFU/变更确认、`/login` 与 `/pair` 登录、`dsh-remote://visitor?...` 导入及服务器 CRUD。
    - **视觉/中文/图标与细节修复**：新增 `DshIcons.kt`（Canvas 矢量图标：鲸鱼、`HARNESS`、8 齿设置、搜索、刷新、工作区文件、服务器监控等）与 `NativeStrings.kt`（随系统 `zh` 切换官方 0.4 中文文案）；隐藏空闲态灰点与非运行态停止钮 `■`；`NativeSessionsActivity` / `NativeTimelineViewModel` 透传 `initialRunning` 使打开运行中会话即时显示 `运行中` 与 `■` 停止钮；`NativeSessionsScreen` 多工作区默认折叠（仅展开当前会话、搜索命中或单/小工作区首组）并新增 `mergeNativeToolMessages()`；`NativeToolCardView` 中文化徽章与状态（保留 `NativeToolCards.kt` 英文数据契约以兼容单测）。
    - **验证与实测证据（Xiaomi `25091RP04C`，API 37，证据见 `scratch/native-real-acceptance-20261229/`）**：`pnpm typecheck`、`test:design-tokens`（746）、`test:design-tokens:04`（470/155）、`test:native-design-system`（`--strict-literals` **46 文件 0/0/0/0**）、`test:specialization-toggle`（4/4）、`test-version`（6/6）、`test:native-api`（20/20）全绿；Gradle 三变体构建与 JUnit **105/105**（`0` 失败、`0` 错误），`release` DEX `GlassDemoActivity=0`、`debugSamePackage` 7 项隔离扫描均为 `0`。真机 `com.xiufeigo.dshremote.debug`（原地 `adb install -r`，保留真实配置）通过桌面图标冷启动直达 Kotlin 连接真实 **`8.138.19.15`**（`315` 个会话、18+ 工作区折叠、运行中会话 `acme.sh SSL 证书验证失败` 实时流与 `[图片]` 附件、`工具 对照域名 staging 验证` 等富化工具卡、`■` 停止钮、三栏工作区文件、`连接与服务器`、浅/深色 `设置` 与 `外观`、返回桌面重开留守 Kotlin，0 fatal / 0 ANR）。**Gate 6** 默认网关（`nativeApi.enabled=false`，实测 `/__dsh_remote__/native/v1/hello` 返回 **404**）+ 隔离 `0.4.0-rc.1` Host + 真实 `commandcode/deepseek/deepseek-v4.1-flash` **4/4 通过**（`DIRECT_NO_BFF_OK`，0 fatal / 0 ANR），所有关键截图均已肉眼复核。
    - **逐级返回栈、官方 0.4 三栏缩放与二/三级菜单对齐（2026-12-29）**：
      - **严格逐级返回**：在 `NativeSessionsActivity.kt`、`NativeSessionDetailActivity.kt`、`NativeConnectionScreens.kt`、`NativeSessionsScreen.kt` 与 `NativeHostSettingsScreen.kt` 补齐全部子层 `BackHandler`：三级表单/模型列表/推理等级/字段编辑/右栏子目录/全屏右栏 → 二级菜单/目录/设置根页/右栏/服务器列表 → 一级会话 → 根页 Hero（仅此时 `moveTaskToBack(true)` 回桌面；重开仍留守 Kotlin，仅用户显式点击「在网页兼容视图中打开」才进入 `MainActivity` WebView）。
      - **官方 0.4 三栏宽度求解与持久化**：新增 `DshTabletColumns.kt`（对齐官方 `ui-layout/src/client/columns.ts`：左栏 `264..420dp` 默认 `280dp` 折叠轨 `56dp`、右栏默认 `45%` 上限 `70%` 最小 `300dp`、中栏保护 `>=400dp`、竖屏自动折叠左栏、全屏展开右栏），`DshComponents.kt` 改为 `8dp` 精简接缝 + 叠加式 `22/24dp` 拖拽热区（静止隐藏指示条，拖动时显露主题色胶囊，双击重置）并在 `NativeAppearancePreferences.kt` 持久化栏宽；`DshThemeTest.kt` 补充求解器单测（JUnit **106/106**）。
      - **右栏扁平 `FileTree` 与二/三级菜单中文化**：新增 `DshFileIcon`/`DshDownloadIcon`/`DshExpandIcon`/`DshCollapseExpandIcon`/`DshFolderUpIcon`，右栏 `NativeWorkspaceFilesScreen.kt` 重构为官方扁平目录行 + 全屏切换；`NativeSessionsScreen.kt` 模型选择器升级为官方二/三级下钻菜单（`模型与推理等级` → `模型` 含搜索及区分 `DeepSeek 官方`/`DeepSeek 账号` → `推理等级`），权限菜单补齐官方中文（`仅可查看`/`工作区内修改`/`完全权限`/`自动审查`）；`G0` 无模糊模式下 `DshSurfaceCardVariant.Menu` 改用实色消除透字；`NativeHostSettingsScreen.kt`、`NativeSettingsScreen.kt`、`NativeConnectionScreens.kt` 补齐中文、矢量顶栏与标签/密码掩码（已删除含旧明文的截图）。
      - **真机复核（`scratch/native-real-acceptance-20261229/`，`10`–`18`）**：小米平板 `8.138.19.15` 实测左/右拖拽缩放生效（左栏手柄 `643→780`、右栏手柄 `1750→1678` 受中栏 `>=400dp` 约束保护），右栏全屏/返回分栏/返回会话、模型三级→二级→关闭、权限关闭、宿主设置三级→设置根页、通知二级→设置根页、服务器编辑三级→列表→工作区、根页回桌面重开留守 Kotlin 全部实测通过，0 fatal / 0 ANR；`--strict-literals` **46 文件 0/0/0/0**，DEX 隔离全为 `0`。
    - **诚实未完成/已观察项**：正式发布签名包 `com.xiufeigo.dshremote` 尚未覆盖重签（`DSH_RELEASE=1` 仍按用户指示延后）；显式打开网页兼容视图（`04a`）时未切到当前会话而打开了 WebView 上次记忆会话，且首次返回先收起 WebView 右栏、第二次返回才回到 Kotlin；`通知` 页保留 `Allowed` 英文系统投递状态词，多路径同名目录会按路径分别展示（如 `rune` 112 / `rune` 1）。

- **新增 Native 视觉对齐硬性要求（2026-12-28），对齐目标为官方 DeepSeek Harness `0.4.0-rc.1`**：
  - 用户要求 Kotlin/Compose 原生前端在视觉上与 DeepSeek Harness 官方界面一致；目标版本官方 `0.4.0-rc.1`（tag `dsh-v0.4.0-rc.1`，commit `a27af8b2726eccfcbdbffc1c79b5100248bb81bc`，<https://github.com/deepseek-ai/deepseek-harness>，MIT）。该要求已写成发布门禁 `docs/kotlin-native-visual-alignment.md`，含五层一致性定义、Gate V（V-1、V0–V5）、允许偏差登记、待决策 D1–D3 与工作量粗估（不含玻璃约 13–25 人周，V1 后需重估）。
  - 官方来源已核实：token 真源 `packages/client/ui-theme/src/styles/`，官方声明 token 样式表是颜色值的唯一权威、功能层只能用 `--dsw-alias-*` 语义 token 且禁止颜色字面量；权威规则见 `docs/web-styling.zh.md`、`docs/ui-radius.zh.md`、`docs/ui-design-review-cases.zh.md`。官方处于 developer preview，必须 pin tag，禁止跟随 master。
  - 现状差距已取证：Native 使用硬编码 `NativePalette`、未消费任何 token 快照、存在 `NATIVE v1 • READY` 调试状态行与工程按钮、Native 页面未接入 `GlassSurface`；`scratch/native-p0-visual` 补充矩阵自述不是官方 WebView 基线。与官方 0.4 的差距**尚未量化**（现有对比表只是相对 0.3 Kimi 的历史对照）；本地 `scratch/rc1-audit/*.tgz` 实测为 `0.1.2-rc.1`，不可当 0.4 证据。未通过 Gate V 前不得宣称与 Harness 视觉一致。
  - 原 0.3.0-rc.2 + Kimi 冻结基线降级为历史参考；0.4 基线须新建独立快照并重拍 S01–S13，不覆盖 `design/tokens.snapshot.json`。仓库 `dshVersion` 仍是 `0.3.0-rc.2`，是否跟进 0.4 属待决策 D2，本轮未改。
  - **D1 已决策（用户确认）**：保留本仓库特化项——平板中间主卡与右侧栏各自圆角矩形框、类 Kimi 全屏设置、服务器选择器（Kimi nav）；其余视觉以官方 0.4 为准。特化层白名单 SV-01–SV-06 与冲突点登记在 `docs/kotlin-native-visual-alignment.md` §2.5 与附录 A，必须可整体开关，且 Native 与 WebView 应用同一特化层；新增门禁 V1.5 负责登记与开关验收。
  - 同步更新 `docs/kotlin-native-handoff-20261228.md`（列为 P0 未完成并修正完成度口径）、`docs/kotlin-native-p0-status.md`（Gate 0 新增未通过行）、`docs/kotlin-native-rewrite-plan.md`（§3.3 追加硬性要求并新增 Phase 2.5）与 `design/README.md`（§1 记录目标变更、§6 Native 必须消费 0.4 官方快照）。本条仅文档变更，未改代码。
  - **V2 前置条件复核（2026-12-28）**：原口径「D2 未决策前不得进入 V2（V2 需要真实 0.4 Host）」已修正。依据 `contracts/v0/README.md` §3.1 / §3.6 与 `contracts/v0/golden/dsh-0.4.0-rc.1-*`（2026-12-27）：隔离临时 `DSH_HOME` 下的完整 `@deepseek-ai/dsh@0.4.0-rc.1` CLI Host（`--profile web`）已跑通只读与显式 `--allow-writes` 探针，并已与本仓库 `GatewayServer` 组合验证；全仓检索显示 `dshVersion`（现 `0.3.0-rc.2`）仅用于版本记账（`scripts/version.mjs`、`docs/versioning.md`）、快照元数据（`scripts/extract-design-tokens.mjs`）与 `scripts/test-version.mjs`，网关运行时无版本门禁。因此 V2 不再以 D2 为硬阻塞，但官方 0.4 web UI 在 WebView 中渲染并叠加特化层仍需实测，V2 fixture 必须用可复现固定内容（真实模型仍 `MISSING_CREDENTIAL`）；D2 本身仍待决策。复核结论落在 `docs/kotlin-native-visual-alignment.md` §5.1，并同步 `docs/kotlin-native-handoff-20261228.md`、`docs/kotlin-native-p0-status.md`、`docs/kotlin-native-rewrite-plan.md`。
  - 新增 `docs/kotlin-native-onboarding.md`（接手开发必读清单）：最小开工组合、完整必读顺序、按主题补充、代码入口地图（`nativeui/` 33 个文件与特化层真源行号）、验证命令、红线、工作区状态（12 个已跟踪文件被改、37 个未跟踪条目）、已知坑与阻塞、V2 前置条件复核与建议开工顺序。本条同样仅文档变更，未改代码。
  - **视觉对齐地基落地（V1 + V1.5 + V0 底座，2026-12-28；组件/页面对齐与 V2–V5 成对截图验收仍未完成，不得宣称视觉一致）**：
    - **V1 官方源提取**：浅克隆官方 `dsh-v0.4.0-rc.1`（commit `a27af8b2726eccfcbdbffc1c79b5100248bb81bc`）至 `scratch/official-dsh-0.4.0-rc.1`（不入库，未安装/构建官方包），新增确定性提取脚本 `scripts/extract-official-04-tokens.mjs`，生成 `design/tokens.official-dsh-0.4.0-rc.1.snapshot.json`（470 tokens / 155 aliases，不覆盖历史 `design/tokens.snapshot.json`）与 `DshOfficial04Tokens.kt`。与已发布 `@deepseek-ai/dsh-client-ui-theme@0.4.0-rc.1/lib/client.js` 交叉复核 43/43 零 mismatch；量化差距报告见 `scratch/native-visual-alignment-20261228/v1-gap-report.md`，重估剩余工作量不含玻璃约 10–18 人周。
    - **V1.5 特化层整体开关**：`packages/gateway/assets/mobile-web.js`（同步至 `android/app/src/main/res/raw/mobile.js`，0 行号偏移）新增 `cfg.specialization !== false` 门控与 `isSpecializationEnabled()` / `setSpecializationEnabled()`，`android/app/src/main/res/raw/server_picker.js` 联动 `data-dshr-specialization="off"` 禁用样式并隐藏入口；新增 `scripts/test-visual-specialization-toggle.mjs`（4/4 通过）。附录 A 已补齐 SV-01–SV-06 行号、0.4 冲突真值与 `#e11d48` 口径。
    - **V0 DesignSystem 底座与静态门禁**：新增 `android/app/src/main/kotlin/com/xiufeigo/dshremote/designsystem/`（`DshOfficial04Tokens.kt`、`DshTheme.kt` 含 `DshHairline` 官方发丝线公式、`DshRadiusScale` R4–R28、`DshSpecializationTokens`）与 `DshThemeTest.kt`；`debugSamePackage` 已排除 `**/designsystem/**`；`NativePalette` 全部 22 处硬编码 `Color(0x...)` 已迁出至 `DshTheme.colors`，三大 Native Activity 接入 `DshTheme` 与 `EXTRA_SPECIALIZATION_ENABLED`。新增 `scripts/check-native-design-tokens.mjs`（`Color` 零容忍、Kotlin 同步、`sp`/`dp`/圆角棘轮基线）与 `package.json` 脚本 `test:design-tokens:04`、`test:native-design-system`、`test:specialization-toggle`。
  - **视觉对齐主链落地与平板真机验收（W2/W3/W4 + Gate V0–V5，2026-12-29）**：
    - **Token 与原语库扩充**：官方 `0.4.0-rc.1` 语义 token 映射扩充至 62 项（交叉复核已发布 `lib/client.js` 62/62 零 mismatch）；`DshTheme.kt` 新增间距、尺寸、圆角形状、成对字号/行高与减弱动效读取；新增 `DshComponents.kt` 共享原语库（官方按钮变体与 2dp 焦点环、36×20dp 开关、输入框、发丝线、菜单/卡片、SV-01–SV-04 平板圆角框与可拖拽右栏、SV-05 类 Kimi 设置分组与 SV-06 紧凑行）。
    - **全量页面迁移与门禁清零**：迁移全部 6 个 `nativeui/` 业务界面并删除 `NativePalette`，清除全部调试状态行与工程按钮文案；格式化真实 0.4 会话 `updatedAt` 毫秒时间戳；修复 SV-05 设置卡片宽度上限（680dp/720dp）并消除内部双描边。`pnpm test:native-design-system` 收紧至 `--strict-literals`（颜色、非白名单 `sp`/`dp`/`RoundedCornerShape` 与调试 chrome 禁令全为 0）。
    - **Debug 开关与平板实测**：`MainActivity.java` 新增仅 `BuildConfig.DEBUG` 生效的 `EXTRA_SPECIALIZATION_ENABLED` WebView 特化开关，`debug/AndroidManifest.xml` 导出 `NativeSettingsActivity` 供隔离测试直达。Xiaomi `25091RP04C`（Android 17 / API 37，DPR `2.2`）完成真实隔离 `0.4.0-rc.1` Host + Gateway 成对截图（含 `spec=on/off` 与横屏）、富内容矩阵、SV-02 右栏与 SV-05 设置页对比、V3 几何审计（33 份 XML 零调试 chrome 命中）、V4 返回顺序/字号 1.3/减弱动效与 S06 `gfxinfo` 基线（1647 帧、0.36% jank、p50=6ms / p95=17ms / p99=28ms）；证据见 `scratch/native-visual-alignment-20261229/`。
  - **平板双栏工作台、S10 工具卡、Kimi 三级设置、S13 液态玻璃集成与全量真机验收（2026-12-29）**：
    - **双栏工作台与交互补齐**：`DshTabletShellFrame` 新增平板可折叠 `280dp` 左栏（`56dp` 折叠轨、`SV-03` `22dp` 左侧拖拽手柄）与手机模态抽屉；`NativeSessionsActivity` 支持平板内联 `ViewModelStore` 会话详情与新建自动切换；新增 `NativeSessionGrouping` 工作区折叠分组、`NativeServerPickerBridge` + `MainActivity.ACTION_SWITCH_SERVER`（`SV-06` 服务器切换）、Hero 居中空会话 Composer、`DshFloatingScrollToBottomButton`（34dp 回底）、`DshToast`、ISO-8601 UTC 时间戳格式化，并修复长会话首次打开未自动落尾及 `Load older` 误滚动问题。
    - **S10 专用工具卡与 Kimi 三级设置**：新增 `NativeToolCards` / `NativeToolCardView`（`SHELL`/`READ`/`EDIT` Diff/`SEARCH`/`WEB`/`TODO`/`GENERIC` 及 `Output` 结果行去重）；`NativeSettingsScreen` 重构为 `SV-05` 根页（`680dp`）→ `Appearance` / `Notifications` / Host 配置详情（`720dp`），返回顺序 `详情 → 分类/根页 → 关闭`。
    - **S13 液态玻璃集成（默认 `G0` OFF）**：`DshTheme` / `DshComponents`（`DshGlassContainer`）接入 `:glass-core` 的 `GlassSurface`，仅用于 `DshTopBar`、`Composer`、`Menu`、`Settings`、悬浮回底按钮与 `Toast`（不作用于消息行/列表项），新增 `NativeAppearancePreferences` 与 debug `EXTRA_GLASS_MODE` 开关。
    - **全量验证**：`:app:testDebugUnitTest` **80/80**、`:glass-spike:testDebugUnitTest` **12/12**、全仓 Node/Gateway/真实 frp/Chrome 测试全绿（含 `native-p0-gateway`、`smoke:edge:frp`、`smoke:dual:frp`、`test:mobile`、`test:official-shell`、`test:terminal`、`test-kimi-ui.mjs`），`--strict-literals` 与 `debugSamePackage` DEX 隔离均为 0。Xiaomi Android 17 平板全量 E2E（`scratch/native-full-verify-20261229/`）：Suite A+focus **23/23**（含真实软键盘抬升 `1135px`、审批 + 4 题 Plan Review、SV-03 双侧拖拽、Room 离线缓存、吊销设备/证书恢复）、Suite B 真实 STCP `frpc` + 0.4 Host **7/7**（全程零 `adb reverse`）、Suite C S13 **0px 漂移 / 0 AGSL 错**（暗色 G2 `886` 帧、`0.00%` jank、`p99 20ms`）与 S06 200-tick 实时流式基线（`282` 帧、`p50=19ms`/`p99=32ms`/`32.27%` jank）。
  - **D2 版本跟进、清理、S06/Toast/Release 优化与真实模型 E2E 闭环（2026-12-29）**：
    - **版本跟进与清理**：删除遗留空目录 `android/android/`；`scripts/extract-design-tokens.mjs` 固定历史 `0.3.0-rc.2.3`/`0.3.0-rc.2` 元数据以保持冻结 `design/tokens.snapshot.json` 字节不变；通过 `pnpm ver:bump --base 0.4.0-rc.1` 将仓库版本从 `0.3.0-rc.2.3` 升级至 **`0.4.0-rc.1.1`**（`versionCode 12060101`）；用户确认接受 `D3-01..D3-03` 等价实现登记。
    - **S06 流式、`DshToast` 与 `GlassDemo` 优化**：`NativeTimelineViewModel.kt` 新增 `NativeReplaceCoalescer`（`64ms` 合并窗口 + `16ms` 最小延迟，slot 切换/非 replace 事件/流结束立即 flush）与 `NativeStreamCoalescingTest`（3 项单测）；`NativeMarkdownView.kt` 增加无 `$`/`\(` 时跳过 TeX 解析快速路径；`NativeSessionsScreen.kt` 为 `NativeTimelineList` 添加 `contentType = { it.role }`，并为 `DshToast` 增加 `3s` 自动消失（`pendingPrompt != null` 时常驻）；将 `GlassDemo.kt` 从 `:glass-core` 迁至 `android/glass-spike/`，仅通过 `app` 的 `debug` `srcDir` 编译，使 `release` DEX 中 `GlassDemoActivity=0`（`:app:testDebugUnitTest` **83/83**、`:glass-spike:testDebugUnitTest` **12/12**，`debugSamePackage` 隔离全为 `0`）。
    - **Suite C 复测与 Suite D 真实模型 E2E（Xiaomi Android 17 平板）**：S13 80 条消息滚动 `G0/G1/G2` 几何偏移均为 **`0px`**、`agslFailCount=0`（Light G0 `680` 帧/`2` jank、Light G1 `720` 帧/`1` jank、Light G2 `886` 帧/`0` jank/`p99 22ms`、Dark G2 `914` 帧/`0` jank/`p99 24ms`）；S06 200-tick 流式（debug 非 R8 构建）优化后渲染帧数 **`282 → 142`（−50%）**、jank 帧数 **`91 → 71`（−22%）**，离散批量 flush 使单次耗时与占比升至 `p50 19→30ms` / `p99 32→46ms` / `32.27%→50.00%`。Suite D 隔离 `@deepseek-ai/dsh@0.4.0-rc.1` Host + 真实 `commandcode`（`deepseek/deepseek-v4.1-flash`，工作区 `DSH 临时会话`，临时凭据副本跑完即删且零落盘打印）**7/7 通过**：模型目录命中、流式代码回复（`DshToast` 自动消失）、真实 shell 工具卡片执行（`workspace-write` 未触发审批弹窗，`approvalSeen: false`）、HTTP `POST /sessions/:id/prompts`（200）与 SSE 实时并发同步 `CONCURRENT_SYNC_OK`、官方 `0.4.0-rc.1` WebView 同会话 3 轮 4 步交接，全程 `0` fatal / `0` ANR。

- **`kotlin` 分支 Native BFF 与 Kotlin/Compose 核心前端（服务端能力默认关闭，WebView 兼容面保留）**：
  - Gateway 新增默认关闭的 hello/sessions/snapshot/history/SSE；独立 `writesEnabled` 门禁下新增 create/prompt/cancel/approval、模型/权限和原始字节附件上传。时间线白名单覆盖用户、助手、系统 notice、公开 reasoning、durable 工具调用/结果、user-rpc requestId 和附件元数据，隐藏指令、原始 projections、工具私有 meta 与附件字节不透传。SSE 支持 snapshot 替换、append/replace、活动状态、审批 waterfall/cancel、保活和背压；不宣称 ack/resume 或 token delta。
  - Android 独立 debug 包新增 Kotlin/Compose 列表、新建会话、丰富时间线、Thinking 折叠、工具卡、历史分页、SSE 重连去重、Composer 发送/停止、一次性审批、user-questions/plan review、模型/权限目录与切换、远程目录浏览，以及 SAF 附件上传/仅附件 prompt、图片预览/保存和原生 Markdown/代码/表格/diff。新增 Host 授权工作区文件 Native 浏览、multipart 原始字节有界分块读取与 SAF 保存，跨分片校验 offset/size/EOF/version；私有普通附件仍不伪称可下载。私有原子文件持久化草稿、附件和 prompt outbox；崩溃/超时恢复 UNKNOWN，仅按 requestId 只读对账，显式新尝试，绝不自动重发。`:glass-core` 共享 Android 17 G0/G1/G2 实现。
  - Native 核心已迁入 `src/main/kotlin` 并进入 release/独立 debug；MainActivity 在认证 READY、Cookie flush 和隧道凭据就绪后默认进入 Native，每个连接代次一次，WebView action 可强制回退且不回弹。会话详情回退额外通过 DSH 0.4 官方 `dsh.sessions.current` selection + 根页恢复同一会话，严格绑定原 gateway，存储/代次失败不自动重试。正式 `android/build.ps1` 默认委托 Gradle/AGP，保持原包名、产物名和签名；`-DebugSamePackage` 与 `-LegacyManual` 保留 WebView-only 对照/紧急回退。
  - 新增显式 opt-in 原生通知、脱敏设置/离线恢复表面，以及有界纯 Kotlin/Compose TeX 排版（分数、根号、上下标、上下限、定界符；宏/环境/未知命令回退源码），核心内容不依赖 WebView 数学运行时。证书不受信与设备认证失效提供固定恢复动作并终止 SSE 自动重连，Host 登录失效保持独立分类。
  - 新增 Host 配置命名空间目录和纯 Compose 通用深页：读取 DSH 0.4 `settings/describe`，仅对 `autoGenerate=true` 的 schema 展开 boolean/number/string/enum；secret 只显示配置状态，复杂值不投影。显式 Save 经双写门禁、字段复核和 expectedRevision 单次 `settings/mutate`，冲突/拒绝/UNKNOWN 不自动重试；自定义插件工作流继续明确回退 WebView。
  - 新增 Room 可重建读模型缓存：按连接隔离保存会话列表与最近 100 条 durable 时间线，严格合同复验、1MiB payload 和 32 个时间线保留上限；冷启动明确显示缓存时间并强制只读，权威刷新后恢复 LIVE/写能力。conflated 单消费者避免 SSE 磁盘写积压，Cookie/secret/controls/交互代次和 UNKNOWN outbox 不入库，缓存 I/O 不影响 Host 权威读写。
  - 后续设备测试固定 `com.xiufeigo.dshremote.debug` 和 scratch-only 固定证书。Android 17 真机已验证 prompt/cancel admission、强制 SSE 断流重连、历史合并、工具/Thinking、Allow once → Host cancel → Composer 恢复及 cancel/HTTP 竞态；证据脱敏，临时夹具已清理。
  - 新增完整 0.4 Host + 真实 STPC 长驻 fixture。平板与 Android Studio `Pixel_10` API 37 AVD 均通过 list/LIVE/首条 prompt 落账/cancel/frps 重启重连/WebView 回退，AVD 另通过 New 创建 child 工作区会话；全程无 adb reverse。x86_64 frpc 使用官方 0.61.1 SHA-256 校验，证据见 `docs/native-real-frpc-verification.md`。
  - Native 手机视觉补充矩阵完成 30 个浅/深状态：列表/搜索、Markdown、Composer、模型/权限、Host 设置、审批与追问/计划审阅；15/15 对 XML 文本和 bounds 一致，30/30 PNG 尺寸有效，AndroidRuntime/敏感串扫描为 0。仅作为 S03/S05/S09/S10/S11/S12 指定 Native 表面的补充，不替代原 WebView、平板、Glass、200-tick 和 IME 全矩阵。
  - 自动回归：Native BFF 20/20、Android JVM 65/65、完整 0.4 Host live 1/1（含真实附件 receipt/prompt/requestId 落账、图片二进制读取、远程目录回退、授权工作区 multipart 全量/尾部分片字节对账，以及 Host 设置真实写入/旧 revision 409/原值恢复）、无增量三变体 177 task 与 Manifest/DEX 隔离，以及 smoke/edge/routes/session/security 全绿。AVD user-questions、模型/权限、附件上传/仅附件 prompt、草稿重启/旋转/重装恢复、崩溃自动对账、超时手动对账、Markdown/TeX、图片 SAF 保存、远程目录 Create、工作区文件浏览/SAF 字节对账、同会话 WebView selection 恢复且不回弹、Host 设置枚举/布尔保存与拒绝恢复、Room 离线列表/时间线与恢复 LIVE、后台脱敏通知、离线恢复及证书/设备吊销恢复均已验证；真实 STCP 默认 launcher 与 WebView 防回弹通过。私有普通附件按 attachmentId 下载、真实模型回合、真实审批/追问场景和插件自定义 Host 设置长尾仍未完成，不能称为无边界完整 Harness 前端。

- **修复 Android 端左侧栏底部头像栏遮挡末尾 Session（滑到底仍无法点击）**：
  - **现象与根因**：
    1. 官方 DSH `SidebarRoot` + `WorkspaceBrowser` 在 `.scrollRegion`（`container-type: size`）内嵌套了两层纵向滚动区：外层 `[data-sidebar-scrollport]`（顶部含 `<nav>` 与 Android 注入的 `#dshr-server-picker`）与内层 `[data-sidebar-list-area]`（靠 `@container scroll-state(scrollable: bottom)` 切换 `overflow-y`），且官方 `scroll-handoff.ts` 仅监听鼠标 `wheel`、没有触控交接。在 `< Chrome 133` 的 Android WebView（不支持 `scroll-state`）中，内层列表被顶部导航往下顶出 `.scrollRegion`，滑到底后底部 `~162px` 会话仍压在头像栏背后；在 `Chrome 133+` 中，下拉 `工作区` 标题或单次触控滑到底也会让内层重新被锁在头像栏后方。
    2. 官方 `.scrollFade` 高 `24px` 而列表 `padding-bottom` 仅 `16px`，底部末尾项紧贴头像栏；账号通知行 `.noticeRow` 为 `height: 0` + `position: absolute`，出现时直接悬浮盖住底部会话。
    3. Android 手机分支 `readInsetCssPx()`（API >= 30）漏了对 `WindowInsets.Type.tappableElement().bottom` 取 `Math.max`；移动浏览器/Edge 路径 `html.dshr-mobile` 的展开/拖拽态 `[data-dshr-sidebar-col]` 漏了 `padding-bottom`。
  - **修法与生效方式**：
    - `packages/gateway/assets/mobile-web.js`（同步至 `android/app/src/main/res/raw/mobile.js`）：在 `html.dshr-kimi` 与 `html.dshr-mobile` 下将左侧栏合并为外层 `[data-sidebar-scrollport]` 单层原生触控滚动，`[data-sidebar-workspace-header]` 设为 `position: sticky; top: 0` 吸顶并封住亚像素顶缝，`[data-sidebar-list-area]` 展开并增加 `padding-bottom: 24px`（叠加原 `16px` 共 `40px`），账号通知行回归文档流；同步为 `html.dshr-mobile` 展开/拖拽态 `[data-dshr-sidebar-col]` 补齐 `padding-bottom`。
    - `packages/gateway/src/pwa.ts`：在 `#dshr-android-session` 中同步下发 `html.dshr-kimi` 防遮挡规则，更新桌面网关/插件后存量已安装 APK 无需重装即可生效。
    - `android/app/src/main/java/com/xiufeigo/dshremote/MainActivity.java`：手机端 `readInsetCssPx()` 补齐 `tappableElement().bottom` 兜底（重打 APK 后对离线与直连场景生效）。
  - **测试**：`scripts/test-kimi-ui.mjs` 新增手机/平板左侧栏双层滚动负向对照与单次触控滑到底点击最末会话及账号提示卡防遮挡回归；`scripts/test-official-shell.mjs` 补齐 `#dshr-android-session` 规则断言。

---

## v0.3.0-rc.2.3（2026-12-24）极速秒开、离线直入、网关低延迟与官方 HARNESS 加载页

- **Android 秒开与完全离线进 App**：
  - 修复 `MainActivity.onDestroy()` 误清 `WebStorage.getInstance().deleteAllData()` 导致每次退出丢失 `localStorage`、`IndexedDB` 与 Service Worker `CacheStorage` 的问题（仅保留在用户显式「清除本机授权数据」中清空）。
  - 新增 `AppShellCache`（16 MB 进程内热 LRU + 64 MB 磁盘持久化），缓存每台服务器最近一次已认证的主文档 HTML 快照（严格拒绝登录/配对/401 页）以及内容寻址静态包（`/assets/*-<hash>.*`、`/plugins?...&rev=<hex>`，跨服务器/端口共享）与壳静态资源，突破 DSH `0.3.0-rc.2` 默认下发 `Cache-Control: no-cache` 的限制，不改动既有 `StaticDiskCache` 契约。
  - 已缓存的隧道/直连服务器启动时不再等待 `frpc` / `exchangeVisitorKey`：按需懒加载原生设置页，第 0 帧直接加载真实 DSH App 界面；后台异步建联并比对构建版本签名，一致则原地唤醒 WebSocket（零闪烁），升级则平滑重载，断网则保持完整可操作的离线界面与 `#dshr-server-picker`。
- **官方 `HARNESS` 启动页与极简离线兜底页**：
  - 重写 `android/app/src/main/res/raw/mobile_shell.html`，移除旧版「正在连接 DSH」加载页及自造仿 DSH 侧栏/输入框，仅保留 1:1 复刻 DSH 官方 `_boot_so0he_3` 的 `HARNESS` 字标与 `20×20` 弧形加载动画（深色背景对齐官方 `#151517`）；仅当首次从未连接过的新服务器断网且无 `AppShellCache` 快照时，在左上角通过 `#dshr-shell-picker-slot` 挂载原生 `#dshr-server-picker` 切换/添加/编辑服务器。
  - 修复真机联调发现的四项问题：`AppShellCache.SHELL_REF` 兼容 DSH 0.3/0.4 相对路径（`./assets/...` 与 `plugins/??...&amp;rev=...`）；`fetchForServiceWorker` 补齐 `/favicon.svg`、`/manifest.webmanifest` 与 `/__dsh_remote__/dir-picker.js` 等壳资源缓存；`showLocalShell` 显式传入 `historyUrl="https://dsh-remote.local/"` 避免 `view.getUrl()` 返回 `about:blank`；新增线程安全 `localShellActive` 标记修复 `editServer` 在 `JavaBridge` 子线程调用 `webView.getUrl()` 导致的「无法保存，请稍后再试」。
- **Xiaomi Pad 8 Pro 真机实测（连接真实 DSH `0.4.0-alpha.1`）**：
  - 在线与离线冷启动（`am force-stop`）：`COLD TotalTime 237–266ms`（离线 `243ms`），命中 `AppShellCache` 主文档与核心静态包（`index-*.js` 459 KB、`index-*.css` 4 KB、`/favicon.svg`）；100% 离线冷启动仍完整呈现真实官方 `deepseek HARNESS` 界面并可展开 `#dshr-server-picker` 切换服务器。
  - 后台 6s 唤醒（隔离夹具实测）：`HOT TotalTime 29ms`、`WaitTime 31ms`、`fullPageReload=false`、`mobileReinjectCount=0`；120Hz 手势 `gfxinfo`：`106` 帧、卡顿 `2 (1.89%)`、`p50=10ms`、`p90=10ms`、`p95=11ms`、`Slow UI thread=0`、`layoutDelta=0`。
- **后台唤醒提速与 100% 1:1 跟手手势**：
  - 新增 `injectMobileAdaptationIfNeeded()`：已安装 hook 的文档只发 `<260B` 检查与 `syncViewport()`，避免每次唤醒/导航重复跨进程发送约 438 KB `mobile.js`（单次 IPC 往返从 ~15 ms 降至 ~0.55 ms）。
  - `onResume()` 避免无变化的重复 `TunnelService` 舰队同步，并将非关键可达性 SSL 探测延后 400 ms。
  - 升级 `mobile-web.js` 官方左抽屉为 `translate3d` GPU 合成层 + `will-change` + 速度感知轻拂（flick）+ `transitionend` 交接；新增 Kimi 手机端全屏右侧栏 1:1 右滑跟手收起；全局补齐 `touch-action: manipulation` 消除点击延迟；优化 Kimi `MutationObserver`（`cleanStreamTarget` 短路与纯元素跳过）并将 `KIMI_CSS` 深色选择器从 `:has(body[data-ds-dark-theme])` 改为后代选择器（`bench-hook.mjs` `--mode=android --pace=flood --runs=3 --ticks=200 --msgs=300` 实测：`hook-light` `107.4ms → 104.2ms`，`ScriptDuration=7.7ms`；`hook-dark` `67.9ms → 59.8ms`，`LayoutCount=3`；`noopRoundTripMs=0.55ms` vs 全量重注入 `20.02ms`）。
- **网关 O(1) 鉴权、`TCP_NODELAY` 与静态 RAM 压缩缓存**：
  - `packages/gateway/src/store.ts` 增加内存 `byTokenHash` 索引与 `mtimeMs` 校验缓存，将每次请求的设备鉴权从定期读盘 + O(N) 扫描优化为 O(1) 内存查表。
  - `packages/gateway/src/proxy.ts` 与 `server.ts` 新增明文 HTTP 上游 keep-alive `http.Agent` 连接池、全链路 HTTP/WebSocket `TCP_NODELAY`，以及 32 MB 内容寻址不可变静态资产 RAM 压缩缓存（`bench-gateway.mjs` 实测：`js.gatewayBr` p50 `1.656ms → 0.263ms`，p95 `4.492ms → 0.440ms`，空闲 6s 连接复用 `5.2ms → 4.42ms`）。

---

## v0.3.0-rc.2.2（2026-12-15）平板会话居中与诊断浮钮修复

- Android 远程页面隐藏 DSH 0.3 右下角的 NodeJS 诊断浮钮。平板会话正文和输入框恢复居中，空间不足时会话面板以浮层打开。升级桌面插件和网关后重开页面即可生效。

## v0.3.0-rc.2.1（2026-12-15）恢复 DSH 0.3 直连，更新桌面插件与 Android

本版适配 DSH Desktop `0.3.0-rc.2`。在 [GitHub Release](https://github.com/xiufeigo/DSH-Remote/releases/tag/v0.3.0-rc.2.1) 下载桌面插件 ZIP 和 Android APK。插件包内含配套网关和运行依赖，详见[安装和升级说明](docs/plugin-install.md)。

### 恢复已配对设备直连

- 修复已在 DSH Remote 配对的手机、平板和浏览器打开后又出现「连接到此 Host」的问题。插件通过新版 `webserver/entry-url` 获取宿主登录入口，兼容旧版 `connection.authenticatedUrl()`。
- 网关能识别新版 401 配对页。桌面插件交接的端口固定到该宿主，启动时为令牌投递预留最多 3 秒。首屏和 WebSocket 共用正在进行的会话交换，宿主 Cookie 只保存在本机网关内存中。
- 已通过 DSH `0.3.0-rc.2` 桌面安装包模块的隔离联调。更新插件和网关后，完全退出并重启桌面端即可恢复直连。

### 安装保护、连接恢复、Android 缓存与 Edge 部署

- 安装、修复和卸载共用预检。普通目录和未知链接会保留，卸载只处理精确匹配的插件项。多份安装并存时用 `--profile` 指定目标。
- 配置、密钥或设备表损坏时保留原文件，面板显示读取失败原因。网关锁回收、端口更新及释放核对持有者身份。
- WebSocket 握手可与大首帧一起到达，HTTP 中断会明确结束响应。frp 异步启动失败后按退避策略重试。
- 断线宽限结束后停止重复检查，设备切档后仍可收到连接状态变化。Android 和 PWA 尊重缓存限制，升级后的旧资源会重新验证。Android 切换服务器时保留原会话直到目标就绪。
- Edge 内部 visitor 默认端口改为 `18444`，HTTPS 网关仍为 `18443`。Docker 镜像直接使用内置 frp，Caddy 校验网关证书。已有部署请参照 [Edge 部署文档](docs/edge-deployment.md) 更新环境变量和 Caddy 配置，并确认容器用户 `1000:1000` 可读写数据目录。
- 升版、构建和发布统一检查 APK 版本递增。CI 增加安装卸载、版本边界、断流、浏览器、真实隧道与官方 DSH 兼容回归。

完整清单见[项目修复记录](docs/review-2026-12-15.md)。Android 原生和内嵌脚本改动须安装新 APK 才能生效。

---

### Android 外接硬件键盘时点输入框整页被抬起（2026-12-11）

### 现象与根因

- **现象**：平板外接硬件键盘在场时，只要点进输入框，整个界面就被向上抬（约小白条上方多出一截空档），但屏幕上并没有软键盘。
- **根因**：聚焦可编辑元素时框架仍派发一个工具条级的 IME inset（远小于真软键盘高度），宿主的 IME 平移逻辑（`MainActivity.applyImeShift`）不加甄别地按真键盘处理，`computeImeShift` 因此把 `rootLayout` 抬起了十几 dp。截图取证：聚焦前后两帧全页像素一致上移约 19px（系统栏纹丝不动），且抬起后底部露出的条带颜色正是窗口底色 `shell_background #F5F5F7`，证明是原生 `translationY` 而非页面内部滚动。

### 修法

1. **幻影高度下限**（`IME_MIN_REAL_HEIGHT_DP=64`）：低于真实软键盘量级的 IME 高度一律当作「无键盘」；真键盘展开动画途中的中间值放行以保持平滑跟随，硬件键盘在场时动画同样拦截（手动唤出的全尺寸软键盘远超下限，不受影响）。
2. **可见性门**（`imeBottomPx`）：IME 不可见却报了高度时（动画之外）直接弃用该值；`syncImeFromVisibleFrame` 的可见框兜底猜测改走同一把尺。
3. **统一收口**（`effectiveImePx`，在 `applyImeShift` 入口执行）：原生表单留白、WebView 平移与 JS 桥复核三条路径都先过过滤，状态字段记滤后值，不留半截抬升状态。

---

## v0.2.2-rc.1.4（2026-12-10）Android / 远程浏览器「添加工作区」无法打开文件夹 —— 自研 DSH 主题远程目录选择器

### 现象与根因

- **现象**：在 Android 手机、平板端以及远程浏览器中点击左侧栏或空会话页的「添加工作区（Ctrl+O）」时，页面无反应或无法选择电脑端文件夹。
- **根因**：DSH 0.2.x 宿主在本机回环监听时默认挂载 `@deepseek-ai/dsh-host-directory-picker-native` + `@deepseek-ai/dsh-client-ui-directory-picker-native`，后者调用 `window.__DSH_DIRECTORY_PICKER__.pick()`（仅 Electron 桌面壳注入）或回退到 RPC `ctx.uiWorkspace.pickDirectory()`，从而把系统原生目录弹窗弹在 PC 桌面上，手机/平板/远程端看不到任何界面。

### 修法

1. **宿主机目录接口（`packages/gateway/src/fs-browse.ts` + `server.ts`）**：在网关新增受设备 Cookie 与同源校验保护的 `GET /__dsh_remote__/fs/list` 与 `POST /__dsh_remote__/fs/mkdir` 接口（支持绝对路径 / `~` / 盘符校验、单段文件夹名校验、1000 条有界流式枚举、Windows 盘符与 DSH 已有工作区快捷入口；`edge` 角色自动透传至对端桌面网关）。
2. **DSH 主题目录选择器（`packages/gateway/assets/dir-picker.js` + `dir-picker.ts`）**：实现零依赖、懒加载的模态目录浏览器（跟随官方 `--dsw-*` 深浅色与品牌蓝主题、支持路径输入与自动补全、盘符与已有工作区/最近路径快捷条、面包屑导航、筛选、隐藏目录切换、内联新建文件夹、`visualViewport` 键盘避让，且不含 `<nav>` 避免与移动端设置面板桥冲突，复用既有 Android 返回键与手势拦截逻辑）。
3. **无感接入（`packages/gateway/src/pwa.ts`）**：在 `<head>` 注入轻量引导桩，仅当宿主未注入原生 `__DSH_DIRECTORY_PICKER__` 时挂载懒加载代理，不影响桌面端原生壳与平板端零痕迹契约。

---

## 待发布（2026-12-09）：切后台回来就「重新连接」且慢 —— 会话页挂载期间保持前台服务（T138）

### 现象与用户口径

> 「android 端只要进后台，重新打开就会提示重新连接，而且还有点慢。我期望是能做到像 OpenCode
> 那样无感连接，基本上不会中断的情况。」

### 根因（四段，每段都有取证）

1. **改前只在「智能体正在生成」时占前台服务**（`TunnelService.publishForeground()`：
   `sessionRunning` 为假就 `leaveForeground()`）。空闲但已连上会话的 App 因此**掉出前台服务集合**，
   落进 Android 的 cached 集合 —— 直连节点更彻底：那条路上 `TunnelService` **根本没被启动过**
   （实测 `dumpsys activity services` 只有 chromium 的 `SandboxedProcessService0`，
   `startForegroundCount=0`，全程零条 `dshr-svc` 日志）。
2. **cached App 会被系统 freezer 冻结**。真机与模拟器两侧都取到了系统自己的日志：
   `ActivityManager: freezing 3136 com.xiufeigo.dshremote`（模拟器 17:21:51，
   HOME 后约 3s 触发；同一时刻 WebView 渲染进程 `3168` 被单独冻结）。
3. **冻结期间 WebView 回不了 DSH mux 的 PING**。DSH 服务端（`dsh-api-gateway`）
   `MAX_MISSED_HEARTBEATS = 2` × `websocketHeartbeatIntervalMs = 2000`（默认值，逐字取自安装包
   `app.asar` 的 `lib/index.js`）⇒ **约 6 秒**就 `socket.terminate()`。实测冻结 12s 后页面记录
   `lastCloseCode=1006`（异常关闭）、`closeAbnormalCount=1`，`close` 事件在解冻那一刻才送达 JS。
   注意 DSH 客户端**自己不发任何 keepalive**（`client.browser.js` 里零 `setInterval`，
   只有 mux 的真实数据帧会写 socket），所以页面被冻 = 服务端单向判死，没有第二条活路。
4. **同一冻结也冻住内嵌 frpc** ⇒ 与 frps 的控制连接被 `heartbeatTimeout=90s` 踢掉，
   回前台要重新登录 + 重新打洞（打洞失败还要等 `fallbackTimeoutMs=800ms` 回退中转）
   ⇒ 这段是**秒级**的，正是用户说的「还有点慢」。

> 顺带纠正一处仓库内长期沿用的说法：`webView.pauseTimers()`（PERF-03 的后台挂起）**不是**
> 病因。实测对照臂 D1：后台 **300s** 全程未冻结、JS 定时器处于挂起态，
> **2813 拍、0 拍 CDP 失联**，socket **一次都没断**（`wsEvents` 5→5、零 `close`、
> 无重连 UI、无 `[connection]` 行）。⇒ 那个 ping/pong 由**网络栈**应答、不经过页面 JS，
> 所以冻定时器不影响它；**只有进程冻结才掐得断**。
> （这也意味着 PERF-03 的省电措施不需要为了本修复让步。）

### 修法

**只要会话页挂在本机，就让隧道前台服务「空闲也占着前台」**，进程不进 cached 集合 ⇒ 不被冻结
⇒ mux 的 2s PING 一直有人回、frpc 也不被上级心跳踢掉。

- `TunnelService`：新增与 `sessionRunning` **并列**的状态 `sessionAttached`
  （「已连上会话文档」≠「智能体正在生成」，两者不可合并：生成态要带标题/正文/按钮的会话通知，
  空闲态只要一条静音 MIN 通知）。`publishForeground()` 多一条分支：
  `sessionRunning` → 会话渠道；`sessionAttached` → 静音保活渠道；都不是 → 仍 `leaveForeground()`
  （**不回归**「空闲不留通知」这条既有省电语义）。
- **直连节点也覆盖**：改前直连不启动 `TunnelService`，故新增 `ACTION_SESSION_ATTACH` +
  `setSessionAttached()`；服务没起来时按需 `startForegroundService()` 起一个**空壳**
  （不读配置、不同步 fleet、不跑 frpc，只为占前台）。该 action 在 `onStartCommand` 里
  **早于**任何「读配置组 / 同步 fleet」的逻辑返回，因此不会被误当成隧道配置去起 frpc。
  会话页离开且没有 frpc、也没配过任何隧道时，空壳自行 `stopSelf()` 干净退出。
- `MainActivity`：接线只有**一个**写入口 —— `setUiState()`（该方法的既有纪律就是"任何新状态跃迁
  都必须经过它"），里面按 `next == UiState.WEB` 调 `syncSessionAttachment()`。
  撤回路径：`stopTunnel()`（用户主动停隧道）与离开会话页（`setUiState` 转 HOME/EDIT/CONNECTING）
  都会同步 `false`。
- **一个设计属性（实测确认，值得记下来）**：`T138 会话页挂载=true` 是在 `enterSession` 那一刻打的，
  **早于登录/配对完成**（日志原文：`enterSession t+2823ms url=.../__dsh_remote__/login?next=%2F`
  紧跟 `T138 会话页挂载=true`）。因为判据是 `uiState == WEB`（由会话文档提交置位，与鉴权成功无关）。
  好处是**登录页/配对页在流程中途也不会被冻结**，不会出现"扫完码回来页面白屏"。


### 实测（模拟器 emulator-5556 / API 35，`am freeze` 强制冻结作为确定性对照）

「可用」的定义不是 `wsStateNow()==='ok'`（解冻后约 600ms 内它会在**已死的老 socket** 上
谎报 `ok`，因为 `close` 事件还没送达 JS），而是：`ok` **且** `wsEvents` 已递增（新 socket 已接受）
**且** 重连 UI 已消失。

| arm | 场景 | 冻结 | socket 断 | 重连 UI | **T+可用** |
|---|---|---|---|---|---|
| A2 对照 | HOME 60s | 否 | 否（`wsEvents` 3→3） | 从未 | **31 ms** |
| D1 对照 | HOME **300s** | 否（2813 拍、0 拍 CDP 失联） | 否（`wsEvents` 5→5） | 从未 | **65 ms** |
| C1 网络切换 | HOME 60s + 断射频 20s | 否 | 否（见下"两个副产品"②） | 从未 | 320 ms |
| **F2 强制冻结** | HOME 60s + 冻结 app+渲染进程，**解冻与拉起同时** | 是（CDP 静默 59 279ms） | 是 | @750ms | **1778 ms** |
| F1 强制冻结 | 同上，但解冻比拉起早 612ms | 是 | 是 | @652ms | 1486 ms（**仅为下界**） |

⇒ 改前真机观感 = **约 1.78s 死时间，其中约 780ms 是可见的「重新连接中」**（F2 时间线：
+750ms 出现官方 `[data-phase=connecting]` 按钮 → +712…1034ms `[connection] connection lost,
retry #1` → +1529ms 重连 UI 消失 → +1778ms 可用）。隧道档还要叠上 frpc 重连那一段
（本表是直连节点，不含隧道重建）。
**F1 只作下界**：它解冻比拉起早 612ms，`close` 事件在 −451ms 就送达了，等于给了进程一个
抢跑窗口 —— 手机上的真实时序是"解冻即拉起"，以 **1778ms** 为准。

**改后（同一套仪器，后台期间 `dumpsys` 对拍）**——这是本修法最硬的证据：

| | 改前 | 改后 |
|---|---|---|
| 进程行 | `Proc # 1: prev  b/ /LAST` | **`Proc # 2: fg +50 F/S/FGS (fg-service-act)`** |
| `state:` | `cur=LAST` | **`cur=FGS`** |
| `oom curRaw` | 700 | **50** |
| `earliestFreezableTimeMs` | `-10m53s` / `-8m14s`（**已经是负数 ⇒ 早已可被冻结**） | **`--`（永不可冻结）** |
| `TunnelService` | 不存在（直连节点路径） | 存在，`isForeground=true`（`channel=tunnel_keep`、`vis=SECRET`、`startForegroundCount=1`） |

改后 300s 长后台的实测窗口里：1471/1472 拍存活、`isFrozen=false`、`earliestFreezableTimeMs=--`、
`wsEvents` 保持 1、`closeCode=0`、无重连 UI、无 `[connection]` 行。
⚠️ 该臂只跑到 **+162.4s**（模拟器客户系统整体重启，logcat 有 `vold: Killing all processes`、
system_server 598→3733），**回前台那半段仍未测**（见下"诚实边界"）。

**测试**：`pwsh -File android/test-foreground-keepalive.ps1`（新增，30 条）——
臂 2 钉源码契约（`sessionAttached` 分支必须存在且**在** `leaveForeground()` 之前、
`ACTION_SESSION_ATTACH` 必须早于读配置、`setUiState` 仍是 `uiState` 的唯一写入口、
Service 与 Activity 两侧的 `onDestroy` 都必须撤回、且 Activity 那侧**不得**带 `uiState` 条件），
臂 1 把判据顺序抽成纯函数真跑真值表（含"空闲+无会话页仍必须释放"的反向断言）。
既有 `test-reconnect-banner` / `test-immersive` / `test-backkey` 与
`test:routes` / `test:fixes` / `test:session` / 两个 package 的 `typecheck` 全绿。

### 生效条件与诚实边界

- 改的是 Java，**要重新打包 APK** 才生效（网关正文一行未动）。
- ⚠️ **`am freeze` 会绕过前台服务保护**：F1/F2 用的是强制冻结，所以它们**在修复后仍会复现**
  —— 那不是回归，而是"人工强制冻结"这一动作本来就不受 FGS 约束。真正验证修法的是
  **A2/D1 那类自然路径**：断言为 `cur=FGS` / `earliestFreezableTimeMs=--` /
  `TunnelService` 以 `isForeground=true` 在场 / logcat `dshr-svc` 有 `T138 会话页挂载=true` /
  `wsEvents` 不变。
- ⚠️ **未测的部分如实标注**：改后的 **回前台 T+可用**、**A2/C1 改后臂**、
  以及**"离开会话页把前台服务释放掉"的耗电反向验证**，都**没有测到**
  （模拟器在 40 分钟内死了 4 次：后台作业被回收 / 陈旧 AVD 锁冲突 / 快照恢复丢包 /
  客户系统中途重启）。这三项的**可执行命令与判据**已写在 `scratch/t137/report.md` §7。
- ⚠️ **模拟器的自然冻结不可靠复现**：改前对照里 App 常停在 `prev/LAST`（freezer 豁免）；
  真机上自然冻结发生过（17:21:51 日志在案）。上表"改前"以**强制冻结**成立。
- 代价：会话页挂着期间常驻一条静音 MIN 通知（Android 要求前台服务必须挂通知）。
  离开会话页 / 停隧道即撤。若用户更在意耗电而不是"无缝"，可后续加开关。

### 两个副产品（对以后排查有用，别踩回去）

1. **`document.body.innerText` 匹配「重新连接中」恒为假**，哪怕横幅就在屏上 ——
   真实信号是 `<button data-phase="connecting" aria-label="Reconnecting, reconnect now">`，
   文案在 `aria-hidden` 的 span 里。**任何用 `innerText` 抓「重新连接中」的测试都会在
   用户明明看着横幅时报告"没有重连"**。
   ⚠️ 已审计本仓：唯一命中处是 `scripts/test-resume-recovery.mjs` 的
   `__oldPageSaysReconnecting` / `newRe`，而前者**本身就被写成"T31 旧判据的对照诱饵"**
   （源注释明说"证明这些诱饵确实骗得过它"）⇒ **不是活缺陷、无需修**。
   生产判据走 `[data-phase]`（见 `ReconnectBanner.PROBE_JS` 层 1），与本条一致。

2. **`adb reverse` 走的是 adb 传输层、不是射频**：`svc wifi/data disable` 掐不断它
   （实测 `ping` 已 `Network is unreachable`，页面仍 `wsState:"ok"`）。C1 因此是
   **真·零结果**；要做真的 Wi-Fi→蜂窝切换，得用局域网地址节点或在宿主侧做端口损伤。

- 证据：`scratch/t137/report.md`（时间线全集、测量工具、未测项清单与命令）、
  `scratch/t136/asar/findings.md`（DSH 包内逐行引用：服务端心跳/客户端零 keepalive/退避参数）、
  `scratch/t138/LEAD-VERIFICATION.md`（本机独立取到的 FGS 证据原文）。

### 叠加加固（防闪刷、平板电平闩锁与 7s 握手守卫）

在 T138 后台不断连的基础上，针对切换网络、进电梯、电脑休眠或服务被杀等**真实断网恢复**场景叠加 4 项互补修复：

1. **屏蔽平板档 `hookConnState` 20s 电平闩锁**（[MainActivity.java](android/app/src/main/java/com/xiufeigo/dshremote/MainActivity.java)）：平板档 hook 严格 OFF（无持续推送），`freshHookConnState()` / `refreshHookConnState()` / `setUiDiag` 翻转通知对平板档直接短路，回归纯实时 DOM 探针，消除建连瞬间状态被钉死 20s 后误触发 `tier1 nudge` 与 `tier2` 重载的问题；手机档在首次 `open` 时清空 `lastUiDiagKey` 防恢复上报被去抖吞掉。
2. **放宽 `StuckRescue` 平板档回前台快速升级**（[StuckRescue.java](android/app/src/main/java/com/xiufeigo/dshremote/StuckRescue.java)）：新增 `FAST_UPGRADE_AFTER_MS = 6000` 与 `FAST_UPGRADE_POST_NUDGE_MS = 5000`，不再在温和 nudge 后 500ms 抢跑 `webView.reload()`，给 WS 重连与慢握手留足观察时间。
3. **重载前实时复查 DOM/WS**（[MainActivity.java](android/app/src/main/java/com/xiufeigo/dshremote/MainActivity.java) `confirmStillDownAndReload`）：链路探针返回 200 后不再按旧缓存直接刷新，而是实时复查确认仍处于重连中才执行 `webView.reload()` 并提示「正在恢复连接…」，避免刚连上又闪刷整页。
4. **双端 7s WebSocket 握手挂死守卫**（[mobile-web.js](packages/gateway/assets/mobile-web.js) 与 `res/raw/mobile.js`）：为手机档 `wsWatch` 与 Android 壳平板档轻量守卫（`installWsHandshakeGuard`）统一增加同源 `CONNECTING` WebSocket `7000ms` 超时自动 `.close()`，触发正常重连而非逼出整页重载。


---

## 待发布（2026-11-13）：流式输出时主线程白耗 + mobile.js 裸传 + 空闲 5 秒断连

### ④ Android 平板 & 手机端会话官方还原 + 对称左栏展开按钮

- **范围与并存调试包**：仅作用于 Android App 宿主（`__DSHR_MOBILE__.ui === 'kimi'`），浏览器 / edge 访问维持官方桌面与移动原样；新增 `build.ps1 -Debug` 并存调试包（包名 `com.xiufeigo.dshremote.debug`，动态隔离 `.choosercache` `FileProvider` authority），可与正式包同机并存安装。
- **左栏默认样式 + 「插件」上方扁平化服务器切换器（修复展开尺寸卡死）**：保留 DSH 官方默认左侧栏；在左侧栏「插件」上方（紧邻 `+ 新会话` 按钮下方）插入贴合官方扁平风格的服务器状态 Select 按钮（平板 56px 折叠态自动收敛为 `36×36` 带状态点图标按钮）；同时将 `server_picker.js` 的 `ResizeObserver` / `transitionend` 同步绑定到真实过渡侧栏列而非仅内部 `<nav>`，并取消紧凑态受动画起点列宽锁死的判据，彻底修复左栏收起再展开后服务器按钮停留在 `36×36` 无法还原全宽的问题。
- **还原官方会话页面 + 平板 OpenCode 风格 0px 折叠/双圆角卡片 + 宽热区拖拽与 120fps 动画**：主会话与右侧栏保持 DSH 官方原生排版与风格，在平板端给柔和灰/暗灰底板上的主会话区与停靠右侧栏各自加上 `14px` 圆角、`1px` 细描边与均匀留白，去掉左栏硬直线分割线；左栏收起后改为类似 OpenCode 的 `0px` 完全隐藏，主会话/双卡向左铺满并移除 56px 窄条，全局面板无会话顶栏时自动展示左上角悬浮展开按钮；同步将 `[data-side="sidebar"]`/`[data-side="rightbar"]` 拖拽条触摸热区加宽至 `22-24px`（带拖动高亮胶囊与最高 `z-index`）恢复双侧触摸调宽，并将布局选择器替换为扁平 `data-dshr-kimi-*` 标记、禁用逐帧 `grid-template-columns` 布局过渡、改由 GPU 合成滑入与 `overflow: clip`，大幅降低样式重算耗时与开合卡顿。
- **统一设置页、扁平连接设置与语音权限**：Kimi 全屏设置首屏与二三级详情页统一为 `14px` 扁平圆角卡片与纯色渐隐顶栏，额外行补齐对齐图标；Android 原生「App 连接设置」首页与编辑页保留新版居中分组排版与官方纯色扁平卡片/输入框/按钮；Android 清单与 `WebChromeClient.onPermissionRequest` 补充仅限活跃网关源的麦克风录音授权以配合官方语音插件。

先量后改。基准在真 Chrome（headless，CDP）里跑真实 hook：合成的 DSH 形态页面，1000 轮会话 ≈ 1.5 万节点，
CPU 4 倍降速，每帧提交一次（rAF）共 300 次；夹具自身不读布局。改前 / 改后在同一时段交替各跑两轮，
每轮都带「不注入 hook」对照。脚本与原始 JSON 在 `scratch/perf-20261113/`（不入库）。

### ① Android 官方壳：观察器逐次提交做全文档扫描 + 强制同步布局（PERF-05）

- **根因**：rc.2.26 起 Android 壳写 `chrome:false`，会话页走 `installOfficialHost()`。它的 MutationObserver
  （body，childList + subtree）在**每一批**变更里同步调 `syncPageTheme()` 和 `rememberSessionIfAny()`：
  4–7 次全文档选择器查询，外加 `getBoundingClientRect()` 与 `innerText`（都会强制同步布局），浅色主题再多一次
  `getComputedStyle`。这两样结果只在换主题、换会话时才变，流式输出的每个 token 都在为它付费。
  10 月那轮「1000 条消息全局扫描 0 次」验的是手机 hook 的 `onDomMutations`，官方壳这条观察器是之后加的。
- **实测**：
  | 指标（300 次提交） | 改前 | 改后 |
  |---|---|---|
  | hook 脚本耗时 | 1550–1660 ms | 174–204 ms |
  | 浅色主题每次提交比不注入多 | 5.9–7.2 ms | −0.6–0.0 ms（噪声内） |
  | 一帧内连发 300 次提交：强制布局次数 | 300 | 4 |
  | 同上：每次提交耗时 | 38.5 ms | 0.53 ms |
- **修复**（`packages/gateway/assets/mobile-web.js`，`res/raw/mobile.js` 字节同步）：主题属性翻转仍当场同步
  （状态栏配色不能迟到）；其余合并成最多每 300ms 一次，末次变更后 300ms 内必跑。
- **测试**（`pnpm test:official-shell`）：新增流式夹具，连发 200 次提交期间 `getBoundingClientRect` ≤ 10、
  全文档 `querySelectorAll` ≤ 20（改前实测 200 / 400，红）。另钉三条护栏：主题翻转当场生效；
  不经点击换会话后，插件页按返回仍回到新会话；尾沿同步确实发生。

### ② 浏览器 / edge：没有原生桥也在为通知扫 DOM（PERF-06）

- **根因**：`scheduleSessionNotice()` 的结果只有一个去处 `DshRemoteApp.setSessionNotice`。浏览器里没有这个桥，
  流式期间仍约每秒跑一次 `collectSessionNotice()` → `readLastUserPrompt()`：主列全部 `div, p` 逐个
  `closest` + `querySelector` + `getComputedStyle`，算完直接丢弃。
- **实测**（iPhone UA，同一夹具）：hook 脚本耗时 740–829 → 126–128 ms；超过 50ms 的长任务 6–7 个
  （最长约 92ms）→ 0–1 个。
- **修复**：没有桥就不排程（`hasSessionNoticeSink()`）。Android 行为不变。
- **测试**（同文件）：无桥时通知链路的 DOM 扫描次数为 0（改前 4，红）；有桥时仍上报 `running=true`。

### ③ edge：`/__dsh_remote__/mobile.js` 裸传（PERF-07）

- **根因**：内部路由不经 `proxyHttp`，吃不到网关压缩；`deploy/docker/Caddyfile.example` 也没开 `encode`。
- **修复**（`mobile.ts` / `server.ts`）：资产加载时异步预压 br（q9）与 gzip（-9），按 `accept-encoding` 选；
  ETag 按编码区分，响应带 `Vary: Accept-Encoding`。不带 `accept-encoding` 的客户端字节与 ETag 同改前。
- **效果**：379,148 B → 106,526 B（br，−72%）/ 127,649 B（gzip，−66%）。付费时机是首次加载与缓存过期
  （`max-age=3600` 之后是 304）。Android 壳不走这条路由（脚本在 APK 里）。
- **测试**：`pnpm test:perf`（解压后逐字节相等、编码选择、并发加载单飞）、`pnpm smoke:edge`（200/304 与变体 ETag）。

### ④ 网关空闲 5 秒就断开客户端连接（PERF-08）

- **根因**：Node `keepAliveTimeout` 缺省 5s。本机实测：空闲 6.5s 后的下一个请求不再复用连接。
  隧道上每条新连接都要重新开流 + TLS 握手，T111 实机量过这个固定成本（stcp 中转下 49–142ms；
  打洞失败且未粘住中转时再加 `fallbackTimeoutMs`）。「看几秒再点一下」正好每次都落在新连接上。
- **修复**（`server.ts`）：`keepAliveTimeout = 60s`，主监听与公网入口都生效。`headersTimeout` 不动
  （Node 24 实测：空闲时长超过 `headersTimeout` 的连接照常复用）。
- **测试**（`pnpm test:fixes`）：空闲 7s 后的请求复用同一条连接（改前红）。
- ⚠️ **没有在手机实网重测省了多少**：依据是 T111 的单连接成本加本机的复用事实。

### ⑤ Android 官方壳：前台通知正文恒为「正在生成…」（功能修复）

- **根因**：`readLastUserPrompt()` 先 `querySelector('[data-dshr-main-col]')`，没有就直接返回空。
  但这个标记只有手机档 `syncDom()` 会写；rc.2.26 起 Android 壳 `chrome:false` 走 `installOfficialHost()`
  严格 OFF 路径，`data-dshr-main-col` 从不存在，函数在第一行就出局——不是启发式没猜中，是根本
  没跑到。真实页面抓包（`scratch/qa/pad/raw/arm-real.html`）里 14 处 `data-dshr-main-col`
  全部在注入 CSS 文本里，DOM 上零命中。
- **依据**（DSH 0.2.2-rc.1 安装包，`app.asar` 提取）：
  - 用户气泡有稳定语义标记：会话消息渲染点（`conversation.chat.user.content` → `UserContent`）
    给 `UserMessageBubble` 传 `data-message-bubble`，该 primitive 是
    `({className, ...rest}) => <div {...rest}>`，`data-*` 直达根 `div`；
  - 全前端只有这一个地方设置它；`PendingSteering` / `PendingSubmission`（排队中的输入回显）
    走同一渲染路径，故 DOM 序即时间序；
  - 队列坞（QueueDock）预览也渲染 `conversation.user.text`，但**不带**气泡标记，不会误取。
- **修复**（`mobile-web.js`，`res/raw/mobile.js` 字节同步）：先按
  `[data-dshr-main-col] → [data-slot="main"] → [data-conversation-content] → document`
  定作用域，倒序找 `[data-message-bubble]`，跳过 `[hidden]/[inert]` 祖先与输入区
  （`data-composer-card/seat`）内的候选，取第一条非空气泡，照旧 `clipNoticeText(..., 160)`；
  一个候选都没有时才回落旧版式启发式（仅老 harness 的移动档用得上）。
- **测试**（`pnpm test:official-shell`，红→绿）：官方壳 + 原生桥下通知正文 = 最后一条用户气泡，
  隐藏容器与输入区里的同名标记不计；删掉全部气泡仍回退「正在生成…」。旧代码在同夹具下
  稳定输出 `["Alpha","正在生成…",true]`（红）。

### 查过、没改

- **网关反代每请求开销**：回环 p50 0.32ms（直连上游 0.12ms），216KB JS 经 br 1.5ms。不是瓶颈。
- **WS 上游 socket 的 TCP_NODELAY**：Windows 回环上连续两次小写的到达间隔，开 / 关 Nagle 为 0.12 / 0.11ms，无差别。
- **Android 重复注入 mobile.js**（每次进页 5 次，SPA 路由切换各 1 次）：4 倍降速下单次约 9.7ms。
  要省就得动注入时序（T27-B 那一带），收益不抵风险。
- **SW 缓存 64 条上限**：历史抓包（T44 / T45）里每次加载的 `/assets/*` 只有 4 个，碰不到。

### 顺带发现、未修

- **Android 官方壳的前台通知正文恒为「正在生成…」**：`readLastUserPrompt()` 依赖 `[data-dshr-main-col]`，
  而 `chrome:false` 下 `syncDom()` 早退、从不打这个标记（实测 Android 档返回兜底文案，浏览器档能读到用户原话）。
  rc.2.26 起如此。直接改成按官方属性找主列，会把 ② 那种每秒全量扫描带回 Android，需要先有便宜的定位方式。

### 生效条件

- ① 改的是 APK 内置脚本，**要重新打包发版**；②③ 只影响 edge，④ 全角色，**重启网关**生效。

---

## 待发布（2026-11-09）：陈旧锁 PID 复用导致网关起不来 + 访客密钥下限回退

### ① 网关「起不来」：陈旧锁 + Windows PID 复用误判

- **现象**：DSH 启动后设置卡一直「网关未运行」，手机连不上；`18443` 无监听，
  `~/.dsh-remote/gateway.lock` 仍是几天前的 pid，插件每 3s 静默重试。
- **根因**：旧锁只写一行 pid，判活用 `process.kill(pid, 0)` 并把 `EPERM` 当作
  「进程存在但无权发信号」。Windows 的 PID 会被系统复用：11/6 残留的 pid 被系统
  进程回收后 `kill(0)` 抛 EPERM，陈旧锁被永久误判成「已有网关在运行」，网关再也起不来。
- **修复**（`packages/gateway/src/instance-lock.ts`）：锁文件升级为 JSON
  （`pid/startedAt/exe/host/port/token`），判活三级：`ESRCH` 确认不存在 → 清锁；
  pid 存活或 EPERM → 用管理端点回显的 `lockToken` 核对身份，令牌一致才拒绝启动，
  否则清锁重抢；管理端点不可判定时，只有 15s 启动窗口内的新锁才保守拒绝。
  `listenPort=0` 时监听后回填真实端口；旧格式纯 pid 锁保持兼容。
- **可观测性**：插件捕获网关子进程 stderr 尾部与退出码，`/dsh-remote/status` 新增
  `gatewayLastError` / `gatewayLastExit`，设置卡在网关未运行时显示「上次启动网关失败：…」，
  不再静默重试。
- **测试**：新增 `scripts/test-instance-lock.mjs`（含 PID 复用、在跑拒绝两条真启动 E2E），
  接入 CI（`pnpm test:lock`）。

### ② 访客密钥最小长度 16 → 8（部署方要求回退）

- rc.2.23 的安全加固「至少 16 位可见 ASCII」回退为「至少 8 位」：客户端预检、
  插件服务端 schema、网关启动警告阈值与文案、`scripts/test-plugin-routes.mjs` 同步调整。
- ⚠️ 安全提示：8 位口令强度回到 rc.2.22 之前；公网入口（`entryEnabled`）与 edge
  场景仍建议使用 ≥16 位随机密钥。

### ③ Android 壳会话页改走官方 Harness

- Android 注入 `mobile.js` 前写入 `__DSHR_MOBILE__.chrome = false`。壳内不再创建悬浮鲸鱼、圆角抽屉、全屏设置改写和焦点守卫效果。
- 官方空会话上的品牌鲸鱼和「探索未至之境」仍会显示，那是 deepseek-harness 自己的首页（对照 `master` `fcc0ad4`，dsh-v0.2.2-rc.1 合入 master）。
- 视口低于 768px 时，跟手滑动只推动官方 `data-sidebar-drawer` 和右侧 dock，松手过半后点击官方开关。左抽屉里的服务器切换保留。隧道、证书、配对和添加/编辑服务器页面不动。
- 浏览器和 edge 不写 `chrome: false`，原有窄屏 hook 保持原样。

### ④ Android 官方壳会话正文被收起的右栏刷白

- **现象**：v0.2.0-rc.2.26 实机上，官方顶栏（对话 / 轨迹）和底部 composer 都在，页脚还能看到「1 轮 45 步」「4.4M tok」，中间消息列表整片空白。
- **根因**：视口低于 768px 时，官方右栏即使收起也是 `[data-sidebar-right-panel="fullscreen"]`，盒子 `width:100vw`、`position:absolute`、`z-index:auto`，从 0 宽右栏列向左盖住整屏；内层 dock 被 `translateX(100vw)` 且 `visibility:hidden`。`mobile-web.js` 为系统栏让位给这块面板铺了不透明底（`--dsw-alias-bg-base`，回退白色）。自有 chrome 靠主列 `z-index:20` 把收起的板压在会话下面，所以以前看不见；`chrome:false` 不再挂 `html.dshr-mobile`，这张白底就盖住正文。顶栏（`z-index:1`）和 composer（`z-index:9`）层叠更高，所以还露在外面。
- **修复**（`packages/gateway/assets/mobile-web.js`，`android/.../res/raw/mobile.js` 字节同步）：官方壳 / 平板档下，未打开的 fullscreen 右栏底色改回透明。打开（`data-sidebar-right-open`）仍用原来的 token 垫系统栏。不恢复悬浮鲸鱼或自有抽屉。跟手滑动和侧栏里的服务器切换不动。
- **测试**：`scripts/test-official-shell.mjs` 增加收起态取样：消息像素保持正文色，打开后面板底色重新不透明。原有左右缘跟手断言保留。

---

## v0.2.0-rc.2.24（手机档终端「弹出来后点击没反应」修复）

- **现象（用户口径）**：手机上打开工作区终端后，点终端没有任何反应——点不动、软键盘不弹、打字没有回显。
- **根因**：DSH 的工作区终端是 xterm.js。它的落点是 `.xterm-screen`（`div`，**不是**可编辑元素），
  真正的输入面是它内部那个 CSS 上 `0×0` 且 `left:-9999em` 的 `.xterm-helper-textarea`（见 `xterm.css`），
  xterm 在**抬手之后自己 `focus()`** 它。
  而 `mobile-web.js` 的焦点守卫（T21/T42/T48/T51/T135 那一套，`bindFocusGuard` 的 `onDown` + `focusin`）
  只放行「落指就在可编辑元素内」的聚焦（`isEditablePoint()` 对 `.xterm-screen` 恒为假），
  于是这次聚焦被判成「非用户手势造成的偷焦点」⇒ `revokeStealthFocus()` 当场 `blur()`
  ⇒ 终端永远拿不到焦点；反复点还会升级成**粘性持续收回**（同一签名 5s 内持续 blur）。
  次级缺陷：即便焦点留住，`imeLiftElement()` 也会把那个 `0×0` 的 textarea 矩形（`≈(0,0)`）上报给原生，
  原生 `computeImeShift()` 的 `needed = fieldBottom + pad - keyboardTop ≤ 0` ⇒ **平移量恒 0**
  ⇒ 键盘盖住终端下半屏（看不到自己在打什么）。
- **修复**（`packages/gateway/assets/mobile-web.js`，单一源；`android/.../res/raw/mobile.js` 字节同步）：
  1. 新增 `terminalHostOf()` / `terminalFocusTarget()` / `terminalCursorRow()`：认 `.xterm` 宿主。
  2. `bindFocusGuard.onDown` 的「非可编辑落点」分支最前面新增终端分支：
     `markUserFocusIntent(helper textarea)` + `clearFocusSticky()` + `releasePanelIme()` 后**直接 return**。
     必须先于 `isInsideOpenPanel()`：窄屏下终端所在的右栏是**全屏固定面板**，走浮层分支只会
     `mutePanelIme()`（放行焦点但 `inputmode="none"`）——键盘不弹，症状同样是「点了没反应」。
  3. `imeLiftElement()` 对终端改报**光标行**（`.xterm-cursor`）矩形：只抬「必须的量」，
     既不会把第 0 行的提示符顶出屏幕，也不会让键盘盖住终端下半屏；取不到光标时退化成宿主本身（平移量 0，与改前等价）。
- **证据（A/B，真 Chrome 里跑真实 hook + 真 CDP 触摸）**：`scripts/test-terminal-focus.mjs`（`pnpm test:terminal`）。
  合成 xterm 形态（`.xterm` / `.xterm-screen` / `.xterm-cursor` / `0×0` 的 helper textarea + 抬手 `focus()`）
  跑 11 条断言：**修复前 9/11**（红的两条正是本缺陷：「真触摸终端后焦点留在 helper textarea」实测 `active:false`、
  「抬起矩形=光标行」实测 `[-1,-1]`）；**修复后 11/11**（`active:true`、未被压 `inputmode`、上报 `[55,75]`；
  另 3 条钉住平板档严格 OFF 与收敛诊断契约）。另外两条回归钉桩证明没有过度修正：非手势的程序化聚焦
  **照样被收回**（守卫本职），composer 真触摸**照常聚焦**。`pnpm test:mobile` 全绿（含 T135 浮层 IME 压制等既有钉桩）。
- **真终端 A/B（最强证据）**：`scratch/qa/lib/e2e-terminal.mjs` 在真实 DSH 页面 + 网关 18443 上真触摸
  `.xterm-screen`：修复前 `activeElement=BODY`（被守卫 blur）、`echo` **一字未变**；修复后
  `activeElement=TEXTAREA.xterm-helper-textarea`、`echo QA-phone` **真回显**。
- **为什么最初用合成终端钉桩**：DSH 的终端池按 Session 计（`maxTerminals=8`，**已退出的也占名额**，
  只有关标签页才释放）。QA 期间换页未关标签把用户当前 Session 的名额占满（错误原文
  「终端数量已达上限，请关闭不用的终端后重试。已退出的终端也计入数量。」）；名额释放后已补真终端 E2E。
  **这不是本仓库的 bug**（官方终端控制器行为 + 测试用法），但后续测终端一律「测完真触摸关标签」。

### 同版本附带修复：PWA manifest 冷加载 401 + 平板档「零痕迹」判据澄清

#### ① 未带凭据的 `/manifest.webmanifest` 恒 401（手机/平板两个 QA 独立复现，8/8 轮）
- **现象**：冷加载 `https://<网关>/` 时控制台必现两行
  `Failed to load resource: 401 … /manifest.webmanifest` + `Manifest fetch … failed, code 401`；
  「添加到主屏幕」永远拿不到 manifest（PWA 装不出）。
- **根因**：浏览器取 `<link rel="manifest">` 的那条请求**按规范不带凭据**（实测 initiator=parser、请求头无 Cookie），
  必然落到设备门禁的未认证分支；而同一路径用 `fetch(..., {credentials:'include'})` 是 200 —— 所以不是 manifest 坏了。
- **修复**：`server.ts` 未认证分支对 `GET /manifest.webmanifest` 回**网关自产壳 manifest**
  （`pwa.ts: renderShellManifest()`：应用名 / `start_url` / `scope` / 图标，**不含任何会话、设备、令牌字段**）；
  带凭据的请求仍原样反代官方那份（保留官方 file handler 等能力）。新增 `GET /__dsh_remote__/icon-512.png`
  （安装型 PWA 要求 ≥512 图标；`iconPng()` 进程内缓存，只生成一次）。
- **钉桩**：`pnpm test:fixes` 新增 **WEB-09**（无凭据 200 + `manifest+json` + nosniff + 192/512 图标均 200
  且是真 PNG + 载荷无会话字段 + 带凭据仍透传上游）。全仓 `test:fixes` **18/18**。
- ⚠️ **生效条件**：网关是长驻进程，**需重启网关**才生效（当前 18443 上的实例仍是旧代码）。

#### ② 平板档「零痕迹」判据澄清（`android/README.md`）
- **现象（QA 判红）**：平板档注入 hook 后 `outerHTML` 与「完全不注入」不等（657 565 B vs 632 013 B，
  差 25 552 B）——多一个惰性 `<style data-dshr-mobile-css>`，且 `viewport` meta 被改写为
  `…viewport-fit=cover, interactive-widget=overlays-content`。
- **结论：不是 bug，是判据写法错**。逐条扫 102 条 CSS：平板档只有 T115 的 **2 条**让位规则命中官方列容器
  （让位的输入，设计内例外），其余 100 条（`html.dshr-mobile*` / `html.dshr-official-inset*` / 4 个 hook 自有 ID）
  一条都不命中；meta 改写是平台级 edge-to-edge/IME 机制，`teardownHookTraces()` 明文不还原。
- **动作**：`android/README.md` 的平板档零痕迹条目补上「判据是**语义级**（DOM 标记/节点/几何/绘制），
  不是 `outerHTML` 逐字节相等」与两类允许残留，避免后续 QA 反复产出假红。

---

## v0.2.0-rc.2.23（安全加固，待发布）

相对 `0.2.0-rc.2.22` 的行为变化。包版本号已对齐到 `0.2.0-rc.2.23`，待打 tag 发布。

1. **设备 Cookie 改名。** 名称从 `dr_device` 变成 `dr_device_<实例>`。已经配对的手机和浏览器都要重新登录一次，旧 Cookie 不再有效。
2. **隧道主口必须有设备凭据。** 本机其他 App 不能再直接访问隧道口。edge 部署不受影响：edge 用同一把访客密钥向电脑端换 Cookie，再注入反代，浏览器仍只登录 edge。
3. **手机上的插件设置卡片不再经隧道可用。** 请求只要带上网关加上的 `x-forwarded-host` / `x-forwarded-proto`，`/dsh-remote/*` 就返回 403。电脑上直接打开的 DSH 设置页不受影响。
4. **Android `targetSdk` 34 → 35。** Android 15 会强制 edge-to-edge，原生首页和设置页的系统栏留白需要在真机上看一遍。
5. **公网入口（含旧的 `mode: entry`）按 PROXY v2 的真实来源限流。** 不再把所有公网用户算进 `127.0.0.1` 同一个桶。
6. **内容寻址缓存收紧。** 小写十六进制和 Vite 哈希文件名仍长期缓存；纯字母单词、纯大写串、`main_menu` 这类名字会重新校验。
7. **每台手机用自己的设备名登录。** 名称是厂商、型号，加上首次安装时记下的随机后缀。两台手机连同一台电脑不再互相把对方踢下线。同一台手机重连仍复用原来那一行。升级后的第一次登录会新开一行，设备列表里可能留下旧的「Android」，可以手动吊销。
8. **登录也校验主机名。** 规则与打开页面相同：系统信任库接受的证书优先，所以更换 CA 证书后不必重新扫码；自签证书仍以指纹为准。
9. **edge 访客密钥被拒绝后停止重试。** 对端返回 403 或 429 时不再每 2 秒打一次，避免把电脑端和手机自动登录共用的 `127.0.0.1` 桶锁 15 分钟。改密钥或重启 edge 后再试。

---

## v0.2.0-rc.2.21（移动端交互缺陷修复，T135）

### ① 右栏「关完又自己弹回来再关上」＝ 两套位移载体共用同一个闸
- **现象**：右侧边栏手动滑动关闭的时候，在关闭后会自动再弹一遍动画，即自动打开侧边栏又给关上。
- **根因**：
  - hook 的卡片位移加在面板本体上（`transform: translateX(var(--dshr-rx))`），闸是官方属性 `data-sidebar-right-open`；而官方真正的收起/展开过渡在面板内层（`[data-dockkit-host=dock]` 等：`transform: translateX(var(--dsh-sidebar-width)); visibility: hidden; transition: ...`）。
  - 手势关闭补间到 `rx=max` 后再兑现官方收起 ⇒ 属性消失使面板那条规则整条失效（面板 `transform` 回落 `none`、rect 412→0 瞬回屏内），官方内层随即起跑它自己的 0.3s 过渡（`visibility` 延迟 0.3s 才隐藏、全程可见）⇒ 用户看到的第二次动画。
- **修复**：
  - 新手势关闭交接窗 `data-dshr-rclosing`：交接窗内面板继续停在屏外，并压掉官方内层过渡（收起一步到位 `translate+hidden`）；官方状态一落地（`syncDom`）先撤窗、再清 `--dshr-rx`。
  - `startObserver` 的 `attributeFilter` 补充 `data-sidebar-right-open` + `aria-hidden`，防止属性变化未被及时监听导致 1200ms 看门狗补发第二颗 toggle。

### ② 手机端改不了模型 ＝ 守卫 blur 掉了官方子面板自己弹出的搜索框
- **现象**：手机端在输入框顶部弹出模型选择子面板时，点击模型框会自动消失，无法完成切换。
- **根因**：点击「模型…」行打开官方子面板并自动聚焦搜索框（`input[role="searchbox"]`），hook 的 `focusin` capture 守卫将其误判为「非用户手势偷焦点」⇒ 执行 `revokeStealthFocus` ⇒ `el.blur()` ⇒ 官方浮层按「焦点离开」逻辑 dismiss，子面板在 blur 后 1.6ms 瞬间被卸载。
- **修复**：浮层内手势通行证 + 压 IME 而不是 blur。手势起点落在已打开浮层内时，开启仅对浮层内元素生效的窗口；窗口内元素获焦时不 blur，仅标记 `inputmode="none"` + `data-dshr-imemute`。菜单保持存活且不拉起软键盘；用户真正点击输入框时撤压制并还原原值。

---

## v0.2.0-rc.2.10（省电与诊断清理）

| 项 | 改前 | 改后 | 说明 |
|---|---|---|---|
| **设置页诊断信息** | 8 行键值/计数器（页面适配诊断 / 文件选择 / 并发峰值 / 落盘缓存等） | **全部从 UI 移除** | 保持界面简洁清爽，诊断信息改由 logcat 标签 `dshr-diag` 输出（值变化时输出） |
| **兜底探针周期**（健康态前台） | 无推送通道档 1000 ms | **60000 ms（按分钟计）** | 大幅降低无通道状态下的心跳轮询 CPU 消耗 |
| **后台探针** | 已为 0 拍/分 | 保持为 0 | `onPause` 停轮询并挂起计时器 |
| **设备凭据持久化** | 前台直接强杀丢 cookie | 配对/导入成功后立刻 `CookieManager.flush()` | 强杀进程重启后无需重复配对 |

---

## v0.2.0-rc.2.9（启动提速、凭据接管与自愈重构）

### 启动加载提速（T113）
- **打洞回落超时优化**：xtcp 打洞失败回落 stcp 的 `fallbackTimeoutMs` 由 5000 ms 优化至 **800 ms**。
- **粘性中转**：连续 2 次打洞失败后，自动粘住 stcp 中转；打洞成功、切换网络或重启 App 时重置。避免每次启动固定白等打洞超时。
- **首文档动态压缩**：首页 HTML 根据客户端 `Accept-Encoding` 提供 gzip/br 压缩，传输体积缩减约 85.2%（35KB → 5.2KB）。

### 接管通道带上设备凭据（T114）
- **根因**：`PinnedFetch`（SW 与原生落盘通道）未附带 Cookie，而网关设备令牌只认 `dr_device` HttpOnly Cookie。导致接管后的静态资源请求返回 401，进而造成真机白屏与断连重试。
- **修复**：发请求前经 `CookieManager.getCookie(url)` 提取同源凭据；限定同源同端口出口；非 200/401 响应严禁写入落盘缓存。

### 自愈解耦断线风暴（T112 / T112b）
- **根因**：自愈机制误报触发 `offline` 导致上游 socket 被强行 abort，产生「自愈本身掐断正常连接」的假断线。
- **修复**：nudge 动作按来源分流，仅在 WebSocket 观测到真实 `close` 时允许派发 `offline`，其余 DOM 异常仅退回 `online-only` 幂等自愈；上限由 6 次收敛为 2 次；记录完整 `CloseEvent` 状态码区分网络抖动与真实离线。

### 原生透明系统栏与 CSS Inset 避让（T115）
- **修复**：WebView 边距置零（全屏覆盖），四向 inset 通过 CSS 变量 `--dshr-inset-*` 交付页面避让；状态栏与导航栏由原生写入透明，彻底消除双色背景带缝隙。

---

## v0.2.0-rc.2.8 及更早版本关键技术沉淀

### 1. 设备档位判定契约
- **唯一判定源**：原生 `smallestScreenWidthDp`。`sw >= 600` 为 `tablet`，否则为 `phone`。
- **平板档零侵入**：平板档下 hook 保持最小化（仅保留 1 个 `touchstart` 监听器用于长按品牌区手势与必要 CSS 让位规则），不新增业务 DOM 节点/类名，保持官方桌面布局 100% 原汁原味。

### 2. 双层缓存架构（SW + 原生落盘）
- **App 原生落盘**：`/assets/` 与 `/plugins/` 首屏静态资源由原生拦截直接落盘至私有目录，按 URL SHA-256（含 rev 参数）内容寻址，配额 48MB / 64 条写入淘汰。
- **SW 本地供给**：SW 脚本本地直接返回，SW 内部取数通过 `PinnedFetch` 复用证书锁定。
- **Chromium 自签证书特性**：Chromium 对走 `proceed()` 放行的自签证书默认不写 HTTP 磁盘缓存，因此必须依赖 SW CacheStorage 与原生磁盘双重落地。

### 3. StuckRescue 卡住自救状态机
- 前台静默半开连接由原生状态机监测：温和层（派发网络瞬态对）重试 2 次（间隔 8s）未果后升级到受控重载，升级前先通过 health 探活验证隧道连通性，避免断网重载导致永久白屏。

---

## 发布核验台账归档

### v0.2.0-rc.2.12
- 资产：`dsh-remote-0.2.0-rc.2.12.apk` (5,776,598 B)
- 发布时间：2026-10-06T11:42:30Z
- SHA-256：`523156DAE5ADE88EF4C09C4FB6D409DF52BC3AEC9121CEC9EB2F31BA30DE3F85`
- 签名链：CN=DSH Remote, SHA-256 `1E217FA66C3C68F6E031ED28B8B1C12B675DB01F01B87BF7426A4F94D8E4000D`

### v0.2.0-rc.2.9
- 资产：`dsh-remote-0.2.0-rc.2.9.apk` (5,776,599 B)
- 发布时间：2026-10-05T22:13:29Z
- SHA-256：`9c2b0512e78e30474a1da9127d382eb8bf0b2cb6634f8fcd69f6883302133254`

### v0.2.0-rc.2.8
- 资产：`dsh-remote-0.2.0-rc.2.8.apk` (5,756,119 B)
- 发布时间：2026-10-05T10:59:48Z
- SHA-256：`ad5399ab4d9d84ea664f2c265e92c136cf99fe4003ead42a35ff40d1b5d72fb6`
