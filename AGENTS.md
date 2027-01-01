# AGENTS.md

DSH-Remote：让手机访问本机 DSH Desktop 的旁路网关。pnpm monorepo，Node >= 24（网关直接跑 `.ts`，无构建）。

## 结构

- `packages/gateway/`：网关（HTTPS 反代 + 认证 + frp 托管）。`assets/mobile-web.js` 是移动 hook 的唯一源。
- `packages/plugin/`：DSH Cordis 插件。`lib/client.js` 是入库的构建产物（`pnpm -C packages/plugin build`，CI 要求重建后无 diff）。
- `android/`：Kotlin/Compose Native 前端 + Java WebView/隧道壳。默认经 `android/build.ps1` 委托 Gradle/AGP；`-LegacyManual` 仅保留手工工具链紧急回退。
- `scripts/`：全部测试与运维脚本；`scratch/` 不入库，放实验与证据。

## 验证命令

- 类型：`pnpm typecheck`
- 快测（与 CI 一致）：`pnpm smoke`、`smoke:edge`、`test:routes`、`test:lock`、`test:frp`、`test:visitor`、`test:session`、`test:fixes`、`test:perf`、`test:desktop`、`test:security`
- 需要本机 Chrome：`pnpm test:mobile`、`test:official-shell`、`test:terminal`
- 需要 frp 二进制（`~/.dsh-remote/vendor/frp`）：`pnpm smoke:edge:frp`、`smoke:dual:frp`
- 其余：`pnpm test:client`、`test:plugin`、`node --test scripts/test-ws-keepalive.mjs`、`node scripts/test-resume-recovery.mjs`
- `pnpm test:device` 需要 18443 上有真网关，没有就自动跳过。

## 必须遵守

- 改 `packages/gateway/assets/mobile-web.js` 后必须 `cp` 到 `android/app/src/main/res/raw/mobile.js`（测试要求逐字节相同）；Android 端要重新打 APK 才生效。
- `android/app/src/main/res/raw/dsh_sw.js` 由 `node android/sync-sw-asset.mjs` 从 `pwa.ts` 渲染，禁止手改；`/__dsh_remote__/sw.js` 路由必须保持 `.end(renderServiceWorker())`（有测试钉住）。
- 工作区是 CRLF（`core.autocrlf=true`），编辑时保持原行尾；`android/build.ps1` 是带 BOM 的 UTF-8。
- 测试自己起网关（临时目录 + 系统分配端口）。不要动 18443 端口上的进程和真实的 `~/.dsh-remote`。
- 版本号只能用 `pnpm ver:bump` 改（见 `docs/versioning.md`）；当前格式为 `{YYYY}.{月日}.{发布次数}`，月日不带前导零（如 `2026.1231.1`、`2027.101.1`）；变更记在 `CHANGELOG.md` 顶部的「待发布」段。
- 性能结论先量后改：hook 的流式基准在 `scratch/perf-20261113/bench-hook.mjs`（`--mode=android|web --pace=raf|flood`），网关在 `bench-gateway.mjs`。

## 验收红线（永久铁律，禁止绕行）

- **禁止任何绕行与冒充验收**：禁止仅凭隔离夹具、开启默认关闭的实验开关（如 `nativeApi.enabled=true`）、或用 `adb am start` 绕过桌面图标启动链路就宣称真机验收通过。
- **禁止静态脚本替代肉眼审稿**：`--strict-literals`、XML 坐标脚本、单测通过数都不能替代人眼审稿。凡 UI 改动必须截取真机实际截图，与官方 `0.4.0-rc.1` 基线截图逐屏肉眼比对（布局、中文文案、矢量图标、空态、错误态、按钮显隐与交互）。
- **硬性完成门禁（4 条全部满足前，禁止宣称「做完了 / 全部验证通过」，只能如实汇报已完成阶段 + 未完成项清单）**：
  1. 从设备桌面图标冷启动直接进入 Kotlin 原生界面（零 WebView 启动）；
  2. 连接用户真实已配置服务器（含未开启实验 `nativeApi` BFF 的既有网关），正常加载会话列表、打开真实会话与实时消息流，无 404 死胡同；
  3. 在主界面按系统返回键退回桌面，再从桌面图标或最近任务重开，依然停留在 Kotlin 原生界面，绝不掉回 WebView；
  4. 全部关键真机截图经肉眼对照官方 `0.4.0-rc.1` 复核无工程原型硬伤（无重复报错卡、无空闲态常亮停止钮、无裸工程状态字、图标与中文文案完整）。
