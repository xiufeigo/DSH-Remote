/* DSH-Remote 远程目录选择器：在手机/平板/远程浏览器中浏览宿主机目录并添加工作区。 */
(function () {
	'use strict';

	if (window.__dshRemoteDirPicker) return;

	var STYLE_ID = 'dshr-dir-picker-style';
	var BACKDROP_ID = 'dshr-dir-picker-backdrop';
	var DIALOG_ID = 'dshr-dir-picker-dialog';
	var RECENT_STORAGE_KEY = 'dshr.dirPicker.recent';
	var MAX_RECENT = 10;

	var AVATAR_PALETTE = [
		['#4d6bfe', '#ffffff'],
		['#2f9e6b', '#ffffff'],
		['#d97706', '#ffffff'],
		['#9333ea', '#ffffff'],
		['#0891b2', '#ffffff'],
		['#e11d48', '#ffffff'],
	];

	var ICON_FOLDER_PLUS = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 10v6M9 13h6"/><path d="M3 7a2 2 0 0 1 2-2h4.2a2 2 0 0 1 1.6.8l1.2 1.6a2 2 0 0 0 1.6.8H19a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7Z"/></svg>';
	var ICON_FOLDER = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 7a2 2 0 0 1 2-2h4.2a2 2 0 0 1 1.6.8l1.2 1.6a2 2 0 0 0 1.6.8H19a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7Z"/></svg>';
	var ICON_HOME = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 10.5 12 3l9 7.5"/><path d="M5 9.5V20a1 1 0 0 0 1 1h4v-6h4v6h4a1 1 0 0 0 1-1V9.5"/></svg>';
	var ICON_DRIVE = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="5" width="18" height="14" rx="2"/><path d="M3 14h18"/><circle cx="17" cy="16.5" r="0.8" fill="currentColor"/></svg>';
	var ICON_UP = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 19V5"/><path d="m6 11 6-6 6 6"/></svg>';
	var ICON_PLUS = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" aria-hidden="true"><path d="M12 5v14M5 12h14"/></svg>';
	var ICON_SEARCH = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>';
	var ICON_EYE = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 12s3.8-6.5 10-6.5S22 12 22 12s-3.8 6.5-10 6.5S2 12 2 12Z"/><circle cx="12" cy="12" r="2.8"/></svg>';
	var ICON_REFRESH = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M20 11a8 8 0 0 0-14.5-4.5L3 9"/><path d="M3 4v5h5"/><path d="M4 13a8 8 0 0 0 14.5 4.5L21 15"/><path d="M21 20v-5h-5"/></svg>';
	var ICON_CLOSE = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" aria-hidden="true"><path d="M18 6 6 18M6 6l12 12"/></svg>';
	var ICON_CHEVRON = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m9 6 6 6-6 6"/></svg>';

	var CSS_TEXT = [
		'#' + BACKDROP_ID + ' {',
		'  --dp-surface: var(--dsw-alias-bg-layer-2, var(--dsw-alias-bg-base, #ffffff));',
		'  --dp-well: var(--dsw-alias-bg-module-platform, var(--dsw-specific-sidebar-fill, #f5f6f8));',
		'  --dp-accent: var(--dsw-alias-state-business-primary, var(--dsw-alias-button-info-fill, #4d6bfe));',
		'  --dp-accent-hover: var(--dsw-alias-button-info-hover, #3d5cf0);',
		'  --dp-accent-soft: var(--dsw-alias-state-business-tertiary, rgba(77, 107, 254, 0.12));',
		'  --dp-on-accent: var(--dsw-alias-label-on-color, #ffffff);',
		'  --dp-text: var(--dsw-alias-label-primary, #111827);',
		'  --dp-text-secondary: var(--dsw-alias-label-secondary, #4b5563);',
		'  --dp-text-muted: var(--dsw-alias-label-tertiary, #6b7280);',
		'  --dp-border: var(--dsw-alias-border-l2, rgba(15, 23, 42, 0.10));',
		'  --dp-border-strong: var(--dsw-alias-border-l3, rgba(15, 23, 42, 0.15));',
		'  --dp-hover: var(--dsw-alias-interactive-bg-hover, rgba(38, 49, 72, 0.06));',
		'  --dp-active: var(--dsw-alias-interactive-bg-active, rgba(38, 49, 72, 0.10));',
		'  --dp-error: var(--dsw-alias-state-error-primary, #dc2626);',
		'  --dp-mask: var(--dsw-alias-bg-mask-3, rgba(15, 23, 42, 0.48));',
		'  position: fixed;',
		'  inset: 0;',
		'  z-index: 20000;',
		'  box-sizing: border-box;',
		'  display: flex;',
		'  align-items: center;',
		'  justify-content: center;',
		'  padding-top: max(12px, var(--dshr-inset-top, env(safe-area-inset-top, 0px)));',
		'  padding-bottom: max(12px, var(--dshr-inset-bottom, env(safe-area-inset-bottom, 0px)));',
		'  padding-left: max(12px, var(--dshr-inset-left, env(safe-area-inset-left, 0px)));',
		'  padding-right: max(12px, var(--dshr-inset-right, env(safe-area-inset-right, 0px)));',
		'  background: var(--dp-mask);',
		'  -webkit-backdrop-filter: blur(4px);',
		'  backdrop-filter: blur(4px);',
		'  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "PingFang SC", "Microsoft YaHei", sans-serif;',
		'}',
		'body[data-ds-dark-theme] #' + BACKDROP_ID + ',',
		'html[data-dshr-dark="1"] #' + BACKDROP_ID + ',',
		'html[data-theme="dark"] #' + BACKDROP_ID + ' {',
		'  --dp-surface: var(--dsw-alias-bg-layer-2, var(--dsw-alias-bg-base, #1e2028));',
		'  --dp-well: var(--dsw-alias-bg-module-platform, var(--dsw-specific-sidebar-fill, #262934));',
		'  --dp-accent: var(--dsw-alias-state-business-primary, var(--dsw-alias-button-info-fill, #4d6bfe));',
		'  --dp-accent-hover: var(--dsw-alias-button-info-hover, #627eff);',
		'  --dp-accent-soft: var(--dsw-alias-state-business-tertiary, rgba(77, 107, 254, 0.22));',
		'  --dp-on-accent: var(--dsw-alias-label-on-color, #ffffff);',
		'  --dp-text: var(--dsw-alias-label-primary, #f3f4f6);',
		'  --dp-text-secondary: var(--dsw-alias-label-secondary, #cbd5e1);',
		'  --dp-text-muted: var(--dsw-alias-label-tertiary, #94a3b8);',
		'  --dp-border: var(--dsw-alias-border-l2, rgba(255, 255, 255, 0.12));',
		'  --dp-border-strong: var(--dsw-alias-border-l3, rgba(255, 255, 255, 0.16));',
		'  --dp-hover: var(--dsw-alias-interactive-bg-hover, rgba(255, 255, 255, 0.08));',
		'  --dp-active: var(--dsw-alias-interactive-bg-active, rgba(255, 255, 255, 0.14));',
		'  --dp-error: var(--dsw-alias-state-error-primary, #f87171);',
		'  --dp-mask: var(--dsw-alias-bg-mask-3, rgba(0, 0, 0, 0.62));',
		'}',
		'#' + DIALOG_ID + ' {',
		'  box-sizing: border-box;',
		'  width: min(560px, 100%);',
		'  height: min(600px, 100%);',
		'  max-height: 100%;',
		'  display: flex;',
		'  flex-direction: column;',
		'  overflow: hidden;',
		'  border-radius: 20px;',
		'  border: 1px solid var(--dp-border);',
		'  background: var(--dp-surface);',
		'  color: var(--dp-text);',
		'  box-shadow: 0 24px 60px rgba(0, 0, 0, 0.24);',
		'}',
		'#' + DIALOG_ID + ' * { box-sizing: border-box; }',
		'#' + DIALOG_ID + ' button { font: inherit; color: inherit; cursor: pointer; }',
		'#' + DIALOG_ID + ' button:disabled { opacity: 0.42; cursor: default; }',
		'#' + DIALOG_ID + ' button:focus-visible, #' + DIALOG_ID + ' input:focus-visible {',
		'  outline: 2px solid var(--dp-accent);',
		'  outline-offset: 1px;',
		'}',
		'.dshr-dp-header {',
		'  flex: none;',
		'  display: flex;',
		'  align-items: center;',
		'  gap: 12px;',
		'  padding: 16px 16px 12px 20px;',
		'  border-bottom: 1px solid var(--dp-border);',
		'}',
		'.dshr-dp-head-icon {',
		'  flex: none;',
		'  width: 36px;',
		'  height: 36px;',
		'  border-radius: 10px;',
		'  display: grid;',
		'  place-items: center;',
		'  background: var(--dp-accent-soft);',
		'  color: var(--dp-accent);',
		'}',
		'.dshr-dp-head-icon svg { width: 20px; height: 20px; }',
		'.dshr-dp-head-copy { flex: 1; min-width: 0; }',
		'.dshr-dp-title { margin: 0; font-size: 16px; line-height: 22px; font-weight: 600; color: var(--dp-text); }',
		'.dshr-dp-subtitle { margin: 2px 0 0; font-size: 12px; line-height: 16px; color: var(--dp-text-muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }',
		'.dshr-dp-icon-btn {',
		'  flex: none;',
		'  width: 36px;',
		'  height: 36px;',
		'  border: 0;',
		'  border-radius: 10px;',
		'  background: transparent;',
		'  color: var(--dp-text-secondary);',
		'  display: grid;',
		'  place-items: center;',
		'  padding: 0;',
		'}',
		'.dshr-dp-icon-btn:hover { background: var(--dp-hover); color: var(--dp-text); }',
		'.dshr-dp-icon-btn[aria-pressed="true"] { background: var(--dp-accent-soft); color: var(--dp-accent); }',
		'.dshr-dp-icon-btn svg { width: 18px; height: 18px; }',
		'.dshr-dp-path-wrap {',
		'  flex: none;',
		'  position: relative;',
		'  padding: 12px 16px 8px;',
		'}',
		'.dshr-dp-path-box {',
		'  display: flex;',
		'  align-items: center;',
		'  gap: 6px;',
		'  min-height: 40px;',
		'  padding: 3px 4px 3px 12px;',
		'  border-radius: 12px;',
		'  border: 1px solid var(--dp-border-strong);',
		'  background: var(--dp-well);',
		'}',
		'.dshr-dp-path-box:focus-within { border-color: var(--dp-accent); background: var(--dp-surface); }',
		'.dshr-dp-path-input {',
		'  flex: 1;',
		'  min-width: 0;',
		'  border: 0;',
		'  background: transparent;',
		'  color: var(--dp-text);',
		'  font: inherit;',
		'  font-size: 14px;',
		'  line-height: 20px;',
		'  outline: none;',
		'}',
		'.dshr-dp-clear-btn {',
		'  flex: none;',
		'  width: 28px;',
		'  height: 28px;',
		'  border: 0;',
		'  border-radius: 8px;',
		'  background: transparent;',
		'  color: var(--dp-text-muted);',
		'  display: grid;',
		'  place-items: center;',
		'  padding: 0;',
		'}',
		'.dshr-dp-clear-btn[hidden] { display: none !important; }',
		'.dshr-dp-clear-btn:hover { background: var(--dp-hover); color: var(--dp-text); }',
		'.dshr-dp-clear-btn svg { width: 14px; height: 14px; }',
		'.dshr-dp-go-btn {',
		'  flex: none;',
		'  height: 32px;',
		'  padding: 0 12px;',
		'  border: 0;',
		'  border-radius: 9px;',
		'  background: var(--dp-accent-soft);',
		'  color: var(--dp-accent);',
		'  font-size: 13px;',
		'  font-weight: 600;',
		'}',
		'.dshr-dp-go-btn:hover { background: var(--dp-accent); color: var(--dp-on-accent); }',
		'.dshr-dp-suggestions {',
		'  position: absolute;',
		'  left: 16px;',
		'  right: 16px;',
		'  top: calc(100% - 4px);',
		'  z-index: 20;',
		'  max-height: 210px;',
		'  overflow-y: auto;',
		'  padding: 6px;',
		'  border-radius: 12px;',
		'  border: 1px solid var(--dp-border-strong);',
		'  background: var(--dp-surface);',
		'  box-shadow: 0 14px 32px rgba(0, 0, 0, 0.18);',
		'}',
		'.dshr-dp-suggestions[hidden] { display: none !important; }',
		'.dshr-dp-sugg-item {',
		'  width: 100%;',
		'  min-height: 36px;',
		'  display: flex;',
		'  align-items: center;',
		'  gap: 8px;',
		'  padding: 6px 10px;',
		'  border: 0;',
		'  border-radius: 8px;',
		'  background: transparent;',
		'  text-align: left;',
		'  font-size: 13px;',
		'  color: var(--dp-text-secondary);',
		'}',
		'.dshr-dp-sugg-item:hover, .dshr-dp-sugg-item[aria-selected="true"] {',
		'  background: var(--dp-hover);',
		'  color: var(--dp-text);',
		'}',
		'.dshr-dp-sugg-item svg { width: 15px; height: 15px; flex: none; color: var(--dp-accent); }',
		'.dshr-dp-sugg-path { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }',
		'.dshr-dp-chips {',
		'  flex: none;',
		'  display: flex;',
		'  align-items: center;',
		'  gap: 8px;',
		'  padding: 2px 16px 8px;',
		'  overflow-x: auto;',
		'  scrollbar-width: none;',
		'}',
		'.dshr-dp-chips::-webkit-scrollbar { display: none; }',
		'.dshr-dp-chips[hidden] { display: none !important; }',
		'.dshr-dp-chip {',
		'  flex: none;',
		'  max-width: 190px;',
		'  height: 32px;',
		'  display: inline-flex;',
		'  align-items: center;',
		'  gap: 6px;',
		'  padding: 0 10px;',
		'  border-radius: 999px;',
		'  border: 1px solid var(--dp-border);',
		'  background: var(--dp-well);',
		'  color: var(--dp-text-secondary);',
		'  font-size: 12.5px;',
		'  font-weight: 500;',
		'  white-space: nowrap;',
		'}',
		'.dshr-dp-chip:hover { background: var(--dp-hover); color: var(--dp-text); }',
		'.dshr-dp-chip[data-active="1"] {',
		'  border-color: var(--dp-accent);',
		'  background: var(--dp-accent-soft);',
		'  color: var(--dp-accent);',
		'}',
		'.dshr-dp-chip svg { width: 14px; height: 14px; flex: none; }',
		'.dshr-dp-chip-label { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }',
		'.dshr-dp-avatar {',
		'  flex: none;',
		'  width: 18px;',
		'  height: 18px;',
		'  border-radius: 5px;',
		'  display: grid;',
		'  place-items: center;',
		'  font-size: 11px;',
		'  font-weight: 700;',
		'  line-height: 1;',
		'}',
		'.dshr-dp-toolbar {',
		'  flex: none;',
		'  display: flex;',
		'  align-items: center;',
		'  gap: 8px;',
		'  padding: 6px 12px 6px 16px;',
		'  border-top: 1px solid var(--dp-border);',
		'  border-bottom: 1px solid var(--dp-border);',
		'}',
		'.dshr-dp-crumbs {',
		'  flex: 1;',
		'  min-width: 0;',
		'  display: flex;',
		'  align-items: center;',
		'  gap: 2px;',
		'  overflow-x: auto;',
		'  scrollbar-width: none;',
		'}',
		'.dshr-dp-crumbs::-webkit-scrollbar { display: none; }',
		'.dshr-dp-crumb {',
		'  flex: none;',
		'  max-width: 150px;',
		'  overflow: hidden;',
		'  text-overflow: ellipsis;',
		'  white-space: nowrap;',
		'  padding: 4px 7px;',
		'  border: 0;',
		'  border-radius: 7px;',
		'  background: transparent;',
		'  color: var(--dp-text-muted);',
		'  font-size: 13px;',
		'  font-weight: 500;',
		'}',
		'.dshr-dp-crumb:hover { background: var(--dp-hover); color: var(--dp-text); }',
		'.dshr-dp-crumb[aria-current="location"] { color: var(--dp-text); font-weight: 600; }',
		'.dshr-dp-crumb-sep { flex: none; color: var(--dp-text-muted); opacity: 0.65; display: inline-flex; }',
		'.dshr-dp-crumb-sep svg { width: 13px; height: 13px; }',
		'.dshr-dp-tools { flex: none; display: flex; align-items: center; gap: 2px; }',
		'.dshr-dp-inline-bar {',
		'  flex: none;',
		'  display: flex;',
		'  flex-direction: column;',
		'  gap: 6px;',
		'  padding: 10px 16px;',
		'  background: var(--dp-well);',
		'  border-bottom: 1px solid var(--dp-border);',
		'}',
		'.dshr-dp-inline-bar[hidden] { display: none !important; }',
		'.dshr-dp-inline-row { display: flex; align-items: center; gap: 8px; }',
		'.dshr-dp-inline-input {',
		'  flex: 1;',
		'  min-width: 0;',
		'  height: 36px;',
		'  padding: 0 10px;',
		'  border-radius: 10px;',
		'  border: 1px solid var(--dp-border-strong);',
		'  background: var(--dp-surface);',
		'  color: var(--dp-text);',
		'  font: inherit;',
		'  font-size: 14px;',
		'}',
		'.dshr-dp-inline-err { font-size: 12px; color: var(--dp-error); line-height: 16px; }',
		'.dshr-dp-inline-err[hidden] { display: none !important; }',
		'.dshr-dp-list-wrap {',
		'  position: relative;',
		'  flex: 1;',
		'  min-height: 140px;',
		'  overflow-y: auto;',
		'  overscroll-behavior: contain;',
		'  padding: 8px;',
		'}',
		'.dshr-dp-row {',
		'  width: 100%;',
		'  min-height: 44px;',
		'  display: flex;',
		'  align-items: center;',
		'  gap: 10px;',
		'  padding: 8px 10px;',
		'  border: 0;',
		'  border-radius: 11px;',
		'  background: transparent;',
		'  text-align: left;',
		'  color: var(--dp-text);',
		'}',
		'.dshr-dp-row:hover { background: var(--dp-hover); }',
		'.dshr-dp-row:active { background: var(--dp-active); }',
		'.dshr-dp-row-icon { flex: none; width: 20px; height: 20px; color: var(--dp-accent); display: grid; place-items: center; }',
		'.dshr-dp-row-icon[data-hidden="1"] { opacity: 0.55; }',
		'.dshr-dp-row-icon svg { width: 19px; height: 19px; }',
		'.dshr-dp-row-name { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 14px; line-height: 20px; font-weight: 500; }',
		'.dshr-dp-row-name[data-hidden="1"] { color: var(--dp-text-secondary); }',
		'.dshr-dp-row-chevron { flex: none; width: 16px; height: 16px; color: var(--dp-text-muted); opacity: 0.7; display: grid; place-items: center; }',
		'.dshr-dp-row-chevron svg { width: 15px; height: 15px; }',
		'.dshr-dp-state {',
		'  min-height: 130px;',
		'  display: flex;',
		'  flex-direction: column;',
		'  align-items: center;',
		'  justify-content: center;',
		'  gap: 10px;',
		'  padding: 20px 16px;',
		'  text-align: center;',
		'  font-size: 13px;',
		'  line-height: 19px;',
		'  color: var(--dp-text-muted);',
		'}',
		'.dshr-dp-state-error { color: var(--dp-error); }',
		'.dshr-dp-notice {',
		'  padding: 6px 10px 4px;',
		'  font-size: 12px;',
		'  line-height: 17px;',
		'  color: var(--dp-text-muted);',
		'}',
		'.dshr-dp-loading-pill {',
		'  position: sticky;',
		'  bottom: 8px;',
		'  margin-left: auto;',
		'  width: fit-content;',
		'  padding: 4px 10px;',
		'  border-radius: 999px;',
		'  border: 1px solid var(--dp-border);',
		'  background: var(--dp-surface);',
		'  color: var(--dp-text-secondary);',
		'  font-size: 12px;',
		'  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.12);',
		'}',
		'.dshr-dp-loading-pill[hidden] { display: none !important; }',
		'.dshr-dp-footer {',
		'  flex: none;',
		'  display: flex;',
		'  align-items: center;',
		'  gap: 12px;',
		'  padding: 12px 16px 14px 20px;',
		'  border-top: 1px solid var(--dp-border);',
		'  background: var(--dp-surface);',
		'}',
		'.dshr-dp-selected { flex: 1; min-width: 0; }',
		'.dshr-dp-selected-name { font-size: 13px; line-height: 18px; font-weight: 600; color: var(--dp-text); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }',
		'.dshr-dp-selected-path { font-size: 11.5px; line-height: 16px; color: var(--dp-text-muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }',
		'.dshr-dp-actions { flex: none; display: flex; align-items: center; gap: 8px; }',
		'.dshr-dp-btn {',
		'  height: 36px;',
		'  padding: 0 14px;',
		'  border-radius: 10px;',
		'  border: 1px solid var(--dp-border-strong);',
		'  background: transparent;',
		'  color: var(--dp-text);',
		'  font-size: 13.5px;',
		'  font-weight: 500;',
		'  white-space: nowrap;',
		'}',
		'.dshr-dp-btn:hover { background: var(--dp-hover); }',
		'.dshr-dp-btn-primary {',
		'  border-color: var(--dp-accent);',
		'  background: var(--dp-accent);',
		'  color: var(--dp-on-accent);',
		'  font-weight: 600;',
		'}',
		'.dshr-dp-btn-primary:hover { background: var(--dp-accent-hover); border-color: var(--dp-accent-hover); }',
		'@media (max-width: 600px) {',
		'  #' + DIALOG_ID + ' { width: 100%; border-radius: 18px; }',
		'  .dshr-dp-path-input, .dshr-dp-inline-input { font-size: 16px; }',
		'  .dshr-dp-icon-btn { width: 40px; height: 40px; }',
		'  .dshr-dp-row { min-height: 46px; }',
		'  .dshr-dp-footer { flex-wrap: wrap; padding: 12px 14px; }',
		'  .dshr-dp-selected { flex: 1 1 100%; }',
		'  .dshr-dp-actions { width: 100%; justify-content: flex-end; }',
		'  .dshr-dp-btn { min-height: 40px; }',
		'}',
	].join('\n');

	function ensureStyle() {
		if (document.getElementById(STYLE_ID)) return;
		var style = document.createElement('style');
		style.id = STYLE_ID;
		style.textContent = CSS_TEXT;
		(document.head || document.documentElement).appendChild(style);
	}

	function createSvg(svgMarkup) {
		var tpl = document.createElement('template');
		tpl.innerHTML = svgMarkup;
		return tpl.content.firstChild;
	}

	function folderBaseName(p) {
		var trimmed = String(p || '').replace(/[\\/]+$/, '');
		if (!trimmed) return String(p || '');
		var idx = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
		return idx >= 0 ? (trimmed.slice(idx + 1) || trimmed) : trimmed;
	}

	function samePath(a, b, platform) {
		var left = String(a || '').replace(/[\\/]+$/, '');
		var right = String(b || '').replace(/[\\/]+$/, '');
		if (platform === 'win32') return left.toLowerCase() === right.toLowerCase();
		return left === right;
	}

	function avatarColors(label) {
		var text = String(label || 'W');
		var sum = 0;
		for (var i = 0; i < text.length; i += 1) sum = (sum + text.charCodeAt(i)) % AVATAR_PALETTE.length;
		return AVATAR_PALETTE[sum];
	}

	function readRecent() {
		try {
			var raw = window.localStorage.getItem(RECENT_STORAGE_KEY);
			if (!raw) return [];
			var arr = JSON.parse(raw);
			if (!Array.isArray(arr)) return [];
			return arr.filter(function (x) {
				return x && typeof x.path === 'string' && x.path.trim().length > 0;
			}).slice(0, MAX_RECENT);
		} catch (ignored) {
			return [];
		}
	}

	function saveRecent(path, platform) {
		try {
			var clean = String(path || '').trim();
			if (!clean) return;
			var name = folderBaseName(clean) || clean;
			var existing = readRecent().filter(function (item) {
				return !samePath(item.path, clean, platform);
			});
			existing.unshift({ name: name, path: clean });
			window.localStorage.setItem(RECENT_STORAGE_KEY, JSON.stringify(existing.slice(0, MAX_RECENT)));
		} catch (ignored) {
			/* ignore storage errors */
		}
	}

	function splitPathInput(raw, platform) {
		var text = String(raw || '').trim();
		if (!text) return null;
		var sepIdx = Math.max(text.lastIndexOf('/'), text.lastIndexOf('\\'));
		if (sepIdx < 0) return null;
		var parent = text.slice(0, sepIdx + 1);
		if (platform === 'win32' && /^[A-Za-z]:[\\/]?$/.test(parent)) {
			parent = parent.slice(0, 2) + '\\';
		} else if (parent.length > 1 && parent !== '//' && parent !== '\\\\') {
			parent = parent.replace(/[\\/]+$/, '');
		}
		var prefix = text.slice(sepIdx + 1);
		return { parent: parent, prefix: prefix };
	}

	var activeSession = null;

	function closeActive(result) {
		if (!activeSession) return false;
		activeSession.close(result);
		return true;
	}

	function pick() {
		if (activeSession) return activeSession.promise;

		ensureStyle();

		var resolvePromise;
		var promise = new Promise(function (resolve) {
			resolvePromise = resolve;
		});

		var state = {
			closed: false,
			currentPath: '',
			parentPath: null,
			homePath: '',
			platform: 'win32',
			crumbs: [],
			entries: [],
			truncated: false,
			drives: [],
			workspaces: [],
			showHidden: false,
			filterOpen: false,
			filterText: '',
			newFolderOpen: false,
			creating: false,
			loading: false,
			errorMsg: '',
			requestSeq: 0,
			abortController: null,
			suggTimer: 0,
			suggOpen: false,
			suggItems: [],
			suggIndex: -1,
			listCache: Object.create(null),
			previousFocus: document.activeElement,
		};

		var backdrop = document.createElement('div');
		backdrop.id = BACKDROP_ID;

		var dialog = document.createElement('div');
		dialog.id = DIALOG_ID;
		dialog.setAttribute('role', 'dialog');
		dialog.setAttribute('aria-modal', 'true');
		dialog.setAttribute('aria-labelledby', 'dshr-dp-title');
		backdrop.appendChild(dialog);

		// Header
		var header = document.createElement('div');
		header.className = 'dshr-dp-header';
		var headIcon = document.createElement('div');
		headIcon.className = 'dshr-dp-head-icon';
		headIcon.appendChild(createSvg(ICON_FOLDER_PLUS));
		var headCopy = document.createElement('div');
		headCopy.className = 'dshr-dp-head-copy';
		var titleEl = document.createElement('h2');
		titleEl.id = 'dshr-dp-title';
		titleEl.className = 'dshr-dp-title';
		titleEl.textContent = '选择文件夹';
		var subEl = document.createElement('div');
		subEl.className = 'dshr-dp-subtitle';
		subEl.textContent = '浏览电脑目录并添加为工作区';
		headCopy.append(titleEl, subEl);
		var closeBtn = document.createElement('button');
		closeBtn.type = 'button';
		closeBtn.className = 'dshr-dp-icon-btn';
		closeBtn.setAttribute('aria-label', '关闭');
		closeBtn.appendChild(createSvg(ICON_CLOSE));
		header.append(headIcon, headCopy, closeBtn);

		// Path bar
		var pathWrap = document.createElement('div');
		pathWrap.className = 'dshr-dp-path-wrap';
		var pathBox = document.createElement('div');
		pathBox.className = 'dshr-dp-path-box';
		var pathInput = document.createElement('input');
		pathInput.type = 'text';
		pathInput.className = 'dshr-dp-path-input';
		pathInput.setAttribute('aria-label', '文件夹路径');
		pathInput.setAttribute('autocomplete', 'off');
		pathInput.setAttribute('spellcheck', 'false');
		pathInput.placeholder = '输入路径，如 C:\\Projects 或 ~/workspace';
		var clearPathBtn = document.createElement('button');
		clearPathBtn.type = 'button';
		clearPathBtn.className = 'dshr-dp-clear-btn';
		clearPathBtn.setAttribute('aria-label', '清空路径');
		clearPathBtn.hidden = true;
		clearPathBtn.appendChild(createSvg(ICON_CLOSE));
		var goBtn = document.createElement('button');
		goBtn.type = 'button';
		goBtn.className = 'dshr-dp-go-btn';
		goBtn.textContent = '前往';
		pathBox.append(pathInput, clearPathBtn, goBtn);
		var suggBox = document.createElement('div');
		suggBox.className = 'dshr-dp-suggestions';
		suggBox.setAttribute('role', 'listbox');
		suggBox.hidden = true;
		pathWrap.append(pathBox, suggBox);

		// Quick-jump chips
		var chipsRow = document.createElement('div');
		chipsRow.className = 'dshr-dp-chips';
		chipsRow.hidden = true;

		// Breadcrumb + tools toolbar (IMPORTANT: must NOT be <nav>, use div[role=navigation])
		var toolbar = document.createElement('div');
		toolbar.className = 'dshr-dp-toolbar';
		var crumbsEl = document.createElement('div');
		crumbsEl.className = 'dshr-dp-crumbs';
		crumbsEl.setAttribute('role', 'navigation');
		crumbsEl.setAttribute('aria-label', '目录路径');
		var toolsEl = document.createElement('div');
		toolsEl.className = 'dshr-dp-tools';

		function makeToolBtn(label, iconSvg) {
			var b = document.createElement('button');
			b.type = 'button';
			b.className = 'dshr-dp-icon-btn';
			b.setAttribute('aria-label', label);
			b.title = label;
			b.appendChild(createSvg(iconSvg));
			return b;
		}
		var upBtn = makeToolBtn('上级目录', ICON_UP);
		var newFolderBtn = makeToolBtn('新建文件夹', ICON_PLUS);
		var filterBtn = makeToolBtn('筛选当前目录', ICON_SEARCH);
		filterBtn.setAttribute('aria-pressed', 'false');
		var hiddenBtn = makeToolBtn('显示隐藏文件夹', ICON_EYE);
		hiddenBtn.setAttribute('aria-pressed', 'false');
		var refreshBtn = makeToolBtn('刷新', ICON_REFRESH);
		toolsEl.append(upBtn, newFolderBtn, filterBtn, hiddenBtn, refreshBtn);
		toolbar.append(crumbsEl, toolsEl);

		// Inline new-folder bar
		var newFolderBar = document.createElement('div');
		newFolderBar.className = 'dshr-dp-inline-bar';
		newFolderBar.hidden = true;
		var nfRow = document.createElement('div');
		nfRow.className = 'dshr-dp-inline-row';
		var nfInput = document.createElement('input');
		nfInput.type = 'text';
		nfInput.className = 'dshr-dp-inline-input';
		nfInput.placeholder = '输入新文件夹名称';
		nfInput.setAttribute('aria-label', '新文件夹名称');
		var nfCreateBtn = document.createElement('button');
		nfCreateBtn.type = 'button';
		nfCreateBtn.className = 'dshr-dp-btn dshr-dp-btn-primary';
		nfCreateBtn.textContent = '创建';
		var nfCancelBtn = document.createElement('button');
		nfCancelBtn.type = 'button';
		nfCancelBtn.className = 'dshr-dp-btn';
		nfCancelBtn.textContent = '取消';
		nfRow.append(nfInput, nfCreateBtn, nfCancelBtn);
		var nfErr = document.createElement('div');
		nfErr.className = 'dshr-dp-inline-err';
		nfErr.hidden = true;
		newFolderBar.append(nfRow, nfErr);

		// Inline filter bar
		var filterBar = document.createElement('div');
		filterBar.className = 'dshr-dp-inline-bar';
		filterBar.hidden = true;
		var flRow = document.createElement('div');
		flRow.className = 'dshr-dp-inline-row';
		var flInput = document.createElement('input');
		flInput.type = 'text';
		flInput.className = 'dshr-dp-inline-input';
		flInput.placeholder = '筛选当前文件夹下的子目录…';
		flInput.setAttribute('aria-label', '筛选子目录');
		var flClearBtn = document.createElement('button');
		flClearBtn.type = 'button';
		flClearBtn.className = 'dshr-dp-btn';
		flClearBtn.textContent = '关闭';
		flRow.append(flInput, flClearBtn);
		filterBar.appendChild(flRow);

		// Directory list
		var listWrap = document.createElement('div');
		listWrap.className = 'dshr-dp-list-wrap';
		var listBody = document.createElement('div');
		var loadingPill = document.createElement('div');
		loadingPill.className = 'dshr-dp-loading-pill';
		loadingPill.textContent = '正在加载…';
		loadingPill.hidden = true;
		listWrap.append(listBody, loadingPill);

		// Footer
		var footer = document.createElement('div');
		footer.className = 'dshr-dp-footer';
		var selectedBox = document.createElement('div');
		selectedBox.className = 'dshr-dp-selected';
		var selectedNameEl = document.createElement('div');
		selectedNameEl.className = 'dshr-dp-selected-name';
		selectedNameEl.textContent = '正在读取目录…';
		var selectedPathEl = document.createElement('div');
		selectedPathEl.className = 'dshr-dp-selected-path';
		selectedBox.append(selectedNameEl, selectedPathEl);
		var actionsEl = document.createElement('div');
		actionsEl.className = 'dshr-dp-actions';
		var cancelBtn = document.createElement('button');
		cancelBtn.type = 'button';
		cancelBtn.className = 'dshr-dp-btn';
		cancelBtn.textContent = '取消';
		var confirmBtn = document.createElement('button');
		confirmBtn.type = 'button';
		confirmBtn.className = 'dshr-dp-btn dshr-dp-btn-primary';
		confirmBtn.textContent = '选择此文件夹';
		confirmBtn.disabled = true;
		actionsEl.append(cancelBtn, confirmBtn);
		footer.append(selectedBox, actionsEl);

		dialog.append(header, pathWrap, chipsRow, toolbar, newFolderBar, filterBar, listWrap, footer);
		document.body.appendChild(backdrop);

		function syncViewportBox() {
			if (state.closed) return;
			var vv = window.visualViewport;
			if (!vv) {
				backdrop.style.top = '';
				backdrop.style.left = '';
				backdrop.style.width = '';
				backdrop.style.height = '';
				return;
			}
			backdrop.style.top = Math.round(vv.offsetTop || 0) + 'px';
			backdrop.style.left = Math.round(vv.offsetLeft || 0) + 'px';
			backdrop.style.width = Math.round(vv.width) + 'px';
			backdrop.style.height = Math.round(vv.height) + 'px';
		}

		syncViewportBox();

		function closeSuggestions() {
			if (!state.suggOpen) return;
			state.suggOpen = false;
			state.suggItems = [];
			state.suggIndex = -1;
			suggBox.hidden = true;
			suggBox.replaceChildren();
		}

		function setNewFolderOpen(open) {
			state.newFolderOpen = open;
			newFolderBar.hidden = !open;
			newFolderBtn.setAttribute('aria-pressed', String(open));
			nfErr.hidden = true;
			nfErr.textContent = '';
			if (open) {
				nfInput.value = '';
				window.setTimeout(function () {
					if (!state.closed && state.newFolderOpen) nfInput.focus({ preventScroll: true });
				}, 0);
			}
		}

		function setFilterOpen(open) {
			state.filterOpen = open;
			filterBar.hidden = !open;
			filterBtn.setAttribute('aria-pressed', String(open));
			if (!open) {
				state.filterText = '';
				flInput.value = '';
				renderList();
			} else {
				window.setTimeout(function () {
					if (!state.closed && state.filterOpen) flInput.focus({ preventScroll: true });
				}, 0);
			}
		}

		function updateClearButton() {
			clearPathBtn.hidden = pathInput.value.length === 0;
		}

		function renderChips() {
			chipsRow.replaceChildren();
			var chips = [];
			if (state.homePath) {
				chips.push({
					kind: 'home',
					label: '主目录',
					path: state.homePath,
					active: samePath(state.currentPath, state.homePath, state.platform),
				});
			}
			if (Array.isArray(state.drives)) {
				state.drives.forEach(function (drive) {
					var curUpper = state.currentPath.toUpperCase();
					var drvUpper = drive.toUpperCase();
					chips.push({
						kind: 'drive',
						label: drive.replace(/\\$/, ''),
						path: drive,
						active: curUpper.indexOf(drvUpper) === 0,
					});
				});
			}
			var seenPaths = Object.create(null);
			var addShortcut = function (ws) {
				if (!ws || !ws.path) return;
				var key = state.platform === 'win32' ? ws.path.toLowerCase() : ws.path;
				if (seenPaths[key]) return;
				seenPaths[key] = true;
				chips.push({
					kind: 'workspace',
					label: ws.name || folderBaseName(ws.path) || ws.path,
					path: ws.path,
					active: samePath(state.currentPath, ws.path, state.platform),
				});
			};
			if (Array.isArray(state.workspaces)) {
				state.workspaces.forEach(addShortcut);
			}
			readRecent().forEach(addShortcut);

			if (chips.length === 0) {
				chipsRow.hidden = true;
				return;
			}
			chipsRow.hidden = false;
			chips.forEach(function (chip) {
				var btn = document.createElement('button');
				btn.type = 'button';
				btn.className = 'dshr-dp-chip';
				btn.title = chip.path;
				if (chip.active) btn.setAttribute('data-active', '1');
				if (chip.kind === 'home') {
					btn.appendChild(createSvg(ICON_HOME));
				} else if (chip.kind === 'drive') {
					btn.appendChild(createSvg(ICON_DRIVE));
				} else {
					var av = document.createElement('span');
					av.className = 'dshr-dp-avatar';
					var colors = avatarColors(chip.label);
					av.style.background = colors[0];
					av.style.color = colors[1];
					av.textContent = (chip.label || 'W').slice(0, 1).toUpperCase();
					btn.appendChild(av);
				}
				var lbl = document.createElement('span');
				lbl.className = 'dshr-dp-chip-label';
				lbl.textContent = chip.label;
				btn.appendChild(lbl);
				btn.addEventListener('click', function () {
					navigate(chip.path);
				});
				chipsRow.appendChild(btn);
			});
		}

		function renderCrumbs() {
			crumbsEl.replaceChildren();
			state.crumbs.forEach(function (crumb, idx) {
				if (idx > 0) {
					var sep = document.createElement('span');
					sep.className = 'dshr-dp-crumb-sep';
					sep.setAttribute('aria-hidden', 'true');
					sep.appendChild(createSvg(ICON_CHEVRON));
					crumbsEl.appendChild(sep);
				}
				var btn = document.createElement('button');
				btn.type = 'button';
				btn.className = 'dshr-dp-crumb';
				btn.textContent = crumb.name;
				btn.title = crumb.path;
				if (idx === state.crumbs.length - 1) {
					btn.setAttribute('aria-current', 'location');
				}
				btn.addEventListener('click', function () {
					navigate(crumb.path);
				});
				crumbsEl.appendChild(btn);
			});
			crumbsEl.scrollLeft = crumbsEl.scrollWidth;
		}

		function renderFooter() {
			if (!state.currentPath) {
				selectedNameEl.textContent = state.errorMsg ? '无法打开路径' : '正在读取目录…';
				selectedPathEl.textContent = '';
				selectedPathEl.removeAttribute('title');
				confirmBtn.disabled = true;
				return;
			}
			selectedNameEl.textContent = folderBaseName(state.currentPath) || state.currentPath;
			selectedPathEl.textContent = state.currentPath;
			selectedPathEl.title = state.currentPath;
			confirmBtn.disabled = false;
		}

		function renderList() {
			listBody.replaceChildren();
			if (state.errorMsg && !state.currentPath) {
				var fatalBox = document.createElement('div');
				fatalBox.className = 'dshr-dp-state dshr-dp-state-error';
				var fatalText = document.createElement('div');
				fatalText.textContent = state.errorMsg;
				var retryBtn = document.createElement('button');
				retryBtn.type = 'button';
				retryBtn.className = 'dshr-dp-btn';
				retryBtn.textContent = '重试';
				retryBtn.addEventListener('click', function () {
					navigate(pathInput.value || state.homePath || undefined);
				});
				fatalBox.append(fatalText, retryBtn);
				listBody.appendChild(fatalBox);
				return;
			}
			if (state.errorMsg && state.currentPath) {
				var errBanner = document.createElement('div');
				errBanner.className = 'dshr-dp-inline-err';
				errBanner.style.padding = '4px 10px 8px';
				errBanner.textContent = state.errorMsg;
				listBody.appendChild(errBanner);
			}
			if (!state.currentPath && state.loading) {
				var initLoading = document.createElement('div');
				initLoading.className = 'dshr-dp-state';
				initLoading.textContent = '正在加载目录…';
				listBody.appendChild(initLoading);
				return;
			}
			var q = state.filterText.trim().toLowerCase();
			var visible = state.entries.filter(function (entry) {
				if (!state.showHidden && entry.hidden) return false;
				if (q && entry.name.toLowerCase().indexOf(q) < 0) return false;
				return true;
			});

			if (visible.length === 0) {
				var emptyBox = document.createElement('div');
				emptyBox.className = 'dshr-dp-state';
				if (q) {
					emptyBox.textContent = '没有匹配“' + state.filterText.trim() + '”的子文件夹';
				} else if (state.entries.length > 0 && !state.showHidden) {
					emptyBox.textContent = '只有隐藏文件夹（可点击工具栏眼睛图标显示）';
				} else {
					emptyBox.textContent = '此文件夹下没有子目录，可直接点击右下角「选择此文件夹」';
				}
				listBody.appendChild(emptyBox);
				return;
			}

			visible.forEach(function (entry) {
				var row = document.createElement('button');
				row.type = 'button';
				row.className = 'dshr-dp-row';
				row.title = entry.path;

				var icon = document.createElement('span');
				icon.className = 'dshr-dp-row-icon';
				if (entry.hidden) icon.setAttribute('data-hidden', '1');
				icon.appendChild(createSvg(ICON_FOLDER));

				var name = document.createElement('span');
				name.className = 'dshr-dp-row-name';
				if (entry.hidden) name.setAttribute('data-hidden', '1');
				name.textContent = entry.name;

				var chev = document.createElement('span');
				chev.className = 'dshr-dp-row-chevron';
				chev.appendChild(createSvg(ICON_CHEVRON));

				row.append(icon, name, chev);
				row.addEventListener('click', function () {
					navigate(entry.path);
				});
				listBody.appendChild(row);
			});

			if (state.truncated) {
				var notice = document.createElement('div');
				notice.className = 'dshr-dp-notice';
				notice.textContent = '子文件夹过多，仅显示前 1000 项；可直接输入完整路径或使用筛选';
				listBody.appendChild(notice);
			}
		}

		function syncToolbarState() {
			upBtn.disabled = !state.parentPath || state.loading;
			newFolderBtn.disabled = !state.currentPath;
			refreshBtn.disabled = !state.currentPath;
			hiddenBtn.setAttribute('aria-pressed', String(state.showHidden));
		}

		function renderSuggestions() {
			suggBox.replaceChildren();
			if (!state.suggOpen || state.suggItems.length === 0) {
				suggBox.hidden = true;
				return;
			}
			suggBox.hidden = false;
			state.suggItems.forEach(function (item, idx) {
				var btn = document.createElement('button');
				btn.type = 'button';
				btn.className = 'dshr-dp-sugg-item';
				btn.setAttribute('role', 'option');
				btn.setAttribute('aria-selected', String(idx === state.suggIndex));
				btn.appendChild(createSvg(ICON_FOLDER));
				var lbl = document.createElement('span');
				lbl.className = 'dshr-dp-sugg-path';
				lbl.textContent = item.path;
				btn.appendChild(lbl);
				btn.addEventListener('click', function () {
					closeSuggestions();
					navigate(item.path);
				});
				suggBox.appendChild(btn);
			});
		}

		function fetchListRaw(targetPath, includeMeta, signal) {
			var params = new URLSearchParams();
			if (typeof targetPath === 'string' && targetPath.trim().length > 0) {
				params.set('path', targetPath.trim());
			}
			if (includeMeta) params.set('meta', '1');
			var query = params.toString();
			var url = '/__dsh_remote__/fs/list' + (query ? '?' + query : '');
			return fetch(url, {
				method: 'GET',
				credentials: 'same-origin',
				cache: 'no-store',
				signal: signal,
			}).then(function (resp) {
				return resp.json().catch(function () {
					return { ok: false, message: '服务器返回异常响应' };
				}).then(function (data) {
					if (!resp.ok || !data || data.ok !== true) {
						var err = new Error((data && data.message) || ('请求失败 (' + resp.status + ')'));
						err.code = data && data.code;
						throw err;
					}
					return data;
				});
			});
		}

		function navigate(targetPath, forceRefresh) {
			if (state.closed) return;
			closeSuggestions();
			if (state.abortController) {
				try { state.abortController.abort(); } catch (ignored) {}
			}
			var seq = ++state.requestSeq;
			var ac = typeof AbortController === 'function' ? new AbortController() : null;
			state.abortController = ac;
			state.loading = true;
			state.errorMsg = '';
			syncToolbarState();

			var pillTimer = window.setTimeout(function () {
				if (!state.closed && seq === state.requestSeq && state.loading) {
					loadingPill.hidden = false;
				}
			}, 120);

			if (!state.currentPath) {
				renderList();
				renderFooter();
			}

			var needMeta = state.homePath === '';
			fetchListRaw(targetPath, needMeta, ac ? ac.signal : undefined).then(function (data) {
				window.clearTimeout(pillTimer);
				if (state.closed || seq !== state.requestSeq) return;
				state.loading = false;
				loadingPill.hidden = true;
				state.currentPath = data.path;
				state.parentPath = data.parent || null;
				if (data.home) state.homePath = data.home;
				if (data.platform) state.platform = data.platform;
				state.crumbs = Array.isArray(data.crumbs) ? data.crumbs : [];
				state.entries = Array.isArray(data.entries) ? data.entries : [];
				state.truncated = !!data.truncated;
				if (Array.isArray(data.drives)) state.drives = data.drives;
				if (Array.isArray(data.workspaces)) state.workspaces = data.workspaces;
				if (forceRefresh) state.listCache = Object.create(null);
				state.listCache[data.path] = state.entries;

				pathInput.value = state.currentPath;
				updateClearButton();
				setFilterOpen(false);
				setNewFolderOpen(false);
				listWrap.scrollTop = 0;

				renderChips();
				renderCrumbs();
				renderList();
				renderFooter();
				syncToolbarState();
			}).catch(function (err) {
				window.clearTimeout(pillTimer);
				if (state.closed || seq !== state.requestSeq) return;
				if (err && err.name === 'AbortError') return;
				state.loading = false;
				loadingPill.hidden = true;
				state.errorMsg = (err && err.message) || '读取目录失败';
				renderList();
				renderFooter();
				syncToolbarState();
			});
		}

		function requestSuggestions() {
			var parsed = splitPathInput(pathInput.value, state.platform);
			if (!parsed) {
				closeSuggestions();
				return;
			}
			var parent = parsed.parent;
			var prefix = parsed.prefix.toLowerCase();
			var applyEntries = function (entries) {
				if (state.closed) return;
				var still = splitPathInput(pathInput.value, state.platform);
				if (!still || still.parent !== parent) return;
				var matched = entries.filter(function (entry) {
					if (!state.showHidden && entry.hidden) return false;
					if (!prefix) return true;
					return entry.name.toLowerCase().indexOf(prefix) === 0;
				}).slice(0, 8);
				state.suggItems = matched;
				state.suggIndex = matched.length > 0 ? 0 : -1;
				state.suggOpen = matched.length > 0;
				renderSuggestions();
			};

			if (state.listCache[parent]) {
				applyEntries(state.listCache[parent]);
				return;
			}
			fetchListRaw(parent, false).then(function (data) {
				state.listCache[data.path] = Array.isArray(data.entries) ? data.entries : [];
				state.listCache[parent] = state.listCache[data.path];
				applyEntries(state.listCache[parent]);
			}).catch(function () {
				closeSuggestions();
			});
		}

		function submitNewFolder() {
			if (state.creating || !state.currentPath) return;
			var name = nfInput.value.trim();
			if (!name) {
				nfErr.textContent = '请输入文件夹名称';
				nfErr.hidden = false;
				nfInput.focus({ preventScroll: true });
				return;
			}
			state.creating = true;
			nfCreateBtn.disabled = true;
			nfCreateBtn.textContent = '创建中…';
			nfErr.hidden = true;

			fetch('/__dsh_remote__/fs/mkdir', {
				method: 'POST',
				credentials: 'same-origin',
				headers: { 'content-type': 'application/json' },
				body: JSON.stringify({ path: state.currentPath, name: name }),
			}).then(function (resp) {
				return resp.json().catch(function () {
					return { ok: false, message: '服务器返回异常响应' };
				}).then(function (data) {
					if (!resp.ok || !data || data.ok !== true) {
						throw new Error((data && data.message) || ('创建失败 (' + resp.status + ')'));
					}
					return data;
				});
			}).then(function (data) {
				if (state.closed) return;
				state.creating = false;
				nfCreateBtn.disabled = false;
				nfCreateBtn.textContent = '创建';
				state.listCache = Object.create(null);
				setNewFolderOpen(false);
				navigate(data.path, true);
			}).catch(function (err) {
				if (state.closed) return;
				state.creating = false;
				nfCreateBtn.disabled = false;
				nfCreateBtn.textContent = '创建';
				nfErr.textContent = (err && err.message) || '创建文件夹失败';
				nfErr.hidden = false;
				nfInput.focus({ preventScroll: true });
			});
		}

		function cleanupAndResolve(result) {
			if (state.closed) return;
			state.closed = true;
			activeSession = null;
			window.clearTimeout(state.suggTimer);
			if (state.abortController) {
				try { state.abortController.abort(); } catch (ignored) {}
			}
			document.removeEventListener('keydown', onDocKeyDown, true);
			document.removeEventListener('pointerdown', onDocPointerDown, true);
			window.removeEventListener('resize', syncViewportBox);
			if (window.visualViewport) {
				window.visualViewport.removeEventListener('resize', syncViewportBox);
				window.visualViewport.removeEventListener('scroll', syncViewportBox);
			}
			backdrop.remove();
			if (state.previousFocus && typeof state.previousFocus.focus === 'function') {
				try { state.previousFocus.focus({ preventScroll: true }); } catch (ignoredFocus) {}
			}
			resolvePromise(result);
		}

		function onDocPointerDown(ev) {
			if (!pathWrap.contains(ev.target)) {
				closeSuggestions();
			}
		}

		function onDocKeyDown(ev) {
			if (ev.key !== 'Escape') return;
			ev.preventDefault();
			ev.stopPropagation();
			if (state.suggOpen) {
				closeSuggestions();
				return;
			}
			if (state.newFolderOpen) {
				setNewFolderOpen(false);
				return;
			}
			if (state.filterOpen) {
				setFilterOpen(false);
				return;
			}
			cleanupAndResolve(null);
		}

		backdrop.addEventListener('click', function (ev) {
			if (ev.target === backdrop) cleanupAndResolve(null);
		});
		closeBtn.addEventListener('click', function () { cleanupAndResolve(null); });
		cancelBtn.addEventListener('click', function () { cleanupAndResolve(null); });
		confirmBtn.addEventListener('click', function () {
			if (!state.currentPath) return;
			saveRecent(state.currentPath, state.platform);
			cleanupAndResolve(state.currentPath);
		});

		pathInput.addEventListener('input', function () {
			updateClearButton();
			window.clearTimeout(state.suggTimer);
			state.suggTimer = window.setTimeout(requestSuggestions, 180);
		});
		pathInput.addEventListener('keydown', function (ev) {
			if (state.suggOpen && state.suggItems.length > 0) {
				if (ev.key === 'ArrowDown') {
					ev.preventDefault();
					state.suggIndex = (state.suggIndex + 1) % state.suggItems.length;
					renderSuggestions();
					return;
				}
				if (ev.key === 'ArrowUp') {
					ev.preventDefault();
					state.suggIndex = (state.suggIndex - 1 + state.suggItems.length) % state.suggItems.length;
					renderSuggestions();
					return;
				}
				if (ev.key === 'Enter' && state.suggIndex >= 0 && state.suggItems[state.suggIndex]) {
					ev.preventDefault();
					var chosen = state.suggItems[state.suggIndex].path;
					closeSuggestions();
					navigate(chosen);
					return;
				}
			}
			if (ev.key === 'Enter') {
				ev.preventDefault();
				closeSuggestions();
				navigate(pathInput.value);
			}
		});
		clearPathBtn.addEventListener('click', function () {
			pathInput.value = '';
			updateClearButton();
			closeSuggestions();
			pathInput.focus({ preventScroll: true });
		});
		goBtn.addEventListener('click', function () {
			closeSuggestions();
			navigate(pathInput.value);
		});

		upBtn.addEventListener('click', function () {
			if (state.parentPath) navigate(state.parentPath);
		});
		newFolderBtn.addEventListener('click', function () {
			setNewFolderOpen(!state.newFolderOpen);
		});
		nfCreateBtn.addEventListener('click', submitNewFolder);
		nfCancelBtn.addEventListener('click', function () {
			setNewFolderOpen(false);
		});
		nfInput.addEventListener('keydown', function (ev) {
			if (ev.key === 'Enter') {
				ev.preventDefault();
				submitNewFolder();
			}
		});
		filterBtn.addEventListener('click', function () {
			setFilterOpen(!state.filterOpen);
		});
		flInput.addEventListener('input', function () {
			state.filterText = flInput.value;
			renderList();
		});
		flClearBtn.addEventListener('click', function () {
			setFilterOpen(false);
		});
		hiddenBtn.addEventListener('click', function () {
			state.showHidden = !state.showHidden;
			syncToolbarState();
			renderList();
		});
		refreshBtn.addEventListener('click', function () {
			if (state.currentPath) navigate(state.currentPath, true);
		});

		document.addEventListener('keydown', onDocKeyDown, true);
		document.addEventListener('pointerdown', onDocPointerDown, true);
		window.addEventListener('resize', syncViewportBox);
		if (window.visualViewport) {
			window.visualViewport.addEventListener('resize', syncViewportBox);
			window.visualViewport.addEventListener('scroll', syncViewportBox);
		}

		activeSession = {
			promise: promise,
			close: cleanupAndResolve,
		};

		navigate(undefined);
		return promise;
	}

	window.__dshRemoteDirPicker = {
		pick: pick,
		closeIfOpen: function () { return closeActive(null); },
		isOpen: function () { return activeSession !== null; },
	};
})();
