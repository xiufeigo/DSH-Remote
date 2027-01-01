/**
 * DSH-Remote —— 浏览器半边：DSH 0.4.1 配置页。
 *
 * 插件详情「设置」走 plugins.bundle.config（key 必须等于包名 dsh-remote-plugin）。
 * 用 ctx.slots.inject 等槽位声明后再 register；注册失败不得吞掉，以便进入
 * 浏览器半边同步失败并在槽位再次声明时重试。全局「设置」是宿主与内置功能的
 * settings.section，标准组合包不往那里再挂一份表单。
 * 数据不走 localStorage（那些值必须落在 PC 的 config.json），而是通过插件宿主
 * 半边注册在 DSH webServer 上的 /dsh-remote/config 路由读写，保存后宿主会
 * 自动重启网关子进程生效。
 *
 * 移动端（Android App）的页面适配不在本插件：App 会在页面加载完成后注入
 * res/raw/mobile.js，对任何官方 DSH Web（装或不装本插件）完成 rail 隐藏、
 * 鲸鱼侧栏入口、设置底部 sheet 和系统栏避让。这里只保留桌面设置卡片。
 *
 * 视觉与原生插件卡对齐：官方 PluginCard 所在包不在模块表上、无法 require，
 * 因此自绘同款结构并在 apply 里注入样式表；类名全局前缀 dshr-*，
 * 颜色全部走 --dsw-alias-* 主题变量，深浅色自适应；界面文案全部走
 * ctx.locale 双语字典（en / zh）。
 */

import { useCallback, useEffect, useId, useRef, useState } from 'react'

type Translate = (key: string) => string

const NS = 'dsh-remote-plugin'

const ZH = {
  pluginName: "DSH Remote",
  description: "手机远程访问本机 DSH：支持 xtcp + stcp 访客通道，并可同时启用指定公网端口供浏览器访问。",
  gatewayRunningDevices: "运行中 · {count} 台设备",
  gatewayNotRunning: "网关未运行",
  configReadFailed: "读取配置失败：{detail}",
  configIncomplete: "请填写 VPS 地址、登录密钥和访客密钥",
  visitorKeyInvalid: "访客密钥至少 8 位，且只能使用可见 ASCII 字符",
  saved: "已保存并重启网关（几秒后生效）",
  saveFailed: "保存失败",
  saveFailedDetail: "保存失败：{detail}",
  restartSent: "重启指令已发出",
  restartFailed: "重启失败：{detail}",
  gatewayLastError: "上次启动网关失败：{detail}",
  sectionGeneral: "常规",
  autoStartLabel: "DSH 启动时自动拉起网关",
  sectionTunnel: "远程隧道",
  enableFrpLabel: "启用 frp 隧道",
  enableFrpHint: "需要 VPS 上已部署 frps；手机凭访客密钥连入，无需扫码",
  vpsAddressLabel: "VPS 地址",
  vpsAddressPlaceholder: "例如 1.2.3.4",
  controlPortLabel: "控制端口",
  controlPortHint: "必须与 VPS frps.toml 的 bindPort 完全一致，不是默认 7000",
  tunnelNameLabel: "隧道名",
  tunnelNameHint: "写进 frps 的 proxy 名。多人共用一台 VPS 时必须互不相同；手机填同一名字（扫码会自动带上）。仅字母开头，字母数字和 - _，最多 32 位。留空则用 dsh-remote。",
  tunnelModeLabel: "隧道模式",
  modeXtcp: "打洞优先，失败中转",
  modeStcp: "访客中转",
  modeEntry: "仅公网入口",
  entryEnabledLabel: "同时启用公网端口映射",
  entryEnabledHint: "保留访客通道；浏览器访问公网入口时输入同一访客密钥",
  entryPortLabel: "公网入口端口",
  entryPortHint: "frps 必须允许该端口，防火墙和云安全组也需放行；默认自签证书会提示浏览器告警",
  authTokenLabel: "登录密钥",
  authTokenHint: "与 VPS frps.toml 的 auth.token 一致",
  visitorKeyLabel: "访客密钥",
  visitorKeyHint: "至少 8 位可见 ASCII。Android 和公网网页使用同一密钥；修改并保存后，浏览器需重新验证，Android 也需更新密钥。",
  caFileLabel: "frps CA 文件（可选）",
  caFileHint: "填写后 frpc 才校验 frps 证书。留空则只加密不校验。路径是电脑上的 CA 文件。",
  certNameLabel: "frps 证书名称（可选）",
  certNameHint: "与 frps 证书的使用者名称一致，和 CA 文件一起填。",
  tunnelGenerated: "网关生成的隧道配置",
  tunnelGeneratedHint: "保存并重启后生效。手机的 VPS、控制端口和访客隧道名应与这里一致。",
  publicPort: "公网端口",
  tunnelNoProxies: "尚未解析到 [[proxies]]",
  tunnelDual: "已配置 xtcp 打洞 + stcp 降级",
  tunnelMismatch: "输入框和网关生成的配置不一致。请点保存并重启网关；只点「重启网关」不会保存输入框里的改动。",
  tunnelMissing: "尚未生成 frpc.toml。保存并重启网关后会出现 xtcp + stcp 两条代理。",
  saveButton: "保存并重启网关",
  savingButton: "保存中…",
  restartButton: "重启网关",
  restartingButton: "重启中…",
  publicUrlLabel: "公网访问：",
  publicUrlHint: "在网页中输入上方设置的访客密钥即可进入。",
  configLabel: "配置",
  } as const
type MessageKey = keyof typeof ZH
type Notice = { kind: 'ok' | 'err'; key: MessageKey; detail?: string }

const EN: Record<MessageKey, string> = {
  pluginName: "DSH Remote",
  description: "Access this computer's DSH from your phone with xtcp + stcp visitor tunnels, and optionally expose a chosen public port for browser access.",
  gatewayRunningDevices: "Running · {count} devices",
  gatewayNotRunning: "Gateway not running",
  configReadFailed: "Failed to read configuration: {detail}",
  configIncomplete: "Fill in the VPS address, sign-in key, and visitor key",
  visitorKeyInvalid: "Visitor key must be at least 8 visible ASCII characters",
  saved: "Saved and restarted the gateway (takes effect in a few seconds)",
  saveFailed: "Save failed",
  saveFailedDetail: "Save failed: {detail}",
  restartSent: "Restart requested",
  restartFailed: "Restart failed: {detail}",
  gatewayLastError: "Gateway failed to start last time: {detail}",
  sectionGeneral: "General",
  autoStartLabel: "Start the gateway automatically when DSH starts",
  sectionTunnel: "Remote tunnel",
  enableFrpLabel: "Enable frp tunnel",
  enableFrpHint: "Requires frps on your VPS; phones connect with the visitor key, with no QR scan",
  vpsAddressLabel: "VPS address",
  vpsAddressPlaceholder: "e.g. 1.2.3.4",
  controlPortLabel: "Control port",
  controlPortHint: "Must match bindPort in the VPS frps.toml exactly; it is not the default 7000",
  tunnelNameLabel: "Tunnel name",
  tunnelNameHint: "The proxy name written to frps. Must be unique when a VPS is shared; enter the same name on the phone (QR scan fills it automatically). Start with a letter; letters, digits, - and _ only; at most 32 characters. Leave blank to use dsh-remote.",
  tunnelModeLabel: "Tunnel mode",
  modeXtcp: "Hole punching first, relay on failure",
  modeStcp: "Visitor relay",
  modeEntry: "Public entry only",
  entryEnabledLabel: "Also expose a public port",
  entryEnabledHint: "Keeps the visitor tunnel; browsers open the public entry and enter the same visitor key",
  entryPortLabel: "Public entry port",
  entryPortHint: "frps must allow this port, and firewalls and cloud security groups must allow it too; the default self-signed certificate triggers a browser warning",
  authTokenLabel: "Sign-in key",
  authTokenHint: "Matches auth.token in the VPS frps.toml",
  visitorKeyLabel: "Visitor key",
  visitorKeyHint: "At least 8 visible ASCII characters. Android and the public web page use the same key; after changing and saving, browsers must verify again and Android needs the new key.",
  caFileLabel: "frps CA file (optional)",
  caFileHint: "When set, frpc verifies the frps certificate; leave blank for encryption without verification. The path points to a CA file on this computer.",
  certNameLabel: "frps certificate name (optional)",
  certNameHint: "Matches the subject name of the frps certificate; use together with the CA file.",
  tunnelGenerated: "Tunnel configuration generated by the gateway",
  tunnelGeneratedHint: "Takes effect after saving and restarting. The VPS, control port, and visitor tunnel name on the phone should match these values.",
  publicPort: "public port",
  tunnelNoProxies: "No [[proxies]] parsed yet",
  tunnelDual: "xtcp hole punching + stcp fallback configured",
  tunnelMismatch: "These fields differ from the configuration generated by the gateway. Click Save and restart gateway; Restart gateway alone does not save the fields.",
  tunnelMissing: "frpc.toml has not been generated yet. Save and restart the gateway to create the xtcp + stcp proxies.",
  saveButton: "Save and restart gateway",
  savingButton: "Saving…",
  restartButton: "Restart gateway",
  restartingButton: "Restarting…",
  publicUrlLabel: "Public URL: ",
  publicUrlHint: "Open the web page and enter the visitor key set above.",
  configLabel: "Configure",
  }
const DICTS: Record<string, Record<string, string>> = { en: EN, zh: ZH }

function formatMessage(tr: Translate, key: string, vars?: Record<string, string | number>): string {
  const template = tr(key)
  if (vars === undefined) return template
  return template.replace(/\{(\w+)\}/g, (_match: string, name: string) => String(vars[name] ?? ''))
}

const fallbackTranslate: Translate = key => (ZH as Record<string, string>)[key] ?? key
function noticeText(tr: Translate, notice: Notice): string {
  return formatMessage(tr, notice.key, notice.detail === undefined ? undefined : { detail: notice.detail })
}

interface SlotsLike {
  inject(name: string, callback: () => unknown): void
  register(options: Record<string, unknown>, component: unknown): unknown
}

interface LocaleLike {
  register(ns: string, locale: string, dict: Record<string, string>): () => void
  bind(ns: string): Translate
}

interface ClientContext {
  slots: SlotsLike
  locale: LocaleLike
  /** cordis 生命周期钩子：setup 在 apply 时执行，返回的清理函数随 ctx dispose 运行。 */
  effect?: (setup: () => void | (() => void), label?: string) => () => void
}

async function fetchJson(path: string, init?: RequestInit): Promise<any> {
  const response = await fetch(path, {
    ...init,
    headers: { 'content-type': 'application/json', ...(init?.headers ?? {}) },
  })
  const payload = await response.json()
  if (!response.ok) {
    const reason = Array.isArray(payload?.errors) ? payload.errors.join('; ') : payload?.error
    throw new Error(reason || `HTTP ${response.status}`)
  }
  return payload
}

/** fetch 被 AbortController 中止时的拒绝原因；这类失败不应向用户报错。 */
function isAbortError(error: unknown): boolean {
  return typeof error === 'object' && error !== null && (error as { name?: unknown }).name === 'AbortError'
}

/**
 * WEB-03：请求级 AbortController —— 发起新请求前先 abort 同一链路里的旧请求
 * （慢响应不得覆盖新输入），返回新请求的 signal；组件卸载时同样 abort。
 */
function beginRequest(ref: { current: AbortController | null }): AbortSignal {
  ref.current?.abort()
  const controller = new AbortController()
  ref.current = controller
  return controller.signal
}

// ── 卡片样式表（对齐原生 PluginCard 观感） ──────────────────────────

const CARD_CSS = `
.dshr-card {
  list-style: none;
  border: 1px solid var(--dsw-alias-border-l2);
  border-radius: 12px;
  background: var(--dsw-alias-bg-layer-1);
  color: var(--dsw-alias-label-primary);
  transition: border-color .16s, background .16s;
}
.dshr-card:hover { border-color: var(--dsw-alias-label-secondary); }
.dshr-card.open {
  background: var(--dsw-alias-bg-layer-2);
  border-color: var(--dsw-alias-label-secondary);
}
.dshr-head {
  width: 100%; appearance: none; border: 0; background: none; font: inherit;
  color: inherit; text-align: left; cursor: pointer; border-radius: 12px;
  display: flex; align-items: center; gap: 12px; padding: 14px 16px;
}
.dshr-copy { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 4px; }
.dshr-name { font-size: 15px; font-weight: 600; line-height: 1.4; }
.dshr-desc { font-size: 13px; line-height: 1.5; color: var(--dsw-alias-label-secondary); }
.dshr-desc-inline { display: inline-flex; align-items: center; gap: 6px; margin-left: 8px; }
.dshr-dot {
  width: 8px; height: 8px; border-radius: 50%; display: inline-block;
  background: var(--dsw-alias-state-idle-primary);
}
.dshr-dot.ok { background: var(--dsw-alias-state-success-primary); }
.dshr-chevron {
  flex: none; width: 8px; height: 8px; margin-right: 4px;
  border-right: 1.5px solid var(--dsw-alias-label-secondary);
  border-bottom: 1.5px solid var(--dsw-alias-label-secondary);
  transform: rotate(45deg); transition: transform .16s;
}
.dshr-card.open .dshr-chevron { transform: rotate(225deg); }
.dshr-body {
  border-top: 1px solid var(--dsw-alias-border-l2);
  margin: 0 16px; padding-bottom: 12px;
}
.dshr-section {
  font-size: 13px; font-weight: 600; line-height: 1.5;
  color: var(--dsw-alias-label-secondary);
  padding: 12px 0 4px; border-top: 1px solid var(--dsw-alias-border-l1);
}
.dshr-body > .dshr-section:first-child { border-top: none; padding-top: 8px; }
.dshr-row {
  display: flex; align-items: center; justify-content: space-between;
  gap: 12px; padding: 10px 0;
}
.dshr-row-info { flex: 1 1 auto; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.dshr-label { font-size: 13px; font-weight: 500; line-height: 1.5; }
.dshr-hint { margin: 0; font-size: 12px; line-height: 1.5; color: var(--dsw-alias-label-secondary); }
.dshr-input {
  height: 34px; padding: 0 12px; border: 1px solid var(--dsw-alias-border-l2);
  border-radius: 8px; background: var(--dsw-alias-bg-layer-1);
  font: inherit; font-size: 13px; color: inherit;
}
select.dshr-input { width: 220px; max-width: 100%; }
input.dshr-input[type="number"] { width: 130px; }
.dshr-field { display: flex; flex-direction: column; gap: 4px; padding: 10px 0; }
.dshr-field .dshr-input { width: 100%; max-width: 360px; height: 34px; }
.dshr-input:focus-visible { outline: none; border-color: var(--dsw-alias-brand-primary); }
.dshr-toggle {
  flex: none; position: relative; width: 40px; height: 22px; border-radius: 11px;
  border: none; padding: 2px; cursor: pointer;
  background: var(--dsw-alias-border-l2);
  transition: background .16s;
}
.dshr-toggle.on { background: var(--dsw-alias-brand-primary); }
.dshr-toggle-thumb {
  display: block; width: 18px; height: 18px; border-radius: 50%;
  background: var(--dsw-alias-bg-layer-1);
  box-shadow: 0 1px 3px var(--dsw-alias-border-l2);
  transition: transform .16s;
}
.dshr-toggle.on .dshr-toggle-thumb { transform: translateX(18px); }
.dshr-actions { display: flex; gap: 8px; padding: 8px 0 4px; flex-wrap: wrap; }
.dshr-btn {
  appearance: none; border: 1px solid var(--dsw-alias-border-l2);
  border-radius: 8px; padding: 6px 14px; font: inherit; font-size: 13px;
  background: none; color: var(--dsw-alias-label-secondary); cursor: pointer;
}
.dshr-btn:hover:not(:disabled) { color: var(--dsw-alias-label-primary); border-color: var(--dsw-alias-label-secondary); }
.dshr-btn:disabled { opacity: 0.4; cursor: default; }
.dshr-btn.primary {
  background: var(--dsw-alias-brand-primary);
  border-color: var(--dsw-alias-brand-primary);
  color: var(--dsw-alias-bg-layer-1);
}
.dshr-code {
  margin-top: 8px; padding: 10px 12px; border-radius: 8px; font-size: 13px;
  background: var(--dsw-alias-bg-layer-1);
  border: 1px solid var(--dsw-alias-border-l2);
}
.dshr-tunnel {
  margin: 8px 0 4px; padding: 10px 12px; border-radius: 8px;
  background: var(--dsw-alias-bg-layer-1);
  border: 1px solid var(--dsw-alias-border-l2);
}
.dshr-proxy {
  margin: 6px 0 0; font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  font-size: 12px; line-height: 1.65; white-space: pre-wrap; word-break: break-all;
}
.dshr-note { color: var(--dsw-alias-state-error-primary); font-size: 12px; margin-top: 6px; }
.dshr-note.ok { color: var(--dsw-alias-state-success-primary); }
`

/**
 * 样式表在 apply 里安装，并由 ctx.effect 在插件卸载时移除。
 * 工厂保持无副作用，符合 0.4.1 客户端插件约定。
 */
const STYLE_TAG_ID = 'dsh-remote-plugin/card.css'
const STYLE_TAG_DOM_ID = 'dsh-remote-styles'

function installCardStyles(): void {
  if (typeof document === 'undefined') return
  if (document.querySelector(`style[data-plugin-css="${STYLE_TAG_ID}"]`) !== null) return
  const tag = document.createElement('style')
  tag.id = STYLE_TAG_DOM_ID
  tag.dataset.plugin = 'dsh-remote-plugin'
  tag.dataset.pluginCss = STYLE_TAG_ID
  tag.textContent = CARD_CSS
  document.head.appendChild(tag)
}

function removeCardStyles(): void {
  if (typeof document === 'undefined') return
  document.getElementById(STYLE_TAG_DOM_ID)?.remove()
}

// ── 基础控件 ────────────────────────────────────────────────────────

/** WEB-06：role="switch" 语义 + 空格/回车键盘切换 + 可选无障碍名称。 */
function Toggle({ checked, onChange, ariaLabel }: { checked: boolean; onChange: (v: boolean) => void; ariaLabel?: string }) {
  const toggle = (): void => { onChange(!checked) }
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={ariaLabel}
      className={`dshr-toggle${checked ? ' on' : ''}`}
      onClick={toggle}
      onKeyDown={(event) => {
        // 显式键盘切换；preventDefault 抑制按钮原生激活，避免一次按键触发两下
        if (event.key === 'Enter' || event.key === ' ' || event.key === 'Spacebar') {
          event.preventDefault()
          toggle()
        }
      }}
    >
      <span className="dshr-toggle-thumb" />
    </button>
  )
}

/** WEB-06：label 用 htmlFor 与输入框关联，hint 走 aria-describedby。 */
function TextField({ label, value, onChange, hint, placeholder, password }: {
  label: string; value: string; onChange: (v: string) => void; hint?: string; placeholder?: string; password?: boolean
}) {
  const id = useId()
  const hintId = hint !== undefined ? `${id}-hint` : undefined
  return (
    <div className="dshr-field">
      <label className="dshr-label" htmlFor={id}>{label}</label>
      <input
        id={id}
        className="dshr-input"
        type={password === true ? 'password' : 'text'}
        autoComplete="off"
        spellCheck={false}
        placeholder={placeholder}
        value={value}
        aria-describedby={hintId}
        onChange={event => { onChange(event.target.value) }}
      />
      {hint !== undefined ? <span className="dshr-hint" id={hintId}>{hint}</span> : null}
    </div>
  )
}

function Row({ label, hint, children }: { label: string; hint?: string; children: React.ReactNode }) {
  return (
    <div className="dshr-row">
      <div className="dshr-row-info">
        <span className="dshr-label">{label}</span>
        {hint !== undefined ? <span className="dshr-hint">{hint}</span> : null}
      </div>
      {children}
    </div>
  )
}

/** 设置卡本体。0.4.1 的 plugins.bundle.config 渲染在 div 里。 */
export function DshRemoteSettingsCard({ as = 'div', defaultOpen = false, t }: { as?: 'li' | 'div'; defaultOpen?: boolean; t?: Translate } = {}) {
  const tr: Translate = t ?? fallbackTranslate
  const [open, setOpen] = useState(defaultOpen)
  const [form, setForm] = useState<any>(null)
  const [status, setStatus] = useState<any>(null)
  // WEB-03：统一忙碌锁，覆盖全部操作按钮（保存 与 重启网关）；
  // 值为在途操作类别，用于按钮文案与禁用判定。
  const [busy, setBusy] = useState<'save' | 'restart' | null>(null)
  const [message, setMessage] = useState<Notice | null>(null)
  const [authToken, setAuthToken] = useState('')
  const [visitorKey, setVisitorKey] = useState('')

  // WEB-03：两条请求链路各持一个 AbortController——
  // opAbortRef：配置读取 + 保存/重启（互斥操作）；
  // statusAbortRef：状态轮询。新请求发起时 abort 本链路旧请求；卸载时全断。
  const opAbortRef = useRef<AbortController | null>(null)
  const statusAbortRef = useRef<AbortController | null>(null)

  useEffect(() => () => {
    opAbortRef.current?.abort()
    statusAbortRef.current?.abort()
  }, [])

  const refreshStatus = useCallback(() => {
    const signal = beginRequest(statusAbortRef)
    fetchJson('/dsh-remote/status', { signal })
      .then(setStatus)
      .catch((error: unknown) => { if (!isAbortError(error)) setStatus(null) })
  }, [])

  useEffect(() => {
    const signal = beginRequest(opAbortRef)
    fetchJson('/dsh-remote/config', { signal })
      .then((payload) => {
        // 文件里可能只有部分键；用展示默认值补齐，避免受控组件抖动
        const merged = {
          ...{
            autoStart: true, listenHost: '127.0.0.1', listenPort: 18443,
            upstreamPort: 52392, autoFixUpstreamPort: true,
          },
          ...payload.config,
          frp: { ...payload.defaults.frp, serverAddr: '', ...payload.config?.frp },
        }
        setForm(merged)
        setAuthToken(typeof payload.secrets?.authToken === 'string' ? payload.secrets.authToken : '')
        setVisitorKey(typeof payload.secrets?.visitorKey === 'string' ? payload.secrets.visitorKey : '')
      })
      .catch((error: unknown) => {
        if (!isAbortError(error)) setMessage({ kind: 'err', key: 'configReadFailed', detail: error instanceof Error ? error.message : String(error) })
      })
    refreshStatus()
  }, [refreshStatus])

  useEffect(() => {
    // 忙碌期间暂停轮询：既避免轮询请求打断在途保存/重启，
    // 也避免重启过程中拿到的过渡态状态刷屏。
    if (!open || busy !== null) return undefined
    const timer = setInterval(refreshStatus, 5000)
    return () => { clearInterval(timer) }
  }, [open, busy, refreshStatus])

  const patchForm = (patch: any): void => {
    setForm((current: any) => ({ ...current, ...patch }))
  }

  const save = async (): Promise<void> => {
    if (busy !== null) return
    setMessage(null)
    if (form.frp.enabled) {
      const key = visitorKey.trim()
      if (!authToken.trim() || !key || !String(form.frp.serverAddr ?? '').trim()) {
        setMessage({ kind: 'err', key: 'configIncomplete' })
        return
      }
      if (!/^[\x21-\x7E]{8,512}$/.test(key)) {
        setMessage({ kind: 'err', key: 'visitorKeyInvalid' })
        return
      }
    }
    setBusy('save')
    const signal = beginRequest(opAbortRef)
    try {
      const payload: Record<string, unknown> = {
        autoStart: form.autoStart,
        autoFixUpstreamPort: true,
        listenHost: form.listenHost,
        listenPort: form.listenPort,
        frp: {
          enabled: form.frp.enabled,
          serverAddr: String(form.frp.serverAddr ?? '').trim(),
          serverPort: form.frp.serverPort,
          mode: form.frp.mode,
          entryEnabled: form.frp.entryEnabled,
          remotePort: form.frp.remotePort,
          name: String(form.frp.name ?? '').trim() || 'dsh-remote',
          tlsTrustedCaFile: String(form.frp.tlsTrustedCaFile ?? '').trim(),
          tlsServerName: String(form.frp.tlsServerName ?? '').trim(),
        },
      }
      if (form.frp.enabled) {
        payload.authToken = authToken.trim()
        payload.visitorKey = visitorKey.trim()
      }
      const result = await fetchJson('/dsh-remote/config', { method: 'POST', body: JSON.stringify(payload), signal })
      if (result.ok === true) {
        setMessage({ kind: 'ok', key: 'saved' })
        setTimeout(refreshStatus, 2500)
      } else {
        setMessage(Array.isArray(result.errors) && result.errors.length > 0
          ? { kind: 'err', key: 'saveFailedDetail', detail: result.errors.join('; ') }
          : { kind: 'err', key: 'saveFailed' })
      }
    } catch (error) {
      if (!isAbortError(error)) setMessage({ kind: 'err', key: 'saveFailedDetail', detail: String(error) })
    } finally {
      setBusy(null)
    }
  }

  const restartGateway = async (): Promise<void> => {
    if (busy !== null) return
    setMessage(null)
    setBusy('restart')
    const signal = beginRequest(opAbortRef)
    try {
      await fetchJson('/dsh-remote/restart', { method: 'POST', signal })
      setMessage({ kind: 'ok', key: 'restartSent' })
      setTimeout(refreshStatus, 3000)
    } catch (error) {
      if (!isAbortError(error)) setMessage({ kind: 'err', key: 'restartFailed', detail: String(error) })
    } finally {
      setBusy(null)
    }
  }

  const gatewayRunning = status?.gatewayRunning === true
  const tunnel = status?.tunnel ?? null
  const formAddr = String(form?.frp?.serverAddr ?? '').trim()
  const formPort = Number(form?.frp?.serverPort ?? 0)
  const formName = String(form?.frp?.name ?? '').trim() || 'dsh-remote'
  const proxies: Array<{ name: string; type: string; remotePort?: number }> = tunnel?.proxies ?? []
  const liveName = proxies.find(proxy => proxy.type === 'xtcp')?.name ?? proxies[0]?.name
  const entryProxy = proxies.find(proxy => proxy.type === 'tcp')
  const publicUrl = entryProxy && status?.config?.frp?.enabled === true && status?.gateway?.frp?.running === true
    ? `https://${String(tunnel.serverAddr)}:${String(entryProxy.remotePort)}/` : null
  const expectsEntry = form?.frp?.mode === 'entry' || form?.frp?.entryEnabled === true
  const tunnelMismatch = tunnel !== null
    && (formAddr !== String(tunnel.serverAddr ?? '')
      || formPort !== Number(tunnel.serverPort ?? 0)
      || (typeof liveName === 'string' && liveName.length > 0 && liveName !== formName)
      || !proxies.some(proxy => proxy.name === formName && proxy.type === (form.frp.mode === 'entry' ? 'tcp' : form.frp.mode))
      || (form.frp.mode === 'xtcp' && !proxies.some(proxy => proxy.name === `${formName}-stcp` && proxy.type === 'stcp'))
      || expectsEntry !== (entryProxy !== undefined)
      || (expectsEntry && form.frp.remotePort !== entryProxy?.remotePort))

  const Root = as
  return (
    <Root className={`dshr-card${open ? ' open' : ''}`}>
      <button type="button" className="dshr-head" aria-expanded={open} onClick={() => { setOpen(v => !v) }}>
        <span className="dshr-copy">
          <span className="dshr-name">{tr('pluginName')}</span>
          <span className="dshr-desc">
            {tr('description')}
            {status !== undefined && status !== null
              ? (
                <span className="dshr-desc-inline">
                  <span className={`dshr-dot${gatewayRunning ? ' ok' : ''}`} />
                  {gatewayRunning ? formatMessage(tr, 'gatewayRunningDevices', { count: String(status.deviceCount ?? '?') }) : tr('gatewayNotRunning')}
                </span>
              )
              : null}
          </span>
        </span>
        <span className="dshr-chevron" aria-hidden="true" />
      </button>

      {open && form === null && message !== null
        ? <div className="dshr-body"><div role="alert" className="dshr-note">{noticeText(tr, message)}</div></div>
        : null}
      {open && form !== null
        ? (
          <div className="dshr-body">
            {!gatewayRunning && typeof status?.gatewayLastError === 'string' && status.gatewayLastError.length > 0
              ? <div className="dshr-note">{formatMessage(tr, 'gatewayLastError', { detail: status.gatewayLastError })}</div>
              : null}
            <div className="dshr-section">{tr('sectionGeneral')}</div>
            <Row label={tr('autoStartLabel')}>
              <Toggle checked={form.autoStart} ariaLabel={tr('autoStartLabel')} onChange={v => { patchForm({ autoStart: v }) }} />
            </Row>

            <div className="dshr-section">{tr('sectionTunnel')}</div>
            <Row label={tr('enableFrpLabel')} hint={tr('enableFrpHint')}>
              <Toggle checked={form.frp.enabled} ariaLabel={tr('enableFrpLabel')} onChange={v => { patchForm({ frp: { ...form.frp, enabled: v } }) }} />
            </Row>
            {form.frp.enabled
              ? (
                <>
                  <TextField
                    label={tr('vpsAddressLabel')}
                    placeholder={tr('vpsAddressPlaceholder')}
                    value={form.frp.serverAddr}
                    onChange={v => { patchForm({ frp: { ...form.frp, serverAddr: v } }) }}
                  />
                  <TextField
                    label={tr('controlPortLabel')}
                    placeholder="7000"
                    value={String(form.frp.serverPort ?? '')}
                    onChange={v => {
                      const n = Number(v)
                      patchForm({ frp: { ...form.frp, serverPort: Number.isFinite(n) ? n : 0 } })
                    }}
                    hint={tr('controlPortHint')}
                  />
                  <TextField
                    label={tr('tunnelNameLabel')}
                    placeholder="dsh-remote"
                    value={form.frp.name ?? ''}
                    onChange={v => { patchForm({ frp: { ...form.frp, name: v } }) }}
                    hint={tr('tunnelNameHint')}
                  />
                  <Row label={tr('tunnelModeLabel')}>
                    <select className="dshr-input" aria-label={tr('tunnelModeLabel')} value={form.frp.mode}
                      onChange={event => { patchForm({ frp: { ...form.frp, mode: event.target.value } }) }}>
                      <option value="xtcp">{tr('modeXtcp')}</option>
                      <option value="stcp">{tr('modeStcp')}</option>
                      <option value="entry">{tr('modeEntry')}</option>
                    </select>
                  </Row>
                  {form.frp.mode !== 'entry'
                    ? <Row label={tr('entryEnabledLabel')} hint={tr('entryEnabledHint')}>
                        <Toggle checked={form.frp.entryEnabled} ariaLabel={tr('entryEnabledLabel')}
                          onChange={v => { patchForm({ frp: { ...form.frp, entryEnabled: v } }) }} />
                      </Row>
                    : null}
                  {expectsEntry
                    ? <TextField label={tr('entryPortLabel')} placeholder="8443" value={String(form.frp.remotePort ?? '')}
                        onChange={v => { patchForm({ frp: { ...form.frp, remotePort: Number(v) } }) }}
                        hint={tr('entryPortHint')} />
                    : null}
                  <TextField
                    label={tr('authTokenLabel')}
                    password
                    value={authToken}
                    onChange={setAuthToken}
                    hint={tr('authTokenHint')}
                  />
                  <TextField
                    label={tr('visitorKeyLabel')}
                    password
                    value={visitorKey}
                    onChange={setVisitorKey}
                    hint={tr('visitorKeyHint')}
                  />
                  <TextField
                    label={tr('caFileLabel')}
                    value={String(form.frp.tlsTrustedCaFile ?? '')}
                    onChange={v => { patchForm({ frp: { ...form.frp, tlsTrustedCaFile: v } }) }}
                    hint={tr('caFileHint')}
                  />
                  <TextField
                    label={tr('certNameLabel')}
                    value={String(form.frp.tlsServerName ?? '')}
                    onChange={v => { patchForm({ frp: { ...form.frp, tlsServerName: v } }) }}
                    hint={tr('certNameHint')}
                  />
                  {tunnel !== null
                    ? (
                      <div className="dshr-tunnel">
                        <span className="dshr-label">{tr('tunnelGenerated')}</span>
                        <p className="dshr-hint">{tr('tunnelGeneratedHint')}</p>
                        <div className="dshr-proxy">
                          {`${String(tunnel.serverAddr)}:${String(tunnel.serverPort)}`}
                          {"\n"}
                          {Array.isArray(tunnel.proxies) && tunnel.proxies.length > 0
                            ? proxies.map(proxy => `${proxy.name} · ${proxy.type}${proxy.remotePort ? ` · ${tr('publicPort')} ${proxy.remotePort}` : ''}`).join("\n")
                            : tr('tunnelNoProxies')}
                          {"\n"}
                          {tunnel.dualProxy === true ? tr('tunnelDual') : ""}
                        </div>
                        {tunnelMismatch
                          ? <div className="dshr-note">{tr('tunnelMismatch')}</div>
                          : null}
                      </div>
                    )
                    : <p className="dshr-hint">{tr('tunnelMissing')}</p>}
                </>
              )
              : null}

            <div className="dshr-actions">
              <button type="button" className="dshr-btn primary" disabled={busy !== null} onClick={() => { void save() }}>
                {busy === 'save' ? tr('savingButton') : tr('saveButton')}
              </button>
              <button type="button" className="dshr-btn" disabled={busy !== null} onClick={() => { void restartGateway() }}>
                {busy === 'restart' ? tr('restartingButton') : tr('restartButton')}
              </button>
            </div>

            {publicUrl !== null ? <div className="dshr-code">{tr('publicUrlLabel')}<a href={publicUrl} target="_blank" rel="noreferrer">{publicUrl}</a><p className="dshr-hint">{tr('publicUrlHint')}</p></div> : null}

            {message !== null ? <div className={`dshr-note${message.kind === 'ok' ? ' ok' : ''}`}>{noticeText(tr, message)}</div> : null}
          </div>
        )
        : null}
    </Root>
  )
}

/** 插件管理详情页（插件 → 已安装 → dsh-remote-plugin → 设置）：直接展开渲染。 */
function DshRemoteBundleConfig({ t }: { t?: Translate } = {}) {
  return <DshRemoteSettingsCard as="div" defaultOpen t={t} />
}

/** 必需服务：槽位注册器与本地化字典。移动端适配由 Android App 注入完成（见 android 壳），插件不再参与。 */
export const inject = ['slots', 'locale']
export const name = 'dsh-remote-plugin'

export function apply(ctx: ClientContext): void {
  installCardStyles()
  ctx.effect?.(() => {
    installCardStyles()
    return removeCardStyles
  }, 'dsh-remote-plugin: card styles')
  // 界面文案统一走 Client locale 服务：注册 en / zh 字典，再绑定本命名空间。
  for (const [locale, dict] of Object.entries(DICTS)) {
    try {
      const setup = () => ctx.locale.register(NS, locale, dict)
      if (typeof ctx.effect === 'function') ctx.effect(setup, `dsh-remote-plugin: locale ${locale}`)
      else setup()
    } catch { /* 宿主不支持的 locale id */ }
  }
  const t = ctx.locale.bind(NS)
  // plugins.bundle.config 由插件页 main 条目声明，只在该页挂载期间存在。
  // inject 会等到声明生效再 register，声明折叠后卸掉贡献，再次声明时重装。
  ctx.slots.inject('plugins.bundle.config', () => ctx.slots.register(
    { name: 'plugins.bundle.config', key: 'dsh-remote-plugin' },
    ((props: Record<string, unknown>) => <DshRemoteBundleConfig {...props} t={t} />) as never,
  ))

  // Optional zero-WebView UI extension discovery for native Android clients:
  // reports registered third-party sidebar panels, right-sidebar tabs, plugin
  // detail actions, and toolview hooks (excluding @deepseek-ai/* and built-ins).
  if (
    typeof window !== 'undefined'
    && typeof fetch === 'function'
    && typeof (ctx.slots as unknown as { entriesOfSlot?: unknown })?.entriesOfSlot === 'function'
  ) {
    const EXCLUDED = new Set(['plugins', 'plugin-manager', 'automations', 'schedules', 'schedule', 'dsh-remote', 'dsh-remote-plugin', 'dsh-meter'])
    const isExcluded = (id: string): boolean => !id || id.startsWith('@deepseek-ai/') || EXCLUDED.has(id)
    const resolveLabel = (label: unknown, fallback: string): string => {
      try {
        if (typeof label === 'function') {
          const out = (label as () => unknown)()
          if (typeof out === 'string' && out.trim()) return out.trim().slice(0, 80)
        } else if (typeof label === 'string' && label.trim()) {
          return label.trim().slice(0, 80)
        }
      } catch {}
      return fallback
    }
    const readEntries = (slotName: string): Array<{ options?: Record<string, unknown> }> => {
      try {
        const slots = ctx.slots as unknown as { entriesOfSlot?: (name: string) => unknown }
        const raw = slots.entriesOfSlot?.(slotName)
        return Array.isArray(raw) ? raw : []
      } catch {
        return []
      }
    }
    const collectCatalog = () => {
      const bootRev = String((window as unknown as { __DSH_BOOT__?: { rev?: unknown } }).__DSH_BOOT__?.rev ?? '').slice(0, 128)
      const sidebarPanels = readEntries('sidebar.panellist')
        .map((entry) => {
          const opt = entry?.options ?? {}
          const panelId = typeof opt.id === 'string' ? opt.id.trim() : ''
          if (isExcluded(panelId)) return null
          const label = resolveLabel(opt.label, panelId)
          const order = typeof opt.order === 'number' && Number.isFinite(opt.order) ? Math.trunc(opt.order) : 50
          let svgMarkup: string | undefined
          if (typeof document !== 'undefined') {
            const escaped = typeof CSS !== 'undefined' && typeof CSS.escape === 'function'
              ? CSS.escape(label)
              : label.replace(/"/g, '\\"')
            const svg = document.querySelector(`nav button[aria-label="${escaped}"] svg`)
            if (svg && typeof svg.outerHTML === 'string' && svg.outerHTML.length <= 8192) {
              svgMarkup = svg.outerHTML
            }
          }
          return {
            panelId,
            packageName: panelId,
            label,
            order,
            ...(svgMarkup ? { svgMarkup } : {}),
          }
        })
        .filter((x): x is NonNullable<typeof x> => x !== null)
        .sort((a, b) => a.order - b.order)

      const rightTabs: Array<{ tabKindId: string; packageName: string; title: string }> = []
      try {
        const ctxGet = (ctx as unknown as { get?: (name: string) => unknown }).get
        const tabRegistry = typeof ctxGet === 'function' ? ctxGet('sidebarRightTabs') as { entries?: () => unknown } | undefined : undefined
        const entries = tabRegistry?.entries?.()
        if (Array.isArray(entries)) {
          for (const item of entries) {
            if (!item || typeof item !== 'object') continue
            const rec = item as Record<string, unknown>
            if (rec.priority !== 'extension') continue
            const tabKindId = typeof rec.id === 'string' ? rec.id.trim() : ''
            if (isExcluded(tabKindId)) continue
            rightTabs.push({ tabKindId, packageName: tabKindId, title: resolveLabel(rec.title, tabKindId) })
          }
        }
      } catch {}

      const detailActions: Array<{ actionId: string; packageName: string; label: string; slotKind: string }> = []
      for (const slotKind of ['plugins.detail.actions', 'plugins.bundle.config']) {
        for (const entry of readEntries(slotKind)) {
          const opt = entry?.options ?? {}
          const key = typeof opt.key === 'string' ? opt.key.trim() : ''
          const id = typeof opt.id === 'string' ? opt.id.trim() : key
          const pkg = key || id
          if (isExcluded(pkg) || !id) continue
          detailActions.push({ actionId: id, packageName: pkg, label: resolveLabel(opt.label, t('configLabel')), slotKind })
        }
      }

      const toolViews = readEntries('tool.call.toolview')
        .map((entry) => {
          const opt = entry?.options ?? {}
          const toolName = typeof opt.key === 'string' ? opt.key.trim() : ''
          if (!toolName) return null
          return { toolName, packageName: 'extension' }
        })
        .filter((x): x is NonNullable<typeof x> => x !== null)

      return { bootRev, sidebarPanels, rightTabs, detailActions, toolViews }
    }

    let timer: ReturnType<typeof setTimeout> | undefined
    let disposed = false
    let lastHash = ''
    const postCatalog = () => {
      if (disposed) return
      try {
        const catalog = collectCatalog()
        const json = JSON.stringify({ catalog })
        if (json === lastHash) return
        lastHash = json
        void fetch('/dsh-remote/ui-extensions', {
          method: 'POST',
          headers: { 'content-type': 'application/json' },
          body: json,
        }).catch(() => {})
      } catch {}
    }
    const scheduleSync = () => {
      if (disposed) return
      if (timer !== undefined) clearTimeout(timer)
      timer = setTimeout(postCatalog, 700)
    }
    const unsubs: Array<() => void> = []
    const slots = ctx.slots as unknown as { subscribe?: (slot: string, fn: () => void) => (() => void) | void }
    if (typeof slots.subscribe === 'function') {
      for (const slot of ['sidebar.panellist', 'plugins.detail.actions', 'plugins.bundle.config', 'tool.call.toolview']) {
        // 必须作为方法调用：0.4.1 SlotRegistry.subscribe 读 this._core，拆出来会丢 this。
        const off = slots.subscribe(slot, scheduleSync)
        if (typeof off === 'function') unsubs.push(off)
      }
    }
    scheduleSync()
    ctx.effect?.(() => () => {
      disposed = true
      if (timer !== undefined) clearTimeout(timer)
      for (const off of unsubs) {
        try { off() } catch {}
      }
    }, 'dsh-remote-plugin: ui-extensions sync')
  }
}
