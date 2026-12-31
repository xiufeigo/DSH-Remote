# Phase 0 视觉基线：当前 Android Harness + Kimi

本目录冻结 **当前 Android 实际生效的 Kimi 界面** 的 token/常量和验收口径，供 Kotlin/Compose 原生页面在玻璃 OFF / ON 两种模式下对照。（2026-12-28 起 Native 对齐目标改为官方 `0.4.0-rc.1`，本目录降级为历史参考，见 §1 与 §6。）

## 1. 基线版本与边界

- **2026-12-28 对齐目标变更**：Native 视觉对齐目标已改为 **官方 DeepSeek Harness `0.4.0-rc.1`**（tag `dsh-v0.4.0-rc.1`，commit `a27af8b2726eccfcbdbffc1c79b5100248bb81bc`，来源 <https://github.com/deepseek-ai/deepseek-harness>，MIT）。本目录冻结的 **0.3.0-rc.2 + Kimi 基线降级为历史参考**，不再是对齐目标。0.4 基线必须单独提取（建议 `design/tokens.official-dsh-0.4.0-rc.1.snapshot.json`）并在新基线上重拍 S01–S13；**不得覆盖本文件与 `tokens.snapshot.json`**，也不得把两版结论混用。要求与门禁见 `docs/kotlin-native-visual-alignment.md`。
- **仓库目标 DSH**：`0.3.0-rc.2`（`package.json` 的 `dshVersion`；当前网关版本 `0.3.0-rc.2.3`）。是否跟进 0.4 属于单独决策（见 `docs/kotlin-native-visual-alignment.md` §9 D2），本轮未改。
- **本机安装态**：只读检查为 `0.4.0-rc.1`。它尚未经过真实设备/真实 DOM 的 token 与截图实测，**不得混入本文件冻结的 0.3 基线**，也不能用它覆盖 0.3.0-rc.2 的结论；后续若要纳入，必须单独记录版本矩阵并重新提取/截图。（2026-12-28 起 0.4.0-rc.1 已是 Native 视觉对齐目标，但本文件基线本身保持 0.3 历史不变。）
- **Android 实际入口**：`android/app/src/main/java/com/xiufeigo/dshremote/MainActivity.java` 注入 `window.__DSHR_MOBILE__ = { device, chrome:false, ui:'kimi' }`。
  - `chrome:false` 命中 `officialAndroidShell()`，页面走严格 OFF 拆痕，不挂旧移动 chrome。
  - `ui:'kimi'` 命中 `kimiUiEnabled()`，在 `<html>` 上挂 `dshr-kimi` 与 `data-dshr-kimi-mode="phone|tablet"`，注入 `KIMI_CSS`。
  - 因此当前 Android 界面是 **官方 DeepSeek Harness + 当前生效的 Kimi 增强**。
- **明确不是基线**：
  - `MOBILE_CSS` 里以 `html.dshr-mobile` / `html.dshr-official-inset` 为锚点的旧悬浮鲸鱼、圆角抽屉、旧 topbar/footer 等浏览器/edge 窄屏路径。
  - `packages/gateway/src/pwa.ts` 的 `STANDALONE_INSET_CSS`（只对 iOS standalone `html.dshr-ios-standalone` 生效）。
  - 仓库里旧的 `scripts/fixtures/mobile-selftest-390.png` 等 fixture PNG。

### 提取来源与 layer

`design/tokens.snapshot.json` 由 `scripts/extract-design-tokens.mjs` 从下列当前生效来源提取，不手工维护数值：

| 来源文件 | 提取内容 | layer |
|---|---|---|
| `packages/gateway/assets/mobile-web.js` | `KIMI_CSS` 全部自定义属性与规则常量（含 phone/tablet、暗黑、设置页、右栏、平板卡片框、动效、z-index 等） | `kimi-css.vars`、`kimi-css.rule.phone`、`kimi-css.rule.tablet`、`kimi-css.rule.shared`、`kimi-css.at-rule` |
| `packages/gateway/assets/mobile-web.js` | `MOBILE_CSS` 中在 `html.dshr-kimi` 下仍能命中的 inset 规则：`html:not(.dshr-mobile):not(.dshr-official-inset)...`；带 `:not([data-dshr-kimi-mode="tablet"])` 的仅 phone，其余覆盖 phone+tablet | `mobile-css.inset` |
| `packages/gateway/assets/mobile-web.js` | 原生 `__dshRemoteInsets.set` 写入的四个 `--dshr-inset-*` 输入（运行时 CSS px，默认 0；规则 fallback 为 `env(safe-area-inset-*, 0px)`） | `native.inset-input` |
| `packages/gateway/src/pwa.ts` | 网关注入的 `ANDROID_SESSION_CSS` 全部规则；与 `KIMI_CSS` 重叠的规则记录在顶层 `overlaps` 并镜像到常量 `note/tags` | `android-session-css`、`android-session-css.vars` |
| `android/app/src/main/res/raw/server_picker.js` | Android 壳注入的服务器选择器（Kimi nav 模式）CSS 常量 | `server-picker-css` |
| 上述生效规则里的 `var(--dsw-*)` / `var(--dsh-*)` 引用 | 官方 DSH token 的引用位置、观察到的 fallback（真值未内置仓库） | `dsh-official.alias` |

当前关键规则范围（便于人工核对）：

- `KIMI_CSS` 位于 `packages/gateway/assets/mobile-web.js:6295-6825`。
- `ANDROID_SESSION_CSS` 位于 `packages/gateway/src/pwa.ts:117-129`；其中 7 条规则（pwa 行 122-128）与 `KIMI_CSS` 6534-6567 语义相同，供网关侧对已安装 Android 壳补注入。
- 生效的 `MOBILE_CSS` inset 规则位于 `mobile-web.js` 368-377（phone 三列 padding）、380-382（shell leading 下移）、388-392（phone 面板底色）、455-461 / 463-467（全屏右栏打开/关闭）、492-497（push 右栏面板自身位移）。
- 平板卡片框、左右栏、设置页、手机右栏全屏、手势按钮等细节在 `KIMI_CSS`（如 6355-6824）。

## 2. tokens.snapshot.json

### 生成与确定性

```powershell
node scripts/extract-design-tokens.mjs
node scripts/extract-design-tokens.mjs --check
```

- 输出固定为 `design/tokens.snapshot.json`（UTF-8、CRLF、2 空格缩进），不包含时间戳、机器绝对路径或随机信息；同一份源码重复运行必须字节一致。`--check` 比对内容，忽略 CRLF/LF 差异，避免 Linux CI 检出 LF 后误报。
- **禁止手改** `tokens.snapshot.json`；需要变更基线时修改提取器/上游源并重新生成后 review diff。
- 当前生成结果（以文件自身 `summary` 为准）：`totalRecords=746`，其中自有 token 48、常量 673、外部官方 token 引用记录 25；`alias=9`、`diverged=18`、`suspectedDead=11`（6 个 token 名，按 light/dark 展开）、`overlaps=7`。

### 字段约定

`tokens` 与 `constants` 中的每一条记录都含：

| 字段 | 说明 |
|---|---|
| `kind` | `token` / `external-token` / `constant` |
| `name` | token 的 CSS 自定义属性名；常量为 `constant.<layer>.<line>.<property>`（属性/行号变化时名字随之变化） |
| `value` | 源码值原文（去首尾空白）；外部官方 token 为 `<external DSH token>` |
| `theme` | `light` / `dark` / `both`；暗黑覆盖按 `data-dshr-dark="1"`、`body[data-ds-dark-theme]` 等选择器识别 |
| `layer` | 见上表来源层；`kimi-css.vars` 为根变量，`kimi-css.rule.*` 为规则常量 |
| `source.file` / `source.line` | 仓库相对路径（正斜杠）与源码 1-based 行号；规则常量指向声明所在行 |
| `tags` | 排序去重后的机器可读标记 |
| `note` | 人类可读说明（selector、适用范围、overlap 去向、分叉原因等；有非 plain 标记时以 `tags=...；` 开头） |

顶层另有 `overlaps`（`source`、`mirrors`、`selector`、`status`、`note`）和 `baseline`（版本、入口、排除项、玻璃原则）。

### 标记与重点发现

- **`alias`**：值为 `var(...)` 的自有 token 别名（如 `--dshr-kimi-main-bg`、`--dshr-kimi-card-border`、`--dshr-kimi-border` 等）；`--dsw-specific-sidebar-fill: var(--dshr-shell-canvas)` 同时带 `override`。
- **`override`**：对官方变量的覆盖，如 `--dsw-specific-sidebar-fill`、`--dsh-frame-leading-clearance`、`--dsh-chat-end-reserve`、`--dsh-session-panel-reserve-room`。
- **`diverged`**：
  - `--dshr-kimi-sidebar-bg`（light `#f6f6f7` / dark `#18181a`）与当前平板左栏实际使用的 `--dshr-shell-canvas`（light `#f3f4f6` / dark `#1c1c1f`）分叉。
  - `--dshr-kimi-card-border` dark fallback `rgba(255, 255, 255, 0.09)` 与 `--dshr-card-frame-border` dark `rgba(255, 255, 255, 0.10)` 分叉（light 相同）。
  - 工作区 header 规则的 fallback `#f6f6f7` / `#18181a` 与 `--dshr-shell-canvas` 当前值不同（KIMI_CSS 6546/6547/6551/6552 与 ANDROID_SESSION_CSS 124/125 均标记）。
  - 外部官方 token 在同主题出现多个不同 fallback 字面量时标记，说明仅按当前生效规则观察到的 fallback 分叉，不代表官方真值。
- **`suspected-dead`**（疑似死 token，均只在 `KIMI_CSS` 定义、没有生效源中的 `var(...)` 消费者）：
  - `--dshr-kimi-sidebar-bg`
  - `--dshr-kimi-surface-hover`
  - `--dshr-kimi-surface-active`
  - `--dshr-kimi-topbar-h`
  - `--dshr-flat-tab-track`
  - `--dshr-flat-tab-active`

  这些多半是旧 topbar/侧栏皮肤遗留；Phase 0 只冻结并标出，**不要在本工作包顺手删除源规则**。
- **`overlap`**：`ANDROID_SESSION_CSS` 122-128 与 `KIMI_CSS` 6534-6567 一一对应，`overlaps` 7 条状态均为 `identical`（仅格式空白不同）；同时保留工作区 header fallback 的 `diverged` 提醒。
- **`inset` / `native-input` / `inset-fallback`**：四个系统栏 inset 由原生写入，`MOBILE_CSS` 生效规则中的消费处也逐个进入常量，便于核对平板/手机让位和右栏面板偏移。
- **外部 DSH token**：官方 `--dsw-*` / `--dsh-*` 的真值来自 DSH 主题 CSS，本仓库未内置；快照只冻结引用、观察 fallback 与分叉。DSH 0.3.0-rc.2 官方主题实测和 0.4.0-rc.1 对比均为后续实测项。

## 3. 截图矩阵

目标：在冻结的 Android Harness + Kimi（DSH `0.3.0-rc.2`）上建立可复现的视觉基准；**手机与平板、浅色与深色、关键页面与弹层、空态/流式/长内容都要覆盖**。每张截图记录：设备/Android API、屏幕尺寸与 DPR、方向、DSH 版本、APK/壳版本、主题、字号缩放、是否玻璃（OFF/ON）、数据夹具。

| 编号 | 设备 / 方向 | 主题 | 页面 / 状态 | 必含检查点 |
|---|---|---|---|---|
| S01 | 手机竖屏（约 390×844） | 浅 / 深 | 欢迎 / 连接设置：空态、服务器列表、编辑表单、证书/配对/登录错误 | 卡片圆角/边框、按钮高度、输入与错误文案、状态栏/导航栏 inset、返回优先级 |
| S02 | 平板横屏（约 1280×800）与竖屏 | 浅 / 深 | 欢迎 / 连接设置：同上 | 双栏/居中布局、键盘/触摸目标、系统栏让位 |
| S03 | 手机竖屏 | 浅 / 深 | 会话列表：左抽屉关闭/打开、搜索、工作区列表、底部账号入口、服务器选择器（Kimi nav） | 抽屉宽度/圆角/遮罩、服务器选择器紧凑态与全宽态、头像底栏不遮挡列表 |
| S04 | 平板横屏 | 浅 / 深 | 会话列表：左栏展开（280px）与 0px 收起、服务器选择器、更多菜单、工作区 sticky header | 左栏圆角卡片框、14px 主卡圆角、0px 收起主卡左移、拖拽手柄 22px 热区、picker 全宽 ≥200px |
| S05 | 手机竖屏 / 平板横屏 | 浅 / 深 | 聊天空态、普通消息、长消息、Markdown 标题/列表/代码块/表格/链接/图片、基础 diff | 官方顶栏与 tabs 完整、气泡/字号/行高、滚动区、代码块与表格溢出、底部统计单行 |
| S06 | 手机竖屏 / 平板横屏 | 浅 / 深 | 流式生成中、停止生成可用、滚动回到底部、后台任务指示/子智能体入口 | 流式 200 tick 无布局抖动、顶栏/tabs/⋯/子智能体对齐、底部统计不压导航条 |
| S07 | 手机竖屏 | 浅 / 深 | 右侧栏 fullscreen 打开/关闭/跟手滑动，文件树/文档预览 | 全屏覆盖、标题行让状态栏、底部让导航栏、关闭后透明不挡点击、返回键顺序 |
| S08 | 平板横屏 | 浅 / 深 | 右侧栏 push 打开/关闭/拖动调宽，主卡与右栏双卡片 | 两侧 14px 圆角卡片、8px inset 边距、dock 220ms 过渡、拖拽 24px 热区、打开右栏不触发左栏入场动画 |
| S09 | 手机竖屏 / 平板横屏 | 浅 / 深 | Composer：空态、多行输入、附件入口、模型/权限菜单、语音、IME 弹出 | 输入卡圆角/边框、工具栏/发送钮 32px、IME 只由原生平移（overlays-content）、浮层钳在视口内 |
| S10 | 手机竖屏 / 平板横屏 | 浅 / 深 | 审批、追问、计划审阅、风险确认；常用工具卡（shell/read/write/grep/glob/web/todo/图片）与代码/diff 折叠 | 按钮命中区、倒计时/状态色、审批不可误触、内容不被安全区裁切 |
| S11 | 手机竖屏 / 平板横屏 | 浅 / 深 | 全屏设置：root、detail、账号卡、通用/模型/插件/预设、App 连接设置/联系我们/退出登录 | 顶栏 `inset-top+64px`、卡片最大宽 680/720px、行高 52px、14.5px 字号、danger #e11d48、返回从 detail→root→关闭 |
| S12 | 手机竖屏 / 平板横屏 | 浅 / 深 | 弹层：header ⋯ 菜单、tabs 更多菜单、子智能体面板、权限/模型 listbox、服务器菜单、toast/通知 | z-index 顺序、portal 定位不越界、遮罩/关闭手势、`prefers-reduced-motion` 无动画 |
| S13 | 手机竖屏 / 平板横屏 | 浅 / 深 | 上述代表页面玻璃 OFF 基线 vs 玻璃 ON（G1/G2 各自留档） | OFF 与基线几何一致；ON 几何变化 ≤1px、可读性/对比度/性能记录齐全 |

说明：

- 该矩阵是 Phase 0 的待采集/验收清单；本工作包只冻结 token 与口径，真实设备截图在后续实机阶段产出。
- 2026-12-28 已追加 Native Compose 手机浅/深补充采集：30 状态、15/15 对 XML 文本和 bounds 一致，报告在 `scratch/native-p0-visual/native-visual-report.json`。它仅覆盖报告列明的 S03/S05/S09/S10/S11/S12 Native 表面，使用隔离 fixture，**不是**冻结 DSH 0.3 官方 WebView 基线，也不放行原矩阵的平板、Glass、200-tick、IME 等缺口；它同样**不满足**与基线的视觉对齐要求，见 `docs/kotlin-native-visual-alignment.md`。
- 截图文件不要写入 `scripts/fixtures/`，不要覆盖入库 fixture PNG；临时证据可放 `scratch/native-p0-visual/`。
- `scripts/test-kimi-ui.mjs` 是现有 Chrome CDP smoke（内存 HTTP fixture + 临时 Chrome profile，不启动真实网关），输出到 `scratch/kimi-ui-verify/`，只能作为交互/样式 smoke 证据，**不能替代真实 Android 设备矩阵**。

## 4. 玻璃 OFF / ON 验收原则

### OFF（无玻璃，原生基线）

- 以冻结的 `tokens.snapshot.json` 与截图矩阵为唯一基线：布局、字号、字重、间距、圆角、边框、图标、颜色/主题切换、z-index、动效时长与交互行为都与基线一致。
- 不使用模糊、背景采样、折射、动态高光等玻璃材质；表面保持基线的扁平语义色。
- 几何与交互门禁：关键元素位置/尺寸误差目标 0；命中区域、手势、IME、返回顺序、文本选择、TalkBack、字号缩放、减弱动效逐项通过。
- 玻璃关闭时任何与基线不一致的外观/交互都按缺陷处理，不能以“等玻璃开启后看不出来”放行。

### ON（玻璃材质）

- **只改变材质与装饰**：允许在基线上增加背景采样、blur、边缘 SDF 折射、Fresnel/动态高光、可选色散；不改变布局、字号、间距、圆角语义、图标、命中区域、滚动行为、返回优先级和内容可读性。
- 关键几何变化目标为 **0**，容差不超过既定 **1px** 门禁；像素差异必须能归因于材质/装饰而非排版漂移。
- 玻璃优先用于顶栏、Composer、抽屉、设置卡片、对话框、连接浮层等容器表面；**不给每条消息、每个代码块或长列表 item 各建玻璃层**。
- 可读性与可访问性：文字与背景对比度、选中态/焦点态/危险态必须清晰；减弱动效/纯色模式可回退；OFF 始终可用。
- 性能与降级：G0（无玻璃）/ G1（静态模糊+高光）/ G2（完整动态折射+高光）分别测量；G2 未通过帧率/内存/功耗/可读性门禁时按表面降级到 G1/G0，不得牺牲内容正确性。
- 每个表面在 OFF/ON 下使用同一截图矩阵与交互清单；基线 token 或几何调整必须回到提取器 + 快照 review，不能只在玻璃实现里打补丁。

## 5. 验证命令

```powershell
# 重新生成并做字节一致性检查
node scripts/extract-design-tokens.mjs
node scripts/extract-design-tokens.mjs --check

# 脚本语法检查
node --check scripts/extract-design-tokens.mjs

# 可选：现有 Kimi UI Chrome CDP smoke（临时 Chrome profile + 内存 fixture，无真实网关）
node scripts/test-kimi-ui.mjs
```

## 6. Native 视觉对齐硬性要求（2026-12-28 追加，同日改目标到官方 0.4.0-rc.1）

- **对齐目标是官方 DeepSeek Harness `0.4.0-rc.1`**，不是本目录的 0.3 + Kimi 冻结基线；本目录基线仅作历史参考。
- **D1 已决策（2026-12-28）：保留本仓库特化项**——平板中间主卡与右侧栏各自圆角矩形框、类 Kimi 全屏设置、服务器选择器（Kimi nav）等；其余视觉以官方 0.4 为准。特化层必须白名单登记（`docs/kotlin-native-visual-alignment.md` §2.5 与附录 A）、可整体开关、与官方的冲突点逐条登记，且 Native 与 WebView 必须应用同一特化层。
- 官方 token 真源：`packages/client/ui-theme/src/styles/`（`--dsw-*` / `--dsh-*`），官方声明 token 样式表是颜色值的唯一权威来源，功能层只用 `--dsw-alias-*` 语义 token、禁止颜色字面量。必须 pin tag `dsh-v0.4.0-rc.1`（commit `a27af8b2726eccfcbdbffc1c79b5100248bb81bc`），禁止跟随 master。
- 0.4 基线必须**新建独立快照**（建议 `design/tokens.official-dsh-0.4.0-rc.1.snapshot.json`）并保持确定性 `--check`；**不得覆盖** `tokens.snapshot.json` 与本文件。
- Kotlin/Compose 原生页面**必须**通过统一设计系统模块消费 0.4 官方快照；业务页面禁止硬编码 `Color(0x...)` 与视觉性 `sp` / `dp` 字面量（内容渲染内部确需的排版常量登记白名单）。
- S01–S13 矩阵必须在 0.4 基线上**重新采集**；现有 0.3 / Native 补充截图不可复用为 0.4 证据。
- 玻璃 OFF：与 0.4 官方基线在 token、布局几何、组件形态、状态与交互上一致；关键元素误差目标 0，容差 ≤1px；发丝线按官方规则落到整物理像素。
- 玻璃 ON：只改材质与装饰，几何变化 ≤1px。
- 允许偏差（文本光栅差异、系统控件、原生增强，以及 superellipse 圆角 / 0.5px 发丝线 / 菜单 `backdrop-filter` 等无 Compose 直接等价的官方特性）必须登记；未登记差异按缺陷处理。
- 完整要求、现状差距、Gate V（V-1、V0–V5）、待决策 D1–D3 与工作量粗估见 `docs/kotlin-native-visual-alignment.md`。
