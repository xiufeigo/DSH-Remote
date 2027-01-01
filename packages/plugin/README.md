# DSH Remote

DSH Remote 让手机远程访问本机 DSH：随 DSH 启动自动拉起本地网关，支持 xtcp + stcp 访客通道，并可为浏览器启用指定公网端口。

## 配置入口

在 DSH 打开「插件 → 已安装 → dsh-remote-plugin → 设置」。插件配置只在这里维护；全局「设置」不再挂载单独页面。

## 说明

- 配置与网关数据保存在 `~/.dsh-remote/`，保存设置会重启网关。
- 使用 frp 隧道前需在 VPS 部署 frps，并让 `frps.toml` 的 `bindPort` 与本插件「控制端口」一致。
- 手机 App 与公网网页使用同一访客密钥；修改密钥后需重新验证。
- 插件宿主半边在 DSH webServer 上注册 `/dsh-remote/*` 路由，并随 profile 启动拉起网关。
