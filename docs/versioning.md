# 版本与发布规范

DSH-Remote 自 `2026.1231.1` 起采用**合法 semver 的按年、月日与当日发布次数**版本号格式：

```
{YYYY}.{月日}.{发布次数}
└年┘ └月日┘ └─ 1..99 ─┘
```

月日不带前导零：1–9 月写成 3 位（`101` = 1 月 1 日，`110` = 1 月 10 日），10–12 月写成 4 位（`1001`、`1231`）。例如：`2026.1230.1`、`2026.1231.1`、`2027.101.1`。`2027.0101.1` 带前导零，通不过 npm/pnpm 的 `semver.valid()`，不能使用。

此前曾使用二段式 `{YYYYMMDD}.{发布次数}`（如 `20261230.1`、`20261231.1`），该格式不是合法 semver，DSH 插件管理器 `pnpm add` 会报 `Invalid version`。更早版本为 `<harness基线>.<发版号>`，如 `0.4.0-rc.1.1`。

## 规则

1. **年**：四位公历年（默认取 `Asia/Shanghai` 当天），范围为 `2026..4099`。
2. **月日**：不带前导零的月日。1–9 月为 `MDD`，10–12 月为 `MMDD`。脚本严格校验合法日历日期（拒绝非闰年 `229`、`230`、`1301`、`1200` 等无效日期），并拒绝 `0101` 这类带前导零的写法。
3. **发布次数**：同一天从 `.1` 开始递增，最多到 `.99`，不带前导零（拒绝 `.0`、`.01`、`.100`）；跨到新的一天后自动重置为 `.1`。
4. **Upstream 基线解耦**：根 `package.json` 的 `dshVersion` 字段仅记录当前适配的 `deepseek-harness` 上游基线（例如 `0.4.1-alpha.1`），可通过 `--dsh <基线>` 显式更新，不再绑定版本号前缀。
5. **Git tag**：固定为 `v<完整版本号>`，例如 `v2026.1231.1`。
6. **历史兼容**：`scripts/version.mjs` 仍可解析二段式 `YYYYMMDD.N` 与迁移前的 `0.x.y[-alpha.N|-beta.N|-rc.N].R` 历史标签，确保 `checkHistory()` 持续拦截降级或撞号。同一天同一发布次数的二段式与三段式视为同一逻辑版本，因此已发布的 `20261231.1` 可对齐为 `2026.1231.1` 后重建校验。`next` / `bump` 仅允许生成 `{YYYY}.{月日}.{发布次数}` 新格式。

## 单一来源

根 [`package.json`](../package.json) 是唯一权威：

| 位置 | 内容 | 维护方式 |
|---|---|---|
| 根 `package.json` → `version` | 完整版本号（权威来源） | 只能通过 `scripts/version.mjs` 修改 |
| 根 `package.json` → `dshVersion` | 适配的 harness 上游基线元数据 | 通过 `--dsh` 同步更新 |
| `packages/gateway/package.json`、`packages/plugin/package.json` → `version` | 与根同步的副本 | 由脚本自动写，不要手改 |
| `android/app/src/main/AndroidManifest.xml` | **不再写死**版本 | APK 打包时注入 |
| APK `versionName` / `versionCode` | 来自根 `package.json` | `android/build.ps1` / `build.gradle.kts` 调用 `version.mjs check` |
| 根 `package.json` → `config.frpVersion` | frp 版本单一来源（OPS-05） | 安装脚本/Dockerfile 从该字段读取 |
| 本文档「当前状态」表 | 版本快照 | `version.mjs bump` 自动同步（OPS-07） |

### versionCode 推导

日期版本（二段式 `era = 1` 与三段式 `era = 2`）共用 `YYMMDDNN` 推导 Android 32 位整数 `versionCode`。`versionName` 跟随完整版本号；`versionCode` 只由日期和当日发布次数决定，格式改名不改变同一逻辑版本的整数编码：

```text
versionCode = (YYYY - 2000) × 1,000,000 + MM × 10,000 + DD × 100 + 发布次数
order       = 1,000,000,000 + versionCode
```

- 严格小于 Android 上限 `2,100,000,000`（可使用至 `4099` 年）。
- 严格高于所有历史 `0.x` APK 的 `versionCode`，保证真机可直接覆盖升级（`adb install -r` 无需卸载）。
- `2026.1231.1` 与原 `20261231.1` 的 `versionCode` 同为 `26123101`，已安装该整数版本的设备可用相同 `versionCode` 重装对齐后的包。

| 版本名 | versionCode | 说明 |
|---|---:|---|
| `0.1.1-rc.2.5` | 31 | 历史 Manifest 固定值 |
| `0.2.2-rc.1.4` | 2020104 | 历史 RC 编码 |
| `0.4.0-rc.1.1` | 12060101 | 迁移前最后一个旧格式版本 |
| `20261230.1` | 26123001 | 二段式日期格式首发 |
| `20261230.2` | 26123002 | 同日第二次发布 |
| `20261231.1` | 26123101 | 二段式次日首次发布 |
| `2026.1231.1` | 26123101 | 三段式 semver，与 `20261231.1` 同一逻辑版本 |

历史检查覆盖本地所有分支可见的 `v[0-9]*` 标签。发版前请先执行 `git fetch --tags` 补齐标签。
`check` 允许重建当前最高版本，`bump` 和 `next` 均拒绝复用已有版本号或回退日期。

## 日常操作

```powershell
pnpm ver                                       # 显示当前版本、日期、发布次数、versionCode 与基线
pnpm ver:next                                  # 预览下一个版本号（按 Asia/Shanghai 当天）
pnpm ver:next --date 2026.1231                 # 预览指定日期的版本号（也接受 20261231）
pnpm ver:bump                                  # 递增并同步三个 package.json 和文末快照
pnpm ver:bump --date 2026.1230 --dsh 0.4.1-alpha.1  # 指定日期并同步 deepseek-harness 基线
node scripts/version.mjs check                 # 构建前校验并输出 {version, versionCode} JSON
node --test scripts/test-version.mjs           # 在独立临时目录运行版本回归测试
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
在准备签名之前运行 `check --tag`，校验 tag 必须等于 `v` 加根 `package.json` 版本。
[`android/build.ps1`](../android/build.ps1) 与 `android/app/build.gradle.kts` 同样调用 `check`，
将同一份 `version` 和 `versionCode` 注入 APK。同一标签发布 `dsh-remote-<版本号>.apk` 和
`dsh-remote-plugin-<版本号>.zip`，文件名均不含 `v` 前缀。

桌面包由 `scripts/package-plugin.ps1` 从已提交的 `HEAD` 生成，包含插件、网关和锁定版本的运行依赖。
安装步骤见[插件安装说明](plugin-install.md)。

> **发布签名（CI-01）**：CI 从仓库 Secrets 解码固定 keystore 到 `~/.android/dsh-remote.jks`，
> 并以 `DSH_RELEASE=1` + `DSH_KEYSTORE_PASS` + `DSH_KEY_ALIAS` 调用 `android/build.ps1`。

## 当前状态

| 项 | 值 |
|---|---|
| deepseek-harness 基线 | `0.4.1-alpha.1` |
| 当前已发布版本 | `2026.1231.1`（tag `v2026.1231.1`） |
| 另一条线已发布版本 | `0.1.5-rc.1.5`（tag `v0.1.5-rc.1.5`）—— 由并行的性能/省电线发布，基线 `0.1.5-rc.1`，其性能与省电改动已于本轮并入本基线 |
| 下一次发布 | 同日再发为 `2026.1231.2`，跨日则为 `<新年.月日>.1` |

> 本表以根 `package.json` 为准。`version.mjs bump` 自动更新「deepseek-harness 基线」、
> 「当前已发布版本」和「下一次发布」三行（OPS-07）。请保留这三个行标签，以便自动同步。
> 「当前已发布版本」会在 bump 时预填，实际发布情况以 GitHub Release 为准。
> 本次把已发布的 `20261231.1` 对齐为 `2026.1231.1`。新 tag / Latest Release 使用 `v2026.1231.1`；旧 tag / Release `v20261231.1` 保留。
