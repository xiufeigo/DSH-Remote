# DSH-Remote

> [!IMPORTANT]
> **非官方项目声明**：本项目为个人独立开发的第三方开源工具，**并非 DeepSeek 团队官方开发**，与 DeepSeek 官方不存在任何隶属、合作或背书关系。

让手机与平板远程、安全访问本机运行中的 **DeepSeek Harness (DSH Desktop)**，不修改 DSH 源码。

[![CI](https://github.com/xiufeigo/DSH-Remote/actions/workflows/ci.yml/badge.svg)](https://github.com/xiufeigo/DSH-Remote/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/xiufeigo/DSH-Remote)](https://github.com/xiufeigo/DSH-Remote/releases/latest)
[![Node](https://img.shields.io/badge/node-%3E%3D24-brightgreen.svg)]()
[![DSH](https://img.shields.io/badge/DSH-0.4.1--alpha.1-blue.svg)]()
[![License](https://img.shields.io/badge/license-MIT-green.svg)]()

## 核心能力

- **零侵入旁路网关**：本机 HTTPS 反代（默认 `127.0.0.1:18443`），自动完成宿主启动令牌换票、端口漂移跟随、Host/Origin 校验对齐与设备 Cookie 鉴权。
- **Kotlin 原生 Android 客户端**：Jetpack Compose 原生界面，内嵌 `frpc` 访客隧道，支持同 `frps` 多服务器免重启切换、自签证书指纹锁定（TOFU）、实时流式对话与工具审批（保留 WebView 兼容壳）。
- **公网零暴露穿透 & 多端接入**：`xtcp` P2P 打洞优先（800ms 超时自动回落 `stcp` 中转，VPS 仅开放 `frps` 控制口，不暴露 Web 端口）；同时支持局域网直连与 VPS Edge 部署（iOS / 移动浏览器 PWA）。
- **DSH 桌面插件自启**：Cordis 插件随 DSH Desktop 自动拉起网关，在「插件 → 已安装 → dsh-remote-plugin → 设置」图形化管理隧道、导入链接与已授权设备。

## 快速开始

### 1. 安装桌面插件与 Android 客户端（推荐）

从 [GitHub Releases](https://github.com/xiufeigo/DSH-Remote/releases/latest) 下载同版本的 `dsh-remote-plugin-<版本>.zip`（内含插件、网关与依赖）和 `dsh-remote-<版本>.apk`（电脑需 Node.js >= 24，且已启动过一次 DSH Desktop）。

完全退出 DSH Desktop，将 ZIP 解压到长期保留的目录，在解压根目录运行：

```powershell
node packages/plugin/scripts/install.mjs --dry-run
node packages/plugin/scripts/install.mjs
```

启动 DSH Desktop，打开 **插件 → 已安装 → dsh-remote-plugin → 设置** 配置连接（详细安装与卸载见 [docs/plugin-install.md](docs/plugin-install.md)）。

### 2. 选择接入方式

- **跨网穿透（Android + 自有 VPS `frps`）**：在 VPS 执行 `sudo bash scripts/install-frps.sh` 启动 `frps`（默认控制端口 `7000`，详见 [docs/vps-frps-setup.md](docs/vps-frps-setup.md)）；在桌面插件填入 VPS 地址与密钥后复制 `dsh-remote://visitor?...` 链接，打开 Android App 选择「粘贴导入链接」即可连接。
- **局域网直连（免 VPS）**：将网关 `listenHost` 设为 `0.0.0.0` 并放行防火墙端口（默认 `18443`），Android App 添加直连地址 `https://<电脑局域网IP>:18443` 或手机浏览器访问并输入配对码。
- **iOS / 浏览器公网访问（Edge 模式）**：在 VPS 使用 `deploy/docker`（Docker + Caddy 自动 HTTPS）或 `scripts/install-edge.sh` 部署边缘网关，详见 [docs/edge-deployment.md](docs/edge-deployment.md)。

### 3. 独立运行网关 CLI（不装插件时可选）

```powershell
pnpm start                                      # 启动本机网关
node packages/gateway/src/cli.ts doctor         # 自检环境与配置
node packages/gateway/src/cli.ts visitor --mode xtcp
node packages/gateway/src/cli.ts pair --name 我的手机
node packages/gateway/src/cli.ts devices
node packages/gateway/src/cli.ts revoke <设备ID>
```

## 仓库结构

| 目录 | 说明 |
| --- | --- |
| `packages/gateway/` | 本机 `desktop` 与 VPS `edge` 双角色 HTTPS 网关（TypeScript） |
| `packages/plugin/` | DSH Cordis 插件（随宿主自启网关，设置面板挂在插件详情页） |
| `android/` | Kotlin/Compose 原生 Android 客户端 + Java WebView/隧道壳 |
| `deploy/docker/` | Edge 部署模板（Dockerfile + Compose + Caddy） |
| `scripts/` | 安装、发版、自检与自动化测试脚本 |
| `docs/` | 架构、部署与发版文档 |

## 开发与构建

```powershell
pnpm install
pnpm typecheck
pnpm smoke
pnpm test:fixes
pwsh -File android/build.ps1    # 输出 android/dist/dsh-remote.apk（-Debug 打并存调试包）
pnpm ver                        # 查看当前版本与 harness 基线
```

## 文档索引

- [插件安装与卸载](docs/plugin-install.md)
- [VPS frps 搭建与排查](docs/vps-frps-setup.md)
- [Edge 部署指南（iOS / 浏览器）](docs/edge-deployment.md)
- [架构与安全模型](docs/architecture.md)
- [版本与发布规范](docs/versioning.md)
- [Android 构建与细节](android/README.md)
- [变更日志](CHANGELOG.md)
