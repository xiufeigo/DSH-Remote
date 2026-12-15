# Edge 部署：服务器侧 Web 网关（Docker / 裸机）

把「PC 网关 + Android 壳 App」的体验搬到服务器侧：VPS 上跑一个 Web 服务，
iPhone/iPad 用浏览器访问域名即可使用家里 PC 的 DSH Desktop——
**窄视口自动套用 Android 端同款 hook 移动布局，宽视口走官方桌面布局**；
公网入口前置 Token 认证，Token 登录即自动配对为可管理设备。

```
iPhone/iPad Safari
      │ HTTPS（Caddy 自动签发 Let's Encrypt）
      ▼
VPS Docker：Caddy ──HTTPS（验签）──► gateway 容器（node:24-alpine，18443）
                                        │ ① Token 门禁 → 自动配对设备 Cookie
                                        │ ② 注入 /__dsh_remote__/mobile.js + 主屏标记
                                        │ ③ 反代(含 WS 直通) → 上游 127.0.0.1:18444
                                        ▼
                       ┌─ FRP_ROLE=visitor：容器内 frpc visitor → 外部已有 frps
                       ├─ FRP_ROLE=frps：容器内 frps(PC 的 frpc 连入) + 内部 visitor 回环消费
                       └─ FRP_ROLE=off：直连 upstream（调试/局域网用）
                                        ▼
        家里 PC（现状不动）：DSH Desktop ← 127.0.0.1:18443 网关(托管 frpc)
```

## 目录

1. [两种 frp 角色怎么选](#1-两种-frp-角色怎么选)
2. [Docker 部署（推荐）](#2-docker-部署推荐)
3. [PC 端配置与密钥同步](#3-pc-端配置与密钥同步)
4. [裸机一键部署](#4-裸机一键部署)
5. [认证：访问 Token 与设备管理](#5-认证访问-token-与设备管理)
6. [移动 hook 布局说明](#6-mobile-hook-布局说明)
7. [环境变量速查](#7-环境变量速查)
8. [故障排查](#8-故障排查)

---

## 1. 两种 frp 角色怎么选

| | `DSHR_FRP_ROLE=frps`（缺省） | `DSHR_FRP_ROLE=visitor` |
|---|---|---|
| 适用 | **自包含**：服务器上不再单独装 frps | 你已经有一台在跑的 frps（比如按 `scripts/install-frps.sh` 装的） |
| 服务器进程 | frps（控制口 7000）+ 内部 stcp visitor | 仅一个 frpc visitor |
| 公网暴露面 | Caddy 80/443 + frps 控制口 7000 | Caddy 80/443 |
| PC 端动作 | `serverAddr=<本服务器IP>` 指过来 | 指向那台已有的 frps |
| 安全组 | 80/443/7000 TCP | 80/443 TCP |

> 推荐用 `frps` 角色 + PC 端 `mode: "stcp"`：全链路只有控制口暴露（无 token 连不上），
> DSH 流量走加密中转，容器内 visitor 回环消费，一台 VPS 全搞定。
>
> 若 PC 端坚持用 xtcp 打洞：xtcp 对「服务器作为消费端」没有收益（数据终点就是这台
> 服务器），且其伴生 stcp 代理名为 `<name>-stcp`——此时需把服务器的
> `DSHR_FRP_NAME` 设成 `<name>-stcp` 才能对上。直接用 stcp 最省心。

## 2. Docker 部署（推荐）

域名需解析到服务器，安全组放行 80/443，`frps` 角色再放行控制端口（默认 7000）。
以下命令用于首次安装。`visitor` 覆盖文件使用 `!reset`，建议使用 Docker Compose v2.24.4 或更新版本。

```bash
cd DSH-Remote/deploy/docker
cp .env.example .env
chmod 600 .env
# 编辑 .env，填写 DSHR_DOMAIN 与 DSHR_ACCESS_TOKEN（必填）
cp Caddyfile.example Caddyfile
sudo install -d -m 700 -o 1000 -g 1000 data

# 方案一，容器自带 frps 和 stcp visitor
docker compose up -d --build

# 方案二，使用已有 frps。先在 .env 设置 DSHR_FRP_ROLE=visitor、
# DSHR_FRP_SERVER_ADDR 和 DSHR_FRP_SERVER_PORT，再用下面的命令代替上一条。
# docker compose -f docker-compose.yml -f docker-compose.visitor.yml up -d --build
```

`visitor` 覆盖文件会取消本机 frps 端口映射。后续启动和升级也要带上相同的两个
`-f` 参数。外部 frps 地址须能从容器内访问，`127.0.0.1` 在容器内指向容器自身。

等待 `gateway` 显示 `healthy`，Caddy 签发公网证书后，用真实域名验证。即使从服务器
本机访问，也要保留域名以便验证 SNI 和证书。

```bash
docker compose ps
docker compose logs --tail=50 gateway caddy
domain=remote.example.com  # 换成实际域名
curl -fsS --resolve "$domain:443:127.0.0.1" "https://$domain/__dsh_remote__/health"
curl -fsS "https://$domain/__dsh_remote__/login" | grep '访问 Token'
```

健康探针返回 `ok: true` 表示 HTTPS 入口已就绪。按第 3 节接好 PC 后，浏览器打开
`https://<域名>`，输入 `.env` 中的访问 Token，确认进入 DSH。开发者工具的网络面板
应能看到 WebSocket 握手返回 `101 Switching Protocols`。

**旧版升级**时先备份 `.env`、`Caddyfile` 和 `data/`。把 `.env` 里旧的
`DSHR_VISITOR_BIND_PORT=18443` 改为 `18444`，按新版 `Caddyfile.example` 合并
整个 `reverse_proxy` 块。确认 UID/GID `1000:1000` 的容器用户能读写原有 `data/`
及其内容。执行 `docker compose up -d --build`，网关健康后执行 `docker compose restart caddy`。
旧的网关自签证书包含所需名称，可以沿用。

### compose 要点

- `gateway` 的 HTTPS 监听 `0.0.0.0:18443`，两种 visitor 都只绑定 `127.0.0.1:18444`。
  这两个端口不发布到宿主机。容器自带 frps 时才映射控制口，三个本机端口必须互不冲突。
  该分配只影响 Edge，Android 访客连接串继续沿用 PC 网关监听端口或显式 `--bind-port`。
- `./data` 对应容器的 `/data`，保存密钥、设备表、审计日志、证书及 frp 配置。
  镜像内的 `frpc`、`frps` 由 `DSHR_FRP_BIN_DIR=/app/vendor/frp` 提供，空数据目录也可用。
- 首次启动由网关生成 `/data/certs/gateway.crt` 和 `gateway.key`。每次启动时，
  网关向独立卷 `gateway_trust` 原子写入公开的叶证书。健康检查用此证书验证
  `dsh.remote` 并访问本机 `/__dsh_remote__/health`。通过后 Caddy 才启动，
  从只读卷 `/etc/caddy/gateway-trust/gateway.crt` 加载同一张证书。
  私钥和设备表仅网关可读。换证后，等网关健康再重启 Caddy 以重新载入信任池。
- Caddy 为浏览器签发公网证书，向内访问 `https://gateway:18443` 时校验自签证书
  的 DNS 名 `dsh.remote`。`header_up Host {hostport}` 保留浏览器原始 Host，
  让网关能校验 POST 和 WebSocket 的 `Origin`。`dsh.remote` 只用于 TLS，无需配置 DNS。
- **限流的真实客户端 IP（GW-03）**：Caddy 默认用真实客户端 IP **覆写**
  `X-Forwarded-For` 后再发给网关，不要把外部直传的该头透传给网关。网关侧仅当
  `DSHR_TRUST_PROXY_XFF=true` 且直连来源是回环**或**命中
  `DSHR_TRUST_PROXY_CIDRS`（逗号分隔受信网段）时才采信 XFF 最左一跳。
  compose 桥接下 caddy→gateway 源地址是容器网段 IP：在 `.env` 设
  `DSHR_TRUST_PROXY_XFF=true` 并把 `DSHR_TRUST_PROXY_CIDRS` 覆盖该网段
  （如 `172.16.0.0/12`，按 `docker network inspect` 实际子网收紧）即可按真实
  客户端 IP 限流；受信网段只应填反代所在网段——配宽了伪造 XFF 可绕过限流。
  裸机 + 宿主机 Caddy（回环）只需前者。详见 `deploy/docker/Caddyfile.example` 头部约定。

## 3. PC 端配置与密钥同步

PC 端**完全沿用现有部署**，只是 frp 指向 edge 服务器。以 frps 角色为例：

```jsonc
// ~/.dsh-remote/config.json
{
  "listenPort": 18443,
  "upstreamPort": <DSH Web GUI 端口>,
  "frp": {
    "enabled": true,
    "serverAddr": "<frps 地址>",
    "serverPort": 7000,          // Docker 自带 frps 填 DSHR_FRPS_CONTROL_EXPOSE，外部 frps 填其实际控制口
    "mode": "stcp",              // 推荐 stcp；entry 形态见下方“entry-port 消费”
    "name": "dsh-remote"         // 必须与 DSHR_FRP_NAME 一致！
  }
}
```

### 密钥同步（一次性）

edge 容器首次启动会自动生成 `frpAuthToken`（frpc↔frps 登录）与 `frpVisitorKey`
（stcp 访客密钥）。PC 端必须持有相同值：

```bash
# 服务器上仅读取这两个字段
docker compose exec gateway node -e 'const {frpAuthToken,frpVisitorKey}=require("/data/state/secrets.json"); console.log({frpAuthToken,frpVisitorKey})'
# 把 frpAuthToken 与 frpVisitorKey 两个值原样填进 PC 的 ~/.dsh-remote/state/secrets.json
# （文件不存在就先跑一次 dsh-remote start 让它生成骨架，再替换这两个字段）
```

PC 上 `node packages/gateway/src/cli.ts start` 重启后，日志应出现
`stcp 形态…`；服务器上 `docker compose logs gateway` 应看到 frps 收到注册、
visitor 就绪。之后经浏览器发起请求即打通。

> 使用外部 frps 时，`frpAuthToken` 取自已有 frps 的 `auth.token`，`frpVisitorKey`
> 取自 PC。停止 Edge 并备份其 `state/secrets.json`，只更新这两个字段，保持文件的
> 属主和权限，然后重新启动。裸机文件位于 `/var/lib/dsh-remote/state/secrets.json`。
> `DSHR_ACCESS_TOKEN` 单独用于浏览器登录。

### entry-port 消费（可选）

若 PC 端坚持 `mode: "entry"`（会把 remotePort 绑到服务器公网，**不推荐**）：
`.env` 里设 `DSHR_EDGE_CONSUME=entry-port`，将 `DSHR_FRP_REMOTE_PORT` 设置成与 PC 的
`frp.remotePort` 相同的端口，并确保它落在 `DSHR_FRPS_ALLOW_PORTS` 范围内，例如 `18445`。
此时容器不起内部 visitor，
网关直连 `127.0.0.1:<remotePort>`。

## 4. 裸机一键部署

不使用 Docker 时，一条脚本完成 Node ≥24、frp、代码安装与 systemd 注册：

```bash
# 从 GitHub main 分支安装（国内 VPS 自动走 ghproxy 回退）：
sudo bash scripts/install-edge.sh --domain remote.example.com

# 或从已 clone 的目录安装（依赖仍需下载）
sudo bash scripts/install-edge.sh --from-dir /path/to/DSH-Remote

# 或接入已有 frps
sudo bash scripts/install-edge.sh --frp-role visitor --frp-server-addr frps.example.com --control-port 7000

# 升级时带原参数重跑，脚本会重新生成 /etc/dsh-remote/env 并重启服务
# 卸载（保留数据）：
sudo bash scripts/install-edge.sh --uninstall
```

常用参数：`--frp-role frps|visitor|off`、`--control-port 7000`、
`--tunnel-name dsh-remote`、`--visitor-bind-port 18444`、`--listen 127.0.0.1|0.0.0.0`。
`--domain` 只生成访问提示。默认网关和 visitor 分别监听回环端口 18443、18444。

宿主机 Caddy 请使用支持 `tls_trust_pool file` 的版本。先确认网关健康，将公开证书复制到 Caddy 能读取的目录。
`/var/lib/dsh-remote` 权限为 `0700`，私钥留在原处。

```bash
sudo curl -fsS --cacert /var/lib/dsh-remote/certs/gateway.crt https://127.0.0.1:18443/__dsh_remote__/health
sudo install -m 0644 /var/lib/dsh-remote/certs/gateway.crt /etc/caddy/dshr-gateway.crt
```

在 `/etc/caddy/Caddyfile` 加入站点，换成实际域名，然后运行 `sudo systemctl reload caddy`。
轮换网关证书后，重新复制公开证书并运行 `sudo systemctl restart caddy`。

```caddyfile
remote.example.com {
    reverse_proxy https://127.0.0.1:18443 {
        header_up Host {hostport}
        transport http {
            tls_server_name dsh.remote
            tls_trust_pool file /etc/caddy/dshr-gateway.crt
        }
    }
}
```

宿主机反代到 `127.0.0.1:18443` 的直连来源是回环——在 `/etc/dsh-remote/env`
加 `DSHR_TRUST_PROXY_XFF=true` 即让限流/锁定按真实客户端 IP 生效
（缺省关闭时按回环地址限流，全员共享一个键）。
临时过渡可 `--listen 0.0.0.0` 直接暴露自签入口（浏览器手动信任一次证书）。

运维速查：

```bash
systemctl status dsh-remote-edge
journalctl -u dsh-remote-edge -f
sudo cat /etc/dsh-remote/access-token
# 使用安装脚本末尾给出的 Node 路径。若安装时复用了系统 Node，可用 node
sudo -u dsh-remote /opt/dsh-remote/node/bin/node --env-file=/etc/dsh-remote/env /opt/dsh-remote/app/gateway/src/cli.ts doctor
```

## 5. 认证：访问 Token 与设备管理

- 未认证请求：HTML 导航一律 302 到 `/__dsh_remote__/login`；API/XHR 返回 401 JSON。
- Token 校验：服务端只存 SHA-256（首启时由明文 env 哈希落盘），恒时比较；
  连续错 5 次锁 IP 15 分钟，全部进审计日志（`data/logs/audit.jsonl`）。
- 登录成功 = 自动配对成设备（名称默认按 UA 推导，如 `iPad · 浏览器`），
  之后凭 httpOnly+Secure Cookie 长期有效（缺省 30 天），可在设备列表查看/吊销：

```bash
# 服务器（裸机），同样使用安装时的 Node 路径
sudo -u dsh-remote /opt/dsh-remote/node/bin/node --env-file=/etc/dsh-remote/env /opt/dsh-remote/app/gateway/src/cli.ts devices
sudo -u dsh-remote /opt/dsh-remote/node/bin/node --env-file=/etc/dsh-remote/env /opt/dsh-remote/app/gateway/src/cli.ts revoke dev-xxxx
# Docker
docker exec dsh-remote-gateway node src/cli.ts devices
```

- **轮换 Token**：改 env 后重启即对新登录生效；已登录设备不受影响。
- 如需让已登录设备下线，在设备管理中吊销对应设备，或使用上方的 `revoke` 命令。
- 未配置 Token 时 edge 会退化为配对码认证（兼容），但 doctor 会告警——
  公网入口请务必配置 Token。

> 与 desktop 角色的差别只在登录凭据：edge 用访问 Token，desktop 的 stcp/xtcp
> 和公网入口用访客密钥。两边都不再凭隧道密钥直通，未登录一律先换设备 Cookie。
> edge 把请求转到电脑端隧道时，用同一把访客密钥向电脑端换一张设备 Cookie，
> 只缓存在 edge 进程里再注入上游；浏览器拿不到电脑端的 Cookie，电脑端也看不到
> 浏览器在 edge 上的 Cookie。这条隧道上的对端证书不校验，认证靠两边相同的
> stcp 访客密钥。密钥不一致或电脑端把 `127.0.0.1` 登录桶锁住时，edge 只试一次
> 就停，并在日志里写明原因；改密钥或重启 edge 之后才会再试，避免把手机的自动登录一起锁 15 分钟。

## 6. 移动 hook 布局说明

- 注入物：网关给上游 HTML 追加 `<script src="/__dsh_remote__/mobile.js" defer>`
  与断点变量 `window.__DSHR_MOBILE__={breakpoint:980}`（上游缺 viewport meta 时补齐）。
- 脚本与 Android 壳 `res/raw/mobile.js` 是同一份源（`packages/gateway/assets/mobile-web.js`
  单一源，构建时字节级同步进 APK，见 WEB-02），激活条件从「仅竖屏」改为
  「仅视口宽度 ≤ 断点」：iPhone 全程 hook；iPad 竖屏 hook；iPad 横屏 ≥1024px
  自然回到官方 DSH 桌面布局。抽屉侧栏、设置全屏页、浮动选框钳制等行为与安卓端一致。
- 断点可用 `DSHR_MOBILE_BREAKPOINT` 调整（240–4096）；`DSHR_MOBILE_ENABLED=false`
  整体停用。
- 双网关注入幂等：隧道对端 PC 网关也会注入主屏标记，edge 只补移动块，不会重复。

## 7. 环境变量速查

| 变量 | 缺省 | 说明 |
|---|---|---|
| `DSHR_ROLE` | desktop | `edge` 启用服务器角色 |
| `DSHR_LISTEN_HOST` / `_PORT` | 127.0.0.1 / 18443 | 监听面 |
| `DSHR_ACCESS_TOKEN` | — | 前置访问 Token（明文仅用于首启哈希持久化） |
| `DSHR_TOKEN_LOGIN_DAYS` | 30 | 登录后设备 Cookie 有效期 |
| `DSHR_TRUST_PROXY_XFF` | false | 信任反代 X-Forwarded-For 作限流键：仅 `=true` 且直连来源为回环（同机可信反代，如宿主机 Caddy）**或**命中 `DSHR_TRUST_PROXY_CIDRS` 时，取该头最左一跳；其余来源伪造的 XFF 一律不采信。反代侧约定（Caddy 覆写该头、禁止透传外部值）见 `deploy/docker/Caddyfile.example` |
| `DSHR_TRUST_PROXY_CIDRS` | 空 | 受信代理网段（逗号分隔 CIDR 或精确 IP，如 `172.16.0.0/12`）。compose 桥接拓扑下让 XFF 信任生效的关键；只应填反代所在网段，配宽了伪造 XFF 可绕过限流。仅 `DSHR_TRUST_PROXY_XFF=true` 时参与判定 |
| `DSHR_UPSTREAM_HOST` / `_PORT` | 127.0.0.1 / 52392 | 直连上游地址（缺省值；实际请设为 `<DSH 实际端口>`） |
| `DSHR_UPSTREAM_TLS` | 隧道形态推断 true | 上游是否 HTTPS（PC 网关是自签 HTTPS） |
| `DSHR_MOBILE_ENABLED` / `_BREAKPOINT` | true / 980 | 移动 hook 开关与断点 |
| `DSHR_TLS_CERT` / `DSHR_TLS_KEY` | — | 网关手工 PEM 证书和私钥路径，模板默认使用自动生成的自签证书。若自备证书，回源和健康检查的服务器名必须匹配 SAN |
| `DSHR_TLS_PUBLIC_DIR` | 镜像 `/run/dshr-trust` | 已存在的证书发布目录。只写入 `gateway.crt`，供 Caddy 只读挂载。裸机缺省不发布 |
| `DSHR_FRP_BIN_DIR` | 镜像 `/app/vendor/frp` | 镜像中只读的 frpc/frps 绝对目录。显式 `frp.binaryPath` 对 frpc 优先，找不到再查 `<home>/vendor/frp` |
| `DSHR_FRP_ROLE` | off | `off` / `visitor` / `frps` |
| `DSHR_FRP_SERVER_ADDR` | — | 外部 frps 地址（visitor 必填） |
| `DSHR_FRP_SERVER_PORT` | 7000 | frps 控制口（frps 监听 / visitor 目标） |
| `DSHR_FRP_NAME` | dsh-remote | 隧道名，必须与 PC 端一致 |
| `DSHR_VISITOR_BIND_PORT` | 18444 | Edge visitor 回环绑定端口（= 生效上游） |
| `DSHR_FRPS_CONTROL_EXPOSE` | Compose 7000 | 自带 frps 时映射到宿主机的控制口，供 PC 连接 |
| `DSHR_FRP_REMOTE_PORT` | 8443 | `entry-port` 形态的实际上游端口，需与 PC 和允许端口段同步 |
| `DSHR_EDGE_CONSUME` | stcp | frps 角色消费方式：`stcp` / `entry-port` |
| `DSHR_FRPS_ALLOW_PORTS` | — | frps allowPorts，如 `18400-18500,8443` |

env 覆盖 config.json；两者都缺省时回落内置默认值。

## 8. 故障排查

| 现象 | 排查 |
|---|---|
| 启动报端口冲突 | 核对旧 `.env` 或裸机 `/etc/dsh-remote/env`，将 `DSHR_VISITOR_BIND_PORT` 改为 `18444`，确保本机 frps 控制口也独立 |
| Caddy 未启动或回源报 `x509` | 检查 `docker compose ps`、网关日志和数据目录属主。确认已更新 `Caddyfile`，`tls_server_name` 匹配证书 SAN。若刚刚轮换证书，重启 Caddy |
| 登录页能开、登录后一直 502 | 隧道没通：`logs` 找 `[frpc]`/`[frps]`/`[frpc-visitor]` 行。常见：token 不一致、`DSHR_FRP_NAME` 与 PC 端 `frp.name` 不同、PC 用了 xtcp 而 edge 在等 stcp 代理名（见 §1 提示）。若日志是「拒绝访客密钥」或「已锁定来自隧道的登录」，edge 已停止重试：核对两边的访客密钥，或等电脑端锁定过期，然后重启 edge |
| frps 反复打印 `register visitor conn error … doesn't exist` | PC 侧还没注册上来（刚启动属正常）；持续出现则检查 PC frpc 是否在跑、token 是否一致 |
| health 通但手机打不开域名 | Caddy 证书未签发成功：`docker compose logs caddy`；确认域名解析与 80/443 放行 |
| 错 Token 提示「已临时锁定」 | 5 次失败锁 15 分钟，等或重启网关清内存桶 |
| 手机端无移动布局 | ① 视口宽度 > 断点（iPad 横屏属预期）；② `DSHR_MOBILE_ENABLED=false`？③ 看 HTML 里有没有 `mobile.js` 标记（双网关注入被跳过的回归由 smoke-edge 覆盖） |
| WS 会话流断开 | 确认流量确实经过网关：直连上游会绕过 WS 认证与改写；Caddy 默认支持 WS，无需配置 |

在仓库根目录执行 `node --test scripts/test-edge-deployment.mjs` 可离线验证默认值、
证书发布、登录与 WebSocket。设置下列变量可再用真实 Caddy 和 frp 验证两种隧道。
测试使用独立的临时目录、随机端口和模拟 DSH。

```bash
DSHR_TEST_CADDY_BIN=/usr/bin/caddy DSHR_FRP_BIN_DIR=/opt/frp \
  node --test scripts/test-edge-deployment.mjs
```
