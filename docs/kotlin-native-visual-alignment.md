# Kotlin Native 视觉对齐要求（对齐官方 DeepSeek Harness 0.4.0-rc.1）

> 日期：2026-12-28（新增硬性要求；同日把对齐目标从「0.3.0-rc.2 + 本仓库 Kimi」改为「官方 0.4.0-rc.1」）
> 状态：**1:1 官方 DeepSeek Harness `0.4.0-rc.1` 全部 22 项视觉与交互对齐（含对话/Hero/工具/Markdown/Composer、左侧栏 `x=110px` 对齐实测与 `56dp` 折叠轨、右栏 `文件`/`时间线`/`开始`/`CodeViewer`/`卡顿采样`、`插件` 与 `自动化任务` 全原生化、`设置` 与 `宿主设置` 精简中文化）已落地并通过小米平板 Android 17 真实 `8.138.19.15`（未开 `nativeApi` BFF）四项硬性门禁及高分逐屏肉眼复核（2026-12-30，证据见 `scratch/device-verify/*.png`；历史证据见 `scratch/native-1to1-audit-20261229/` 与 `scratch/r7-verify/`）**。
> 对齐目标：官方 DeepSeek Harness **0.4.0-rc.1**，源码 <https://github.com/deepseek-ai/deepseek-harness>（MIT），tag `dsh-v0.4.0-rc.1`，commit `a27af8b2726eccfcbdbffc1c79b5100248bb81bc`。
> 适用范围：`android/app/src/main/kotlin/top/d1studio/dshremote/nativeui/**` 全部 Native 页面，以及 Native ↔ WebView 兼容岛的切换表面。
> 关系：本文件是 `docs/kotlin-native-rewrite-plan.md` §3.3「一致性验收」的可执行门禁。原 0.3.0-rc.2 + Kimi 冻结基线（`design/README.md`、`design/tokens.snapshot.json`）**降级为历史参考**，不再是对齐目标。

## 1. 结论与硬性要求

- 用户要求：Native 前端在视觉上与 **DeepSeek Harness 官方界面** 一致，对齐目标版本 **0.4.0-rc.1**。
- 这是**发布门禁**，不是可选优化。未通过 Gate V（V0–V5）之前：
  - 不得在发布说明、交接文档或对外表述中宣称 Native 与 DeepSeek Harness 视觉一致；
  - 不得把「Native 自身浅色/深色一致」当作「与基线一致」的证据；
  - Native 只能被描述为「功能等价、视觉不同的原生实现」。
- 当前状态：**主链、双栏工作台、S13 液态玻璃、真实模型 E2E 与 `0.4.0-rc.1.1` 跟进已落地并完成 Android 17 平板实测**（V0/V1/V1.5/V6 及平板 Suites A+focus 23/23、B 真实 STCP `frpc` 7/7、C 玻璃 `0px` 漂移与 S06 200-tick 优化前后对照、D 真实 `commandcode/deepseek/deepseek-v4.1-flash` 7/7 均已留证；用户已接受/延后项：私有普通附件按 `attachmentId` 下载缺少上游 RPC〔接受〕、Android 13/16 补充设备与 TalkBack 人工朗读〔接受〕、正式发布签名 `DSH_RELEASE=1`〔延后〕；`D2` 已跟进至 `0.4.0-rc.1`、`D3` 已确认接受）。
- D1/D2/D3 决策记录见 §9（均已结项）。

## 2. 对齐目标与官方来源

### 2.1 版本纪律

- 官方仓库公开、MIT。tag `dsh-v0.4.0-rc.1` → commit `a27af8b2726eccfcbdbffc1c79b5100248bb81bc`；root `package.json` 的 `version` 为 `0.4.0-rc.1`。
- 官方 README 明确处于 **developer preview**、会有 compatibility-breaking changes：**必须 pin tag/commit，禁止跟随 master 漂移**。
- 官方 root `engines` 为 `node ^24.22.3 || >=26.13.1`；本机 Node 为 `24.18.0`，低于声明。**优先直接读官方源码 CSS/TS，不构建官方包**；确需构建必须先解决 Node 版本。
- 仓库约 533 MB、32,926 commits：只用 `git clone --depth 1 --branch dsh-v0.4.0-rc.1` 拉到 `scratch/` 或临时目录，**不入库、不进构建**。
- 本地 `scratch/rc1-audit/*.tgz` 实测为 **0.1.2-rc.1**，**不可**当作 0.4 证据。

### 2.2 官方 token 与组件权威

- **token 真源**：`packages/client/ui-theme/src/styles/`，共八张样式表：`base.css`、`corner-shape.css`、`design-platform.css`、`focus.css`、`onboarding.css`、`scrollbar.css`、`gradient-shadow-text.css`、`shiki.css`。`ui-theme` 拥有 `--dsw-*` 静态色阶、语义别名、排版、动效、渐变、阴影、滚动条样式与明暗偏好；`ui-layout` 负责把解析后的主题快照应用到文档。
- **官方明确**：token 样式表是**颜色值的唯一权威来源**；设计系统中缺失的值**有意不补**，一律采用最接近的语义 token；功能包只能使用 `--dsw-alias-*` 语义 token，**禁止复制静态色板值或写入颜色字面量**（官方 color-token spec 拒绝十六进制、颜色函数、`white`、`black`）。
- **组件源码**：`packages/client/ui-*`——`ui-chat`、`ui-sidebar`、`ui-sidebar-right`、`ui-settings`、`ui-approval`、`ui-user-questions`、`ui-tool`、`ui-action-cards`、`ui-code-viewer`、`ui-workspace`、`ui-session`、`ui-slots`、`ui-primitives`、`ui-layout` 等。
- **权威规则文档**：`docs/web-styling.zh.md`（职责归属与组件规则）、`docs/ui-radius.zh.md`（统一圆角与设置卡片）、`docs/ui-design-review-cases.zh.md`（整页/整弹窗审查基准）。

### 2.3 可直接作为验收项的官方约定（0.4.0-rc.1）

| 项 | 官方规则 | 来源 |
|---|---|---|
| 颜色 | 只用 `--dsw-alias-*` 语义 token；禁止色字面量 | `docs/web-styling.zh.md` 组件规则 |
| 字号 | 字号必须与行高配对；正文默认 14px（10–22）、代码 11px（10–16）、终端 13px（10–20）；次级字号派生：设置 ≤14 时 −1、>14 时 −2（默认 13px） | `ui-theme/README.zh.md` |
| 焦点环 | `--dsw-focus-ring-width` 标准 2px（密集表格/工具栏可 1px）；颜色 light `#4176E6`、dark `#7AAAFF` | `ui-theme/README.zh.md` |
| 发丝线 | `--dsh-hairline-width` = 0.5px 向下取整到整物理像素，最小 1 物理像素；中性边框与分割线一律 0.5px，dashed 与状态色 border 保持 1px | `ui-theme`、`web-styling` |
| 高层级表面 | 菜单/浮层/对话框/面板/悬浮按钮/输入框：`border: 0` + `box-shadow: var(--dsw-elevation-panel｜prominent｜soft)`；0.5px 发丝描边是第一层投影，`--dsw-elevation-stroke-color` 可重绑；禁止把 `--dsw-alias-border-*` 与 elevation 投影配对 | `web-styling` |
| 菜单 | 必须用 `Menu`/`MenuSurface` 共享容器；材质 = `--dsw-menu-surface-fill` + `--dsw-menu-backdrop-filter`，功能与平台 CSS **不得覆盖**；填充 light 70% / dark 64%；描边 light `border-l1` / dark `border-l3`；分组标题 94% 不透明度 | `web-styling`、`ui-theme` |
| 模态遮罩 | 黑色半透明、**不模糊**背景；`--dsw-mask-blur: none` | `web-styling` |
| 链接 | `--dsw-alias-link` 着色、`font-weight: 500`、默认无下划线、hover/focus 为 3px offset 点状下划线 | `web-styling` |
| hover | `:hover` 写在 `@media (hover: hover)` 内，不依赖视口宽度 | `web-styling` |
| 圆角 | 支持的引擎上全局 superellipse 平滑（`@supports (corner-shape: superellipse(1.5))` → `--dsw-corner-shape`，通配应用到元素与伪元素）；正圆与胶囊必须配 `corner-shape: round`；圆角尺度与设置卡片见 `docs/ui-radius.zh.md` | `ui-theme`、`web-styling` |
| 滚动条 | `--dsh-scrollbar-width` WebKit 默认 5px；thumb/hover 可在 l1 / l2 / `transparent` 间重绑 | `ui-theme` |
| 状态色 | `--dsw-alias-state-done-primary` light violet-600 / dark violet-400；文档选区 40% blue-500 | `ui-theme` |
| 品牌字体 | Montserrat 300/400/500（SIL OFL），`--dsw-font-family-brand`；普通界面保留系统字体栈 | `ui-theme` |

以上是**官方 0.4 规则**，不是本仓库 Kimi 的值。Native 必须按官方 token 体系实现。

### 2.4 官方圆角尺度与设置卡片材质（`docs/ui-radius.zh.md`）

| 用途 | 典型尺寸或示例 | 圆角 | 共享 token |
|---|---|---|---|
| 小细节 | 低于 H20；键帽、行内代码、微型控件 | R4 | `--dsw-radius-xs` |
| 紧凑控件 | H20–28；小按钮、紧凑图标按钮、紧凑菜单项 | R8 | `--dsw-radius-sm` |
| 标准控件或单行 cell | H32–40；按钮、输入框、选择器、导航行 | R12 | `--dsw-radius-md` |
| 大控件或分组内容 | 大按钮、多行 cell、嵌套表单组 | R16 | `--dsw-radius-lg` |
| 独立内容卡片 | 设置卡片、消息气泡、引导入口卡片 | R20 | `--dsw-radius-xl` |
| 主容器 | 对话输入框、对话框、主面板、悬浮面板 | R28 | `--dsw-radius-panel` |

- 具名默认值：`Button` sm = H28/R8、md = H36/R12（含描边变体）；标准 H32 输入框与 H36 选择器用 R12；引导入口用 R20；R28 只留给面板/对话框。
- 代码块、diff 与预览卡片共用 R16。
- 菜单：外层 R16 + 4px 内边距 + R12 菜单项；紧凑菜单外层 R12 + 4px + R8；`SegmentedControl` 外层 R12 / 内缩 4px / R8；`SegmentedTabs` 外层 R16 / 内缩 4px / R12。
- 嵌套几何：同心内缩时内层 R = max(0, 外层 R − 内缩距离)；容器内独立卡片按自身用途选档，不机械减去父级内边距。
- 设置卡片材质：`border-radius: var(--dsw-radius-xl)`、`border: 0.5px solid var(--dsw-alias-settings-card-stroke)`、`background: var(--dsw-alias-settings-card-fill)`（主题解析为 `--dsw-alias-bg-layer-2` 与 `--dsw-alias-border-l4`）；嵌套编辑器用 R16。
- 普通圆角表面在支持的引擎上用 `superellipse(1.5)`；正圆（`50%`）与胶囊（`999px`）必须在同一规则配对 `corner-shape: round`；**不新增 10 / 14 / 18 / 24px 之类局部数值**；圆角例外逐项记录在官方 `packages/client/ui-theme/tests/expected/radius-exceptions.expected.json`。

### 2.5 基线构成：官方 0.4 层 + 保留的本仓库特化层（D1 已决策）

**D1 决策（2026-12-28，用户确认）**：以官方 0.4 为底，**保留本仓库的特化项**，包括「平板中间主卡与右侧栏各自用圆角矩形框起来」和「设置采用类 Kimi 方式」。因此对齐基线是两层：

1. **官方层**：官方 `0.4.0-rc.1` 的 token、组件与规则（§2.2–§2.4）。
2. **特化层（本仓库保留，白名单）**：见下表，逐条登记在附录 A，可开关、不得扩展。

| 编号 | 特化项 | 关键规则（现值，来源 `packages/gateway/assets/mobile-web.js`） |
|---|---|---|
| SV-01 | 平板中间主卡圆角矩形框 | `[data-dshr-kimi-main-panel="1"]`：`border-radius: 14px`、`border: 1px solid var(--dshr-card-frame-border)`、`background: var(--dsw-alias-bg-base, var(--dshr-kimi-main-bg))`、`overflow: clip`、`box-shadow: none`（6412–6424） |
| SV-02 | 平板右侧栏 push 圆角矩形框 | 外层 `top: calc(inset-top + 6px)`、`bottom: max(8px, inset-bottom)`、`right: calc(inset-right + 8px)`、`width: calc(var(--dsh-sidebar-width, 100%) − inset-right − 12px)`、`border-radius: 14px`、`border: none`、`background: transparent`（6431–6443）；dock 容器 `border-radius: 14px`、`border: 1px solid var(--dshr-card-frame-border)`、`overflow: clip`、`will-change: transform`、`transition: transform 220ms cubic-bezier(0.22, 1, 0.36, 1), visibility 0s linear 220ms`（6444–6457） |
| SV-03 | 平板左右拖拽调宽手柄 | 命中热区 22–24px、`z-index: 25`、`touch-action: none`（6471–6477、6482、6486） |
| SV-04 | 平板减弱动效 | `prefers-reduced-motion: reduce` 下 dock transition 与入场动画关闭（6466–6470） |
| SV-05 | 类 Kimi 全屏设置 | 容器 `padding: calc(inset-top + 64px) 16px max(32px, inset-bottom)`、`gap: 12px`、`z-index: 1500`（6701–6703）；root 内容与 `nav` 列表 `max-width: 680px`，`nav` 为 `border-radius: 14px` + `var(--dshr-kimi-card-bg)` + `1px solid var(--dshr-kimi-card-border)`（6709–6735）；行高 52px（6752/6753/6803/6804）、字号 14.5px（6765/6811）、detail 卡片 `max-width: 720px`（6781）、卡片 `border-radius: 14px`（6785/6795）、`padding: 8px 18px 18px`（6784）、危险色 `#e11d48`（6820/6822） |
| SV-06 | 服务器选择器（Kimi nav） | `android/app/src/main/res/raw/server_picker.js`：14px 字号（18/29/42/46）、8px 间距（15/18/51）、32px + `border-radius: 8px` 控件（37）、22px 宽（44）、14×14 图标（57）、危险色 `#e11d48`（25/28） |

特化层规则：

- **白名单制**：只有附录 A 登记的特化项可以偏离官方；新增特化必须先登记并 review，不得顺手扩大。
- **优先引用官方 token**：特化层的颜色 / 字号 / 圆角能用 `--dsw-*` / `--dsh-*` 表达的一律用官方 token，自有 `--dshr-*` 只作 fallback 或官方缺失时的补充（现状已部分如此，如 `var(--dsw-alias-bg-base, var(--dshr-kimi-main-bg))`）。
- **不得绕过官方禁令**：官方禁止功能层颜色字面量；保留的 `#e11d48` 等字面量必须登记为特化例外，或映射到官方语义状态色。
- **与官方规则的冲突点必须登记**，已知包括：
  - 官方圆角尺度没有 14px（最近档 R12 / R16）；
  - 官方要求中性平面边框 0.5px 发丝线，SV-01 / SV-02 / SV-05 用 `1px`；
  - 官方要求高层级表面 `border: 0` + `--dsw-elevation-*`，SV-01 / SV-02 用 `border` + `box-shadow: none`；
  - 官方设置卡片用 `--dsw-radius-xl`（R20）+ `--dsw-alias-settings-card-stroke`，SV-05 用 14px + `--dshr-kimi-card-border`。
- **可开关**：特化层必须能整体关闭，以便与官方纯层做对照截图（V2）。
- **Native 与 WebView 必须应用同一特化层**，否则皮肤连续性（V5）不成立。
- 现有 `design/tokens.snapshot.json` 仍冻结 0.3 + Kimi 历史，**不要覆盖**；0.4 官方快照另建新文件（建议 `design/tokens.official-dsh-0.4.0-rc.1.snapshot.json`，保持与 `scripts/extract-design-tokens.mjs` 同类的确定性 `--check`），特化层登记表用本文档附录 A。

## 3. 「一致」的可测定义

一致拆成五层，每层都必须有可复核证据，不接受主观判断。

### 3.1 Token 层

- 唯一真源：官方 0.4 `packages/client/ui-theme/src/styles/` 派生的本仓库快照（§2.5 的新快照文件）。
- Native 必须通过**统一设计系统模块**（建议 `android/app/src/main/kotlin/top/d1studio/dshremote/designsystem/`）消费该快照；业务页面**禁止**硬编码 `Color(0x...)` 与视觉性 `sp` / `dp` 字面量。内容渲染内部确需的排版常量必须登记白名单。
- 必须覆盖：画布 / 表面 / 卡片 / 设置背景、文本主 / 次 / 弱、边框 / 分隔（含 0.5px 发丝线）、强调与状态色、圆角（含 superellipse 处理）、间距、字号 / 行高 / 字重、阴影与 elevation、菜单材质、动效时长与曲线、z 序、滚动条。
- 官方「缺失值不补、用最近语义 token」的规则同样适用于 Native：不得为了「好看」自造色阶。

### 3.2 组件层

必须存在且形态与官方 `ui-*` 组件一致：顶栏与 tabs、左侧栏（手机抽屉 / 平板左栏）、会话行与工作区 header、消息与工具卡、代码块 / 表格 / diff、Composer（输入卡、工具栏、发送 / 停止）、按钮体系、设置行与设置卡片、菜单 / 浮层 / listbox、toast、空态 / 错误态 / 离线缓存态、服务器选择器、加载页。

其中**平板主卡 / 右侧栏圆角矩形框、类 Kimi 设置与服务器选择器按特化层验收**（§2.5、附录 A），其余按官方层验收；两者冲突时以特化层为准，但冲突点必须已登记。

### 3.3 布局几何层

- 关键元素位置 / 尺寸误差目标 **0**，容差不超过既定 **1px** 门禁。
- 发丝线按官方规则落到整物理像素（0.5px → 1 设备像素），不得用 1dp 冒充。
- 安全区与 IME 让位语义与基线一致；命中区域不小于基线。

### 3.4 状态与交互层

pressed / selected / disabled / focus（焦点环 2px 与官方颜色）/ 危险确认、返回顺序、滚动与回到底部、文本选择、TalkBack、字号缩放、减弱动效、IME 只由原生平移。官方「无 hover 时操作仍可见或可访问」的要求同样适用。

### 3.5 皮肤连续性

- **同一个 App 内只能有一套视觉语言**：Native 页面与 WebView 兼容岛（插件设置、终端、Office）来回切换不得出现皮肤跳变。
- WebView 回退入口必须按基线样式呈现，不得是工程按钮。
- 调试与诊断信息默认不显示；确需诊断入口必须走显式 debug 开关，且 release 不包含。

## 4. 现状差距（证据）

### 4.1 与版本无关的差距（对 0.3 / 0.4 同样成立）

| 项 | 现状 | 证据 |
|---|---|---|
| token 消费 | 无；硬编码 `NativePalette` | `NativeSessionsScreen.kt:74-100` |
| 视觉常量规模 | 33 个文件、22 处 `Color(0x…)`、156 处 `fontSize=`、295 处 dp 字面量（含布局间距） | `nativeui/` 全目录统计 |
| 按钮体系 | 统一 accent 实心按钮，min 44dp / 圆角 12dp / 13sp SemiBold | `NativeSessionsScreen.kt:748-773` |
| 圆角档位 | 自由使用 8 / 10 / 12 / 14 / 16dp，未使用官方 `--dsw-radius-xs/sm/md/lg/xl/panel` 档位，也无 superellipse 处理 | `NativeSessionsScreen.kt:306,327,392,463,495,597,660,682,708,757,1000,1129,1239,1302` |
| 调试 chrome | 状态行 `NATIVE v1 • READY • …`；`Back to WebView` / `Settings` / `New` / `WebView` / `Files` / `Open WebView` / `Open Host settings in WebView` 等工程按钮 | `NativeSessionsScreen.kt:209,246,255,258,283,852,855`；`NativeSettingsScreen.kt:111,128`；`NativeHostSettingsScreen.kt:95` |
| 玻璃 | Native 页面未接入 `GlassSurface`（仅 `glass-core` 与独立 Demo） | `android/GLASS-SPIKE.md` |
| 视觉证据口径 | 补充矩阵自述 `not the frozen DSH 0.3.0-rc.2 official visual baseline` | `scratch/native-p0-visual/native-visual-report.json` |

### 4.2 与 0.3 Kimi 基线的历史对照（**不再作为目标值**）

| 项 | 0.3 Kimi 基线（历史） | 当前 Native |
|---|---|---|
| 强调色 | `#1b66ff`（`--dshr-kimi-accent`） | light `#0284C7` / dark `#7DD3FC`（`:96,82`） |
| 文本主色 | `#1b1b1f` / `#f5f5f7` | `#18181B` / `#F4F4F5`（`:93,79`） |
| 次级文本 | `#6e6e73` / `#a1a1a6` | `#71717A` / `#A1A1AA`（`:94,80`） |
| 表面 | `#ffffff` / `#1f1f23` | light 恰好相同；dark `#232326`（`:91,77`） |
| 危险色 | `#e11d48` | `#B91C1C` / `#FCA5A5`（`:99,85`） |
| 画布 | `#f3f4f6` / `#1c1c1f` | 数值相同（巧合，非 token 消费）（`:90,76`） |
| 边框 | `rgba(0,0,0,0.08)` / `rgba(255,255,255,0.10)` | `0x14000000`（≈0.08）/ `0x1AFFFFFF`（≈0.10），非 token 消费（`:95,81`） |

### 4.3 与官方 0.4 的差距（2026-12-28 V1 已量化）

依据 `design/tokens.official-dsh-0.4.0-rc.1.snapshot.json`（pin tag `dsh-v0.4.0-rc.1` / commit `a27af8b2726eccfcbdbffc1c79b5100248bb81bc`，共 **470 tokens / 155 aliases**，与已发布 `@deepseek-ai/dsh-client-ui-theme@0.4.0-rc.1/lib/client.js` 交叉复核 **43/43 通过，0 mismatch，0 missing**；详表见 `scratch/native-visual-alignment-20261228/v1-gap-report.md`）：

| 角色 | 迁移前 Native (Light / Dark) | 历史 0.3 Kimi (Light / Dark) | 官方 0.4.0-rc.1 Token | 官方 0.4.0-rc.1 (Light / Dark) |
|---|---|---|---|---|
| `canvas` | `#f3f4f6` / `#1c1c1f` | `#f3f4f6` / `#1c1c1f` | `--dsw-specific-sidebar-fill` / `--dsw-alias-bg-base` | `#f9fafb` / `#151517` |
| `surface` | `#ffffff` / `#232326` | `#ffffff` / `#1f1f23` | `--dsw-alias-bg-base` / `--dsw-alias-bg-layer-1` | `#ffffff` / `#232324` |
| `surfaceRaised` | `#f9fafb` / `#2b2b2f` | `#ffffff` / `#2d2d32` | `--dsw-alias-card-fill` / `--dsw-alias-bg-layer-2` | `#fafafa` / `#2c2c2e` |
| `foreground` | `#18181b` / `#f4f4f5` | `#1b1b1f` / `#f5f5f7` | `--dsw-alias-label-primary` | `#0f1115` / `#f9fafb` |
| `secondary` | `#71717a` / `#a1a1aa` | `#6e6e73` / `#a1a1a6` | `--dsw-alias-label-secondary` | `#61666b` / `#cfd3d6` |
| `border` | `rgba(0,0,0,0.08)` / `rgba(255,255,255,0.10)` | `rgba(0,0,0,0.08)` / `rgba(255,255,255,0.10)` | `--dsw-alias-border-l3` | `rgba(0, 0, 0, 0.12)` / `rgba(255, 255, 255, 0.16)` |
| `accent` | `#0284c7` / `#7dd3fc` | `#1b66ff` / `#1b66ff` | `--dsw-alias-state-business-primary` | `#4176e6` / `#7aaaff` |
| `accentForeground` | `#ffffff` / `#0b1220` | `#ffffff` / `#ffffff` | `--dsw-alias-label-primary-foreground` | `#ffffff` / `#0f1115` |
| `running` | `#16a34a` / `#4ade80` | `n/a` | `--dsw-alias-state-success-primary` | `#22c55e` / `#22c55e` |
| `error` | `#b91c1c` / `#fca5a5` | `#e11d48` / `#e11d48` | `--dsw-alias-state-error-primary` | `#ec1313` / `#f25a5a` |
| `errorSurface` | `#fef2f2` / `#3f2428` | `n/a` | `--dsw-alias-file-diff-deleted-bg` | `#fce6e2` / `#3c1f1b` |

- **色值与字面量迁移进展（2026-12-29）**：`designsystem/` 已扩充至 **62** 个官方 `0.4.0-rc.1` 语义 token 映射（含 `userBubbleBg`、`inputMajorBg`、`buttonInfoFill`、`diffAddedBg`、`switchThumb`、`codeBlockBannerBg` 等，交叉复核已发布 `lib/client.js` **62/62 通过，0 mismatch，0 missing**），并补齐 `DshSpacingScale`、`DshDimensions`、`DshShapes`、`DshTypographyScale`、`DshComponents.kt` 与 `DshTabletShellFrame`。全部 6 个 `nativeui/` 业务 UI 文件已迁移完毕并移除 `NativePalette`：
  - `Color(...)` / `Color.<Name>` 硬编码：**0**；
  - 非白名单 `RoundedCornerShape(*.dp)` / `fontSize = *.sp` / `*.dp`：**0 / 0 / 0**（`scripts/check-native-design-tokens.mjs --strict-literals` 已接入 `pnpm test:native-design-system`，棘轮基线全部锁死为 0；仅保留 `NativeTexView.kt`、`NativeTexMarkdownView.kt` 两个 TeX 内容渲染白名单文件）；
  - 调试 chrome 文案静态禁令（`NATIVE v1`、`HOST INBOX WRITES`、`READ ONLY CACHE`、`HOST-AUTHORIZED`、`Open Host settings in WebView`、`Native BFF ·`）：**0** 命中；
  - `debug` / `release` 均包含 `designsystem/` 与 `nativeui/`，且 `release` DEX 扫描调试 chrome = **0**；`debugSamePackage` 仍严格零污染（仅含 `NativeLaunchBridge` 中 1 个反射类名字符串字面量）。
- **发丝线公式已核实**（`ui-theme/src/client/styles.ts`）：`Math.max(1, Math.floor(0.5 * dpr)) / dpr`，已在 `DshHairline` 中实现（平板 DPR `2.2` 下落到 `1px / 0.4545dp`）。
- **主按钮与气泡语义已对齐**：主操作按钮使用官方品牌黑白 `--dsw-alias-button-primary-fill`（`#0f1115` / `#f9fafb`），发送按钮使用 `--dsw-alias-button-info-fill`（`#4176e6` / `#7aaaff`），用户气泡使用 R20 `--dsw-specific-bubble`（`#edf3fe` / `#2c2c2e`，最大宽 `70.2%`），Composer 使用 R28 `--dsw-specific-input-major` 与 32dp 正圆按钮，代码块/Diff 使用 R16 横幅与 3dp 增删竖条。

## 5. 验收门禁（Gate V）

证据统一落盘到 `scratch/native-visual-alignment-<date>/`。

| 门禁 | 内容 | 通过判据 |
|---|---|---|
| **V-1** 前置决策 | D1（保留特化层）、D2（`dshVersion` 跟进 `0.4.0-rc.1`）与 D3（`D3-01..D3-03` 等价实现登记）**均已结项** | `pnpm ver:bump --base 0.4.0-rc.1` 已更新至 `0.4.0-rc.1.1` / `versionCode 12060101`；`scripts/extract-design-tokens.mjs` 固定历史 `0.3.0-rc.2.3`/`0.3.0-rc.2` 以保护冻结快照；`android/android/` 已删除 |
| **V0** 设计系统接入（**已完成**） | `designsystem/` 消费 62 个官方 0.4 token 快照；`NativePalette` 已删除；`DshComponents.kt` 共享原语库落地；6 个业务 UI 文件全部迁完 | 快照在线/离线 `--check` 通过；`verify-bundle` 62/62 零 mismatch；`pnpm test:native-design-system`（`--strict-literals`）颜色/sp/dp/圆角/调试 chrome 全为 **0** |
| **V1** 官方源提取（**已完成**） | pin `dsh-v0.4.0-rc.1`（commit `a27af8b2…`）shallow clone 到 `scratch/official-dsh-0.4.0-rc.1`；提取 470 tokens / 155 aliases 生成 `design/tokens.official-dsh-0.4.0-rc.1.snapshot.json` 与 `DshOfficial04Tokens.kt`；与已发布 `lib/client.js` 复核 62/62 零 mismatch | 新快照入库并标注 tag/commit；在线与离线 `--check` 字节一致；不覆盖 `design/tokens.snapshot.json`；真机 0.4 WebView 渲染已于 V2 实测通过 |
| **V1.5** 特化层白名单与登记（**已完成**） | SV-01–SV-06 已落入附录 A；WebView 与 Native 整体开关（含 debug 专用 `MainActivity.EXTRA_SPECIALIZATION_ENABLED`）均已实现并通过单测与平板真机验证 | 登记表完整；`pnpm test:specialization-toggle` 4/4 通过；平板真机实测 ON/OFF 切换生效（WebView：`dshr-kimi` ↔ 纯 0.4 窄轨；Native：14dp 双框 ↔ 满幅发丝线 / SV-05 R14 680dp ↔ R20 720dp） |
| **V2** 成对基线截图（**平板已实测**） | 证据落盘 `scratch/native-visual-alignment-20261229/{v2-real04,v2-rich}/` 及 `scratch/native-full-verify-20261229/suite-d/`：真实隔离 `@deepseek-ai/dsh@0.4.0-rc.1` CLI Host + 本仓库 `GatewayServer`（深/浅 × 特化 ON/OFF + 横屏，12 张截图，fatal=0）、富内容隔离夹具，以及 Suite D 真实模型会话截图（`02`–`06`） | 0.4 Web UI 在 Android 17 WebView 中渲染与 SV-01/SV-06 叠加正常；早先无凭据隔离环境弹出的一次性「开始使用」引导框已通过 Suite D 真实 `commandcode/deepseek/deepseek-v4.1-flash` 会话补充验证 |
| **V3** 几何与文本 diff（**平板已实测**） | `scratch/native-visual-alignment-20261229/v3-geometry-diff-report.md`（扫描 33 份 XML，DPR `2.2`） | 调试 chrome 命中 = **0**；发丝线 `1px / 0.4545dp`；SV-05 设置卡实测 `648.2dp`（`680dp − 32dp`）、纯 0.4 `spec=off` 与详情页实测 `688.2dp`（`720dp − 32dp`）；3 处 `<30dp` 仅为视口底部裁切的最后一行 |
| **V4** 交互与可访问性（**平板全量实测通过**） | `scratch/native-full-verify-20261229/suite-a/report.json` + `suite-a-focus/report.json`（含早先 `v4-interaction-report.json`） | SV-03 左右双侧拖拽调宽（左栏 `634→771px`、右栏 `2381→2230px`）、侧栏折叠/展开、搜索过滤、返回顺序（右栏 Files→会话、Host/Appearance/Notifications 详情→Settings 根页→关闭）、`font_scale=1.3`、`animator_duration_scale=0`（SV-04）均通过；**真实小米软键盘 IME 抬起实测通过**（`show_ime_with_hard_keyboard=1`，Composer `y2: 3011→1876` 上移 `1135px`）；TalkBack 全流程朗读仍待人工复核 |
| **V5** 皮肤连续性（**平板 + Release DEX 已实测**） | `v5-continuity-report.json` + `suite-a/report.json` + `suite-b/report.json` + `suite-d/report.json` + 三变体 DEX 扫描 | `debugSamePackage` 零 Compose/Room/OkHttp/Glass/Haze 污染；`GlassDemo.kt` 迁出 `:glass-core` 至 `android/glass-spike/` 后，`release` DEX **`GlassDemoActivity=0`**、`NativeTunnelFixtureActivity=0`、调试 chrome = **0**；Native 与真实 0.4 WebView 双向切换 6 秒无弹回（含真实 STCP `frpc` 链路与 Suite D 3 轮真实模型同会话交接 `06-real-webview-handoff.png`） |
| **V6** 液态玻璃接入与 S13（**Kimi 级光学重做已真机复核**） | `scratch/native-full-verify-20261229/suite-c/report.json` + `scratch/native-1to1-audit-20261229/r4-*.png`（`G0` 默认 OFF，`G1`/`G2` 设置页可选） | `:glass-core` `GlassSurface` 已接入 `DshTopBar`（`0dp` 扁平无折射 + 底部羽化）、`Composer`（`R28`）、`DshTextField`（紧凑态悬浮 `R20` 胶囊）、`Menu`、`Settings`、`DshFloatingScrollToBottomButton` 与 `DshToast`。2026-12-29 光学重做：修复 `.glassBackdropSource(...)` 必须先于 `.background(...)` 的顺序（消除预乘发灰）、`GlassAgsSource` 改用解析圆角法线 `sdRoundBoxGrad` + 反预乘采样 `sampleUnpremul` + 凸面弯月形折射、`DshComponents` 采用严格外绘 `dshGlassOuterHalo`（`ClipOp.Difference` 零内渗阴影）与双层白色菲涅尔高光边、移除左侧栏整块 `0dp` 灰玻璃顶板并浮起 `R20` `搜索会话…`/`搜索插件…` 胶囊。Xiaomi Android 17 真机 `8.138.19.15` 高清截图复核浅色/深色 `G2`（`r4-01`/`r4-02`/`r4-02b`/`r4-03`/`r4-04`/`r4-05`/`r4-06b`）与 `G1` 设置页切换（`r4-06`）；历史 S13 `0px` 偏移与 S06 200-tick 优化基线（`282→142` 帧，`71` jank）保持不变 |

> **诚实口径**：V0/V1/V1.5/V6 与平板 Suites A+focus（23/23）、B（真实 STCP `frpc` 7/7）、C（S13 `0px` 漂移 + S06 200-tick 优化前后对照）、D（真实 `commandcode/deepseek/deepseek-v4.1-flash` + 工作区 `DSH 临时会话` 7/7）以及 2026-12-29 **Kotlin-first + 直连无 BFF + 逐级返回 + 官方 0.4 三栏缩放/二三级菜单真机验收**（`scratch/native-real-acceptance-20261229/`，`01`–`18`：桌面图标冷启动直连真实 `8.138.19.15` 315 会话、`tool-call` 富化工具卡、`■` 停止钮、左右拖拽调宽与中栏 `>=400dp` 保护、右栏扁平 `FileTree` 与全屏切换、模型二/三级下钻及实色菜单防透字、权限/宿主设置/通知/服务器编辑逐级返回、凭据掩码，以及 Gate 6 默认网关 `nativeApi.enabled=false` HTTP 404 + 真实模型 **4/4**，全部关键截图已肉眼复核）均已落地留证。仍如实保留的未完成/已观察项：正式发布签名包 `top.d1studio.dshremote` 未覆盖（`DSH_RELEASE=1` 延后）、显式 WebView 兼容视图 `04a` 打开了上次记忆会话且首次返回先收右栏、`通知` 页系统投递状态显示 `Allowed`、两个不同 `cwd` 末段均叫 `rune` 时分别独立分组；私有普通附件 `attachmentId` 上游 RPC 与 Android 13/16 / TalkBack 人工朗读按用户决定接受/延后。

### 5.0 永久验收红线（2026-12-29 补强，同步 `AGENTS.md`）

- **禁止任何绕行与冒充验收**：禁止仅凭隔离夹具、开启默认关闭的实验开关（如 `nativeApi.enabled=true`）、或用 `adb am start` 绕过桌面图标启动链路就宣称真机验收通过。
- **禁止静态脚本替代肉眼审稿**：`--strict-literals`、XML 坐标脚本、单测通过数都不能替代肉眼审稿；凡 UI 改动必须截取真机实际截图，与官方 `0.4.0-rc.1` 基线逐屏肉眼比对（布局、中文文案、矢量图标、空态、错误态、按钮显隐与交互）。
- **硬性完成门禁（4 条全部满足前，禁止宣称「做完了 / 全部验证通过」，只能如实汇报已完成阶段 + 未完成项清单）**：
  1. 从设备桌面图标冷启动直接进入 Kotlin 原生界面（零 WebView 启动）；
  2. 连接用户真实已配置服务器（含未开启实验 `nativeApi` BFF 的既有网关），正常加载会话列表、打开真实会话与实时消息流，无 404 死胡同；
  3. 在主界面按系统返回键退回桌面，再从桌面图标或最近任务重开，依然停留在 Kotlin 原生界面，绝不掉回 WebView；
  4. 全部关键真机截图经肉眼对照官方 `0.4.0-rc.1` 复核无工程原型硬伤（无重复报错卡、无空闲态常亮停止钮、无裸工程状态字、图标与中文文案完整）。

### 5.1 V2 的 0.4 Host 前置条件复核（2026-12-28）

原口径「D2 未决策前不得进入 V2（V2 需要真实 0.4 Host）」经复核后修正如下。

**已有证据**

- `contracts/v0/README.md` §3.1 / §3.6 与 `contracts/v0/golden/dsh-0.4.0-rc.1-*`（2026-12-27）：隔离临时 `DSH_HOME` 下的完整 `@deepseek-ai/dsh@0.4.0-rc.1` CLI Host（`--profile web`）已跑通只读与显式 `--allow-writes` 探针；并且已与本仓库 `GatewayServer` 组合验证（设备配对、同源 Origin 门、launch-token 会话、经网关 mux / `$events`、`session/create|list|follow|prompt|cancel` 均 verified）。
- `docs/kotlin-native-handoff-20261228.md` §2 记录「完整隔离 DSH 0.4 Host live 1/1」。

**`dshVersion` 不是运行时门禁**

- 全仓检索显示 `dshVersion`（现 `0.3.0-rc.2`）只被 `scripts/version.mjs`（版本记账与 `docs/versioning.md` 同步）、`scripts/extract-design-tokens.mjs`（快照元数据）与 `scripts/test-version.mjs` 使用；`packages/gateway/src/*` 与 `packages/gateway/assets/*` 无任何运行时版本门禁引用。

**结论**

- V2 可在**不改 `dshVersion`** 的前提下，用「临时隔离 0.4 Host + 本仓库网关」采集 WebView 基线；**D2 不再作为 V2 的硬阻塞**。
- **仍需实测确认（不得跳过）**：上述证据是**协议探针**，不等于已具备 0.4 WebView 截图基线——官方 0.4 web UI 在 WebView 中加载并叠加特化层能否正常渲染必须实测；真实模型回合仍为 `MISSING_CREDENTIAL`，V2 fixture 必须使用可复现的固定内容，不得依赖真实模型输出。
- **D2 已决策并落地（2026-12-29）**：经 `pnpm ver:bump --base 0.4.0-rc.1` 更新为 `0.4.0-rc.1.1` / `versionCode 12060101`；`scripts/extract-design-tokens.mjs` 固定历史 `0.3.0-rc.2.3`/`0.3.0-rc.2` 以保留 `design/tokens.snapshot.json` 不变。

## 6. 允许的偏差（必须登记）

- **文本光栅差异**：WebView 与 Compose 字体渲染不同，不做逐像素 diff；以字号 / 字重 / 行高 / 颜色 / 对齐一致为准。
- **系统控件**：SAF 选择器、系统分享、系统通知、权限弹窗使用系统样式。
- **原生增强**：液态玻璃等只在 ON 模式，且不改变几何。
- **官方 Web 特性在 Compose 无直接等价**，必须逐条给等价实现或登记偏差，不得静默近似：
  - superellipse 圆角（`corner-shape: superellipse(1.5)`，正圆/胶囊需 `round`）；
  - 0.5px 发丝线与 `--dsh-hairline-width` 的物理像素取整；
  - 菜单 `backdrop-filter` 模糊与 `--dsw-menu-surface-fill` 材质；
  - `light-dark()` 主题分支、`@property` 可继承色、`anchor()` 定位；
  - CSS Modules 组件样式结构（Compose 用等价组件分层即可）。
- **保留的本仓库特化项（SV-01–SV-06）**：属**有意偏差**，已登记在附录 A。保留不等于可以扩散：新增特化必须先登记并 review；特化层内仍须优先使用官方 token，且不得违反官方「功能层禁止颜色字面量」（`#e11d48` 需登记为特化例外或映射到官方语义状态色）。
- 任何偏差必须登记在附录 A 并 review；**未登记的差异一律按缺陷处理**。

## 7. 工作量与顺序（粗估）

| 顺序 | 工作包 | 粗估（人周） |
|---|---|---|
| W1 | 官方源提取与新快照（V1）+ 设计系统模块与 token 映射（V0） | 2–4 |
| W2 | 组件级重写：顶栏 / 侧栏 / 会话行 / 消息与工具卡 / Composer / 按钮体系 / 菜单浮层 / 设置行 | 4–8 |
| W3 | 页面级对齐：列表、聊天、Composer、审批 / 追问、设置、Host 设置、文件、连接与恢复 | 4–8 |
| W4 | 去调试 chrome、WebView 回退入口基线化、皮肤连续性（V5） | 1–2 |
| W5 | 成对截图、diff 工具、报告与回归（V2–V4） | 2–3 |
| W6 | 玻璃接入（V6，可选） | 2–4 |

合计：**不含玻璃约 13–25 人周；含玻璃约 15–29 人周**。

- V1 成本比原方案低（可直接读官方源码，不必只靠真机实测）。
- 保留特化层**不减少**工作量（Native 仍需自行实现平板卡片框与类 Kimi 设置结构），但避免推翻官方对齐成果；特化层登记与整体开关约 +0.5–1 人周，已含在 W1 / W2 粗估内。
- **V1 后重估（2026-12-28）**：官方 0.4 主题体系高度声明式（470 tokens / 0 运行时色阶计算），且 `nativeui/` 仅 8 个 `@Composable` 文件、全部 22 处 `Color(` 集中在 `NativePalette`，**V1/V1.5/V0 底座已落地**。重估剩余工作量：W2 组件体系重写 **3–6 人周**、W3 页面对齐 **3–6 人周**（`NativeSessionsScreen.kt` 占 56KB 为大头）、W4 去调试 chrome **1–2 人周**、W5 成对截图 diff **2–3 人周**——不含玻璃合计约 **10–18 人周**（原下限 13–25 人周）；仍须在 V2 首次 0.4 WebView 成对截图后二次校准。
- 该工作量**不包含**在 `docs/kotlin-native-handoff-20261228.md` 原有 20–25% 剩余估算内。

## 8. 风险与停止条件

| 风险 | 处理 |
|---|---|
| 官方 developer preview 漂移 | 必须 pin `dsh-v0.4.0-rc.1` / `a27af8b2…`；升级目标版本要重新提取 token 并重拍矩阵，禁止混用 |
| Node 版本不足（官方要求 `^24.22.3 \|\| >=26.13.1`，本机 `24.18.0`） | 优先只读源码；确需构建官方包先升级 Node |
| 官方仓库体积大（约 533 MB / 32,926 commits） | 只做 `--depth 1 --branch` 浅克隆到 `scratch/` 或临时目录，不入库 |
| Kimi 覆盖与官方界面冲突 | D1 已决策（保留特化层，白名单 SV-01–SV-06，见 §2.5 与附录 A）；特化层必须可整体开关，不得同时保留两套皮肤，新增特化必须先登记并 review |
| 仓库 `dshVersion` 与视觉目标一致 | 已结项（2026-12-29）：经 `pnpm ver:bump --base 0.4.0-rc.1` 跟进至 `0.4.0-rc.1.1`（`versionCode 12060101`）；`extract-design-tokens.mjs` 锁定历史 `0.3.0-rc.2` 元数据以保护旧快照 |
| 官方 Web 特性无 Compose 等价 | 逐条等价实现或登记偏差（§6），不得静默近似 |
| 「逐像素一致」不可达 | 以 §3 的 token / 几何 / 交互一致为准；若坚持像素级，必须先定义字体与光栅容差 |
| 兼容岛边界 | 2026-12-29 升级：右栏 `终端`（方案 B 纯 Kotlin `NativeAnsiTerminalBuffer` + `DshInteractiveTerminalViewport` + `terminal/attach`）、右栏真·远程 `浏览器`（网关 Headless Chromium CDP `/__dshr_browser__/ws` + `DshRemoteBrowserViewport`，零本地 WebView）、双栏 `插件` 工作台（含纯 API Key `dsh-meter` Sub2API / New API 自建网关识别与输入框底部额度浮层）与 `自动化任务`（`schedule/catalog`）已原生驻留 `NativeSessionsActivity`，不再跳转至 `MainActivity` WebView；Office 等高级兼容场景仍可经显式入口回退 WebView |

## 9. 待决策

| 编号 | 决策 | 默认口径 | 影响 |
|---|---|---|---|
| **D1** | 本仓库 Kimi 覆盖层如何处置 | **已决策（2026-12-28）：保留特化项**——平板中间主卡与右侧栏各自圆角矩形框、类 Kimi 设置、服务器选择器等，白名单见 §2.5 与附录 A；其余视觉以官方 0.4 为准 | WebView 路径外观保持不变；特化层需可开关并登记与官方的冲突点 |
| **D2** | 仓库 `package.json` 的 `dshVersion` 是否跟进 `0.4.0-rc.1` | **已决策并落地（2026-12-29）**：通过 `pnpm ver:bump --base 0.4.0-rc.1` 升级为 `0.4.0-rc.1.1`（`versionCode 12060101`），历史 `design/tokens.snapshot.json` 保持冻结不变 | 版本记账（`scripts/version.mjs`、`docs/versioning.md`）与 `package.json` 已同步 |
| **D3** | superellipse / 0.5px 发丝线 / 菜单模糊等是否允许「等价实现 + 登记偏差」 | **已决策（2026-12-29，用户确认接受）**：允许并登记为附录 A 的 `D3-01..D3-03` | 视觉保真度上限已登记留证 |

## 10. 与既有文档的关系

- `design/README.md`：原 0.3 + Kimi 冻结基线与 S01–S13 矩阵；§1 已记录对齐目标变更，§6 为 Native 硬性要求。
- `docs/kotlin-native-rewrite-plan.md` §3.3：一致性验收定义；本文件是它的可执行门禁，并作为 Phase 2.5 插入路线。
- `docs/kotlin-native-handoff-20261228.md`：把视觉对齐列入 P0 未完成并修正完成度口径。
- `docs/kotlin-native-p0-status.md`：Gate 0 矩阵新增「Native 视觉与基线一致」行。
- `contracts/v0/README.md` 与 `contracts/v0/golden/`：0.3.0-rc.2 / 0.4.0-rc.1 协议事实与隔离探针 golden；V2 的 0.4 Host 可行性依据见 §5.1。
- `docs/kotlin-native-onboarding.md`：接手开发必读清单（必读顺序、代码入口地图、验证命令、红线、工作区状态、已知坑与阻塞）。

## 附录 A：允许偏差登记表

保留的本仓库特化项（相对官方 0.4 的有意偏差）。**未登记的差异一律按缺陷处理；新增特化必须先登记并 review。**

| 编号 | 表面 | 偏差（相对官方 0.4） | 来源行号 / 整体开关 | 理由 | 替代验收 | 状态 |
|---|---|---|---|---|---|---|
| SV-01 | 平板中间主卡 | 14px 圆角 + `1px solid var(--dshr-card-frame-border)` + `box-shadow: none`（官方：无 14px 档；中性边框 0.5px 发丝线 `max(1,floor(0.5*dpr))/dpr`；高层级表面 `border: 0` + `--dsw-elevation-*`） | `mobile-web.js:6412–6424`；开关：`__DSHR_MOBILE__.specialization` / `EXTRA_SPECIALIZATION_ENABLED` | 用户确认保留：中间主卡独立圆角矩形框 | 与 WebView 同规则几何一致；明暗两套主题截图；关闭特化层时 `DshSpecializationTokens.tabletFrameEnabled=false` 且呈现官方纯层 | 已细化并接入开关 |
| SV-02 | 平板右侧栏 push | 同 SV-01 的圆角/边框；另有 8px inset 让位、dock `transform 220ms cubic-bezier(0.22, 1, 0.36, 1)` | `mobile-web.js:6431–6457`；同 SV-01 开关 | 用户确认保留：右侧栏独立圆角矩形框 | 打开 / 关闭 / 拖动调宽的几何与动效一致；减弱动效下无过渡 | 已细化并接入开关 |
| SV-03 | 平板拖拽调宽手柄 | 22–24px 命中热区、`z-index: 25`、`touch-action: none`（官方：8px 窄条） | `mobile-web.js:6471–6486`；同 SV-01 开关 | 触摸调宽可用性 | 命中区不小于基线；不误触 | 已细化并接入开关 |
| SV-04 | 平板动效 | `prefers-reduced-motion: reduce` 下关闭 dock 过渡与入场动画 | `mobile-web.js:6466–6470`；同 SV-01 开关 | 无障碍 | 减弱动效逐项通过 | 已细化并接入开关 |
| SV-05 | 设置页 | 类 Kimi 全屏结构与数值：顶栏 `inset-top + 64px`、卡片 14px、`max-width` 680 / 720px、行高 52px、字号 14.5px、危险色 `#e11d48`（官方：设置卡片 `--dsw-radius-xl` R20 + `0.5px solid --dsw-alias-settings-card-stroke`；官方错误色 `--dsw-alias-state-error-primary` 为 `#ec1313` / `#f25a5a`） | `mobile-web.js:6701–6822`；同 SV-01 开关 | 用户确认保留：设置采用类 Kimi 方式 | 结构与返回层级一致；关闭特化层时回退 R20；Native 侧危险色优先消费 `--dsw-alias-state-error-primary`，WebView 侧 `#e11d48` 登记为特化例外 | 已细化并接入开关 |
| SV-06 | 服务器选择器（Kimi nav） | 紧凑态 / 全宽态与数值：14px 字号、8px 间距、32px + R8 控件、22px 宽、14×14 图标、危险色 `#e11d48`（官方错误色 `#ec1313` / `#f25a5a`） | `server_picker.js:14–58`；联动 `data-dshr-specialization="off"` 与 `setSpecializationEnabled()` | 现有 Kimi nav 体验 | 紧凑态与全宽态几何一致；关闭特化层时隐藏选择器并禁用 `#dshr-server-picker-style` | 已细化并接入开关 |
| D3-01 | 通用圆角曲线 | Compose 使用标准 `RoundedCornerShape` 圆弧等价替代 CSS `corner-shape: superellipse(1.5)`（正圆/胶囊仍使用 `CircleShape`） | `DshTheme.kt` `DshShapes` | Compose 1.11.4 无内置 CSS superellipse 属性 | 档位严格对齐官方 R4/R8/R12/R16/R20/R28，正圆/胶囊独立使用 `CircleShape` | 等价实现已登记 |
| D3-02 | 发丝线 | `DshHairline.widthDp(density)` 使用 `max(1, floor(0.5 * density)) / density`（平板 DPR `2.2` 下 `1px / 0.4545dp`） | `DshTheme.kt` `DshHairline` | 精确对齐官方 `ui-theme/src/client/styles.ts` | 单测覆盖 DPR `1.0`–`4.0` 与 `2.2` | 已对齐 |
| D3-03 | 菜单背景模糊 | `DshSurfaceCard(Menu)` 使用官方半透明 `--dsw-menu-surface-fill` + 对应 `menuStroke`（light `border-l1` / dark `border-l3`），默认 G0 模式不叠加 `backdrop-filter` 模糊 | `DshComponents.kt` `DshSurfaceCardVariant.Menu` | 模糊依赖可选 V6 液态玻璃（`:glass-core`） | 保持材质透明度与描边语义一致；模糊留待 V6 | 等价实现已登记 |

整体开关契约：
- **WebView**：启动参数 `window.__DSHR_MOBILE__.specialization === false` 或运行期 `window.__dshRemoteAndroidMobile.setSpecializationEnabled(false)`，即设置 `html[data-dshr-specialization="off"]`、摘除 `html.dshr-kimi` 及 Kimi 注入 DOM/属性、禁用 `style[data-dshr-kimi-css]` 与 `#dshr-android-session`，并联动 `server_picker.js` 禁用 `#dshr-server-picker-style` 与隐藏入口；传 `true` 可逆恢复。
- **Native**：Intent extra `native_specialization_enabled`（默认 `true`，经 `NativeConnectionIntentResolver.copyFixtureExtras` 透传到详情/设置页），注入 `DshTheme(specializationEnabled = ...)` -> `LocalDshSpecialization`。

## 附录 B：验证命令

```powershell
# 官方源（pin tag，浅克隆，不入库）
git clone --depth 1 --branch dsh-v0.4.0-rc.1 https://github.com/deepseek-ai/deepseek-harness scratch/official-dsh-0.4.0-rc.1
git -C scratch/official-dsh-0.4.0-rc.1 rev-parse HEAD   # 期望 a27af8b2726eccfcbdbffc1c79b5100248bb81bc

# 现有 0.3 + Kimi 快照的确定性与字节一致性（历史基线，保持不动）
node scripts/extract-design-tokens.mjs --check
pnpm test:design-tokens

# V1：官方 0.4.0-rc.1 快照与 Kotlin 常量同步检查（在线/离线均支持）
pnpm test:design-tokens:04
node scripts/extract-official-04-tokens.mjs --check --offline

# V0：扫描 nativeui 硬编码颜色字面量（零容忍）、校验 Kotlin 同步与 sp/dp 债务棘轮
pnpm test:native-design-system
node scripts/check-native-design-tokens.mjs --strict-literals   # W2/W3 清零后启用

# V1.5：特化层 SV-01–SV-06 整体开关回归测试
pnpm test:specialization-toggle
```
