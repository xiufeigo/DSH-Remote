# 版本与发布规范

DSH-Remote 的版本号由两部分拼成：

```
<deepseek-harness 基线版本>.<发版号>
└────── 跟随上游 ──────┘ └─ 自己维护 ─┘
```

## 规则

1. **基线**跟随 [deepseek-harness（DSH Desktop）](https://github.com/deepseek-ai)。
   支持 `M.m.p`、`M.m.p-alpha.N`、`M.m.p-beta.N`、`M.m.p-rc.N`。同一 `M.m.p`
   下按 `alpha` < `beta` < `rc` < 正式版排序，同阶段按 `N` 数值排序。
2. **发版号**从 `.1` 开始，每次发新版都加 1。上游切换到更高基线时，
   用 `pnpm ver:bump --base <新基线>` 把发版号重置为 `.1`。
3. 每个数字段都必须小于 100，不能有前导零。`M`、`m`、`p`、`N` 可以为 0，
   发版号为 `1..99`。到 `.99` 后需要更新的上游基线，脚本会拒绝进位到 `.100`。
   未列出的预发布格式（如 `rc2` 或 `preview.1`）没有编码，脚本会拒绝。
4. Git tag 固定为 `v<完整版本号>`，例如 `v0.2.2-rc.1.4`。

## 单一来源

根 [`package.json`](../package.json) 是唯一权威：

| 位置 | 内容 | 维护方式 |
|---|---|---|
| 根 `package.json` → `version` | 完整版本号（权威来源） | 只能通过 `scripts/version.mjs` 修改 |
| 根 `package.json` → `dshVersion` | harness 基线版本 | 同上 |
| `packages/gateway/package.json`、`packages/plugin/package.json` → `version` | 与根同步的副本 | 由脚本自动写，不要手改 |
| `android/app/src/main/AndroidManifest.xml` | **不再写死**版本 | APK 打包时注入 |
| APK `versionName` / `versionCode` | 来自根 package.json | `android/build.ps1` 调用 `version.mjs check` |
| 根 `package.json` → `config.frpVersion` | frp 版本单一来源（OPS-05） | 安装脚本/Dockerfile 从该字段读取 |
| 本文档「当前状态」表 | 版本快照 | `version.mjs bump` 自动同步（OPS-07） |

### versionCode 推导

[`scripts/version.mjs`](../scripts/version.mjs) 统一推导 APK 版本。`next` 和 `bump` 在写文件前检查三个
`package.json` 是否一致，并要求候选版本的**版本顺序和 versionCode 都严格高于当前版本及历史标签**。
这样，即使把新编码套在旧基线上算出更大的整数，也不能回退到旧基线。

每个 `M.m.p` 有 301 个阶段。正式版排在 `rc.99` 之后，下一补丁的 `alpha.0` 又高于正式版。

```text
core  = (M × 100 + m) × 100 + p
stage = N (alpha) / 100 + N (beta) / 200 + N (rc) / 300 (正式版)
顺序值 = (core × 301 + stage) × 100 + 发版号
```

默认用顺序值作为 `versionCode`，且必须小于 `2,100,000,000`。因此各段合规时也可能达到总上限。
为兼容已发布 APK，`0.2.2` 及更早的 RC 沿用 `(core × 100 + N) × 100 + 发版号`，
最早的 `0.1.1-rc.2.5` 沿用清单中的 `31`。新旧编码切换时允许跳号。

| 版本名 | versionCode |
|---|---:|
| `0.2.2-rc.1.4` | 2020104 |
| `0.2.2-rc.1.5` | 2020105 |
| `0.2.2-rc.99.99` | 2029999 |
| `0.2.2.1` | 6110201 |
| `0.2.3-alpha.0.1` | 6110301 |

历史检查覆盖本地所有分支可见的 `v[0-9]*` 标签。脚本把这些标签视为发布记录，
遇到无法解析的版本会报错。发版前请用 `git fetch --tags` 补齐标签。源码包或浅克隆
缺少标签时，仍以迁移时已发布的 `0.2.2-rc.1.4` 为下限，但无法发现本机缺少的后续标签。
`check` 允许重建最高版本，`bump` 和 `next` 均拒绝复用已有的发版号。

## 日常操作

```powershell
pnpm ver                           # 显示当前版本、基线、发版号、versionCode
pnpm ver:next                      # 只预览，执行与 bump 相同的校验
pnpm ver:next --base 0.2.2         # 预览从 RC 切换到正式版
pnpm ver:bump                      # 递增并同步三个 package.json 和文末快照
pnpm ver:bump --base 0.2.2         # 上游发布 0.2.2 正式版后，切换基线
node scripts/version.mjs check     # 构建前校验并输出 {version, versionCode} JSON
node --test scripts/test-version.mjs  # 在独立临时目录运行版本回归测试
```

## 发布流程（runbook）

```powershell
git fetch --tags
pnpm ver:bump
$tagName = "v$(node -p "require('./package.json').version")"
node scripts/version.mjs check --tag $tagName
git add package.json packages/gateway/package.json packages/plugin/package.json docs/versioning.md
git commit -m "release: $tagName"
git tag $tagName
git push && git push origin $tagName
```

推送 tag 触发 [release.yml](../.github/workflows/release.yml)。工作流拉取完整标签，
在准备签名之前运行 `check --tag`，额外校验 tag 必须等于 `v` 加根 `package.json` 版本。
[`android/build.ps1`](../android/build.ps1) 也在准备构建目录之前运行 `check`，将同一份
`version` 和 `versionCode` 注入 APK。同一标签发布 `dsh-remote-<版本号>.apk` 和
`dsh-remote-plugin-<版本号>.zip`，文件名均不含 `v` 前缀。

桌面包由 `scripts/package-plugin.ps1` 从已提交的 `HEAD` 生成，包含插件、网关和锁定版本的运行依赖。
本地复核可运行 `pwsh -File scripts/package-plugin.ps1 -OutputDir scratch/plugin-release`，使用新的输出目录。
安装步骤见[插件安装说明](plugin-install.md)。

> **发布签名（CI-01）**：为保证跨版本 APK 签名一致（可覆盖升级，无需卸载重装），
> CI 从仓库 Secrets 解码固定 keystore 到 `~/.android/dsh-remote.jks`，并以
> `DSH_RELEASE=1` + `DSH_KEYSTORE_PASS` + `DSH_KEY_ALIAS` 调 `android/build.ps1`。
> 仓库管理员需配置 `RELEASE_KEYSTORE_B64` / `RELEASE_KEYSTORE_PASS` /
> `RELEASE_KEY_ALIAS` 三个 Secret；未配置时（fork、无 Secret 的手动触发）
> CI 跳过发布签名构建并给出提示。

> 忘记 bump 就打 tag？CI 会拦下；此时删掉本地/远端 tag，bump 后重打即可：
> `git tag -d vX.Y.Z && git push origin :refs/tags/vX.Y.Z`

## 当前状态

| 项 | 值 |
|---|---|
| deepseek-harness 基线 | `0.3.0-rc.2` |
| 当前已发布版本 | `0.3.0-rc.2.3`（tag `v0.3.0-rc.2.3`） |
| 另一条线已发布版本 | `0.1.5-rc.1.5`（tag `v0.1.5-rc.1.5`）—— 由并行的性能/省电线发布，基线 `0.1.5-rc.1`，其性能与省电改动已于本轮并入本基线 |
| 下一次发布 | `0.3.0-rc.2.4` |

> 本表以根 `package.json` 为准。`version.mjs bump` 自动更新「deepseek-harness 基线」、
> 「当前已发布版本」和「下一次发布」三行（OPS-07）。请保留这三个行标签，以便自动同步。
> 「当前已发布版本」会在 bump 时预填，实际发布情况以 GitHub Release 为准。
