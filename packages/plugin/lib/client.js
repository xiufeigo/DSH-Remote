window.__ModuleLoader__.load({ id: "dsh-remote-plugin", factory: (require) => { var module = { exports: {} }; var exports = module.exports;
Object.defineProperty(exports, Symbol.toStringTag, { value: "Module" });
let react = require("react");
let react_jsx_runtime = require("react/jsx-runtime");
//#region src/client/index.tsx
/**
* DSH-Remote —— 浏览器半边：设置 → 插件 里的配置卡片。
*
* 与 dsh-explorer 同一套接入方式：slots.inject("settings.plugin.item") 注册卡片；
* 0.2.0+ 宿主该卡片槽改版为 settings.plugins.tab 列表槽，这里双槽位注册、
* 两代宿主各取所需（详见 apply() 内注释）。
* 数据不走 localStorage（那些值必须落在 PC 的 config.json），而是通过插件宿主
* 半边注册在 DSH webServer 上的 /dsh-remote/config 路由读写，保存后宿主会
* 自动重启网关子进程生效。
*
* 移动端（Android App）的页面适配不在本插件：App 会在页面加载完成后注入
* res/raw/mobile.js，对任何官方 DSH Web（装或不装本插件）完成 rail 隐藏、
* 鲸鱼侧栏入口、设置底部 sheet 和系统栏避让。这里只保留桌面设置卡片。
*
* 视觉与原生插件卡对齐（同 dsh-explorer 的做法）：官方 PluginCard 所在包不在
* 模块表上、无法 require，因此自绘同款结构并注入样式表；类名全局前缀 dshr-*，
* 颜色全部走 --dsw-alias-* 主题变量，深浅色自适应。
*/
async function fetchJson(path, init) {
	const response = await fetch(path, {
		...init,
		headers: {
			"content-type": "application/json",
			...init?.headers ?? {}
		}
	});
	const payload = await response.json();
	if (!response.ok) {
		const reason = Array.isArray(payload?.errors) ? payload.errors.join("；") : payload?.error;
		throw new Error(reason || `HTTP ${response.status}`);
	}
	return payload;
}
/** fetch 被 AbortController 中止时的拒绝原因；这类失败不应向用户报错。 */
function isAbortError(error) {
	return typeof error === "object" && error !== null && error.name === "AbortError";
}
/**
* WEB-03：请求级 AbortController —— 发起新请求前先 abort 同一链路里的旧请求
* （慢响应不得覆盖新输入），返回新请求的 signal；组件卸载时同样 abort。
*/
function beginRequest(ref) {
	ref.current?.abort();
	const controller = new AbortController();
	ref.current = controller;
	return controller.signal;
}
const CARD_CSS = `
.dshr-card {
  list-style: none;
  border: 1px solid var(--dsw-alias-border-l2, rgba(20, 20, 30, 0.18));
  border-radius: 12px;
  background: var(--dsw-alias-bg-layer-3, #fff);
  color: var(--dsw-alias-label-primary, #1b1b1f);
  transition: border-color .16s, background .16s;
}
.dshr-card:hover { border-color: var(--dsw-alias-label-dimmed, #9a9aa3); }
.dshr-card.open {
  background: var(--dsw-alias-bg-layer-2, #ececee);
  border-color: var(--dsw-alias-label-dimmed, #9a9aa3);
}
.dshr-head {
  width: 100%; appearance: none; border: 0; background: none; font: inherit;
  color: inherit; text-align: left; cursor: pointer; border-radius: 12px;
  display: flex; align-items: center; gap: 12px; padding: 14px 16px;
}
.dshr-copy { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 4px; }
.dshr-name { font-size: 15px; font-weight: 600; line-height: 1.4; }
.dshr-desc { font-size: 13px; line-height: 1.5; color: var(--dsw-alias-label-tertiary, #8b8b93); }
.dshr-desc-inline { display: inline-flex; align-items: center; gap: 6px; margin-left: 8px; }
.dshr-dot {
  width: 8px; height: 8px; border-radius: 50%; display: inline-block;
  background: var(--dsw-alias-label-tertiary, #8b8b93);
}
.dshr-dot.ok { background: var(--dsw-alias-state-success-primary, #2e9e5b); }
.dshr-chevron {
  flex: none; width: 8px; height: 8px; margin-right: 4px;
  border-right: 1.5px solid var(--dsw-alias-label-tertiary, #8b8b93);
  border-bottom: 1.5px solid var(--dsw-alias-label-tertiary, #8b8b93);
  transform: rotate(45deg); transition: transform .16s;
}
.dshr-card.open .dshr-chevron { transform: rotate(225deg); }
.dshr-body {
  border-top: 1px solid var(--dsw-alias-border-l2, rgba(20, 20, 30, 0.18));
  margin: 0 16px; padding-bottom: 12px;
}
.dshr-section {
  font-size: 13px; font-weight: 600; line-height: 1.5;
  color: var(--dsw-alias-label-secondary, #62626b);
  padding: 12px 0 4px; border-top: 1px solid rgba(20, 20, 30, 0.12);
}
.dshr-body > .dshr-section:first-child { border-top: none; padding-top: 8px; }
.dshr-row {
  display: flex; align-items: center; justify-content: space-between;
  gap: 12px; padding: 10px 0;
}
.dshr-row-info { flex: 1 1 auto; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.dshr-label { font-size: 13px; font-weight: 500; line-height: 1.5; }
.dshr-hint { margin: 0; font-size: 12px; line-height: 1.5; color: var(--dsw-alias-label-tertiary, #8b8b93); }
.dshr-input {
  height: 34px; padding: 0 12px; border: 1px solid var(--dsw-alias-border-l2, rgba(20, 20, 30, 0.18));
  border-radius: 8px; background: var(--dsw-alias-bg-layer-3, #fff);
  font: inherit; font-size: 13px; color: inherit;
}
select.dshr-input { width: 220px; max-width: 100%; }
input.dshr-input[type="number"] { width: 130px; }
.dshr-field { display: flex; flex-direction: column; gap: 4px; padding: 10px 0; }
.dshr-field .dshr-input { width: 100%; max-width: 360px; height: 34px; }
.dshr-input:focus-visible { outline: none; border-color: var(--dsw-alias-brand-primary, #3f6df5); }
.dshr-toggle {
  flex: none; position: relative; width: 40px; height: 22px; border-radius: 11px;
  border: none; padding: 2px; cursor: pointer;
  background: var(--dsw-alias-border-l2, rgba(20, 20, 30, 0.18));
  transition: background .16s;
}
.dshr-toggle.on { background: var(--dsw-alias-brand-primary, #3f6df5); }
.dshr-toggle-thumb {
  display: block; width: 18px; height: 18px; border-radius: 50%; background: #fff;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.18); transition: transform .16s;
}
.dshr-toggle.on .dshr-toggle-thumb { transform: translateX(18px); }
.dshr-actions { display: flex; gap: 8px; padding: 8px 0 4px; flex-wrap: wrap; }
.dshr-btn {
  appearance: none; border: 1px solid var(--dsw-alias-border-l2, rgba(20, 20, 30, 0.18));
  border-radius: 8px; padding: 6px 14px; font: inherit; font-size: 13px;
  background: none; color: var(--dsw-alias-label-secondary, #62626b); cursor: pointer;
}
.dshr-btn:hover:not(:disabled) { color: inherit; border-color: var(--dsw-alias-label-dimmed, #9a9aa3); }
.dshr-btn:disabled { opacity: 0.4; cursor: default; }
.dshr-btn.primary {
  background: var(--dsw-alias-brand-primary, #3f6df5);
  border-color: var(--dsw-alias-brand-primary, #3f6df5); color: #fff;
}
.dshr-code {
  margin-top: 8px; padding: 10px 12px; border-radius: 8px; font-size: 13px;
  background: var(--dsw-alias-bg-layer-1, #f6f6f7);
  border: 1px solid var(--dsw-alias-border-l2, rgba(20, 20, 30, 0.18));
}
.dshr-tunnel {
  margin: 8px 0 4px; padding: 10px 12px; border-radius: 8px;
  background: var(--dsw-alias-bg-layer-1, #f6f6f7);
  border: 1px solid var(--dsw-alias-border-l2, rgba(20, 20, 30, 0.18));
}
.dshr-proxy {
  margin: 6px 0 0; font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  font-size: 12px; line-height: 1.65; white-space: pre-wrap; word-break: break-all;
}
.dshr-note { color: var(--dsw-alias-state-error-primary, #d5433e); font-size: 12px; margin-top: 6px; }
.dshr-note.ok { color: var(--dsw-alias-state-success-primary, #2e9e5b); }
`;
/**
* 工厂物化时安装一次；loader dispose 时会一并清理插件样式标签。
* PLG-07：另给固定 DOM id，apply() 里按 id 在 ctx dispose 时兜底移除，
* 防 HMR 重载/插件卸载路径下重复注入。
*/
const STYLE_TAG_ID = "dsh-remote-plugin/card.css";
const STYLE_TAG_DOM_ID = "dsh-remote-styles";
if (typeof document !== "undefined" && document.querySelector(`style[data-plugin-css="${STYLE_TAG_ID}"]`) === null) {
	const tag = document.createElement("style");
	tag.id = STYLE_TAG_DOM_ID;
	tag.dataset.plugin = "dsh-remote-plugin";
	tag.dataset.pluginCss = STYLE_TAG_ID;
	tag.textContent = CARD_CSS;
	document.head.appendChild(tag);
}
/** WEB-06：role="switch" 语义 + 空格/回车键盘切换 + 可选无障碍名称。 */
function Toggle({ checked, onChange, ariaLabel }) {
	const toggle = () => {
		onChange(!checked);
	};
	return /* @__PURE__ */ (0, react_jsx_runtime.jsx)("button", {
		type: "button",
		role: "switch",
		"aria-checked": checked,
		"aria-label": ariaLabel,
		className: `dshr-toggle${checked ? " on" : ""}`,
		onClick: toggle,
		onKeyDown: (event) => {
			if (event.key === "Enter" || event.key === " " || event.key === "Spacebar") {
				event.preventDefault();
				toggle();
			}
		},
		children: /* @__PURE__ */ (0, react_jsx_runtime.jsx)("span", { className: "dshr-toggle-thumb" })
	});
}
/** WEB-06：label 用 htmlFor 与输入框关联，hint 走 aria-describedby。 */
function TextField({ label, value, onChange, hint, placeholder, password }) {
	const id = (0, react.useId)();
	const hintId = hint !== void 0 ? `${id}-hint` : void 0;
	return /* @__PURE__ */ (0, react_jsx_runtime.jsxs)("div", {
		className: "dshr-field",
		children: [
			/* @__PURE__ */ (0, react_jsx_runtime.jsx)("label", {
				className: "dshr-label",
				htmlFor: id,
				children: label
			}),
			/* @__PURE__ */ (0, react_jsx_runtime.jsx)("input", {
				id,
				className: "dshr-input",
				type: password === true ? "password" : "text",
				autoComplete: "off",
				spellCheck: false,
				placeholder,
				value,
				"aria-describedby": hintId,
				onChange: (event) => {
					onChange(event.target.value);
				}
			}),
			hint !== void 0 ? /* @__PURE__ */ (0, react_jsx_runtime.jsx)("span", {
				className: "dshr-hint",
				id: hintId,
				children: hint
			}) : null
		]
	});
}
function Row({ label, hint, children }) {
	return /* @__PURE__ */ (0, react_jsx_runtime.jsxs)("div", {
		className: "dshr-row",
		children: [/* @__PURE__ */ (0, react_jsx_runtime.jsxs)("div", {
			className: "dshr-row-info",
			children: [/* @__PURE__ */ (0, react_jsx_runtime.jsx)("span", {
				className: "dshr-label",
				children: label
			}), hint !== void 0 ? /* @__PURE__ */ (0, react_jsx_runtime.jsx)("span", {
				className: "dshr-hint",
				children: hint
			}) : null]
		}), children]
	});
}
/** 设置 → 插件 页的 DSH Remote 卡片。 */
/**
* 设置卡本体。`as` 参数化根元素：0.1.x 宿主的 settings.plugin.item 列表槽
* 渲染在 <ul> 里（语义根 <li>），0.2.x 的 settings.plugins.tab 渲染在
* div.panel 里（语义根 <div>）——见 apply() 的双槽位注册。
*/
function DshRemoteSettingsCard({ as = "li", defaultOpen = false } = {}) {
	const [open, setOpen] = (0, react.useState)(defaultOpen);
	const [form, setForm] = (0, react.useState)(null);
	const [status, setStatus] = (0, react.useState)(null);
	const [busy, setBusy] = (0, react.useState)(null);
	const [message, setMessage] = (0, react.useState)(null);
	const [authToken, setAuthToken] = (0, react.useState)("");
	const [visitorKey, setVisitorKey] = (0, react.useState)("");
	const opAbortRef = (0, react.useRef)(null);
	const statusAbortRef = (0, react.useRef)(null);
	(0, react.useEffect)(() => () => {
		opAbortRef.current?.abort();
		statusAbortRef.current?.abort();
	}, []);
	const refreshStatus = (0, react.useCallback)(() => {
		fetchJson("/dsh-remote/status", { signal: beginRequest(statusAbortRef) }).then(setStatus).catch((error) => {
			if (!isAbortError(error)) setStatus(null);
		});
	}, []);
	(0, react.useEffect)(() => {
		fetchJson("/dsh-remote/config", { signal: beginRequest(opAbortRef) }).then((payload) => {
			const merged = {
				autoStart: true,
				listenHost: "127.0.0.1",
				listenPort: 18443,
				upstreamPort: 52392,
				autoFixUpstreamPort: true,
				...payload.config,
				frp: {
					...payload.defaults.frp,
					serverAddr: "",
					...payload.config?.frp
				}
			};
			setForm(merged);
			setAuthToken(typeof payload.secrets?.authToken === "string" ? payload.secrets.authToken : "");
			setVisitorKey(typeof payload.secrets?.visitorKey === "string" ? payload.secrets.visitorKey : "");
		}).catch((error) => {
			if (!isAbortError(error)) setMessage({
				kind: "err",
				text: `读取配置失败，${error instanceof Error ? error.message : String(error)}`
			});
		});
		refreshStatus();
	}, [refreshStatus]);
	(0, react.useEffect)(() => {
		if (!open || busy !== null) return void 0;
		const timer = setInterval(refreshStatus, 5e3);
		return () => {
			clearInterval(timer);
		};
	}, [
		open,
		busy,
		refreshStatus
	]);
	const patchForm = (patch) => {
		setForm((current) => ({
			...current,
			...patch
		}));
	};
	const save = async () => {
		if (busy !== null) return;
		setMessage(null);
		if (form.frp.enabled) {
			const key = visitorKey.trim();
			if (!authToken.trim() || !key || !String(form.frp.serverAddr ?? "").trim()) {
				setMessage({
					kind: "err",
					text: "请填写 VPS 地址、登录密钥和访客密钥"
				});
				return;
			}
			if (!/^[\x21-\x7E]{8,512}$/.test(key)) {
				setMessage({
					kind: "err",
					text: "访客密钥至少 8 位，且只能使用可见 ASCII 字符"
				});
				return;
			}
		}
		setBusy("save");
		const signal = beginRequest(opAbortRef);
		try {
			const payload = {
				autoStart: form.autoStart,
				autoFixUpstreamPort: true,
				listenHost: form.listenHost,
				listenPort: form.listenPort,
				frp: {
					enabled: form.frp.enabled,
					serverAddr: String(form.frp.serverAddr ?? "").trim(),
					serverPort: form.frp.serverPort,
					mode: form.frp.mode,
					entryEnabled: form.frp.entryEnabled,
					remotePort: form.frp.remotePort,
					name: String(form.frp.name ?? "").trim() || "dsh-remote",
					tlsTrustedCaFile: String(form.frp.tlsTrustedCaFile ?? "").trim(),
					tlsServerName: String(form.frp.tlsServerName ?? "").trim()
				}
			};
			if (form.frp.enabled) {
				payload.authToken = authToken.trim();
				payload.visitorKey = visitorKey.trim();
			}
			const result = await fetchJson("/dsh-remote/config", {
				method: "POST",
				body: JSON.stringify(payload),
				signal
			});
			if (result.ok === true) {
				setMessage({
					kind: "ok",
					text: "已保存并重启网关（几秒后生效）"
				});
				setTimeout(refreshStatus, 2500);
			} else setMessage({
				kind: "err",
				text: Array.isArray(result.errors) ? result.errors.join("；") : "保存失败"
			});
		} catch (error) {
			if (!isAbortError(error)) setMessage({
				kind: "err",
				text: `保存失败：${String(error)}`
			});
		} finally {
			setBusy(null);
		}
	};
	const restartGateway = async () => {
		if (busy !== null) return;
		setMessage(null);
		setBusy("restart");
		const signal = beginRequest(opAbortRef);
		try {
			await fetchJson("/dsh-remote/restart", {
				method: "POST",
				signal
			});
			setMessage({
				kind: "ok",
				text: "重启指令已发出"
			});
			setTimeout(refreshStatus, 3e3);
		} catch (error) {
			if (!isAbortError(error)) setMessage({
				kind: "err",
				text: `重启失败：${String(error)}`
			});
		} finally {
			setBusy(null);
		}
	};
	const gatewayRunning = status?.gatewayRunning === true;
	const tunnel = status?.tunnel ?? null;
	const formAddr = String(form?.frp?.serverAddr ?? "").trim();
	const formPort = Number(form?.frp?.serverPort ?? 0);
	const formName = String(form?.frp?.name ?? "").trim() || "dsh-remote";
	const proxies = tunnel?.proxies ?? [];
	const liveName = proxies.find((proxy) => proxy.type === "xtcp")?.name ?? proxies[0]?.name;
	const entryProxy = proxies.find((proxy) => proxy.type === "tcp");
	const publicUrl = entryProxy && status?.config?.frp?.enabled === true && status?.gateway?.frp?.running === true ? `https://${String(tunnel.serverAddr)}:${String(entryProxy.remotePort)}/` : null;
	const expectsEntry = form?.frp?.mode === "entry" || form?.frp?.entryEnabled === true;
	const tunnelMismatch = tunnel !== null && (formAddr !== String(tunnel.serverAddr ?? "") || formPort !== Number(tunnel.serverPort ?? 0) || typeof liveName === "string" && liveName.length > 0 && liveName !== formName || !proxies.some((proxy) => proxy.name === formName && proxy.type === (form.frp.mode === "entry" ? "tcp" : form.frp.mode)) || form.frp.mode === "xtcp" && !proxies.some((proxy) => proxy.name === `${formName}-stcp` && proxy.type === "stcp") || expectsEntry !== (entryProxy !== void 0) || expectsEntry && form.frp.remotePort !== entryProxy?.remotePort);
	return /* @__PURE__ */ (0, react_jsx_runtime.jsxs)(as, {
		className: `dshr-card${open ? " open" : ""}`,
		children: [
			/* @__PURE__ */ (0, react_jsx_runtime.jsxs)("button", {
				type: "button",
				className: "dshr-head",
				"aria-expanded": open,
				onClick: () => {
					setOpen((v) => !v);
				},
				children: [/* @__PURE__ */ (0, react_jsx_runtime.jsxs)("span", {
					className: "dshr-copy",
					children: [/* @__PURE__ */ (0, react_jsx_runtime.jsx)("span", {
						className: "dshr-name",
						children: "DSH Remote"
					}), /* @__PURE__ */ (0, react_jsx_runtime.jsxs)("span", {
						className: "dshr-desc",
						children: ["手机远程访问本机 DSH：支持 xtcp + stcp 访客通道，并可同时启用指定公网端口供浏览器访问。", status !== void 0 && status !== null ? /* @__PURE__ */ (0, react_jsx_runtime.jsxs)("span", {
							className: "dshr-desc-inline",
							children: [/* @__PURE__ */ (0, react_jsx_runtime.jsx)("span", { className: `dshr-dot${gatewayRunning ? " ok" : ""}` }), gatewayRunning ? `运行中 · ${String(status.deviceCount ?? "?")} 台设备` : "网关未运行"]
						}) : null]
					})]
				}), /* @__PURE__ */ (0, react_jsx_runtime.jsx)("span", {
					className: "dshr-chevron",
					"aria-hidden": "true"
				})]
			}),
			open && form === null && message !== null ? /* @__PURE__ */ (0, react_jsx_runtime.jsx)("div", {
				className: "dshr-body",
				children: /* @__PURE__ */ (0, react_jsx_runtime.jsx)("div", {
					role: "alert",
					className: "dshr-note",
					children: message.text
				})
			}) : null,
			open && form !== null ? /* @__PURE__ */ (0, react_jsx_runtime.jsxs)("div", {
				className: "dshr-body",
				children: [
					!gatewayRunning && typeof status?.gatewayLastError === "string" && status.gatewayLastError.length > 0 ? /* @__PURE__ */ (0, react_jsx_runtime.jsxs)("div", {
						className: "dshr-note",
						children: ["上次启动网关失败：", status.gatewayLastError]
					}) : null,
					/* @__PURE__ */ (0, react_jsx_runtime.jsx)("div", {
						className: "dshr-section",
						children: "常规"
					}),
					/* @__PURE__ */ (0, react_jsx_runtime.jsx)(Row, {
						label: "DSH 启动时自动拉起网关",
						children: /* @__PURE__ */ (0, react_jsx_runtime.jsx)(Toggle, {
							checked: form.autoStart,
							ariaLabel: "DSH 启动时自动拉起网关",
							onChange: (v) => {
								patchForm({ autoStart: v });
							}
						})
					}),
					/* @__PURE__ */ (0, react_jsx_runtime.jsx)("div", {
						className: "dshr-section",
						children: "远程隧道"
					}),
					/* @__PURE__ */ (0, react_jsx_runtime.jsx)(Row, {
						label: "启用 frp 隧道",
						hint: "需要 VPS 上已部署 frps；手机凭访客密钥连入，无需扫码",
						children: /* @__PURE__ */ (0, react_jsx_runtime.jsx)(Toggle, {
							checked: form.frp.enabled,
							ariaLabel: "启用 frp 隧道",
							onChange: (v) => {
								patchForm({ frp: {
									...form.frp,
									enabled: v
								} });
							}
						})
					}),
					form.frp.enabled ? /* @__PURE__ */ (0, react_jsx_runtime.jsxs)(react_jsx_runtime.Fragment, { children: [
						/* @__PURE__ */ (0, react_jsx_runtime.jsx)(TextField, {
							label: "VPS 地址",
							placeholder: "例如 1.2.3.4",
							value: form.frp.serverAddr,
							onChange: (v) => {
								patchForm({ frp: {
									...form.frp,
									serverAddr: v
								} });
							}
						}),
						/* @__PURE__ */ (0, react_jsx_runtime.jsx)(TextField, {
							label: "控制端口",
							placeholder: "7000",
							value: String(form.frp.serverPort ?? ""),
							onChange: (v) => {
								const n = Number(v);
								patchForm({ frp: {
									...form.frp,
									serverPort: Number.isFinite(n) ? n : 0
								} });
							},
							hint: "必须与 VPS frps.toml 的 bindPort 完全一致，不是默认 7000"
						}),
						/* @__PURE__ */ (0, react_jsx_runtime.jsx)(TextField, {
							label: "隧道名",
							placeholder: "dsh-remote",
							value: form.frp.name ?? "",
							onChange: (v) => {
								patchForm({ frp: {
									...form.frp,
									name: v
								} });
							},
							hint: "写进 frps 的 proxy 名。多人共用一台 VPS 时必须互不相同；手机填同一名字（扫码会自动带上）。仅字母开头，字母数字和 - _，最多 32 位。留空则用 dsh-remote。"
						}),
						/* @__PURE__ */ (0, react_jsx_runtime.jsx)(Row, {
							label: "隧道模式",
							children: /* @__PURE__ */ (0, react_jsx_runtime.jsxs)("select", {
								className: "dshr-input",
								"aria-label": "隧道模式",
								value: form.frp.mode,
								onChange: (event) => {
									patchForm({ frp: {
										...form.frp,
										mode: event.target.value
									} });
								},
								children: [
									/* @__PURE__ */ (0, react_jsx_runtime.jsx)("option", {
										value: "xtcp",
										children: "打洞优先，失败中转"
									}),
									/* @__PURE__ */ (0, react_jsx_runtime.jsx)("option", {
										value: "stcp",
										children: "访客中转"
									}),
									/* @__PURE__ */ (0, react_jsx_runtime.jsx)("option", {
										value: "entry",
										children: "仅公网入口"
									})
								]
							})
						}),
						form.frp.mode !== "entry" ? /* @__PURE__ */ (0, react_jsx_runtime.jsx)(Row, {
							label: "同时启用公网端口映射",
							hint: "保留访客通道；浏览器访问公网入口时输入同一访客密钥",
							children: /* @__PURE__ */ (0, react_jsx_runtime.jsx)(Toggle, {
								checked: form.frp.entryEnabled,
								ariaLabel: "同时启用公网端口映射",
								onChange: (v) => {
									patchForm({ frp: {
										...form.frp,
										entryEnabled: v
									} });
								}
							})
						}) : null,
						expectsEntry ? /* @__PURE__ */ (0, react_jsx_runtime.jsx)(TextField, {
							label: "公网入口端口",
							placeholder: "8443",
							value: String(form.frp.remotePort ?? ""),
							onChange: (v) => {
								patchForm({ frp: {
									...form.frp,
									remotePort: Number(v)
								} });
							},
							hint: "frps 必须允许该端口，防火墙和云安全组也需放行；默认自签证书会提示浏览器告警"
						}) : null,
						/* @__PURE__ */ (0, react_jsx_runtime.jsx)(TextField, {
							label: "登录密钥",
							password: true,
							value: authToken,
							onChange: setAuthToken,
							hint: "与 VPS frps.toml 的 auth.token 一致"
						}),
						/* @__PURE__ */ (0, react_jsx_runtime.jsx)(TextField, {
							label: "访客密钥",
							password: true,
							value: visitorKey,
							onChange: setVisitorKey,
							hint: "至少 8 位可见 ASCII。Android 和公网网页使用同一密钥；修改并保存后，浏览器需重新验证，Android 也需更新密钥。"
						}),
						/* @__PURE__ */ (0, react_jsx_runtime.jsx)(TextField, {
							label: "frps CA 文件（可选）",
							value: String(form.frp.tlsTrustedCaFile ?? ""),
							onChange: (v) => {
								patchForm({ frp: {
									...form.frp,
									tlsTrustedCaFile: v
								} });
							},
							hint: "填写后 frpc 才校验 frps 证书。留空则只加密不校验。路径是电脑上的 CA 文件。"
						}),
						/* @__PURE__ */ (0, react_jsx_runtime.jsx)(TextField, {
							label: "frps 证书名称（可选）",
							value: String(form.frp.tlsServerName ?? ""),
							onChange: (v) => {
								patchForm({ frp: {
									...form.frp,
									tlsServerName: v
								} });
							},
							hint: "与 frps 证书的使用者名称一致，和 CA 文件一起填。"
						}),
						tunnel !== null ? /* @__PURE__ */ (0, react_jsx_runtime.jsxs)("div", {
							className: "dshr-tunnel",
							children: [
								/* @__PURE__ */ (0, react_jsx_runtime.jsx)("span", {
									className: "dshr-label",
									children: "网关生成的隧道配置"
								}),
								/* @__PURE__ */ (0, react_jsx_runtime.jsx)("p", {
									className: "dshr-hint",
									children: "保存并重启后生效。手机的 VPS、控制端口和访客隧道名应与这里一致。"
								}),
								/* @__PURE__ */ (0, react_jsx_runtime.jsxs)("div", {
									className: "dshr-proxy",
									children: [
										`${String(tunnel.serverAddr)}:${String(tunnel.serverPort)}`,
										"\n",
										Array.isArray(tunnel.proxies) && tunnel.proxies.length > 0 ? proxies.map((proxy) => `${proxy.name} · ${proxy.type}${proxy.remotePort ? ` · 公网端口 ${proxy.remotePort}` : ""}`).join("\n") : "尚未解析到 [[proxies]]",
										"\n",
										tunnel.dualProxy === true ? "已配置 xtcp 打洞 + stcp 降级" : ""
									]
								}),
								tunnelMismatch ? /* @__PURE__ */ (0, react_jsx_runtime.jsx)("div", {
									className: "dshr-note",
									children: "输入框和网关生成的配置不一致。请点保存并重启网关；只点「重启网关」不会保存输入框里的改动。"
								}) : null
							]
						}) : /* @__PURE__ */ (0, react_jsx_runtime.jsx)("p", {
							className: "dshr-hint",
							children: "尚未生成 frpc.toml。保存并重启网关后会出现 xtcp + stcp 两条代理。"
						})
					] }) : null,
					/* @__PURE__ */ (0, react_jsx_runtime.jsxs)("div", {
						className: "dshr-actions",
						children: [/* @__PURE__ */ (0, react_jsx_runtime.jsx)("button", {
							type: "button",
							className: "dshr-btn primary",
							disabled: busy !== null,
							onClick: () => {
								save();
							},
							children: busy === "save" ? "保存中…" : "保存并重启网关"
						}), /* @__PURE__ */ (0, react_jsx_runtime.jsx)("button", {
							type: "button",
							className: "dshr-btn",
							disabled: busy !== null,
							onClick: () => {
								restartGateway();
							},
							children: busy === "restart" ? "重启中…" : "重启网关"
						})]
					}),
					publicUrl !== null ? /* @__PURE__ */ (0, react_jsx_runtime.jsxs)("div", {
						className: "dshr-code",
						children: [
							"公网访问：",
							/* @__PURE__ */ (0, react_jsx_runtime.jsx)("a", {
								href: publicUrl,
								target: "_blank",
								rel: "noreferrer",
								children: publicUrl
							}),
							/* @__PURE__ */ (0, react_jsx_runtime.jsx)("p", {
								className: "dshr-hint",
								children: "在网页中输入上方设置的访客密钥即可进入。"
							})
						]
					}) : null,
					message !== null ? /* @__PURE__ */ (0, react_jsx_runtime.jsx)("div", {
						className: `dshr-note${message.kind === "ok" ? " ok" : ""}`,
						children: message.text
					}) : null
				]
			}) : null
		]
	});
}
/** 0.2.x 设置页 tab 容器：渲染在 div.panel 里，避免 <li> 裸根。 */
function DshRemoteSettingsTab() {
	return /* @__PURE__ */ (0, react_jsx_runtime.jsx)(DshRemoteSettingsCard, { as: "div" });
}
/** 0.4.x+ 插件管理详情页（插件 → 已安装 → dsh-remote-plugin → 设置）：直接展开渲染。 */
function DshRemoteBundleConfig() {
	return /* @__PURE__ */ (0, react_jsx_runtime.jsx)(DshRemoteSettingsCard, {
		as: "div",
		defaultOpen: true
	});
}
/** 0.4.x+ 全局设置页（设置 → DSH Remote）：直接展开渲染。 */
function DshRemoteSettingsSection() {
	return /* @__PURE__ */ (0, react_jsx_runtime.jsx)(DshRemoteSettingsCard, {
		as: "div",
		defaultOpen: true
	});
}
/** 必需服务：槽位注册器。移动端适配由 Android App 注入完成（见 android 壳），插件不再参与。 */
const inject = ["slots"];
const name = "dsh-remote-plugin";
function apply(ctx) {
	ctx.effect?.(() => () => {
		if (typeof document !== "undefined") document.getElementById(STYLE_TAG_DOM_ID)?.remove();
	}, "dsh-remote-plugin: card styles");
	try {
		ctx.slots.inject("settings.plugin.item", () => {
			try {
				return ctx.slots.register({
					name: "settings.plugin.item",
					id: "dsh-remote",
					key: "dsh-remote",
					order: 40
				}, DshRemoteSettingsCard);
			} catch (error) {
				console.error("dsh-remote: settings card register failed", error);
				return () => {};
			}
		});
	} catch (error) {
		console.error("dsh-remote: settings card inject failed", error);
	}
	try {
		ctx.slots.inject("settings.plugins.tab", () => {
			try {
				return ctx.slots.register({
					name: "settings.plugins.tab",
					id: "dsh-remote",
					order: 40,
					label: "DSH Remote"
				}, DshRemoteSettingsTab);
			} catch (error) {
				console.error("dsh-remote: settings tab register failed", error);
				return () => {};
			}
		});
	} catch (error) {
		console.error("dsh-remote: settings tab inject failed", error);
	}
	try {
		ctx.slots.inject("plugins.bundle.config", () => {
			try {
				return ctx.slots.register({
					name: "plugins.bundle.config",
					key: "dsh-remote-plugin"
				}, DshRemoteBundleConfig);
			} catch (error) {
				console.error("dsh-remote: bundle config register failed", error);
				return () => {};
			}
		});
	} catch (error) {
		console.error("dsh-remote: bundle config inject failed", error);
	}
	try {
		ctx.slots.inject("settings.section", () => {
			try {
				return ctx.slots.register({
					name: "settings.section",
					id: "dsh-remote",
					order: 90,
					label: "DSH Remote"
				}, DshRemoteSettingsSection);
			} catch (error) {
				console.error("dsh-remote: settings section register failed", error);
				return () => {};
			}
		});
	} catch (error) {
		console.error("dsh-remote: settings section inject failed", error);
	}
	if (typeof window !== "undefined" && typeof fetch === "function" && typeof ctx.slots?.entriesOfSlot === "function") {
		const EXCLUDED = /* @__PURE__ */ new Set([
			"plugins",
			"plugin-manager",
			"automations",
			"schedules",
			"schedule",
			"dsh-remote",
			"dsh-remote-plugin",
			"dsh-meter"
		]);
		const isExcluded = (id) => !id || id.startsWith("@deepseek-ai/") || EXCLUDED.has(id);
		const resolveLabel = (label, fallback) => {
			try {
				if (typeof label === "function") {
					const out = label();
					if (typeof out === "string" && out.trim()) return out.trim().slice(0, 80);
				} else if (typeof label === "string" && label.trim()) return label.trim().slice(0, 80);
			} catch {}
			return fallback;
		};
		const readEntries = (slotName) => {
			try {
				const raw = ctx.slots.entriesOfSlot?.(slotName);
				return Array.isArray(raw) ? raw : [];
			} catch {
				return [];
			}
		};
		const collectCatalog = () => {
			const bootRev = String(window.__DSH_BOOT__?.rev ?? "").slice(0, 128);
			const sidebarPanels = readEntries("sidebar.panellist").map((entry) => {
				const opt = entry?.options ?? {};
				const panelId = typeof opt.id === "string" ? opt.id.trim() : "";
				if (isExcluded(panelId)) return null;
				const label = resolveLabel(opt.label, panelId);
				const order = typeof opt.order === "number" && Number.isFinite(opt.order) ? Math.trunc(opt.order) : 50;
				let svgMarkup;
				if (typeof document !== "undefined") {
					const escaped = typeof CSS !== "undefined" && typeof CSS.escape === "function" ? CSS.escape(label) : label.replace(/"/g, "\\\"");
					const svg = document.querySelector(`nav button[aria-label="${escaped}"] svg`);
					if (svg && typeof svg.outerHTML === "string" && svg.outerHTML.length <= 8192) svgMarkup = svg.outerHTML;
				}
				return {
					panelId,
					packageName: panelId,
					label,
					order,
					...svgMarkup ? { svgMarkup } : {}
				};
			}).filter((x) => x !== null).sort((a, b) => a.order - b.order);
			const rightTabs = [];
			try {
				const ctxGet = ctx.get;
				const entries = (typeof ctxGet === "function" ? ctxGet("sidebarRightTabs") : void 0)?.entries?.();
				if (Array.isArray(entries)) for (const item of entries) {
					if (!item || typeof item !== "object") continue;
					const rec = item;
					if (rec.priority !== "extension") continue;
					const tabKindId = typeof rec.id === "string" ? rec.id.trim() : "";
					if (isExcluded(tabKindId)) continue;
					rightTabs.push({
						tabKindId,
						packageName: tabKindId,
						title: resolveLabel(rec.title, tabKindId)
					});
				}
			} catch {}
			const detailActions = [];
			for (const slotKind of ["plugins.detail.actions", "plugins.bundle.config"]) for (const entry of readEntries(slotKind)) {
				const opt = entry?.options ?? {};
				const key = typeof opt.key === "string" ? opt.key.trim() : "";
				const id = typeof opt.id === "string" ? opt.id.trim() : key;
				const pkg = key || id;
				if (isExcluded(pkg) || !id) continue;
				detailActions.push({
					actionId: id,
					packageName: pkg,
					label: resolveLabel(opt.label, "配置"),
					slotKind
				});
			}
			return {
				bootRev,
				sidebarPanels,
				rightTabs,
				detailActions,
				toolViews: readEntries("tool.call.toolview").map((entry) => {
					const opt = entry?.options ?? {};
					const toolName = typeof opt.key === "string" ? opt.key.trim() : "";
					if (!toolName) return null;
					return {
						toolName,
						packageName: "extension"
					};
				}).filter((x) => x !== null)
			};
		};
		let timer;
		let disposed = false;
		let lastHash = "";
		const postCatalog = () => {
			if (disposed) return;
			try {
				const catalog = collectCatalog();
				const json = JSON.stringify({ catalog });
				if (json === lastHash) return;
				lastHash = json;
				fetch("/dsh-remote/ui-extensions", {
					method: "POST",
					headers: { "content-type": "application/json" },
					body: json
				}).catch(() => {});
			} catch {}
		};
		const scheduleSync = () => {
			if (disposed) return;
			if (timer !== void 0) clearTimeout(timer);
			timer = setTimeout(postCatalog, 700);
		};
		const unsubs = [];
		const subscribe = ctx.slots.subscribe;
		if (typeof subscribe === "function") for (const slot of [
			"sidebar.panellist",
			"plugins.detail.actions",
			"plugins.bundle.config",
			"tool.call.toolview"
		]) {
			const off = subscribe(slot, scheduleSync);
			if (typeof off === "function") unsubs.push(off);
		}
		scheduleSync();
		ctx.effect?.(() => () => {
			disposed = true;
			if (timer !== void 0) clearTimeout(timer);
			for (const off of unsubs) try {
				off();
			} catch {}
		}, "dsh-remote-plugin: ui-extensions sync");
	}
}
//#endregion
exports.DshRemoteSettingsCard = DshRemoteSettingsCard;
exports.apply = apply;
exports.inject = inject;
exports.name = name;

return module.exports; } });
//# sourceMappingURL=client.js.map