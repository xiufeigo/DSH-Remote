/*
 * DSH-Remote Chrome-less Plugin Island bridge.
 * Injected synchronously in place of /__dsh_remote__/mobile.js inside NativePluginWebIsland.
 * Keeps mobile-web hook completely disabled, captures the live Cordis root context via
 * window.__ModuleLoader__, isolates the requested plugin panel / right-sidebar tab /
 * plugin detail action, bridges navigation back to Kotlin Native, and harvests live SVG/labels.
 */
(function dshrPluginIslandBoot() {
  'use strict';

  if (window.__dshrPluginIslandBooted) {
    if (typeof window.__dshrConfigureIsland === 'function' && window.__DSHR_ISLAND_TARGET__) {
      window.__dshrConfigureIsland(window.__DSHR_ISLAND_TARGET__);
    }
    return;
  }
  window.__dshrPluginIslandBooted = true;

  // 1. Suppress mobile-web.js completely regardless of viewport width.
  window.__dshRemoteMobileInstalled = true;
  window.__DSHR_MOBILE__ = { device: 'tablet', chrome: false };

  // 2. Unregister any stale ServiceWorker on this origin so embedded WebView never hits SW stalls.
  try {
    if (navigator.serviceWorker && typeof navigator.serviceWorker.getRegistrations === 'function') {
      navigator.serviceWorker.getRegistrations().then(function (regs) {
        regs.forEach(function (reg) {
          try { reg.unregister(); } catch (_ignored) {}
        });
      }).catch(function () {});
    }
  } catch (_ignored) {}

  var TARGET = window.__DSHR_ISLAND_TARGET__ || { mode: 'main' };
  var STYLE_ID = 'dshr-plugin-island-style';
  var READY_NOTIFIED = false;
  var PANEL_ACTIVATED = false;
  var PANEL_WATCH_INSTALLED = false;
  var CONFIG_CLICKED = false;
  var HARVEST_TIMER = null;
  var LAST_HARVEST_JSON = '';
  var SAFETY_TIMER = null;
  var MOUNT_FALLBACK_TIMER = null;
  var LOOP_TIMER = null;
  var EXTRA_TIMERS = [];
  var DISPOSED = false;
  var TARGET_KEY = '';
  var THEME_OBSERVER = null;
  var OBSERVED_ROOT = null;
  var OBSERVED_BODY = null;
  var DOM_READY_LISTENER = null;
  var THEME_APPLYING = false;

  function scheduleExtra(fn, ms) {
    if (DISPOSED) return null;
    var id = setTimeout(function () {
      var idx = EXTRA_TIMERS.indexOf(id);
      if (idx >= 0) EXTRA_TIMERS.splice(idx, 1);
      if (!DISPOSED) fn();
    }, ms);
    EXTRA_TIMERS.push(id);
    return id;
  }

  function cancelPanelTimers() {
    EXTRA_TIMERS.forEach(function (id) { clearTimeout(id); });
    EXTRA_TIMERS = [];
  }

  function bridge() {
    return window.DshrPluginBridge || null;
  }

  function notifyReady() {
    if (READY_NOTIFIED || DISPOSED) return;
    READY_NOTIFIED = true;
    if (SAFETY_TIMER) {
      clearTimeout(SAFETY_TIMER);
      SAFETY_TIMER = null;
    }
    if (MOUNT_FALLBACK_TIMER) {
      clearTimeout(MOUNT_FALLBACK_TIMER);
      MOUNT_FALLBACK_TIMER = null;
    }
    var root = document.getElementById('root');
    if (root) root.style.opacity = '1';
    try {
      var b = bridge();
      if (b && typeof b.onIslandReady === 'function') b.onIslandReady();
    } catch (_ignored) {}
  }

  function cssForTarget(t) {
    var mode = (t && t.mode) || 'main';
    var base = [
      'html, body, #root { margin: 0 !important; padding: 0 !important; height: 100% !important; width: 100% !important; overflow: hidden !important; background: var(--dsw-alias-bg-base, #ffffff) !important; }',
      '/* Keep shell overlays (modals, popovers, file dialogs) interactive above hidden chrome */',
      '[data-shell-overlay] { pointer-events: none !important; z-index: 40 !important; }',
      '[data-shell-overlay] > * { pointer-events: auto !important; }',
      '/* Hide outer chrome, drawer mask, leading controls, resize handles, and floating whale */',
      '[data-sidebar-mask], [data-shell-leading], [data-side="sidebar"], [data-side="rightbar"], .dshr-fab, #dshr-fab, #dshr-mobile-whale { display: none !important; }',
      '#root div:has(> [data-rightbar-col]) { display: block !important; position: fixed !important; inset: 0 !important; width: 100% !important; height: 100% !important; overflow: hidden !important; transition: none !important; }',
      '#root div:has(> [data-rightbar-col]) > div:has(+ div + [data-rightbar-col]) { display: none !important; width: 0 !important; height: 0 !important; overflow: hidden !important; }',
    ];
    if (mode === 'right-tab') {
      base.push(
        '#root div:has(> [data-rightbar-col]) > div:has(+ [data-rightbar-col]) { display: none !important; width: 0 !important; height: 0 !important; overflow: hidden !important; }',
        '[data-rightbar-col] { display: block !important; position: absolute !important; inset: 0 !important; width: 100% !important; height: 100% !important; overflow: hidden !important; }',
        '[data-rightbar-col] [data-sidebar-right-panel] { position: absolute !important; inset: 0 !important; width: 100% !important; max-width: 100% !important; transform: none !important; transition: none !important; border-left: 0 !important; }',
        '[data-rightbar-col] [role="tablist"], [data-rightbar-col] [data-sidebar-right-mode], [data-rightbar-col] [data-sidebar-right-toggle] { display: none !important; }'
      );
    } else {
      base.push(
        '[data-rightbar-col] { display: none !important; width: 0 !important; height: 0 !important; overflow: hidden !important; }',
        '#root div:has(> [data-rightbar-col]) > div:has(+ [data-rightbar-col]) { display: flex !important; flex-direction: column !important; position: absolute !important; inset: 0 !important; width: 100% !important; height: 100% !important; min-width: 0 !important; overflow: auto !important; }'
      );
    }
    return base.join('\n');
  }

  function targetKeyOf(t) {
    if (!t) return '';
    return JSON.stringify([
      t.mode || 'main',
      t.panelId || '',
      t.packageName || '',
      t.label || '',
      t.sessionId || '',
      t.tabKindId || '',
      t.displayName || '',
      t.actionId || '',
      t.slotKind || '',
    ]);
  }

  function parseConfig(rawConfig) {
    try {
      var parsed = typeof rawConfig === 'string' ? JSON.parse(rawConfig) : rawConfig;
      if (parsed && typeof parsed === 'object') return parsed;
    } catch (_ignored) {}
    return null;
  }

  function applyThemeHints(t) {
    if (!t || THEME_APPLYING) return;
    THEME_APPLYING = true;
    try {
      if (typeof t.dark === 'boolean') {
        var scheme = t.dark ? 'dark' : 'light';
        var root = document.documentElement;
        if (root) {
          if (root.style && root.style.colorScheme !== scheme) {
            root.style.colorScheme = scheme;
          }
          if (typeof root.getAttribute === 'function' && root.getAttribute('data-ds-theme-source') !== scheme) {
            root.setAttribute('data-ds-theme-source', scheme);
          }
        }
        var body = document.body;
        if (body) {
          var hasDark = typeof body.hasAttribute === 'function'
            ? body.hasAttribute('data-ds-dark-theme')
            : (typeof body.getAttribute === 'function' && body.getAttribute('data-ds-dark-theme') !== null);
          if (t.dark && !hasDark) body.setAttribute('data-ds-dark-theme', '');
          else if (!t.dark && hasDark) body.removeAttribute('data-ds-dark-theme');
        }
      }
      if (typeof t.fontSize === 'number' && isFinite(t.fontSize) && document.body && document.body.style) {
        var expected = String(t.fontSize) + 'px';
        var style = document.body.style;
        var current = typeof style.getPropertyValue === 'function'
          ? style.getPropertyValue('--dsh-content-font-size')
          : '';
        if (String(current || '').trim() !== expected) {
          style.setProperty('--dsh-content-font-size', expected);
        }
      }
    } finally {
      THEME_APPLYING = false;
    }
  }

  function onThemeMutations() {
    if (DISPOSED) return;
    ensureThemeObserver();
    applyThemeHints(TARGET);
  }

  function ensureThemeObserver() {
    if (DISPOSED || typeof MutationObserver === 'undefined') return;
    if (!THEME_OBSERVER) {
      THEME_OBSERVER = new MutationObserver(onThemeMutations);
    }
    var root = document.documentElement;
    if (root && root !== OBSERVED_ROOT) {
      try {
        THEME_OBSERVER.observe(root, {
          attributes: true,
          attributeFilter: ['style', 'data-ds-theme-source'],
          childList: true,
        });
        OBSERVED_ROOT = root;
      } catch (_ignored) {}
    }
    var body = document.body;
    if (body && body !== OBSERVED_BODY) {
      try {
        THEME_OBSERVER.observe(body, {
          attributes: true,
          attributeFilter: ['style', 'data-ds-dark-theme'],
        });
        OBSERVED_BODY = body;
      } catch (_ignored) {}
    }
  }

  function installStyle(t) {
    if (DISPOSED) return;
    ensureThemeObserver();
    var head = document.head || document.documentElement;
    if (head) {
      var el = document.getElementById(STYLE_ID);
      if (!el) {
        el = document.createElement('style');
        el.id = STYLE_ID;
        el.setAttribute('data-dshr-island', '1');
        head.appendChild(el);
      }
      var css = cssForTarget(t);
      if (el.textContent !== css) el.textContent = css;
    }
    applyThemeHints(t);
    var root = document.getElementById('root');
    if (root && !READY_NOTIFIED) {
      root.style.opacity = '0';
      root.style.transition = 'opacity 140ms ease';
    }
  }

  function applyAppearance(parsed) {
    if (!parsed || DISPOSED) return;
    if (typeof parsed.dark === 'boolean') TARGET.dark = parsed.dark;
    if (typeof parsed.fontSize === 'number' && isFinite(parsed.fontSize)) TARGET.fontSize = parsed.fontSize;
    window.__DSHR_ISLAND_TARGET__ = TARGET;
    ensureThemeObserver();
    applyThemeHints(TARGET);
  }

  function seedSessionIfNeeded(t) {
    if (t && typeof t.sessionId === 'string' && t.sessionId.length > 0) {
      try {
        localStorage.setItem('dsh.sessions.current', JSON.stringify({ sessionId: t.sessionId }));
      } catch (_ignored) {}
    }
  }

  // 3. Deterministic zero-mutation Cordis root context capture via __ModuleLoader__.create -> entries.start.
  function hookModuleLoader(loader) {
    if (!loader || typeof loader !== 'object' || loader.__dshrIslandHooked) return;
    loader.__dshrIslandHooked = true;
    var origCreate = loader.create;
    if (typeof origCreate === 'function') {
      loader.create = function () {
        var sys = origCreate.apply(this, arguments);
        try {
          if (sys && sys.entries && typeof sys.entries.start === 'function' && !sys.entries.__dshrStartHooked) {
            sys.entries.__dshrStartHooked = true;
            var origStart = sys.entries.start;
            sys.entries.start = function (cordisLoader) {
              try {
                if (cordisLoader && cordisLoader.ctx) {
                  window.__dshrCordisCtx = cordisLoader.ctx;
                }
              } catch (_ignored) {}
              return origStart.apply(this, arguments);
            };
          }
        } catch (_ignored) {}
        return sys;
      };
    }
  }

  var loaderDesc = Object.getOwnPropertyDescriptor(window, '__ModuleLoader__');
  if (!loaderDesc || loaderDesc.configurable) {
    var currentLoader = window.__ModuleLoader__;
    if (currentLoader) hookModuleLoader(currentLoader);
    try {
      Object.defineProperty(window, '__ModuleLoader__', {
        configurable: true,
        enumerable: true,
        get: function () { return currentLoader; },
        set: function (val) {
          currentLoader = val;
          hookModuleLoader(val);
        },
      });
    } catch (_ignored) {
      if (currentLoader) hookModuleLoader(currentLoader);
    }
  } else if (window.__ModuleLoader__) {
    hookModuleLoader(window.__ModuleLoader__);
  }

  function getCtx() {
    if (window.__dshrCordisCtx) return window.__dshrCordisCtx;
    return null;
  }

  function getSlots(ctx) {
    if (!ctx) return null;
    try {
      return ctx.slots || (typeof ctx.get === 'function' ? ctx.get('slots') : null) || null;
    } catch (_ignored) {
      return null;
    }
  }

  function safeEntries(slots, slotName) {
    try {
      if (!slots || typeof slots.entriesOfSlot !== 'function') return [];
      var list = slots.entriesOfSlot(slotName);
      return Array.isArray(list) ? list : [];
    } catch (_ignored) {
      return [];
    }
  }

  function resolveLabel(label, fallback) {
    try {
      if (typeof label === 'function') {
        var v = label();
        if (typeof v === 'string' && v.trim()) return v.trim().slice(0, 80);
      } else if (typeof label === 'string' && label.trim()) {
        return label.trim().slice(0, 80);
      }
    } catch (_ignored) {}
    return fallback;
  }

  function isExcludedId(id) {
    if (!id || typeof id !== 'string') return true;
    if (id.indexOf('@deepseek-ai/') === 0) return true;
    return id === 'plugins' || id === 'plugin-manager' || id === 'automations' || id === 'schedules' || id === 'schedule' || id === 'dsh-remote' || id === 'dsh-remote-plugin' || id === 'dsh-meter';
  }

  function harvestCatalog() {
    if (DISPOSED) return;
    var ctx = getCtx();
    var slots = getSlots(ctx);
    if (!ctx || !slots) return;
    try {
      var bootRev = String((window.__DSH_BOOT__ && window.__DSH_BOOT__.rev) || '').slice(0, 128);
      var sidebarPanels = [];
      safeEntries(slots, 'sidebar.panellist').forEach(function (entry) {
        var opt = (entry && entry.options) || {};
        var panelId = typeof opt.id === 'string' ? opt.id.trim() : '';
        if (isExcludedId(panelId)) return;
        var label = resolveLabel(opt.label, panelId);
        var order = typeof opt.order === 'number' && isFinite(opt.order) ? Math.trunc(opt.order) : 50;
        var svgMarkup;
        try {
          var escaped = (window.CSS && typeof CSS.escape === 'function') ? CSS.escape(label) : label.replace(/"/g, '\\"');
          var svg = document.querySelector('nav button[aria-label="' + escaped + '"] svg');
          if (svg && typeof svg.outerHTML === 'string' && svg.outerHTML.length <= 8192 && svg.outerHTML.indexOf('<use ') === -1) {
            svgMarkup = svg.outerHTML;
          }
        } catch (_ignored) {}
        var row = { panelId: panelId, packageName: panelId, label: label, order: order };
        if (svgMarkup) row.svgMarkup = svgMarkup;
        sidebarPanels.push(row);
      });
      sidebarPanels.sort(function (a, b) { return a.order - b.order; });

      var rightTabs = [];
      try {
        var reg = typeof ctx.get === 'function' ? ctx.get('sidebarRightTabs') : null;
        var entries = reg && typeof reg.entries === 'function' ? reg.entries() : [];
        if (Array.isArray(entries)) {
          entries.forEach(function (item) {
            if (!item || item.priority !== 'extension') return;
            var id = typeof item.id === 'string' ? item.id.trim() : '';
            if (isExcludedId(id)) return;
            rightTabs.push({ tabKindId: id, packageName: id, title: resolveLabel(item.title, id) });
          });
        }
      } catch (_ignored) {}

      var detailActions = [];
      ['plugins.detail.actions', 'plugins.bundle.config'].forEach(function (slotKind) {
        safeEntries(slots, slotKind).forEach(function (entry) {
          var opt = (entry && entry.options) || {};
          var key = typeof opt.key === 'string' ? opt.key.trim() : '';
          var id = typeof opt.id === 'string' ? opt.id.trim() : key;
          var pkg = key || id;
          if (isExcludedId(pkg) || !id) return;
          detailActions.push({ actionId: id, packageName: pkg, label: resolveLabel(opt.label, '配置'), slotKind: slotKind });
        });
      });

      var json = JSON.stringify({
        bootRev: bootRev,
        sidebarPanels: sidebarPanels,
        rightTabs: rightTabs,
        detailActions: detailActions,
        toolViews: [],
      });
      if (json !== LAST_HARVEST_JSON && (sidebarPanels.length > 0 || rightTabs.length > 0 || detailActions.length > 0)) {
        LAST_HARVEST_JSON = json;
        var b = bridge();
        if (b && typeof b.onCatalogSnapshot === 'function') b.onCatalogSnapshot(json);
      }
    } catch (_ignored) {}
  }

  function scheduleHarvest() {
    if (HARVEST_TIMER) clearTimeout(HARVEST_TIMER);
    HARVEST_TIMER = setTimeout(harvestCatalog, 450);
  }

  function currentSessionKey(ctx) {
    try {
      var uiSession = ctx && typeof ctx.get === 'function' ? ctx.get('uiSession') : null;
      var k = uiSession && uiSession.adapter && uiSession.adapter.current && uiSession.adapter.current.getSnapshot
        ? uiSession.adapter.current.getSnapshot().key
        : '';
      if (typeof k === 'string' && k.length > 0) return k;
    } catch (_ignored) {}
    try {
      var raw = localStorage.getItem('dsh.sessions.current');
      if (raw) {
        var parsed = JSON.parse(raw);
        if (parsed && typeof parsed.sessionId === 'string') return parsed.sessionId;
      }
    } catch (_ignored) {}
    return '';
  }

  function installReturnToSessionWatcher(ctx) {
    if (PANEL_WATCH_INSTALLED) return;
    PANEL_WATCH_INSTALLED = true;
    var lastPanel = TARGET.panelId || null;
    try {
      var uiSession = typeof ctx.get === 'function' ? ctx.get('uiSession') : null;
      var lastSession = currentSessionKey(ctx);
      if (uiSession && uiSession.adapter && uiSession.adapter.current && typeof uiSession.adapter.current.subscribe === 'function') {
        uiSession.adapter.current.subscribe(function () {
          var nextKey = currentSessionKey(ctx);
          if (PANEL_ACTIVATED && nextKey && nextKey !== lastSession) {
            lastSession = nextKey;
          }
        });
      }
    } catch (_ignored) {}
    var layout = typeof ctx.get === 'function' ? ctx.get('layout') : null;
    if (layout && typeof layout.selectPanel === 'function' && !layout.__dshrWatchWrapped) {
      layout.__dshrWatchWrapped = true;
      var origSelect = layout.selectPanel.bind(layout);
      layout.selectPanel = function (panelId) {
        var res = origSelect(panelId);
        if (TARGET.mode === 'main' && PANEL_ACTIVATED && lastPanel === TARGET.panelId && (panelId === null || panelId === undefined)) {
          var b = bridge();
          if (b && typeof b.onNavigateToSession === 'function') {
            b.onNavigateToSession(currentSessionKey(ctx));
          }
          return res;
        }
        lastPanel = panelId;
        return res;
      };
    }
  }

  function clearInert(layout) {
    try {
      var frame = document.querySelector('#root div:has(> [data-rightbar-col])');
      if (frame) {
        var nodes = frame.querySelectorAll('[inert]');
        for (var i = 0; i < nodes.length; i++) {
          nodes[i].removeAttribute('inert');
        }
      }
      if (layout) {
        if (typeof layout.collapseSidebar === 'function') layout.collapseSidebar();
        else if (layout.narrowExpanded && typeof layout.toggleSidebar === 'function') layout.toggleSidebar();
      }
    } catch (_ignored) {}
  }

  function tryActivateTarget() {
    if (DISPOSED) return true;
    var root = document.getElementById('root');
    if (root && root.childElementCount > 0 && !READY_NOTIFIED && !MOUNT_FALLBACK_TIMER) {
      MOUNT_FALLBACK_TIMER = setTimeout(notifyReady, 5000);
    }
    var ctx = getCtx();
    var slots = getSlots(ctx);
    var layout = ctx && typeof ctx.get === 'function' ? ctx.get('layout') : null;
    clearInert(layout);
    var mode = TARGET.mode || 'main';
    if (mode !== 'main' && (!ctx || !slots || !layout)) return false;

    if (mode === 'main') {
      var panelId = TARGET.panelId;
      if (!panelId) {
        notifyReady();
        return true;
      }
      if (ctx && slots && layout) {
        var hasPanel = safeEntries(slots, 'main').some(function (e) {
          return e && e.options && e.options.key === panelId;
        });
        if (hasPanel) {
          try {
            installReturnToSessionWatcher(ctx);
            if (TARGET.sessionId) seedSessionIfNeeded(TARGET);
            layout.selectPanel(panelId);
            clearInert(layout);
            PANEL_ACTIVATED = true;
            scheduleHarvest();
            scheduleExtra(notifyReady, 80);
            return true;
          } catch (_ignored) {}
        }
      }
      if (TARGET.label) {
        var navBtns = document.querySelectorAll('nav button[aria-label]');
        for (var k = 0; k < navBtns.length; k++) {
          if (navBtns[k].getAttribute('aria-label') === TARGET.label) {
            if (TARGET.sessionId) seedSessionIfNeeded(TARGET);
            navBtns[k].click();
            clearInert(layout);
            PANEL_ACTIVATED = true;
            scheduleHarvest();
            scheduleExtra(notifyReady, 80);
            return true;
          }
        }
      }
      return false;
    }

    if (mode === 'right-tab') {
      var tabKindId = TARGET.tabKindId;
      var sr = typeof ctx.get === 'function' ? ctx.get('sidebarRight') : null;
      if (!tabKindId || !sr || typeof sr.openTab !== 'function') return false;
      try {
        if (TARGET.sessionId) {
          seedSessionIfNeeded(TARGET);
          var uiSession = typeof ctx.get === 'function' ? ctx.get('uiSession') : null;
          if (currentSessionKey(ctx) !== TARGET.sessionId && uiSession) {
            if (typeof uiSession.select === 'function') uiSession.select(TARGET.sessionId);
            else if (typeof uiSession.setCurrent === 'function') uiSession.setCurrent(TARGET.sessionId);
            else if (uiSession.adapter && typeof uiSession.adapter.select === 'function') uiSession.adapter.select(TARGET.sessionId);
          }
        }
        var mounted = sr.mounted && typeof sr.mounted.getSnapshot === 'function' ? sr.mounted.getSnapshot() : null;
        if (!mounted) return false;
        layout.selectPanel(null);
        sr.openTab(tabKindId);
        if (typeof sr.enterFullscreen === 'function') sr.enterFullscreen();
        else if (typeof layout.openRightbar === 'function') layout.openRightbar(true, true);
        clearInert(layout);
        PANEL_ACTIVATED = true;
        scheduleHarvest();
        scheduleExtra(notifyReady, 160);
        return true;
      } catch (_ignored) {
        return false;
      }
    }

    if (mode === 'plugin-config') {
      try {
        layout.selectPanel('plugins');
        PANEL_ACTIVATED = true;
        if (!CONFIG_CLICKED) {
          var needles = [TARGET.displayName, TARGET.packageName].filter(Boolean);
          var clickedPlugin = false;
          var btns = document.querySelectorAll('button, [role="button"], li');
          for (var i = 0; i < btns.length; i++) {
            var txt = (btns[i].textContent || '').trim();
            if (txt && needles.some(function (n) { return txt.indexOf(n) !== -1; })) {
              btns[i].click();
              clickedPlugin = true;
              break;
            }
          }
          if (clickedPlugin) {
            CONFIG_CLICKED = true;
            if (TARGET.slotKind === 'plugins.detail.actions') {
              scheduleExtra(function () {
                var allBtns = document.querySelectorAll('button');
                for (var j = 0; j < allBtns.length; j++) {
                  var label = (allBtns[j].textContent || '').trim();
                  if (label === '配置' || label === 'Configure' || (TARGET.actionId && label.indexOf(TARGET.actionId) !== -1)) {
                    allBtns[j].click();
                    break;
                  }
                }
                notifyReady();
              }, 260);
            } else {
              scheduleExtra(notifyReady, 180);
            }
            scheduleHarvest();
            return true;
          }
        }
        return false;
      } catch (_ignored) {
        return false;
      }
    }

    notifyReady();
    return true;
  }

  function startActivationLoop() {
    if (DISPOSED) return;
    if (LOOP_TIMER) clearInterval(LOOP_TIMER);
    var attempts = 0;
    LOOP_TIMER = setInterval(function () {
      attempts += 1;
      if (tryActivateTarget() || attempts >= 600) {
        clearInterval(LOOP_TIMER);
        LOOP_TIMER = null;
        if (attempts >= 600) {
          scheduleHarvest();
          notifyReady();
        }
      }
    }, 100);
  }

  function onDomReady() {
    if (DOM_READY_LISTENER) {
      try { document.removeEventListener('DOMContentLoaded', DOM_READY_LISTENER); } catch (_ignored) {}
      DOM_READY_LISTENER = null;
    }
    if (DISPOSED) return;
    installStyle(TARGET);
  }

  window.__dshrApplyIslandAppearance = function (rawConfig) {
    if (DISPOSED) return;
    var parsed = parseConfig(rawConfig);
    if (!parsed) return;
    if (TARGET_KEY && targetKeyOf(parsed) !== TARGET_KEY) {
      window.__dshrConfigureIsland(parsed);
      return;
    }
    applyAppearance(parsed);
  };

  window.__dshrConfigureIsland = function (rawConfig) {
    if (DISPOSED) return;
    var parsed = parseConfig(rawConfig);
    if (!parsed) return;
    var nextKey = targetKeyOf(parsed);
    if (nextKey === TARGET_KEY) {
      applyAppearance(parsed);
      return;
    }
    cancelPanelTimers();
    TARGET = parsed;
    window.__DSHR_ISLAND_TARGET__ = parsed;
    TARGET_KEY = nextKey;
    PANEL_ACTIVATED = false;
    CONFIG_CLICKED = false;
    READY_NOTIFIED = false;
    if (MOUNT_FALLBACK_TIMER) {
      clearTimeout(MOUNT_FALLBACK_TIMER);
      MOUNT_FALLBACK_TIMER = null;
    }
    if (SAFETY_TIMER) clearTimeout(SAFETY_TIMER);
    SAFETY_TIMER = setTimeout(notifyReady, 45000);
    seedSessionIfNeeded(TARGET);
    installStyle(TARGET);
    startActivationLoop();
  };

  window.__dshrDisposeIsland = function () {
    if (DISPOSED) return;
    DISPOSED = true;
    if (HARVEST_TIMER) {
      clearTimeout(HARVEST_TIMER);
      HARVEST_TIMER = null;
    }
    if (SAFETY_TIMER) {
      clearTimeout(SAFETY_TIMER);
      SAFETY_TIMER = null;
    }
    if (MOUNT_FALLBACK_TIMER) {
      clearTimeout(MOUNT_FALLBACK_TIMER);
      MOUNT_FALLBACK_TIMER = null;
    }
    if (LOOP_TIMER) {
      clearInterval(LOOP_TIMER);
      LOOP_TIMER = null;
    }
    cancelPanelTimers();
    if (THEME_OBSERVER) {
      try { THEME_OBSERVER.disconnect(); } catch (_ignored) {}
      THEME_OBSERVER = null;
    }
    OBSERVED_ROOT = null;
    OBSERVED_BODY = null;
    if (DOM_READY_LISTENER) {
      try { document.removeEventListener('DOMContentLoaded', DOM_READY_LISTENER); } catch (_ignored) {}
      DOM_READY_LISTENER = null;
    }
  };

  TARGET_KEY = targetKeyOf(TARGET);
  seedSessionIfNeeded(TARGET);
  installStyle(TARGET);
  if (document.readyState === 'loading') {
    DOM_READY_LISTENER = onDomReady;
    document.addEventListener('DOMContentLoaded', DOM_READY_LISTENER, { once: true });
  }
  SAFETY_TIMER = setTimeout(notifyReady, 45000);
  startActivationLoop();
})();
