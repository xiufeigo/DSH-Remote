# AGENTS.md

DSH-Remote：让手机与平板访问本机 DSH Desktop 的旁路网关（第三方非官方项目）。pnpm monorepo，Node >= 24（网关直接跑 `.ts`，无构建）。

## 结构

- `packages/gateway/`：网关（HTTPS 反代 + 认证 + frp 托管）。`assets/mobile-web.js` 是移动 hook 的唯一源。
- `packages/plugin/`：DSH Cordis 插件。配置页仅挂在 `plugins.bundle.config`（「插件 → 已安装 → dsh-remote-plugin → 设置」，无全局 `settings.section`）。`lib/client.js` 是入库的构建产物（`pnpm -C packages/plugin build`，CI 要求重建后无 diff）。
- `android/`：Kotlin/Compose Native 前端 + Java WebView/隧道壳。默认经 `android/build.ps1` 委托 Gradle/AGP；`-LegacyManual` 仅保留手工工具链紧急回退。
- `scripts/`：全部测试与运维脚本；`scratch/` 不入库，放实验与证据。

## 验证命令

- 类型与插件产物：`pnpm typecheck`、`pnpm -C packages/plugin build`
- Node 快测（与 `ci.yml` 一致）：`pnpm smoke`、`smoke:edge`、`test:routes`、`test:lock`、`test:frp`、`test:visitor`、`test:session`、`test:fixes`、`test:perf`、`test:desktop`、`test:security`、`test:client`、`test:install`、`test:version`、`test:native-p0`、`test:native-api`、`test:design-tokens`、`test:mobile-ws`、`test:proxy`、`test:ws`
- Android 与原生设计系统（与 `android.yml` 一致）：`pnpm test:native-design-system`、`pwsh -NoProfile -File android/test-cache-session.ps1`、`pwsh -NoProfile -File android/build-gradle-spike.ps1 -Variant all -UnitTests`
- 需要本机 Chrome：`pnpm test:dir-picker`、`test:mobile`、`test:official-shell`、`test:terminal`（`test:device` 需 18443 上有真网关，无则自动跳过）
- 需要 frp 二进制（`~/.dsh-remote/vendor/frp`）：`pnpm smoke:edge:frp`、`smoke:dual:frp`
- 其余：`pnpm test:plugin`、`test:edge-deployment`、`node scripts/test-resume-recovery.mjs`

## 必须遵守

- 改 `packages/gateway/assets/mobile-web.js` 后必须 `cp` 到 `android/app/src/main/res/raw/mobile.js`（测试要求逐字节相同）；Android 端要重新打 APK 才生效。
- `android/app/src/main/res/raw/dsh_sw.js` 由 `node android/sync-sw-asset.mjs` 从 `pwa.ts` 渲染，禁止手改；`/__dsh_remote__/sw.js` 路由必须保持 `.end(renderServiceWorker())`（有测试钉住）。
- `nativeui/` 禁止硬编码颜色 / `dp` / `sp` 字面量（`pnpm test:native-design-system` 守门）；`src/main/java` 参与无 Kotlin Native 的 `debugSamePackage` 变体与纯 JVM 单测，禁止引用 `nativeui`、Compose 或 OkHttp。
- 工作区是 CRLF（`core.autocrlf=true`），编辑时保持原行尾；`android/build.ps1` 是带 BOM 的 UTF-8。
- 测试自己起网关（临时目录 + 系统分配端口）。不要动 18443 端口上的进程和真实的 `~/.dsh-remote`。
- 真机已安装的正式包使用 CI Release 密钥签名；本地密钥不匹配时严禁 `uninstall` 或 `pm clear` 用户正式包，须用 `pwsh -File android/build.ps1 -Debug` 安装并存包 `com.xiufeigo.dshremote.debug`。
- 版本号只能用 `pnpm ver:bump` 改（见 `docs/versioning.md`）；格式为 `{YYYY}.{月日}.{发布次数}`，月日不带前导零（如 `2026.1231.1`、`2027.101.1`）；变更记在 `CHANGELOG.md` 顶部的「待发布」段。
- 性能结论先量后改，禁止无基准臆测。

## 验收红线（永久铁律，禁止绕行）

- **禁止任何绕行与冒充验收**：禁止仅凭隔离夹具、开启默认关闭的实验开关（如 `nativeApi.enabled=true`）、或用 `adb am start` 绕过桌面图标启动链路就宣称真机验收通过。
- **禁止静态脚本替代肉眼审稿**：`--strict-literals`、XML 坐标脚本、单测通过数都不能替代人眼审稿。凡 UI 改动必须截取真机实际截图，对照官方 `0.4.x` 基线逐屏肉眼比对（布局、中文文案、矢量图标、空态、错误态、按钮显隐与交互）。
- **硬性完成门禁（4 条全部满足前，禁止宣称「做完了 / 全部验证通过」，只能如实汇报已完成阶段 + 未完成项清单）**：
  1. 从设备桌面图标冷启动直接进入 Kotlin 原生界面（零 WebView 启动）；
  2. 连接用户真实已配置服务器（含未开启实验 `nativeApi` BFF 的既有网关），正常加载会话列表、打开真实会话与实时消息流，无 404 死胡同；
  3. 在主界面按系统返回键退回桌面，再从桌面图标或最近任务重开，依然停留在 Kotlin 原生界面，绝不掉回 WebView；
  4. 全部关键真机截图经肉眼对照官方 `0.4.x` 复核无工程原型硬伤（无重复报错卡、无空闲态常亮停止钮、无裸工程状态字、图标与中文文案完整）。
