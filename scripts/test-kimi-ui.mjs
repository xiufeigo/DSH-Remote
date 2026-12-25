#!/usr/bin/env node
/**
 * 还原官方会话页 + 对称展开按钮（Android 平板 & 手机端）Chrome CDP 实测与截图验收脚本。
 * 覆盖：
 *  1. 字节同步与网关源码契约
 *  2. 会话页还原 DSH 官方样式（官方顶栏、官方 tabs、子智能体、⋯、右侧栏按钮、输入区、无 #dshr-kimi-topbar）
 *  3. 左侧栏收起时（平板 56px 折叠态 & 手机抽屉关闭态），展开按钮 #dshr-kimi-header-sidebar-btn 对称移至会话标题前，与右侧 [data-sidebar-right-expand] 左右边距/高度镜像对齐
 *  4. 左侧栏展开态恢复原生 [data-sidebar-toggle]，保留「更多」上方扁平化服务器切换器（兼容 display: contents 与 56px 紧凑态）
 *  5. 无会话顶栏的全局页自动摘除 data-dshr-header-opener，回退展示原生 [data-shell-leading]
 *  6. 设置页暗黑/浅色卡片风格统一与详情页、手机全屏右栏 + 返回键、PERF-05 200 tick 零布局抖动
 */
import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { createServer } from "node:http";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const hookSrc = readFileSync(join(root, "packages/gateway/assets/mobile-web.js"), "utf8");
const rawHook = readFileSync(join(root, "android/app/src/main/res/raw/mobile.js"));
const pickerSrc = readFileSync(join(root, "android/app/src/main/res/raw/server_picker.js"), "utf8");
const shotDir = join(root, "scratch/kimi-ui-verify");
mkdirSync(shotDir, { recursive: true });

assert.equal(rawHook.equals(Buffer.from(hookSrc)), true, "res/raw/mobile.js 必须与 mobile-web.js 字节相同");

function findBrowser() {
	const candidates = [
		process.env.CHROME_PATH || "",
		join(process.env.ProgramFiles || "", "Google/Chrome/Application/chrome.exe"),
		join(process.env["ProgramFiles(x86)"] || "", "Google/Chrome/Application/chrome.exe"),
		join(process.env.LOCALAPPDATA || "", "Google/Chrome/Application/chrome.exe"),
		"/usr/local/bin/google-chrome",
		"/usr/bin/google-chrome",
		"/usr/bin/chromium",
		"/usr/bin/chromium-browser",
	];
	return candidates.find((p) => p && existsSync(p));
}

function buildFixtureHtml(mode = "tablet", startCollapsed = false) {
	return `<!doctype html>
<html data-theme="light" style="--dshr-inset-top: 28px; --dshr-inset-bottom: 16px; --dshr-inset-left: 16px; --dshr-inset-right: 0px;">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover, interactive-widget=resizes-content">
<title>DSH-Remote Kimi Flat UI Test</title>
<style>
  *, *::before, *::after { box-sizing: border-box; }
  html, body { margin: 0; padding: 0; height: 100%; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: #ffffff; color: #18181b; }
  body[data-ds-dark-theme], html[data-theme="dark"], html[data-theme="dark"] body {
    --dsw-alias-bg-base: #141416;
    --dsw-specific-background: #141416;
    --dsw-specific-sidebar-fill: #1b1b1e;
    --dsw-alias-label-primary: #f4f4f5;
    --dsw-alias-label-secondary: #a1a1aa;
    background: #141416; color: #f4f4f5;
  }
  button { font: inherit; color: inherit; cursor: pointer; }
  [hidden] { display: none !important; }
  #frame { position: relative; display: flex; width: 100vw; height: 100vh; overflow: hidden; }
  #frame.mode-tablet { display: grid; grid-template-columns: 280px minmax(0, 1fr) 0px; grid-template-rows: minmax(0, 1fr); }
  #frame.mode-tablet[data-animating] { transition: grid-template-columns 0.3s ease; }
  #frame.mode-tablet[data-sidebar-collapsed] { grid-template-columns: 56px minmax(0, 1fr) 0px; }
  #frame.mode-tablet:not([data-rightbar-collapsed]) { grid-template-columns: 280px minmax(0, 1fr) 340px; }
  #frame.mode-tablet[data-sidebar-collapsed]:not([data-rightbar-collapsed]) { grid-template-columns: 56px minmax(0, 1fr) 340px; }
  .sidebar-col { width: 280px; flex-shrink: 0; height: 100%; position: relative; background: #fafafa; border-right: 1px solid #e4e4e7; }
  #frame.mode-tablet .sidebar-col { grid-column: 1; grid-row: 1; width: auto; min-width: 0; overflow: hidden; }
  body[data-ds-dark-theme] .sidebar-col { background: #1b1b1e; border-color: #2c2c30; }
  #frame.mode-tablet[data-sidebar-collapsed] .sidebar-root { width: 56px; }
  #frame.mode-tablet:not([data-sidebar-collapsed]) .sidebar-root { width: 280px; }
  .dsh-handle { position: absolute; top: 0; bottom: 0; width: 8px; margin-left: -4px; z-index: 11; cursor: col-resize; touch-action: none; }
  #frame.mode-phone .dsh-handle, #frame[data-sidebar-collapsed] [data-side="sidebar"], #frame[data-rightbar-collapsed] [data-side="rightbar"] { display: none; }
  #frame.mode-tablet[data-sidebar-collapsed] .sidebar-brand,
  #frame.mode-tablet[data-sidebar-collapsed] .official-nav button span.nav-label { display: none; }
  #frame.mode-tablet[data-sidebar-collapsed] .sidebar-root > [data-window-drag="true"] { justify-content: center; padding: 12px 8px; }
  #frame.mode-phone[data-sidebar-collapsed] .sidebar-col { width: 0; overflow: hidden; border: none; visibility: hidden; }
  #frame.mode-phone:not([data-sidebar-collapsed]) .sidebar-col { position: fixed; top: 0; bottom: 0; left: 0; width: 310px; z-index: 500; box-shadow: 12px 0 36px rgba(0,0,0,0.22); }
  [data-slot="sidebar"] { display: contents; }
  /* 模拟 DSH SidebarRoot 行内 width: 280px */
  .sidebar-root { width: 280px; height: 100%; display: flex; flex-direction: column; position: relative; }
  [data-window-drag="true"] { display: flex; align-items: center; justify-content: space-between; padding: 12px 14px; }
  .official-new-row { padding: 4px 10px; }
  .scroll-region { flex: 1; min-height: 0; display: flex; flex-direction: column; overflow-y: auto; }
  .official-nav { display: flex; flex-direction: column; gap: 4px; padding: 4px 10px; }
  .official-nav button, .official-nav a {
    display: flex; align-items: center; gap: 10px; height: 38px; padding: 0 10px;
    border-radius: 10px; border: none; background: transparent; text-align: left; text-decoration: none;
  }
  [data-sidebar-scrollport] { flex: 1; padding: 4px 10px; }
  .ws-item {
    display: flex; align-items: center; justify-content: space-between; padding: 8px 10px; border-radius: 10px; cursor: pointer; font-size: 14px;
  }
  .ws-item[aria-current="page"] { background: #ececf1; font-weight: 500; }
  body[data-ds-dark-theme] .ws-item[aria-current="page"] { background: #2c2c32; }
  [data-dshr-native-search-wrap] { padding: 6px 10px; display: flex; gap: 6px; align-items: center; }
  .official-foot {
    padding: 10px 12px; display: flex; align-items: center; justify-content: space-between; gap: 8px;
    border-top: 1px solid rgba(0,0,0,0.06);
  }
  .center-col { flex: 1; min-width: 0; height: 100%; position: relative; display: flex; flex-direction: column; overflow: hidden; }
  #frame.mode-tablet .center-col { grid-column: 2; grid-row: 1; flex: none; }
  .main-panel { flex: 1; min-width: 0; min-height: 0; position: relative; display: flex; flex-direction: column; }
  [data-slot="main"] {
    flex: 1; min-width: 0; height: 100%; display: flex; flex-direction: column; position: relative; background: inherit;
  }
  /* 真实 DSH conversation.header 是 display: contents；header 是 CSS Grid + 两侧对称边距 */
  [data-slot="conversation.header"] { display: contents; }
  header[data-window-drag="true"] {
    box-sizing: border-box; border-bottom: 0.5px solid rgba(0,0,0,0.08); flex: none;
    display: grid; grid-template-columns: auto minmax(0, 1fr); min-height: 76px; padding: 10px 28px 0 20px; align-items: start;
  }
  body[data-ds-dark-theme] header[data-window-drag="true"] { border-bottom-color: rgba(255,255,255,0.09); }
  #frame.mode-phone[data-sidebar-drawer] header[data-window-drag="true"] { --dsh-frame-leading-clearance: 48px; }
  [data-conversation-header-leading] { grid-area: 1 / 1; display: flex; align-items: center; gap: 8px; min-height: 30px; }
  [data-conversation-header-leading]:empty { display: none; }
  .title-row {
    grid-column: 2; min-height: 30px; display: flex; align-items: center; gap: 8px;
    padding-inline-start: max(0px, calc(var(--dsh-frame-leading-clearance, 0px) - 20px));
  }
  .header-corner { margin-left: 8px; margin-right: -16px; display: flex; align-items: center; }
  [data-sidebar-right-expand] {
    width: 28px; height: 28px; padding: 0; border: none; border-radius: 6px; background: transparent;
    color: #6e6e73; display: inline-flex; align-items: center; justify-content: center;
  }
  [data-sidebar-right-expand]:hover { background: rgba(0,0,0,0.06); }
  [data-sidebar-right-expand] svg { width: 15px; height: 15px; transform: scaleX(-1); }
  [data-sidebar-right-expand][disabled] { visibility: hidden; }
  .tabs-row { grid-column: 1 / -1; display: flex; align-items: center; gap: 12px; margin-top: 10px; padding-bottom: 8px; }
  [data-conversation-tabs] { display: flex; gap: 24px; }
  [data-conversation-tabs] button {
    border: none; background: transparent; padding: 4px 2px; font-size: 13px; color: #6e6e73; border-bottom: 2px solid transparent;
  }
  [data-conversation-tabs] button[aria-selected="true"] { color: #1b66ff; border-bottom-color: #1b66ff; font-weight: 500; }
  [data-shell-leading] { display: none; position: absolute; top: 11px; left: 12px; z-index: 15; }
  #frame.mode-phone[data-sidebar-drawer] [data-shell-leading] { display: flex; align-items: center; gap: 8px; }
  [data-sidebar-opener] {
    width: 28px; height: 28px; border: none; border-radius: 6px; background: transparent; padding: 0;
    display: inline-flex; align-items: center; justify-content: center; color: #6e6e73;
  }
  #list { flex: 1; overflow-y: auto; padding: 18px 24px; display: flex; flex-direction: column; gap: 16px; }
  .turn { max-width: 760px; width: 100%; margin: 0 auto; }
  .userRow { display: flex; justify-content: flex-end; }
  .userStack [data-message-bubble] {
    background: #f4f4f6; border-radius: 16px; padding: 10px 14px; font-size: 14px; max-width: 75%;
  }
  body[data-ds-dark-theme] .userStack [data-message-bubble] { background: #2a2a30; }
  .msg p { margin: 0 0 8px; line-height: 1.6; font-size: 14.5px; }
  .composer-outer { position: relative; padding: 0 20px 12px; display: flex; flex-direction: column; align-items: center; }
  .to-bottom-host { width: 100%; max-width: 760px; display: flex; justify-content: flex-end; margin-bottom: 6px; }
  [data-composer-seat] { width: 100%; max-width: 760px; position: relative; }
  [data-composer-card] {
    display: flex; flex-direction: column; border: 1px solid #e4e4e7; border-radius: 20px; background: #fff; padding: 10px 12px;
  }
  body[data-ds-dark-theme] [data-composer-card] { background: #1e1e22; border-color: #34343a; }
  [data-composer-input] {
    width: 100%; min-height: 22px; border: none; outline: none; resize: none; background: transparent; font-size: 15px; line-height: 1.45;
  }
  .composer-row { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-top: 8px; }
  .composer-tools, .composer-trailing { display: flex; align-items: center; gap: 6px; }
  .rightbar-col { width: 340px; flex-shrink: 0; height: 100%; position: relative; overflow: visible; }
  #frame.mode-tablet .rightbar-col { grid-column: 3; grid-row: 1; width: auto; min-width: 0; }
  #frame[data-rightbar-collapsed] .rightbar-col { width: 0; }
  [data-sidebar-right-panel="push"] {
    position: absolute; top: 0; bottom: 0; right: 0; width: 340px; --dsh-sidebar-width: 340px;
    border-left: 1px solid #e4e4e7; display: flex; flex-direction: column;
  }
  [data-sidebar-right-panel="push"] [data-dockkit-host="dock"] {
    flex: 1; height: 100%; background: #fafafa; visibility: hidden; transform: translateX(var(--dsh-sidebar-width));
  }
  [data-sidebar-right-panel="push"][data-sidebar-right-open] [data-dockkit-host="dock"] {
    visibility: visible; transform: none;
  }
  [data-sidebar-right-panel="push"] [data-dockkit-pane] {
    height: 100%; border-left: 1px solid #e4e4e7; padding: 14px; display: flex; flex-direction: column;
  }
  [data-sidebar-right-panel="fullscreen"] {
    width: 100vw; --dsh-sidebar-width: 100vw; position: fixed; inset: 0;
    background: #fafafa; padding: 14px; display: none; flex-direction: column;
  }
  body[data-ds-dark-theme] [data-sidebar-right-panel="push"] [data-dockkit-host="dock"],
  body[data-ds-dark-theme] [data-sidebar-right-panel="fullscreen"] { background: #1b1b1e; border-color: #2c2c30; }
  [data-sidebar-right-panel="fullscreen"][data-sidebar-right-open] { display: flex; }
  [data-subagent-panel] {
    position: fixed; z-index: 1500; min-width: 240px; background: #fff; border: 1px solid rgba(0,0,0,0.08);
    border-radius: 14px; box-shadow: 0 12px 32px rgba(0,0,0,0.12); padding: 8px; display: flex; flex-direction: column; gap: 4px;
  }
  [data-subagent-panel] button {
    border: none; background: transparent; border-radius: 10px; padding: 9px 10px; text-align: left; font-size: 13px;
  }
  body[data-ds-dark-theme] [data-subagent-panel] { background: #26262a; border-color: rgba(255,255,255,0.12); }
  [data-dsh-portal-menu] {
    background: #fff; color: #1b1b1f; border: 1px solid rgba(0,0,0,0.08);
    border-radius: 12px; box-shadow: 0 8px 24px rgba(0,0,0,0.10);
  }
  body[data-ds-dark-theme] [data-dsh-portal-menu] {
    background: #202024; color: #f5f5f7; border-color: rgba(255,255,255,0.10);
    box-shadow: 0 10px 28px rgba(0,0,0,0.44);
  }
  body[data-ds-dark-theme] [data-slot="sidebar"] button { color: #f5f5f7; background: #26262b; border: 1px solid rgba(255,255,255,0.1); }
  body[data-ds-dark-theme] .official-nav button { background: transparent; border: none; }
  .official-acc-menu {
    position: fixed; z-index: 1500; background: #fff; border-radius: 12px; padding: 6px; box-shadow: 0 10px 28px rgba(0,0,0,0.14);
    display: flex; flex-direction: column; gap: 2px;
  }
  .official-acc-menu button { border: none; background: transparent; padding: 8px 12px; border-radius: 8px; text-align: left; }
  [data-shortcut-modal="settings"] {
    position: fixed; inset: 40px 80px; z-index: 1600; display: grid; grid-template-columns: 220px 1fr; grid-template-rows: 52px 1fr;
    background: #fff; border-radius: 16px; box-shadow: 0 20px 60px rgba(0,0,0,0.2); overflow: hidden;
  }
  body[data-ds-dark-theme] [data-shortcut-modal="settings"] { background: #1c1c1f; color: #f4f4f5; }
  [data-shortcut-modal="settings"] > :nth-child(1) { grid-column: 1; grid-row: 1; padding: 14px 16px; font-weight: 600; }
  [data-shortcut-modal="settings"] > :nth-child(2) { grid-column: 1; grid-row: 2; padding: 8px; display: flex; flex-direction: column; gap: 4px; }
  [data-shortcut-modal="settings"] > :nth-child(3) { grid-column: 2; grid-row: 1; padding: 14px 20px; display: flex; justify-content: space-between; align-items: center; font-weight: 600; }
  [data-shortcut-modal="settings"] > :nth-child(4) { grid-column: 2; grid-row: 2; padding: 16px 20px; overflow-y: auto; }
  .acc-section { display: flex; flex-direction: column; gap: 12px; padding: 8px 0; }
  .acc-card { background: #ffffff; border: 0.5px solid rgba(0,0,0,0.08); border-radius: 18px; padding: 14px 16px; }
  body[data-ds-dark-theme] .acc-card { background: #1d1d21; border-color: rgba(255,255,255,0.10); }
</style>
</head>
<body>
<script>
window.__DSHR_MOBILE__ = { device: ${JSON.stringify(mode)}, chrome: false, ui: 'kimi' };
window.__nativeCalls = { openSettings: 0, pageDark: [], switchServer: [], notices: [] };
window.__moreNavClicks = 0;
window.DshRemoteApp = {
  openSettings: function () { window.__nativeCalls.openSettings += 1; },
  setPageDark: function (dark) { window.__nativeCalls.pageDark.push(!!dark); },
  setSessionNotice: function (t, x, r) { window.__nativeCalls.notices.push([t, x, r]); },
  setUiDiag: function () {},
  imeFocusRect: function () {},
  switchServer: function (id) { window.__nativeCalls.switchServer.push(id); return true; },
  manageServers: function () { return true; },
  addServer: function () { return true; },
};
window.__spy = { gbcrDuringStream: 0, streaming: false };
(function () {
  var origGbcr = Element.prototype.getBoundingClientRect;
  Element.prototype.getBoundingClientRect = function () {
    if (window.__spy.streaming) window.__spy.gbcrDuringStream += 1;
    return origGbcr.apply(this, arguments);
  };
})();
</script>

<div id="frame" class="mode-${mode}" ${mode === 'phone' ? 'data-sidebar-drawer' : ''} ${startCollapsed ? 'data-sidebar-collapsed' : ''} data-rightbar-collapsed>
  <div class="sidebar-col">
    <aside data-slot="sidebar" data-shortcut-modal="sidebar">
      <div class="sidebar-root">
        <div data-window-drag="true">
          <div class="sidebar-brand" style="display:flex;align-items:center;gap:8px;font-weight:700;">
            <span>DSH</span>
          </div>
          <button type="button" data-sidebar-toggle aria-label="收起侧边栏">«</button>
        </div>

        <div class="official-new-row">
          <button type="button" id="btn-new-session" aria-label="新建会话">
            <span class="newSessionLabelMask"><span class="newSessionContent">
              <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M12 5v14M5 12h14"/></svg>
              <span class="newSessionLabel">新会话</span>
            </span></span>
          </button>
        </div>

        <!-- Issue 3 陷阱：初始折叠态可能暂无 data-sidebar-scrollport，但里面有带 aria-haspopup="menu" 的“更多”按钮 -->
        <div class="scroll-region" id="scroll-region">
          <nav class="official-nav" aria-label="全局面板">
            <button type="button" data-nav-id="plugins" onclick="window.__clickedNav='plugins'">🔌 <span class="nav-label">插件</span></button>
            <button type="button" data-nav-id="automations" onclick="window.__clickedNav='automations'">⏰ <span class="nav-label">自动化任务</span></button>
            <div class="more-anchor"><button type="button" data-nav-id="more" aria-label="更多" aria-haspopup="menu" onclick="window.__moreNavClicks += 1">⋯ <span class="nav-label">更多</span></button></div>
          </nav>
          <div id="scrollport-host" ${startCollapsed ? '' : 'data-sidebar-scrollport'}>
            <div data-dshr-native-search-wrap>
              <button type="button" id="btn-native-search-toggle" aria-label="搜索会话" onclick="document.getElementById('native-search-box').hidden = false">🔍 搜索会话</button>
              <div id="native-search-box" hidden>
                <input type="text" placeholder="搜索会话..." oninput="window.__nativeSearchQuery = this.value">
              </div>
            </div>
            <div style="font-size:12px;opacity:.55;padding:4px 8px;">工作区</div>
            <div role="treeitem" class="ws-item" aria-current="page" data-row-key="s1" onclick="window.__activeSession='s1'"><span>高并发标注 P99 优化方案讨论</span></div>
            <div role="treeitem" class="ws-item" data-row-key="s2" onclick="window.__activeSession='s2'"><span>DSH-Remote UI 改造</span></div>
            <div role="treeitem" class="ws-item" data-row-key="s3" onclick="window.__activeSession='s3'"><span>K8S 集群节点扩容排查</span></div>
          </div>
        </div>

        <div class="official-foot">
          <div data-slot="sidebar.footer.action"></div>
          <div data-slot="sidebar.settings" style="width:100%;">
            <button type="button" id="btn-account-menu" aria-haspopup="menu" style="display:flex;align-items:center;gap:8px;border:none;background:transparent;">
              <img src="data:image/svg+xml;utf8,<svg xmlns='http://www.w3.org/2000/svg' width='32' height='32'><circle cx='16' cy='16' r='16' fill='%232563eb'/><text x='16' y='21' text-anchor='middle' fill='white' font-size='14'>X</text></svg>" width="26" height="26" style="border-radius:999px;" alt="avatar">
              <span>又在睡觉的大笨猫</span>
            </button>
          </div>
        </div>
      </div>
    </aside>
  </div>

  <div data-shell-leading>
    <button type="button" data-sidebar-opener aria-label="打开侧边栏"><svg width="15" height="15" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.35" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="2.5" width="12" height="11" rx="2"/><path d="M6 2.5v11"/></svg></button>
  </div>

  <div class="center-col">
    <div class="main-panel">
    <main data-slot="main">
      <!-- Issue 5 陷阱：真实 DSH 这一层是 display: contents，里面包着 <header data-window-drag> -->
      <div data-slot="conversation.header">
        <header data-window-drag="true" id="official-conv-header">
          <div data-conversation-header-leading></div>
          <div class="title-row">
            <nav aria-label="会话层级" id="crumbs-nav">
              <span style="font-weight:500;">主智能体</span>
            </nav>
            <div style="margin-left:auto;display:flex;gap:8px;align-items:center;">
              <div data-subagent-action>
                <button type="button" id="btn-subagent-trigger" aria-haspopup="menu" onclick="toggleSubagentPanel()" style="border:1px solid rgba(128,128,128,.22);border-radius:8px;padding:3px 10px;background:transparent;font-size:12.5px;">
                  <span>子智能体 (2) ▾</span>
                </button>
              </div>
              <button type="button" id="btn-header-more" aria-label="更多操作" aria-haspopup="menu" aria-expanded="false" onclick="togglePortalMenu(this, 'header-more-menu', ['复制会话为 Markdown', '下载 Session 日志', '在应用中打开', '反馈'])" style="width:28px;height:28px;border:none;border-radius:6px;background:transparent;">⋯</button>
              <div class="header-corner" data-conversation-header-corner>
                <button type="button" data-sidebar-right-expand aria-label="打开右侧栏" onclick="openRightbar()"><svg width="15" height="15" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.35" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="2.5" width="12" height="11" rx="2"/><path d="M6 2.5v11"/></svg></button>
              </div>
            </div>
          </div>
          <div class="tabs-row">
            <div data-conversation-tabs role="tablist">
              <button type="button" role="tab" aria-selected="true" onclick="selectTab(this, '对话')">对话</button>
              <button type="button" role="tab" aria-selected="false" onclick="selectTab(this, '轨迹')">轨迹</button>
              <button type="button" role="tab" aria-selected="false" onclick="selectTab(this, '统计')">统计</button>
            </div>
            <span class="views-more-root"><button type="button" id="btn-views-more" aria-label="更多会话视图" aria-haspopup="menu" aria-expanded="false" onclick="togglePortalMenu(this, 'views-more-menu', ['代码工作台', '变更差异', '终端日志'])" style="border:none;background:transparent;padding:2px 6px;">⋯</button></span>
          </div>
        </header>
      </div>

      <div id="list" data-conversation-scroll>
        <div class="turn"><div class="userRow"><div class="userStack"><div data-message-bubble><p>针对几千人高并发做数据标注导致 p99 很高怎么处理？</p></div></div></div></div>
        <div class="turn">
          <div class="msg" id="live-msg">
            <p><strong>1. 先定位，别盲优化</strong></p>
            <p>打开全链路 trace，检查 p99 请求主要消耗在 DB 行锁竞争还是应用线程池排队。连接池等待时间往往是尾延迟元凶。</p>
            <p><strong>2. 任务领取模型改造成 Redis + Lua 原子领取</strong></p>
            <p>高并发下避免 SELECT ... FOR UPDATE 抢任务，改为按标注员产能预分配或 Redis Lua 脚本原子扣减，异步落库。</p>
          </div>
        </div>
      </div>

      <div class="composer-outer">
        <div class="to-bottom-host"><button type="button" aria-label="回到底部" onclick="window.__scrolledBottom=(window.__scrolledBottom||0)+1">↓</button></div>
        <div data-composer-seat>
          <div data-composer-card>
            <div data-input-scroll>
              <textarea data-composer-input placeholder="描述你想要构建的内容，/ 调用指令，@ 文件或对话" rows="2"></textarea>
            </div>
            <div class="composer-row">
              <div class="composer-tools">
                <button type="button" aria-label="添加文件或指令" style="width:30px;height:30px;border-radius:999px;border:none;background:transparent;">+</button>
                <div data-slot="conversation.input.permission">
                  <button type="button" id="btn-perm" aria-label="访问模式" aria-haspopup="listbox" style="height:28px;padding:0 10px;border-radius:999px;border:1px solid rgba(128,128,128,.22);background:transparent;font-size:12px;"><span>工作区内修改</span><span>▾</span></button>
                </div>
              </div>
              <div class="composer-trailing">
                <div id="model-select-wrap">
                  <button type="button" id="btn-model-select" aria-haspopup="menu" style="height:30px;padding:0 10px;border-radius:999px;border:1px solid rgba(128,128,128,.2);background:transparent;font-size:12px;">
                    <span data-provider-id="deepseek" data-model-id="deepseek-v4">DeepSeek V4.1 Flash</span>
                    <span class="effort-tag">Max ▾</span>
                  </button>
                </div>
                <div data-slot="conversation.input.activity" id="voice-slot">
                  <button type="button" id="btn-voice-input" data-voice-input="1" aria-label="语音输入" style="width:32px;height:32px;border-radius:999px;border:none;background:transparent;">🎙</button>
                </div>
                <button type="button" id="btn-send" aria-label="发送消息" style="width:32px;height:32px;border-radius:999px;border:none;background:#1b66ff;color:#fff;">↑</button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </main>
    </div>
  </div>

  <div class="rightbar-col" data-rightbar-col>
    <aside data-sidebar-right-panel="${mode === "phone" ? "fullscreen" : "push"}" aria-label="右侧栏">
      <div data-dockkit-host="dock">
        <section data-dockkit-pane="pane1" data-dockkit-column="0">
          <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:12px;">
            <strong>工作区与文件详情</strong>
            <button type="button" data-sidebar-right-toggle onclick="closeRightbar()" style="border:none;background:transparent;font-size:16px;">✕</button>
          </div>
          <p style="font-size:13px;opacity:.75;">此处展示对话文件、Git 变更与运行终端输出。</p>
        </section>
      </div>
    </aside>
  </div>
  <div class="dsh-handle" data-side="sidebar" style="left:280px;"></div>
  <div class="dsh-handle" data-side="rightbar" style="left:940px;"></div>
</div>

<script>
function toggleTheme() {
  var h = document.documentElement;
  var dark = !document.body.hasAttribute('data-ds-dark-theme');
  if (dark) {
    document.body.setAttribute('data-ds-dark-theme', '1');
    h.setAttribute('data-theme', 'dark');
  } else {
    document.body.removeAttribute('data-ds-dark-theme');
    h.setAttribute('data-theme', 'light');
  }
}

function selectTab(btn, name) {
  var tabs = document.querySelectorAll('[data-conversation-tabs] [role="tab"]');
  tabs.forEach(function (t) { t.setAttribute('aria-selected', t === btn ? 'true' : 'false'); });
  window.__activeTab = name;
}

window.remountConversationTabs = function () {
  var wrap = document.querySelector('[data-conversation-tabs]').parentElement;
  wrap.innerHTML =
    '<div data-conversation-tabs role="tablist" style="display:flex;gap:4px;">' +
    '  <button type="button" role="tab" aria-selected="true" onclick="selectTab(this, \\'对话\\')">对话</button>' +
    '  <button type="button" role="tab" aria-selected="false" onclick="selectTab(this, \\'轨迹\\')">轨迹</button>' +
    '  <button type="button" role="tab" aria-selected="false" onclick="selectTab(this, \\'统计\\')">统计</button>' +
    '</div>' +
    '<span class="views-more-root"><button type="button" id="btn-views-more" aria-label="更多会话视图" aria-haspopup="menu" aria-expanded="false" onclick="togglePortalMenu(this, \\'views-more-menu\\', [\\'代码工作台\\', \\'变更差异\\', \\'终端日志\\'])">⋯</button></span>';
};

window.togglePortalMenu = function (btn, menuId, items) {
  var ex = document.getElementById(menuId);
  if (ex) {
    ex.remove();
    btn.setAttribute('aria-expanded', 'false');
    return;
  }
  document.querySelectorAll('[data-dsh-portal-menu]').forEach(function (m) { m.remove(); });
  btn.setAttribute('aria-expanded', 'true');
  var m = document.createElement('div');
  m.id = menuId;
  m.setAttribute('data-dsh-portal-menu', '1');
  m.setAttribute('role', 'menu');
  // 模拟真实 DSH 隐藏 header 按钮 anchor-positioning 落回左上角 (290, 12)
  m.style.cssText = 'position:fixed;top:12px;left:290px;z-index:1700;width:210px;padding:6px;display:flex;flex-direction:column;gap:2px;';
  items.forEach(function (label) {
    var it = document.createElement('button');
    it.type = 'button';
    it.setAttribute('role', 'menuitem');
    it.style.cssText = 'border:none;background:transparent;padding:9px 12px;text-align:left;font-size:13.5px;border-radius:10px;';
    it.textContent = label;
    it.onclick = function () {
      window.__pickedPortalItem = menuId + ':' + label;
      m.remove();
      btn.setAttribute('aria-expanded', 'false');
    };
    m.appendChild(it);
  });
  document.body.appendChild(m);
  setTimeout(function () {
    document.addEventListener('pointerdown', function onOut(ev) {
      if (m.contains(ev.target)) return;
      m.remove();
      btn.setAttribute('aria-expanded', 'false');
      document.removeEventListener('pointerdown', onOut, true);
    }, true);
  }, 0);
};

function openRightbar() {
  document.getElementById('frame').removeAttribute('data-rightbar-collapsed');
  document.querySelector('[data-sidebar-right-panel]').setAttribute('data-sidebar-right-open', '1');
  var exp = document.querySelector('[data-sidebar-right-expand]');
  if (exp) exp.disabled = true;
}
function closeRightbar() {
  document.getElementById('frame').setAttribute('data-rightbar-collapsed', '');
  document.querySelector('[data-sidebar-right-panel]').removeAttribute('data-sidebar-right-open');
  var exp = document.querySelector('[data-sidebar-right-expand]');
  if (exp) exp.disabled = false;
}

function toggleSubagentPanel() {
  var ex = document.querySelector('[data-subagent-panel]');
  if (ex) { ex.remove(); return; }
  var p = document.createElement('div');
  p.setAttribute('data-subagent-panel', '1');
  p.innerHTML =
    '<div style="font-size:12px;opacity:.6;padding:4px 8px;">子智能体列表</div>' +
    '<button type="button" onclick="enterSubagent(\\'Researcher-1\\')">🔍 Researcher-1（运行中）</button>' +
    '<button type="button" onclick="enterSubagent(\\'Tester-2\\')">🧪 Tester-2（已完成）</button>';
  document.body.appendChild(p);
}

window.enterSubagent = function (name) {
  var p = document.querySelector('[data-subagent-panel]');
  if (p) p.remove();
  var crumbs = document.getElementById('crumbs-nav');
  crumbs.innerHTML = '<button type="button" onclick="exitSubagent()">主智能体</button><span> / ' + name + '</span>';
  window.__inSubagent = name;
};

window.exitSubagent = function () {
  var crumbs = document.getElementById('crumbs-nav');
  crumbs.innerHTML = '<span style="font-weight:500;">主智能体</span>';
  window.__inSubagent = null;
};

document.getElementById('btn-account-menu').addEventListener('click', function () {
  var ex = document.querySelector('.official-acc-menu');
  if (ex) { ex.remove(); return; }
  var m = document.createElement('div');
  m.className = 'official-acc-menu';
  m.setAttribute('role', 'menu');
  m.innerHTML =
    '<button type="button" role="menuitem" onclick="openOfficialSettingsDialog()">系统设置</button>' +
    '<button type="button" role="menuitem" onclick="window.__signedOut=(window.__signedOut||0)+1;document.querySelector(\\'.official-acc-menu\\').remove()">退出登录</button>';
  document.body.appendChild(m);
});

window.openOfficialSettingsDialog = function () {
  var m = document.querySelector('.official-acc-menu');
  if (m) m.remove();
  if (document.querySelector('[data-shortcut-modal="settings"]')) return;
  var dlg = document.createElement('div');
  dlg.setAttribute('data-shortcut-modal', 'settings');
  dlg.setAttribute('role', 'dialog');
  dlg.setAttribute('aria-modal', 'true');
  var navTitle = document.createElement('div');
  navTitle.textContent = '设置';
  var nav = document.createElement('nav');
  var navList = document.createElement('div');
  navList.innerHTML =
    '<button type="button" data-tab="account" aria-current="true">账号与余额</button>' +
    '<button type="button" data-tab="general" aria-current="false">通用设置</button>' +
    '<button type="button" data-tab="models" aria-current="false">模型</button>' +
    '<button type="button" data-tab="plugins" aria-current="false">内置插件</button>' +
    '<button type="button" data-tab="presets" aria-current="false">Agent 预设</button>';
  nav.appendChild(navList);
  var header = document.createElement('div');
  header.innerHTML = '<span>账号与余额</span><button type="button" onclick="this.closest(\\'[data-shortcut-modal=settings]\\').remove()">✕</button>';
  var options = document.createElement('div');
  function renderTab(tab) {
    if (tab === 'account') {
      options.innerHTML =
        '<div class="acc-section">' +
        '<div class="acc-card"><div style="display:flex;align-items:center;justify-content:space-between;">' +
        '<div style="display:flex;align-items:center;gap:12px;"><div style="width:44px;height:44px;border-radius:999px;background:#2563eb;color:#fff;display:flex;align-items:center;justify-content:center;font-weight:700;">X</div>' +
        '<div><div style="font-weight:600;font-size:15px;">又在睡觉的大笨猫</div><div style="font-size:12px;opacity:.6;">198*******57</div></div></div>' +
        '<span style="font-size:13px;opacity:.75;">更多账号信息 ↗</span></div></div>' +
        '<div class="acc-card"><div style="display:flex;justify-content:space-between;align-items:center;padding-bottom:12px;border-bottom:1px solid rgba(128,128,128,.16);">' +
        '<span>充值余额</span><strong style="font-size:20px;">¥57.64</strong></div>' +
        '<div style="display:flex;justify-content:flex-end;gap:8px;padding-top:12px;">' +
        '<button type="button" style="height:34px;padding:0 14px;border-radius:10px;border:1px solid rgba(128,128,128,.25);background:transparent;">查询用量</button>' +
        '<button type="button" style="height:34px;padding:0 16px;border-radius:10px;border:none;background:#111113;color:#fff;">充值</button>' +
        '</div></div></div>';
    } else {
      options.innerHTML = '<div><h4 style="margin:6px 0 8px;">' + tab + ' 配置项</h4><p style="margin:0;opacity:.75;font-size:13px;">此处展示官方 ' + tab + ' 完整设置面板（权限、语言、外观、字号大小等），统一套进圆角设置卡片。</p></div>';
    }
  }
  navList.querySelectorAll('button').forEach(function (b) {
    b.addEventListener('click', function () {
      navList.querySelectorAll('button').forEach(function (x) { x.setAttribute('aria-current', x === b ? 'true' : 'false'); });
      header.firstChild.textContent = b.textContent;
      renderTab(b.getAttribute('data-tab'));
    });
  });
  renderTab('account');
  dlg.append(navTitle, nav, header, options);
  document.body.appendChild(dlg);
};

document.querySelector('[data-sidebar-toggle]').addEventListener('click', function () {
  var frame = document.getElementById('frame');
  if (frame.hasAttribute('data-sidebar-collapsed')) {
    frame.removeAttribute('data-sidebar-collapsed');
    document.getElementById('scrollport-host').setAttribute('data-sidebar-scrollport', '');
  } else {
    frame.setAttribute('data-sidebar-collapsed', '');
  }
});
document.querySelector('[data-sidebar-opener]').addEventListener('click', function () {
  document.getElementById('frame').removeAttribute('data-sidebar-collapsed');
  document.getElementById('scrollport-host').setAttribute('data-sidebar-scrollport', '');
});

window.__stream = function (ticks) {
  return new Promise(function (resolve) {
    var p = document.getElementById('live-msg').lastElementChild;
    var i = 0;
    var ch = new MessageChannel();
    window.__spy.streaming = true;
    window.__spy.gbcrDuringStream = 0;
    ch.port1.onmessage = function () {
      if (i >= ticks) {
        window.__spy.streaming = false;
        resolve(window.__spy.gbcrDuringStream);
        return;
      }
      i += 1;
      var sp = document.createElement('span');
      sp.textContent = 'token-' + i + ' ';
      p.appendChild(sp);
      ch.port2.postMessage(0);
    };
    ch.port2.postMessage(0);
  });
};
</script>
<script src="/packages/gateway/assets/mobile-web.js"></script>
<script src="/android/app/src/main/res/raw/server_picker.js"></script>
</body>
</html>`;
}

function buildSidebarScrollFixtureHtml(mode = "phone") {
	return `<!doctype html>
<html data-theme="light" style="--dshr-inset-top: 28px; --dshr-inset-bottom: 16px; --dshr-inset-left: 0px; --dshr-inset-right: 0px;">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>DSH Sidebar Scroll Fixture</title>
<style>
  *, *::before, *::after { box-sizing: border-box; }
  :root {
    --dsw-specific-sidebar-fill: #f6f6f7;
    --dsw-alias-bg-base: #ffffff;
    --dsw-alias-label-primary: #1b1b1f;
    --dsw-alias-label-secondary: #6e6e73;
    --dsw-alias-label-tertiary: #81858c;
    --dsw-alias-border-l3: rgba(0, 0, 0, 0.08);
    --dsw-radius-md: 12px;
    --dsw-radius-sm: 6px;
    --dsh-scrollbar-width: 5px;
  }
  html, body, #root { height: 100%; margin: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; }
  [data-slot] { display: contents; }
  .frame { position: relative; display: grid; grid-template-columns: ${mode === "phone" ? "0px" : "280px"} minmax(0, 1fr) 0px; grid-template-rows: minmax(0, 1fr); height: 100%; overflow: hidden; background: var(--dsw-alias-bg-base); }
  .frame[data-sidebar-drawer] { overflow: clip; }
  .sidebar-col { grid-column: 1; grid-row: 1; min-width: 0; overflow: hidden; background: var(--dsw-specific-sidebar-fill); }
  .frame[data-sidebar-drawer] .sidebar-col { position: absolute; grid-area: auto; inset: 0 auto 0 0; z-index: 71; width: 310px; }
  .center-col { grid-column: 2; grid-row: 1; min-width: 0; display: flex; flex-direction: column; overflow: hidden; }
  .main-panel { display: flex; flex-direction: column; flex: 1; min-width: 0; min-height: 0; }
  .sb-root {
    --dsh-sidebar-inline-padding: 8px;
    --dsh-sidebar-row-padding: 12px;
    --dsh-sidebar-label-gap: 6px;
    --dsh-sidebar-paint-inset: 3px;
    display: flex; flex-direction: column; height: 100%; width: ${mode === "phone" ? "310px" : "280px"};
    padding: 6px var(--dsh-sidebar-inline-padding); background: var(--dsw-specific-sidebar-fill); font-size: 14px;
  }
  .logo-row { flex: none; display: flex; align-items: center; justify-content: space-between; height: 60px; padding: 8px 0 8px 8px; }
  .new-session-row { flex: none; display: flex; margin: 0 4px 6px; }
  .new-session-btn { flex: 1; height: 38px; border: 1px solid var(--dsw-alias-border-l3); border-radius: 12px; background: #fff; }
  .scroll-region { margin-top: 4px; position: relative; flex: 1; min-height: 0; display: flex; flex-direction: column; container-type: size; }
  .scroll-area {
    flex: 1; min-height: 0; display: grid;
    grid-template-columns: 4px minmax(0, 1fr) calc(var(--dsh-sidebar-inline-padding) - 2px);
    grid-template-rows: 8px max-content 2px max-content;
    align-content: start; margin-left: -4px; margin-right: calc(2px - var(--dsh-sidebar-inline-padding));
    overflow-x: hidden; overflow-y: auto; container-type: scroll-state; scrollbar-width: none;
  }
  .scroll-area::-webkit-scrollbar { display: none; }
  .scroll-area::before { content: ''; grid-column: 2; grid-row: 1; }
  .scroll-area::after { content: ''; grid-column: 2; grid-row: 3; }
  .scroll-fade { position: absolute; inset-inline: 0; bottom: 0; height: 24px; background: linear-gradient(to bottom, transparent, var(--dsw-specific-sidebar-fill)); pointer-events: none; }
  .panel-list { grid-column: 2; grid-row: 2; flex: none; display: flex; flex-direction: column; gap: 2px; margin-bottom: 8px; }
  .panel-row { min-height: 32px; display: flex; align-items: center; padding: 5px 9px; border: 0; background: transparent; text-align: left; }
  .region-area { grid-column: 2; grid-row: 4; min-height: 0; min-width: 0; display: flex; flex-direction: column; }
  .wb-root { --workspace-toolbar-height: 36px; position: relative; flex: none; max-height: 100cqh; min-height: 0; display: flex; flex-direction: column; }
  .section-header { flex: none; display: flex; align-items: center; height: 36px; padding-left: 12px; border-radius: 12px; font-size: 13px; color: var(--dsw-alias-label-tertiary); }
  .list-area {
    flex: 1; min-height: 0; display: block;
    margin-left: -4px; margin-right: calc(2px - var(--dsh-sidebar-inline-padding));
    padding-left: 4px; padding-right: calc(var(--dsh-sidebar-inline-padding) - var(--dsh-scrollbar-width) - 2px);
    overflow-x: hidden; overflow-y: auto; scrollbar-gutter: stable;
  }
  @container scroll-state(scrollable: bottom) {
    .wb-root .list-area { overflow-y: hidden; }
  }
  .tree-body { flex: 1; min-height: 0; display: flex; flex-direction: column; position: relative; }
  .list { flex: 1; min-height: 0; overflow: visible; padding-bottom: 16px; }
  .session-row { height: 32px; margin-top: 2px; display: flex; align-items: center; padding: 0 12px; border-radius: 12px; cursor: pointer; }
  .overflow-btn { width: 100%; height: 28px; border: 0; background: transparent; text-align: left; padding: 0 12px 0 34px; font-size: 12px; color: var(--dsw-alias-label-tertiary); cursor: pointer; }
  .foot-area { flex: none; display: flex; flex-direction: column; }
  .notice-row { position: relative; height: 0; }
  .notice-layer { position: absolute; inset-inline: 0; bottom: 0; z-index: 1; }
  .notice-card { height: 96px; border-radius: 12px; background: #fff3cd; padding: 12px; font-size: 13px; }
  .trigger-row { position: relative; flex: none; display: flex; align-items: center; width: 100%; margin: 4px 0; }
  .avatar-btn { width: 100%; height: 44px; border: 0; border-radius: 12px; background: rgba(0, 0, 0, 0.04); display: flex; align-items: center; gap: 8px; padding: 6px; font-size: 14px; }
</style>
</head>
<body>
<script>
window.__DSHR_MOBILE__ = { device: ${JSON.stringify(mode)}, chrome: false, ui: 'kimi' };
window.__pickedSession = null;
window.__expandedMore = 0;
</script>
<div id="root">
  <div id="frame" class="frame" ${mode === "phone" ? "data-sidebar-drawer" : ""}>
    <div class="sidebar-col">
      <div data-slot="sidebar">
        <div class="sb-root" ${mode === "phone" ? 'role="dialog" data-shortcut-modal="sidebar" aria-modal="true"' : ""}>
          <div class="logo-row" data-window-drag="true"><span>deepseek HARNESS</span><button type="button" data-sidebar-toggle>«</button></div>
          <div class="new-session-row"><button type="button" class="new-session-btn">新会话</button></div>
          <div class="scroll-region" id="scroll-region">
            <div class="scroll-area" id="scroll-area" data-sidebar-scrollport="">
              <nav class="panel-list" aria-label="全局面板">
                <button type="button" class="panel-row" data-nav-id="plugins">插件</button>
                <button type="button" class="panel-row" data-nav-id="automations">自动化任务</button>
                <button type="button" class="panel-row" data-nav-id="more">更多</button>
              </nav>
              <div class="region-area">
                <div data-slot="sidebar.workspaces">
                  <div class="wb-root" id="wb-root">
                    <div class="section-header" id="ws-header" data-sidebar-workspace-header="">
                      <span>工作区</span>
                      <input type="text" tabindex="-1" style="width:0;border:0;padding:0;opacity:0;" aria-hidden="true">
                    </div>
                    <div class="list-area" id="list-area" data-sidebar-list-area="">
                      <div class="tree-body">
                        <div class="list" role="tree">
                          ${Array.from({ length: 25 }, (_, i) => `<div class="session-row" role="treeitem" id="sess-${i + 1}" data-row-key="s:${i + 1}" onclick="window.__pickedSession=${i + 1}">会话 #${i + 1}</div>`).join("")}
                          <button type="button" class="overflow-btn" id="overflow-more" onclick="window.__expandedMore += 1">展开其余 4 个会话</button>
                        </div>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </div>
            <span class="scroll-fade" id="scroll-fade" aria-hidden="true"></span>
          </div>
          <div class="foot-area" id="foot-area">
            <div data-slot="sidebar.footer.action"></div>
            <div data-slot="sidebar.settings">
              <div class="notice-row" id="notice-row"><div class="notice-layer"><div data-slot="settings.notice" id="notice-slot"></div></div></div>
              <div class="trigger-row"><button type="button" class="avatar-btn" id="avatar-bar">又在睡觉的大笨猫</button></div>
            </div>
          </div>
        </div>
      </div>
    </div>
    <div class="center-col"><div class="main-panel"><div data-slot="main"><header data-window-drag="true">Main</header></div></div></div>
  </div>
</div>
<script src="/packages/gateway/assets/mobile-web.js"></script>
<script src="/android/app/src/main/res/raw/server_picker.js"></script>
</body>
</html>`;
}

const server = createServer((req, res) => {
	const u = new URL(req.url || "/", "http://127.0.0.1");
	if (u.pathname === "/fixture") {
		const mode = u.searchParams.get("mode") === "phone" ? "phone" : "tablet";
		const collapsed = u.searchParams.get("collapsed") === "1";
		res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
		res.end(buildFixtureHtml(mode, collapsed));
		return;
	}
	if (u.pathname === "/fixture-sidebar-scroll") {
		const mode = u.searchParams.get("mode") === "tablet" ? "tablet" : "phone";
		res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
		res.end(buildSidebarScrollFixtureHtml(mode));
		return;
	}
	if (u.pathname === "/packages/gateway/assets/mobile-web.js") {
		res.writeHead(200, { "content-type": "text/javascript; charset=utf-8" });
		res.end(hookSrc);
		return;
	}
	if (u.pathname === "/android/app/src/main/res/raw/server_picker.js") {
		res.writeHead(200, { "content-type": "text/javascript; charset=utf-8" });
		const snap = {
			currentName: "Home Lab",
			entries: [
				{ kind: "direct", id: "home", name: "Home Lab", detail: "直连 · 12ms", enabled: true, current: true, status: "up" },
				{ kind: "tunnel", id: "office", name: "Office Mac Studio", detail: "隧道 · 48ms", enabled: true, current: false, status: "up" },
			],
		};
		const boot = `${pickerSrc}(${JSON.stringify(snap)}, function (kind, id) { window.__nativeCalls.switchServer.push({ kind: kind, id: id }); }, function () { return { ok: false, error: 'mock' }; });`;
		res.end(boot);
		return;
	}
	res.writeHead(404).end("not found");
});

await new Promise((r) => server.listen(0, "127.0.0.1", r));
const { port } = server.address();

const browser = findBrowser();
assert.ok(browser, "需要本机 Chrome 才能运行 Kimi UI CDP 测试");

const profile = mkdtempSync(join(tmpdir(), "dshr-kimi-ui-"));
const dbg = await new Promise((resolve) => {
	const p = createServer();
	p.listen(0, "127.0.0.1", () => { const gp = p.address().port; p.close(() => resolve(gp)); });
});

const chrome = spawn(browser, [
	`--remote-debugging-port=${dbg}`,
	`--user-data-dir=${profile}`,
	"--user-agent=Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36 DSHRemoteAndroid/0.2.0",
	"--headless=new",
	"--disable-gpu",
	"--no-first-run",
	"--window-size=1280,800",
	"about:blank",
], { stdio: "ignore" });

function wait(ms) { return new Promise((r) => setTimeout(r, ms)); }

async function openCdp() {
	let page;
	const deadline = Date.now() + 8000;
	while (Date.now() < deadline) {
		try {
			const list = await (await fetch(`http://127.0.0.1:${dbg}/json/list`)).json();
			page = list.find((x) => x.type === "page" && x.webSocketDebuggerUrl);
			if (page) break;
		} catch {}
		await wait(100);
	}
	assert.ok(page, "未获取到 Chrome CDP page");
	const ws = new WebSocket(page.webSocketDebuggerUrl);
	await new Promise((resolve, reject) => {
		ws.addEventListener("open", resolve, { once: true });
		ws.addEventListener("error", reject, { once: true });
	});
	let nextId = 1;
	const pending = new Map();
	ws.addEventListener("message", (ev) => {
		const msg = JSON.parse(String(ev.data));
		if (msg.id && pending.has(msg.id)) {
			const p = pending.get(msg.id);
			pending.delete(msg.id);
			if (msg.error) p.reject(new Error(msg.error.message));
			else p.resolve(msg.result);
		}
	});
	const send = (method, params = {}) => new Promise((resolve, reject) => {
		const id = nextId++;
		pending.set(id, { resolve, reject });
		ws.send(JSON.stringify({ id, method, params }));
	});
	const evalJs = async (expr) => {
		const r = await send("Runtime.evaluate", { expression: expr, returnByValue: true, awaitPromise: true });
		if (r.exceptionDetails) throw new Error(r.exceptionDetails.text || JSON.stringify(r.exceptionDetails));
		return r.result ? r.result.value : undefined;
	};
	const shot = async (name) => {
		const { data } = await send("Page.captureScreenshot", { format: "png" });
		writeFileSync(join(shotDir, name), Buffer.from(data, "base64"));
	};
	return { ws, send, evalJs, shot };
}

try {
	const cdp = await openCdp();
	await cdp.send("Page.enable");
	await cdp.send("Runtime.enable");
	await cdp.send("Emulation.setDeviceMetricsOverride", {
		width: 1280, height: 800, deviceScaleFactor: 2, mobile: false,
	});

	// ====== 1. 平板端测试（先验证 0px 收起态，再展开检查全功能与调宽手柄） ======
	await cdp.send("Page.navigate", { url: `http://127.0.0.1:${port}/fixture?mode=tablet&collapsed=1` });
	await wait(350);

	const railCheck = await cdp.evalJs(`(() => {
		const frame = document.getElementById('frame');
		const sidebarCol = document.querySelector('.sidebar-col');
		const scs = getComputedStyle(sidebarCol);
		const picker = document.getElementById('dshr-server-picker');
		const pluginsBtn = document.querySelector('[data-nav-id="plugins"]');
		const header = document.getElementById('official-conv-header');
		const hr = header.getBoundingClientRect().toJSON();
		const opener = document.getElementById('dshr-kimi-header-sidebar-btn');
		const or = opener && !opener.hidden ? opener.getBoundingClientRect().toJSON() : null;
		const rightBtn = document.querySelector('[data-sidebar-right-expand]');
		const rr = rightBtn ? rightBtn.getBoundingClientRect().toJSON() : null;
		const crumbs = document.getElementById('crumbs-nav').getBoundingClientRect().toJSON();
		const railToggle = document.querySelector('[data-slot="sidebar"] button[data-sidebar-toggle]');
		const mainCard = document.querySelector('.main-panel');
		const mr = mainCard.getBoundingClientRect().toJSON();
		const mcs = getComputedStyle(mainCard);
		return {
			frameMarked: frame.getAttribute('data-dshr-kimi-frame') === '1',
			sidebarHidden: scs.visibility === 'hidden' && scs.pointerEvents === 'none',
			pickerExists: !!picker,
			pickerHidden: picker ? picker.hidden : false,
			navMode: picker ? picker.getAttribute('data-dshr-kimi-nav') : '',
			abovePlugins: !!(picker && pluginsBtn && picker.nextElementSibling === pluginsBtn),
			mainCardLeft: Math.round(mr.left),
			noFooter: !document.getElementById('dshr-kimi-sidebar-footer'),
			noCustomTopbar: !document.getElementById('dshr-kimi-topbar'),
			headerOpenerAttr: document.documentElement.getAttribute('data-dshr-header-opener'),
			openerInLeading: !!(opener && opener.parentElement && opener.parentElement.hasAttribute('data-conversation-header-leading')),
			openerVisible: !!(opener && !opener.hidden && or && or.width === 28 && or.height === 28),
			openerBeforeTitle: !!(or && or.right <= crumbs.left + 1),
			symmetryXDiff: (or && rr) ? Math.abs((or.left - hr.left) - (hr.right - rr.right)) : 999,
			symmetryYDiff: (or && rr) ? Math.abs(or.top - rr.top) : 999,
			leftEdgeGap: or ? Math.round(or.left - hr.left) : -1,
			rightEdgeGap: rr ? Math.round(hr.right - rr.right) : -1,
			sameSize: !!(or && rr && Math.round(or.width) === Math.round(rr.width) && Math.round(or.height) === Math.round(rr.height)),
			railToggleHidden: railToggle ? getComputedStyle(railToggle).display === 'none' : false,
			mainCardRadius: mcs.borderRadius,
		};
	})()`);
	assert.equal(railCheck.frameMarked, true, "平板应挂载结构化标记 data-dshr-kimi-frame");
	assert.equal(railCheck.sidebarHidden, true, "需求 1: 平板左栏收起后必须完全隐藏（OpenCode 风格，不再显示 56px 窄条）");
	assert.equal(railCheck.pickerExists, true);
	assert.equal(railCheck.pickerHidden, true, "左栏收起隐藏时服务器状态按钮随左栏一并隐藏");
	assert.equal(railCheck.navMode, "1");
	assert.equal(railCheck.abovePlugins, true, "服务器状态按钮必须严格插在「插件」上方");
	assert.ok(railCheck.mainCardLeft <= 28, `需求 1: 收起左栏后主会话卡片须向左撑满（left<=28），实际=${railCheck.mainCardLeft}`);
	assert.equal(railCheck.noFooter, true, "左栏还原 DSH 默认样式，不再渲染 Kimi 底栏");
	assert.equal(railCheck.noCustomTopbar, true, "会话页面已还原为官方样式，不得再挂载 #dshr-kimi-topbar");
	assert.equal(railCheck.headerOpenerAttr, "1");
	assert.equal(railCheck.openerInLeading, true, "左栏收起时展开按钮应挂载在 [data-conversation-header-leading] 内");
	assert.equal(railCheck.openerVisible, true, "左栏收起时标题前展开按钮必须可见且为 28x28");
	assert.equal(railCheck.openerBeforeTitle, true, "展开按钮必须位于会话标题前方");
	assert.ok(railCheck.symmetryXDiff <= 2, `左右展开按钮距顶栏边缘必须对称，left=${railCheck.leftEdgeGap}, right=${railCheck.rightEdgeGap}`);
	assert.ok(railCheck.symmetryYDiff <= 2, `左右展开按钮垂直位置必须对称，diff=${railCheck.symmetryYDiff}`);
	assert.equal(railCheck.sameSize, true, "左右展开按钮尺寸必须一致 (28x28)");
	assert.equal(railCheck.railToggleHidden, true, "折叠栏内原本的 [data-sidebar-toggle] 应隐藏以避免重复");
	assert.equal(railCheck.mainCardRadius, "14px", "平板折叠态下主会话也应为 14px 圆角卡片框");

	// 无会话顶栏全局页（隐藏 conversation header）悬浮兜底展开按钮检查
	const floatCheck = await cdp.evalJs(`(async () => {
		const hdr = document.getElementById('official-conv-header');
		hdr.style.display = 'none';
		window.__dshrKimiSync();
		await new Promise(r => setTimeout(r, 90));
		const btn = document.getElementById('dshr-kimi-header-sidebar-btn');
		const mounted = btn.getAttribute('data-dshr-floating-mount') === '1' && !btn.hidden && btn.getBoundingClientRect().width >= 28;
		hdr.style.display = '';
		window.__dshrKimiSync();
		await new Promise(r => setTimeout(r, 90));
		return { mounted, restoredLeading: !btn.hasAttribute('data-dshr-floating-mount') };
	})()`);
	assert.equal(floatCheck.mounted, true, "无会话顶栏的全局页折叠态须展示悬浮兜底展开按钮");
	assert.equal(floatCheck.restoredLeading, true, "恢复会话顶栏后按钮须归位");

	await cdp.shot("tablet-collapsed.png");
	console.log("  ok  平板 0px 收起态：OpenCode 铺满主卡、展开钮对称前移、悬浮兜底与圆角框就位");

	// Bug 1 回归验证：点击标题前按钮展开左栏，服务器按钮必须自动还原全宽（不能卡在 36x36）
	await cdp.evalJs(`document.getElementById('dshr-kimi-header-sidebar-btn').click();`);
	await wait(240);

	const tabletCheck = await cdp.evalJs(`(() => {
		const h = document.documentElement;
		const frame = document.getElementById('frame');
		const picker = document.getElementById('dshr-server-picker');
		const serverBtn = picker ? picker.querySelector(':scope > button') : null;
		const pluginsBtn = document.querySelector('[data-nav-id="plugins"]');
		const newBtn = document.getElementById('btn-new-session');
		const accBtn = document.querySelector('[data-slot="sidebar.settings"] button[aria-haspopup="menu"]');
		const offHeader = document.getElementById('official-conv-header');
		const offTabs = document.querySelector('[data-conversation-tabs]');
		const headerOpener = document.getElementById('dshr-kimi-header-sidebar-btn');
		const railToggle = document.querySelector('[data-slot="sidebar"] button[data-sidebar-toggle]');
		const composer = document.querySelector('[data-composer-card]');
		const composerModel = document.getElementById('btn-model-select');
		const serverCs = serverBtn ? getComputedStyle(serverBtn) : null;
		const sidebarCol = document.querySelector('.sidebar-col');
		const centerCol = document.querySelector('.center-col');
		const mainCard = document.querySelector('.main-panel');
		const mcs = getComputedStyle(mainCard);
		const cr = centerCol.getBoundingClientRect().toJSON();
		const mr = mainCard.getBoundingClientRect().toJSON();
		const sideH = document.querySelector('[data-side="sidebar"]');
		const shRect = sideH.getBoundingClientRect().toJSON();
		const shHit = document.elementFromPoint(shRect.left + shRect.width / 2, shRect.top + shRect.height / 2);
		frame.setAttribute('data-animating', '1');
		const animGridTransition = getComputedStyle(frame).transitionDuration;
		frame.removeAttribute('data-animating');
		return {
			hasKimi: h.classList.contains('dshr-kimi'),
			kimiMode: h.getAttribute('data-dshr-kimi-mode'),
			sidebarCollapsed: !!document.querySelector('[data-sidebar-collapsed]'),
			headerOpenerHidden: !!(headerOpener && headerOpener.hidden),
			headerOpenerAttrGone: !h.hasAttribute('data-dshr-header-opener'),
			railToggleVisibleAgain: !!(railToggle && getComputedStyle(railToggle).display !== 'none'),
			noCustomTopbar: !document.getElementById('dshr-kimi-topbar'),
			noFooter: !document.getElementById('dshr-kimi-sidebar-footer'),
			defaultNewBtnVisible: newBtn && getComputedStyle(newBtn).display !== 'none' && newBtn.innerText.includes('新会话'),
			defaultAccBtnVisible: accBtn && getComputedStyle(accBtn).display !== 'none',
			pickerVisible: picker && !picker.hidden,
			pickerCompactCleared: !picker.hasAttribute('data-dshr-kimi-compact'),
			pickerAbovePlugins: !!(picker && pluginsBtn && picker.nextElementSibling === pluginsBtn),
			serverSelectWidth: serverBtn ? Math.round(serverBtn.getBoundingClientRect().width) : 0,
			serverSelectHeight: serverBtn ? Math.round(serverBtn.getBoundingClientRect().height) : 0,
			serverBackdrop: serverCs ? (serverCs.backdropFilter || serverCs.webkitBackdropFilter) : '',
			serverBorderRadius: serverCs ? serverCs.borderRadius : '',
			offHeaderVisible: !!(offHeader && getComputedStyle(offHeader).opacity === '1' && offHeader.getBoundingClientRect().height >= 60),
			offTabsVisible: !!(offTabs && getComputedStyle(offTabs).display !== 'none' && offTabs.getBoundingClientRect().height >= 20),
			composerOfficialUntouched: !composer.hasAttribute('data-dshr-kimi-expanded') && getComputedStyle(composerModel).display !== 'none',
			sidebarNoLineBorder: getComputedStyle(sidebarCol).borderRightWidth,
			sidebarPaddingTop: getComputedStyle(sidebarCol).paddingTop,
			mainCardRadius: mcs.borderRadius,
			mainCardBorderW: mcs.borderTopWidth,
			mainCardPaddingTop: mcs.paddingTop,
			mainCardPaddingBottom: mcs.paddingBottom,
			mainCardInsetTopGap: Math.round(mr.top - cr.top),
			mainCardInsetBottomGap: Math.round(cr.bottom - mr.bottom),
			sideHandleW: Math.round(shRect.width),
			sideHandleZ: Number(getComputedStyle(sideH).zIndex),
			sideHandleHit: shHit === sideH,
			animGridTransition,
		};
	})()`);

	assert.equal(tabletCheck.hasKimi, true, "平板 Kimi 宿主模式必须启用 html.dshr-kimi");
	assert.equal(tabletCheck.kimiMode, "tablet");
	assert.equal(tabletCheck.sidebarCollapsed, false, "点击标题前展开按钮须成功展开左侧栏");
	assert.equal(tabletCheck.headerOpenerHidden, true, "左侧栏展开后，标题前展开按钮须隐藏");
	assert.equal(tabletCheck.headerOpenerAttrGone, true);
	assert.equal(tabletCheck.railToggleVisibleAgain, true, "左侧栏展开后，侧栏内收起按钮恢复可见");
	assert.equal(tabletCheck.noCustomTopbar, true, "不得再渲染自定义 #dshr-kimi-topbar");
	assert.equal(tabletCheck.noFooter, true, "不得再渲染 Kimi 搜索/切服底栏");
	assert.equal(tabletCheck.defaultNewBtnVisible, true, "左侧栏须保持 DSH 默认新会话按钮");
	assert.equal(tabletCheck.defaultAccBtnVisible, true, "左侧栏底部须保持 DSH 默认账号入口");
	assert.equal(tabletCheck.pickerVisible, true);
	assert.equal(tabletCheck.pickerCompactCleared, true, "Bug 1: 展开完成后 data-dshr-kimi-compact 必须被清除");
	assert.equal(tabletCheck.pickerAbovePlugins, true, "优化点 2: 服务器 select 紧邻位于「插件」上方");
	assert.ok(tabletCheck.serverSelectWidth >= 200, `Bug 1: 展开侧栏后服务器 select 必须自动还原为全宽 (>=200px)，实际=${tabletCheck.serverSelectWidth}`);
	assert.equal(tabletCheck.serverSelectHeight, 36);
	assert.doesNotMatch(String(tabletCheck.serverBackdrop), /blur/, "服务器 select 已还原为官方扁平风");
	assert.equal(tabletCheck.serverBorderRadius, "10px");
	assert.equal(tabletCheck.sidebarNoLineBorder, "0px", "优化点 1: 平板左栏应去掉右侧硬直线分割");
	assert.equal(tabletCheck.sidebarPaddingTop, "28px", "左栏必须保留顶部安全区让位");
	assert.equal(tabletCheck.mainCardRadius, "14px", "优化点 1: 主会话框应呈 OpenCode 风格 14px 圆角卡片");
	assert.equal(tabletCheck.mainCardBorderW, "1px", "优化点 1: 主会话卡片应有 1px 细边框");
	assert.equal(tabletCheck.mainCardPaddingTop, "0px", "Bug 1 回归守卫: 主会话卡片内不得叠加大额头 paddingTop");
	assert.equal(tabletCheck.mainCardPaddingBottom, "0px", "Bug 1 回归守卫: 主会话卡片内不得叠加底部 paddingBottom");
	assert.ok(tabletCheck.mainCardInsetTopGap >= 30, `主会话卡片顶部须留白并让开状态栏，实际=${tabletCheck.mainCardInsetTopGap}`);
	assert.ok(tabletCheck.mainCardInsetBottomGap >= 14, `主会话卡片底部须留白并让开手势条，实际=${tabletCheck.mainCardInsetBottomGap}`);
	assert.ok(tabletCheck.sideHandleW >= 20, `需求 2: 左侧栏调宽手柄触摸热区应加宽 (>=20px)，实际=${tabletCheck.sideHandleW}`);
	assert.ok(tabletCheck.sideHandleZ >= 25, `需求 2: 左侧栏调宽手柄 z-index 应 >= 25，实际=${tabletCheck.sideHandleZ}`);
	assert.equal(tabletCheck.sideHandleHit, true, "需求 2: 左侧栏调宽手柄中心点必须直接命中自身");
	assert.equal(tabletCheck.animGridTransition, "0s", "需求 3: 禁用 [data-animating] 时 grid-template-columns 逐帧布局重排过渡");
	assert.equal(tabletCheck.offHeaderVisible, true, "官方会话顶栏必须完整显示");
	assert.equal(tabletCheck.offTabsVisible, true, "官方会话 tabs（对话/轨迹/统计）必须直接显示");
	assert.equal(tabletCheck.composerOfficialUntouched, true, "输入框应保持 DeepSeek 官方原生样式");

	// 再测试一次「手动收起 -> 再展开」完整往返，确认左栏隐藏/还原和 server_picker 全宽稳定
	await cdp.evalJs(`document.querySelector('[data-sidebar-toggle]').click();`);
	await wait(160);
	const roundTripCollapsed = await cdp.evalJs(`document.getElementById('dshr-server-picker').hidden`);
	assert.equal(roundTripCollapsed, true, "再次收起后服务器按钮随左栏一并隐藏");
	await cdp.evalJs(`document.getElementById('dshr-kimi-header-sidebar-btn').click();`);
	await wait(220);
	const roundTripExpanded = await cdp.evalJs(`({
		hidden: document.getElementById('dshr-server-picker').hidden,
		compact: document.getElementById('dshr-server-picker').hasAttribute('data-dshr-kimi-compact'),
		width: Math.round(document.querySelector('#dshr-server-picker > button').getBoundingClientRect().width),
	})`);
	assert.equal(roundTripExpanded.hidden, false);
	assert.equal(roundTripExpanded.compact, false, "往返展开后紧凑标记必须清除");
	assert.ok(roundTripExpanded.width >= 200, `往返展开后宽度必须还原全宽，实际=${roundTripExpanded.width}`);
	console.log("  ok  平板左栏 0px/展开往返 + 插件上方挂载 + 左侧宽热区调宽手柄验证通过");

	// Issue 3 真点会话项（含 [data-row-key="s2"]）验证不会误触发「更多」或打开设置
	const sessionClickRes = await cdp.evalJs(`(async () => {
		document.querySelector('[data-row-key="s2"]').click();
		await new Promise(r => setTimeout(r, 80));
		return {
			activeSession: window.__activeSession,
			moreClicks: window.__moreNavClicks,
			settingsOpen: !!document.querySelector('[data-shortcut-modal="settings"]'),
		};
	})()`);
	assert.equal(sessionClickRes.activeSession, "s2", "Issue 3: 点击会话项应选中 s2");
	assert.equal(sessionClickRes.moreClicks, 0, "Issue 3: 点击会话项不得触发 更多 按钮");
	assert.equal(sessionClickRes.settingsOpen, false, "Issue 3: 点击会话项不得打开设置页");

	// 官方 tabs 切换验证
	await cdp.evalJs(`document.querySelectorAll('[data-conversation-tabs] [role="tab"]')[1].click();`);
	await wait(60);
	assert.equal(await cdp.evalJs(`window.__activeTab`), "轨迹", "点击官方轨迹 Tab 须切换成功");
	await cdp.evalJs(`document.querySelectorAll('[data-conversation-tabs] [role="tab"]')[0].click();`);
	await wait(60);
	assert.equal(await cdp.evalJs(`window.__activeTab`), "对话", "点击官方对话 Tab 须切换成功");
	await cdp.shot("tablet-light.png");

	// 打开右侧栏（使用官方 [data-sidebar-right-expand]），验证 OpenCode 风格双圆角卡片并列对称 + 右侧底板画布色 + 左栏零闪烁 + 折叠双卡铺满
	await cdp.evalJs(`document.getElementById('frame').setAttribute('data-animating', '1'); document.querySelector('[data-sidebar-right-expand]').click();`);
	await wait(40);
	const rightOpenFlashCheck = await cdp.evalJs(`(() => {
		const sc = document.querySelector('.sidebar-col');
		return {
			leftEnteringAttr: sc.getAttribute('data-dshr-kimi-left-entering'),
			leftAnimations: typeof sc.getAnimations === 'function' ? sc.getAnimations().length : 0,
		};
	})()`);
	assert.equal(rightOpenFlashCheck.leftEnteringAttr, null, "Bug 3 回归守卫: 打开右侧栏时左栏不得挂载入场动画标记");
	assert.equal(rightOpenFlashCheck.leftAnimations, 0, "Bug 3 回归守卫: 打开右侧栏时左栏不得播放闪烁动画");
	await wait(240);
	await cdp.evalJs(`document.getElementById('frame').removeAttribute('data-animating');`);
	const rightCardsCheck = await cdp.evalJs(`(() => {
		const mainCard = document.querySelector('.main-panel');
		const centerCol = document.querySelector('.center-col');
		const rightCol = document.querySelector('.rightbar-col');
		const rp = document.querySelector('[data-sidebar-right-panel="push"][data-sidebar-right-open]');
		const dock = rp ? rp.querySelector('[data-dockkit-host="dock"]') : null;
		const mr = mainCard.getBoundingClientRect().toJSON();
		const dr = dock.getBoundingClientRect().toJSON();
		const dcs = getComputedStyle(dock);
		const rcs = getComputedStyle(rightCol);
		const ccs = getComputedStyle(centerCol);
		const rightH = document.querySelector('[data-side="rightbar"]');
		const rhRect = rightH.getBoundingClientRect().toJSON();
		const rhHit = document.elementFromPoint(rhRect.left + rhRect.width / 2, rhRect.top + rhRect.height / 2);
		return {
			openNow: !!rp,
			rightRadius: dcs.borderRadius,
			rightBorderW: dcs.borderTopWidth,
			rightColBg: rcs.backgroundColor,
			centerColBg: ccs.backgroundColor,
			rightColPaddingTop: rcs.paddingTop,
			topDiff: Math.abs(mr.top - dr.top),
			bottomDiff: Math.abs(mr.bottom - dr.bottom),
			gapBetweenCards: Math.round(dr.left - mr.right),
			rightHandleW: Math.round(rhRect.width),
			rightHandleZ: Number(getComputedStyle(rightH).zIndex),
			rightHandleHit: rhHit === rightH,
		};
	})()`);
	assert.equal(rightCardsCheck.openNow, true);
	assert.equal(rightCardsCheck.rightRadius, "14px", "优化点 1: 平板右侧栏展开后也应呈 14px 圆角卡片框");
	assert.equal(rightCardsCheck.rightBorderW, "1px", "优化点 1: 平板右侧栏卡片应有 1px 细边框");
	assert.equal(rightCardsCheck.rightColBg, rightCardsCheck.centerColBg, "Bug 2 回归守卫: 右侧栏外围必须保持与主区/左栏一致的画布底色而非纯白");
	assert.equal(rightCardsCheck.rightColPaddingTop, "0px", "Bug 2 回归守卫: 右侧栏列自身不得叠加顶部 padding");
	assert.ok(rightCardsCheck.topDiff <= 2, `主会话卡与右侧栏卡顶边须齐平，diff=${rightCardsCheck.topDiff}`);
	assert.ok(rightCardsCheck.bottomDiff <= 2, `主会话卡与右侧栏卡底边须齐平，diff=${rightCardsCheck.bottomDiff}`);
	assert.ok(rightCardsCheck.gapBetweenCards >= 6, `主会话卡与右侧栏卡之间须有清晰灰底间隙，实际=${rightCardsCheck.gapBetweenCards}`);
	assert.ok(rightCardsCheck.rightHandleW >= 20, `需求 2: 右侧栏调宽手柄触摸热区应加宽 (>=20px)，实际=${rightCardsCheck.rightHandleW}`);
	assert.ok(rightCardsCheck.rightHandleZ >= 25, `需求 2: 右侧栏调宽手柄 z-index 应 >= 25，实际=${rightCardsCheck.rightHandleZ}`);
	assert.equal(rightCardsCheck.rightHandleHit, true, "需求 2: 右侧栏调宽手柄中心点必须直接命中自身");
	await cdp.shot("tablet-rightbar-cards.png");

	// 左栏折叠 + 右侧栏同时打开：验证 OpenCode 同款左右双卡片铺满（左/中/右留白一致）
	await cdp.evalJs(`document.querySelector('[data-sidebar-toggle]').click();`);
	await wait(120);
	const collapsedDualCheck = await cdp.evalJs(`(() => {
		const mr = document.querySelector('.main-panel').getBoundingClientRect().toJSON();
		const dr = document.querySelector('[data-sidebar-right-panel="push"][data-sidebar-right-open] [data-dockkit-host="dock"]').getBoundingClientRect().toJSON();
		return {
			mainLeft: Math.round(mr.left),
			gapBetweenCards: Math.round(dr.left - mr.right),
		};
	})()`);
	assert.ok(collapsedDualCheck.mainLeft <= 28, `左栏折叠+右栏打开时主会话卡片须靠左铺满，实际 left=${collapsedDualCheck.mainLeft}`);
	assert.ok(collapsedDualCheck.gapBetweenCards >= 6, `双卡片中间间距应保持清晰，实际=${collapsedDualCheck.gapBetweenCards}`);
	await cdp.evalJs(`document.getElementById('dshr-kimi-header-sidebar-btn').click();`);
	await wait(260);

	await cdp.evalJs(`document.getElementById('frame').setAttribute('data-animating', '1'); document.querySelector('[data-sidebar-right-toggle]').click();`);
	await wait(40);
	const rightCloseFlashCheck = await cdp.evalJs(`(() => {
		const sc = document.querySelector('.sidebar-col');
		return {
			leftEnteringAttr: sc.getAttribute('data-dshr-kimi-left-entering'),
			leftAnimations: typeof sc.getAnimations === 'function' ? sc.getAnimations().length : 0,
		};
	})()`);
	assert.equal(rightCloseFlashCheck.leftEnteringAttr, null, "Bug 3 回归守卫: 关闭右侧栏时左栏不得挂载入场动画标记");
	assert.equal(rightCloseFlashCheck.leftAnimations, 0, "Bug 3 回归守卫: 关闭右侧栏时左栏不得播放闪烁动画");
	await wait(240);
	await cdp.evalJs(`document.getElementById('frame').removeAttribute('data-animating');`);
	const rightClosedCheck = await cdp.evalJs(`(() => {
		const rp = document.querySelector('[data-sidebar-right-panel="push"]');
		return {
			openNow: rp.hasAttribute('data-sidebar-right-open'),
			closedBorderW: getComputedStyle(rp).borderTopWidth,
		};
	})()`);
	assert.equal(rightClosedCheck.openNow, false);
	assert.equal(rightClosedCheck.closedBorderW, "0px", "关闭右侧栏后不得残留边框");
	console.log("  ok  Issue 3 真点击切会话 & OpenCode 双圆角卡片框 / 折叠双卡铺满 / 右侧宽热区手柄通过");

	// 服务器扁平下拉菜单验证与截图
	const menuCheck = await cdp.evalJs(`(async () => {
		const btn = document.querySelector('#dshr-server-picker > button');
		btn.click();
		await new Promise(r => setTimeout(r, 80));
		const menu = document.getElementById('dshr-server-menu');
		const br = btn.getBoundingClientRect().toJSON();
		const mr = menu.getBoundingClientRect().toJSON();
		const mcs = getComputedStyle(menu);
		return {
			visible: !menu.hidden,
			hasGlassAttr: menu.hasAttribute('data-dshr-kimi-glass'),
			belowTrigger: mr.top >= br.bottom - 1 && mr.top <= br.bottom + 14,
			backdrop: mcs.backdropFilter || mcs.webkitBackdropFilter,
			bgAlpha: mcs.backgroundColor,
		};
	})()`);
	assert.equal(menuCheck.visible, true);
	assert.equal(menuCheck.hasGlassAttr, false, "服务器菜单不得再挂载 Liquid Glass 标记");
	assert.equal(menuCheck.belowTrigger, true, "下拉菜单应从服务器 select 下方展开");
	assert.doesNotMatch(String(menuCheck.backdrop), /blur/, "服务器切换下拉框已还原为官方纯色扁平");
	await cdp.shot("tablet-server-menu.png");
	await cdp.evalJs(`document.querySelector('#dshr-server-picker > button').click();`);
	await wait(50);

	// 切换子智能体状态截图（官方扁平交互）
	await cdp.evalJs(`(async () => {
		document.getElementById('btn-subagent-trigger').click();
		await new Promise(r => setTimeout(r, 40));
		document.querySelector('[data-subagent-panel] button').click();
		await new Promise(r => setTimeout(r, 100));
	})()`);
	await cdp.shot("tablet-subagent.png");
	await cdp.evalJs(`document.querySelector('#crumbs-nav button').click();`);
	await wait(80);

	// 暗黑模式截图
	await cdp.evalJs(`toggleTheme();`);
	await wait(140);
	await cdp.shot("tablet-dark.png");

	// Issue 7：暗黑模式下通过官方底栏账号菜单 -> 系统设置，验证卡片风格统一
	const setCheck = await cdp.evalJs(`(async () => {
		document.querySelector('[data-slot="sidebar.settings"] button[aria-haspopup="menu"]').click();
		await new Promise(r => setTimeout(r, 50));
		Array.from(document.querySelectorAll('[role="menu"] [role="menuitem"]')).find(m => m.textContent.includes('系统设置')).click();
		await new Promise(r => setTimeout(r, 140));
		const dlg = document.querySelector('[data-dshr-kimi-settings="1"]');
		const navCard = dlg.children[1];
		const extraCard = document.getElementById('dshr-kimi-settings-extra');
		const extraIcons = extraCard.querySelectorAll('.dshr-kimi-extra-icon svg').length;
		return {
			navRadius: getComputedStyle(navCard).borderRadius,
			extraRadius: getComputedStyle(extraCard).borderRadius,
			navBg: getComputedStyle(navCard).backgroundColor,
			extraBg: getComputedStyle(extraCard).backgroundColor,
			extraIcons,
		};
	})()`);
	assert.equal(setCheck.navRadius, setCheck.extraRadius, "Issue 7: 设置菜单卡与附加入口卡圆角必须一致");
	assert.equal(setCheck.navBg, setCheck.extraBg, "Issue 7: 设置菜单卡与附加入口卡底色必须一致");
	assert.equal(setCheck.extraIcons, 3, "Issue 7: App 连接设置 / 联系我们 / 退出登录均应带对齐图标");
	await cdp.shot("tablet-settings-root.png");

	const setDetail = await cdp.evalJs(`(async () => {
		Array.from(document.querySelectorAll('[data-dshr-kimi-settings="1"] nav button')).find(b => b.textContent.includes('通用设置')).click();
		await new Promise(r => setTimeout(r, 100));
		const dlg = document.querySelector('[data-dshr-kimi-settings="1"]');
		const optPanel = dlg.children[3];
		return {
			view: dlg.getAttribute('data-dshr-kimi-settings-view'),
			optRadius: getComputedStyle(optPanel).borderRadius,
			optBg: getComputedStyle(optPanel).backgroundColor,
		};
	})()`);
	assert.equal(setDetail.view, "detail");
	assert.equal(setDetail.optRadius, setCheck.navRadius, "Issue 7: 设置详情页内容卡圆角须与根页面卡片一致");
	assert.equal(setDetail.optBg, setCheck.navBg, "Issue 7: 设置详情页内容卡底色须与根页面卡片一致");
	await cdp.shot("tablet-settings-detail.png");

	await cdp.evalJs(`document.getElementById('dshr-kimi-settings-back').click();`);
	await wait(340);
	await cdp.evalJs(`document.getElementById('dshr-kimi-settings-back').click();`);
	await wait(340);
	console.log("  ok  Issue 7 设置页暗黑/浅色卡片风格统一与详情页验证通过");

	// PERF-05 流式测试
	const streamGbcr = await cdp.evalJs(`window.__stream(200)`);
	assert.equal(streamGbcr, 0, `流式输出 200 tick 期间不得触发 getBoundingClientRect，实际=${streamGbcr}`);
	console.log("  ok  PERF-05 流式输出 200 tick 零布局抖动");

	// ====== 2. 手机端测试 (390x844) ======
	await cdp.send("Emulation.setDeviceMetricsOverride", {
		width: 390, height: 844, deviceScaleFactor: 2, mobile: true, hasTouch: true,
	});
	await cdp.send("Page.navigate", { url: `http://127.0.0.1:${port}/fixture?mode=phone&collapsed=1` });
	await wait(350);

	const phoneCheck = await cdp.evalJs(`(() => {
		const header = document.getElementById('official-conv-header');
		const hr = header.getBoundingClientRect().toJSON();
		const opener = document.getElementById('dshr-kimi-header-sidebar-btn');
		const or = opener && !opener.hidden ? opener.getBoundingClientRect().toJSON() : null;
		const rightBtn = document.querySelector('[data-sidebar-right-expand]');
		const rr = rightBtn ? rightBtn.getBoundingClientRect().toJSON() : null;
		const crumbs = document.getElementById('crumbs-nav').getBoundingClientRect().toJSON();
		const shellLeading = document.querySelector('[data-shell-leading]');
		const offTabs = document.querySelector('[data-conversation-tabs]');
		return {
			noCustomTopbar: !document.getElementById('dshr-kimi-topbar'),
			headerOpenerAttr: document.documentElement.getAttribute('data-dshr-header-opener'),
			shellLeadingHidden: shellLeading ? getComputedStyle(shellLeading).visibility === 'hidden' : false,
			openerInLeading: !!(opener && opener.parentElement && opener.parentElement.hasAttribute('data-conversation-header-leading')),
			openerVisible: !!(opener && !opener.hidden && or && or.width === 28 && or.height === 28),
			openerBeforeTitle: !!(or && or.right <= crumbs.left + 1),
			noDoubleIndent: or ? (crumbs.left - or.right) <= 20 : false,
			symmetryXDiff: (or && rr) ? Math.abs((or.left - hr.left) - (hr.right - rr.right)) : 999,
			symmetryYDiff: (or && rr) ? Math.abs(or.top - rr.top) : 999,
			offTabsVisible: !!(offTabs && getComputedStyle(offTabs).display !== 'none'),
		};
	})()`);
	assert.equal(phoneCheck.noCustomTopbar, true, "手机端会话页面也已还原官方样式，无自定义 #dshr-kimi-topbar");
	assert.equal(phoneCheck.headerOpenerAttr, "1");
	assert.equal(phoneCheck.shellLeadingHidden, true, "手机端左栏收起时原生悬浮展开按钮应让位于标题前对称按钮");
	assert.equal(phoneCheck.openerInLeading, true);
	assert.equal(phoneCheck.openerVisible, true);
	assert.equal(phoneCheck.openerBeforeTitle, true, "手机端左栏收起时展开按钮须位于标题正前方");
	assert.equal(phoneCheck.noDoubleIndent, true, "消除 --dsh-frame-leading-clearance 后标题前不得出现双倍缩进");
	assert.ok(phoneCheck.symmetryXDiff <= 2, `手机端左右展开按钮距边缘须对称，diff=${phoneCheck.symmetryXDiff}`);
	assert.ok(phoneCheck.symmetryYDiff <= 2, `手机端左右展开按钮垂直位置须对称，diff=${phoneCheck.symmetryYDiff}`);
	assert.equal(phoneCheck.offTabsVisible, true);
	await cdp.shot("phone-idle.png");

	// 点击手机端标题前展开按钮应拉出左抽屉，并自动隐藏标题前按钮
	await cdp.evalJs(`document.getElementById('dshr-kimi-header-sidebar-btn').click();`);
	await wait(260);
	const phoneExpanded = await cdp.evalJs(`(() => ({
		collapsed: !!document.querySelector('[data-sidebar-collapsed]'),
		openerHidden: document.getElementById('dshr-kimi-header-sidebar-btn').hidden,
	}))()`);
	assert.equal(phoneExpanded.collapsed, false, "手机端点击标题前展开按钮须拉出左侧抽屉");
	assert.equal(phoneExpanded.openerHidden, true, "手机端左抽屉展开后标题前展开按钮须隐藏");

	// 手机端 DSH 默认左栏抽屉 + 官方扁平服务器切换下拉（暗色）
	await cdp.evalJs(`toggleTheme();`);
	await wait(100);
	const phoneDrawerCheck = await cdp.evalJs(`(async () => {
		const picker = document.getElementById('dshr-server-picker');
		const btn = picker ? picker.querySelector(':scope > button') : null;
		const pluginsBtn = document.querySelector('[data-nav-id="plugins"]');
		btn.click();
		await new Promise(r => setTimeout(r, 80));
		const menu = document.getElementById('dshr-server-menu');
		const mr = menu.getBoundingClientRect().toJSON();
		const br = btn.getBoundingClientRect().toJSON();
		return {
			pickerVisible: !!picker && !picker.hidden,
			abovePlugins: !!(picker && pluginsBtn && picker.nextElementSibling === pluginsBtn),
			backdrop: getComputedStyle(btn).backdropFilter || getComputedStyle(btn).webkitBackdropFilter,
			hasGlassAttr: menu.hasAttribute('data-dshr-kimi-glass'),
			menuBelow: mr.top >= br.bottom - 1 && mr.right <= 390,
		};
	})()`);
	assert.equal(phoneDrawerCheck.pickerVisible, true, "手机抽屉打开后服务器状态 select 应可见");
	assert.equal(phoneDrawerCheck.abovePlugins, true, "手机抽屉服务器状态 select 也应在「插件」上方");
	assert.doesNotMatch(String(phoneDrawerCheck.backdrop), /blur/, "手机端服务器 select 已还原为官方扁平风格");
	assert.equal(phoneDrawerCheck.hasGlassAttr, false);
	assert.equal(phoneDrawerCheck.menuBelow, true, "手机端暗色下拉框须在按钮下方且不超出视口");
	await cdp.shot("phone-drawer.png");
	await cdp.evalJs(`document.querySelector('#dshr-server-picker > button').click();`);
	await wait(40);

	// 关闭左抽屉（应恢复标题前按钮），再打开全屏右栏 + 返回键关闭
	const phoneRight = await cdp.evalJs(`(async () => {
		window.__dshRemoteAndroidMobile.closeSidebarIfExpanded();
		await new Promise(r => setTimeout(r, 120));
		const openerBack = !document.getElementById('dshr-kimi-header-sidebar-btn').hidden;
		document.querySelector('[data-sidebar-right-expand]').click();
		await new Promise(r => setTimeout(r, 100));
		const rp = document.querySelector('[data-sidebar-right-panel]');
		return {
			openerBack,
			rightOpen: rp.hasAttribute('data-sidebar-right-open'),
			rightW: Math.round(rp.getBoundingClientRect().width),
		};
	})()`);
	assert.equal(phoneRight.openerBack, true, "关闭左抽屉后，标题前展开按钮必须恢复出现");
	assert.equal(phoneRight.rightOpen, true);
	assert.equal(phoneRight.rightW, 390);
	await cdp.shot("phone-rightbar.png");

	const closedRight = await cdp.evalJs(`(async () => {
		const consumed = window.__dshRemoteAndroidMobile.closeSidebarIfExpanded();
		await new Promise(r => setTimeout(r, 100));
		const rp = document.querySelector('[data-sidebar-right-panel]');
		return {
			consumed,
			rightOpen: rp.hasAttribute('data-sidebar-right-open'),
		};
	})()`);
	assert.equal(closedRight.consumed, true);
	assert.equal(closedRight.rightOpen, false);

	// 无会话顶栏的全局页：data-dshr-header-opener 自动摘除，原生 [data-shell-leading] 恢复可见
	const globalFallback = await cdp.evalJs(`(async () => {
		const hdr = document.getElementById('official-conv-header');
		hdr.style.display = 'none';
		window.__dshrKimiSync();
		await new Promise(r => setTimeout(r, 120));
		const attr = document.documentElement.hasAttribute('data-dshr-header-opener');
		const vis = getComputedStyle(document.querySelector('[data-shell-leading]')).visibility;
		hdr.style.display = '';
		return { attr, vis };
	})()`);
	assert.equal(globalFallback.attr, false, "无会话顶栏的全局页不得再保留 data-dshr-header-opener");
	assert.equal(globalFallback.vis, "visible", "全局页上原生 [data-shell-leading] 必须恢复可见");
	console.log("  ok  手机端对称标题前展开按钮、抽屉服务器菜单、全屏右栏、返回键与全局页回退通过");

	// ====== 3. 左侧栏双层滚动合并：触控滑到底点击末尾 Session 与账号提示卡防遮挡 ======
	await cdp.send("Emulation.setTouchEmulationEnabled", { enabled: true });
	const touchDragVertical = async (x, fromY, toY) => {
		await cdp.send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [{ x, y: fromY }] });
		for (let s = 1; s <= 10; s++) {
			const y = Math.round(fromY + (toY - fromY) * (s / 10));
			await cdp.send("Input.dispatchTouchEvent", { type: "touchMove", touchPoints: [{ x, y }] });
			await wait(16);
		}
		await cdp.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] });
		await wait(120);
	};

	for (const cfg of [
		{ mode: "phone", width: 390, height: 844, dpr: 2.75 },
		{ mode: "tablet", width: 1280, height: 800, dpr: 2 },
	]) {
		await cdp.send("Emulation.setDeviceMetricsOverride", {
			width: cfg.width, height: cfg.height, deviceScaleFactor: cfg.dpr, mobile: true,
		});
		await cdp.send("Page.navigate", { url: `http://127.0.0.1:${port}/fixture-sidebar-scroll?mode=${cfg.mode}` });
		await wait(300);

		// 负向对照：禁用 Kimi 样式并模拟无 scroll-state 交接（类似 Chrome 124 WebView）时，
		// 仅滚内层 [data-sidebar-list-area] 到底后，末尾会话被压在头像栏下方。
		const neg = await cdp.evalJs(`(() => {
			const st = document.querySelector('style[data-dshr-kimi-css]');
			if (st) st.sheet.disabled = true;
			const sa = document.getElementById('scroll-area');
			const la = document.getElementById('list-area');
			sa.scrollTop = 0;
			la.scrollTop = 99999;
			const av = document.getElementById('avatar-bar').getBoundingClientRect();
			const last = document.getElementById('sess-25').getBoundingClientRect();
			const more = document.getElementById('overflow-more').getBoundingClientRect();
			if (st) st.sheet.disabled = false;
			la.scrollTop = 0;
			return { lastBottom: Math.round(last.bottom), moreBottom: Math.round(more.bottom), avatarTop: Math.round(av.top) };
		})()`);
		assert.ok(neg.lastBottom > neg.avatarTop && neg.moreBottom > neg.avatarTop,
			`${cfg.mode} 负向对照应复现底部会话被头像栏遮挡: ${JSON.stringify(neg)}`);

		// 正向验收：启用修复后，单次触控上滑到底即可完全露出并点击最底部会话与「展开其余 4 个会话」
		await touchDragVertical(120, Math.round(cfg.height * 0.78), 160);
		await wait(120);
		const pos = await cdp.evalJs(`(() => {
			const sr = document.getElementById('scroll-region').getBoundingClientRect();
			const hdr = document.getElementById('ws-header').getBoundingClientRect();
			const fade = document.getElementById('scroll-fade').getBoundingClientRect();
			const av = document.getElementById('avatar-bar').getBoundingClientRect();
			const lastEl = document.getElementById('sess-25');
			const moreEl = document.getElementById('overflow-more');
			const last = lastEl.getBoundingClientRect();
			const more = moreEl.getBoundingClientRect();
			const hitLast = document.elementFromPoint(last.left + 40, last.top + last.height / 2);
			const hitMore = document.elementFromPoint(more.left + 40, more.top + more.height / 2);
			if (hitLast) hitLast.click();
			if (hitMore) hitMore.click();
			return {
				hdrTop: Math.round(hdr.top),
				srTop: Math.round(sr.top),
				lastBottom: Math.round(last.bottom),
				moreBottom: Math.round(more.bottom),
				fadeTop: Math.round(fade.top),
				avatarTop: Math.round(av.top),
				hitLastId: hitLast ? hitLast.id : null,
				hitMoreId: hitMore ? hitMore.id : null,
				picked: window.__pickedSession,
				expandedMore: window.__expandedMore,
			};
		})()`);
		assert.ok(Math.abs(pos.hdrTop - pos.srTop) <= 1, `${cfg.mode} 工作区标题须吸顶: ${JSON.stringify(pos)}`);
		assert.ok(pos.lastBottom < pos.fadeTop && pos.moreBottom < pos.fadeTop && pos.moreBottom < pos.avatarTop,
			`${cfg.mode} 末尾会话与展开按钮须完全高于渐变层与头像栏: ${JSON.stringify(pos)}`);
		assert.equal(pos.hitLastId, "sess-25", `${cfg.mode} 最底部会话中心点须命中会话本身而非头像栏: ${JSON.stringify(pos)}`);
		assert.equal(pos.hitMoreId, "overflow-more", `${cfg.mode} 「展开其余 4 个会话」中心点须命中按钮本身: ${JSON.stringify(pos)}`);
		assert.equal(pos.picked, 25);
		assert.equal(pos.expandedMore, 1);

		// 账号提示卡在场时，.noticeRow 须进入文档流把列表顶起，避免压住底部会话
		await cdp.evalJs(`(() => {
			window.__pickedSession = null;
			const slot = document.getElementById('notice-slot');
			slot.innerHTML = '<div class="notice-card" id="notice-card">账号余额提醒</div>';
			document.getElementById('scroll-area').scrollTop = 99999;
		})()`);
		await wait(120);
		const withNotice = await cdp.evalJs(`(() => {
			const card = document.getElementById('notice-card').getBoundingClientRect();
			const sr = document.getElementById('scroll-region').getBoundingClientRect();
			const more = document.getElementById('overflow-more').getBoundingClientRect();
			const last = document.getElementById('sess-25').getBoundingClientRect();
			const hitLast = document.elementFromPoint(last.left + 40, last.top + last.height / 2);
			return {
				srBottom: Math.round(sr.bottom),
				cardTop: Math.round(card.top),
				moreBottom: Math.round(more.bottom),
				hitLastId: hitLast ? hitLast.id : null,
			};
		})()`);
		assert.ok(withNotice.srBottom <= withNotice.cardTop + 1 && withNotice.moreBottom <= withNotice.cardTop + 1,
			`${cfg.mode} 账号提示卡须进入文档流，不得遮挡底部会话: ${JSON.stringify(withNotice)}`);
		assert.equal(withNotice.hitLastId, "sess-25", `${cfg.mode} 有提示卡时末尾会话仍须可点击: ${JSON.stringify(withNotice)}`);
	}
	console.log("  ok  手机与平板左侧栏单层滚动、触控滑到底点击末尾 Session 与账号提示卡防遮挡通过");

	cdp.ws.close();
	console.log(`\n官方会话页 + 对称标题前展开按钮 UI 全部自测通过，截图保存在：${shotDir}`);
} finally {
	chrome.kill();
	server.close();
	await wait(250);
	try { rmSync(profile, { recursive: true, force: true }); } catch {}
}
