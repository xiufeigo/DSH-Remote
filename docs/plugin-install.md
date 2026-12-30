# DSH Remote 桌面插件

插件 ZIP 内含编译好的设置面板、配套网关和运行依赖。电脑需要 Node.js 24 或更新版本。请先启动过一次 DSH Desktop，让桌面端创建自己的配置目录。

## 安装或升级

1. 完全退出 DSH Desktop。将 ZIP 解压到一个新的、可以长期保留的文件夹。安装脚本会把 DSH 的插件链接指向这个文件夹。
2. 在解压后包含 `packages` 的目录打开终端，先预览，再执行安装。

```powershell
node packages/plugin/scripts/install.mjs --dry-run
node packages/plugin/scripts/install.mjs
```

3. 重启 DeepSeek Harness（或旧版 DSH Desktop），在左侧「插件 → 已安装 → dsh-remote-plugin」或左下角「设置 → DSH Remote」（旧版为「设置 → 插件 → DSH Remote」）打开配置面板。升级后可使用原来配对的设备重新连接。

如果检测到多份安装，请在两条命令末尾都加上 `--profile desktop` 或实际使用的配置名。遇到无法确认归属的链接或普通目录时，脚本会中止并显示路径。

使用已有 Git 工作区的用户也可以直接更新到对应标签，运行 `pnpm install --frozen-lockfile`，然后重启桌面端。使用 frp 隧道时沿用原有的 frpc 和隧道配置。

## 卸载

退出 DSH Desktop，在同一个目录运行以下命令。卸载后再移除解压目录。

```powershell
node packages/plugin/scripts/uninstall.mjs --dry-run
node packages/plugin/scripts/uninstall.mjs
```

更多配对、网络和 Android 使用说明见 [DSH-Remote 项目主页](https://github.com/xiufeigo/DSH-Remote)。
