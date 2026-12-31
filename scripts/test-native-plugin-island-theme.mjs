// Behavior tests for NativePluginWebIsland's embedded plugin theme bridge.
// Self-contained: uses only repo files, node:test, node:vm and a small fake DOM.
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'
import { createContext, runInContext } from 'node:vm'

const here = dirname(fileURLToPath(import.meta.url))
const root = join(here, '..')
const bridgePath = join(root, 'android/app/src/main/res/raw/dshr_plugin_island.js')
const islandKotlinPath = join(root, 'android/app/src/main/kotlin/com/xiufeigo/dshremote/nativeui/NativePluginWebIsland.kt')
const themeKotlinPath = join(root, 'android/app/src/main/kotlin/com/xiufeigo/dshremote/nativeui/NativePluginIslandTheme.kt')
const lightThemeXmlPath = join(root, 'android/app/src/main/res/values/plugin_island_theme.xml')
const bridgeSource = readFileSync(bridgePath, 'utf8')

function createStats() {
	return {
		styleSetCalls: 0,
		styleRemoveCalls: 0,
		attrSetCalls: 0,
		attrRemoveCalls: 0,
	}
}

function createMutationHub() {
	const observers = new Set()
	const queue = []
	let callbackCount = 0

	function notify(target, type, attributeName) {
		for (const obs of observers) {
			if (!obs.active) continue
			for (const record of obs.targets) {
				if (record.target !== target) continue
				if (type === 'attributes') {
					if (!record.options.attributes) continue
					if (record.options.attributeFilter && !record.options.attributeFilter.includes(attributeName)) continue
				} else if (type === 'childList') {
					if (!record.options.childList) continue
				} else {
					continue
				}
				if (!queue.includes(obs)) queue.push(obs)
				break
			}
		}
	}

	function flushSync(maxCallbacks = 200) {
		let ran = 0
		while (queue.length > 0) {
			if (++ran > maxCallbacks) throw new Error('MutationObserver callback loop detected')
			const obs = queue.shift()
			callbackCount += 1
			obs.callback([], obs)
		}
		return ran
	}

	class FakeMutationObserver {
		constructor(callback) {
			this.callback = callback
			this.targets = []
			this.active = true
			observers.add(this)
		}

		observe(target, options) {
			this.targets = this.targets.filter(entry => entry.target !== target)
			this.targets.push({ target, options: { ...options } })
			this.active = true
		}

		disconnect() {
			this.active = false
			this.targets = []
			observers.delete(this)
		}
	}

	return {
		MutationObserver: FakeMutationObserver,
		notify,
		flushSync,
		get observerCount() { return observers.size },
		get callbackCount() { return callbackCount },
	}
}

function createFakeDocument(hub, stats, options = {}) {
	const doc = {}
	let body = null
	const listeners = new Map()

	function makeStyle(owner) {
		const props = Object.create(null)
		let colorScheme = ''
		const style = {
			get colorScheme() { return colorScheme },
			set colorScheme(value) {
				stats.styleSetCalls += 1
				const next = String(value)
				if (colorScheme === next) return
				colorScheme = next
				hub.notify(owner, 'attributes', 'style')
			},
			setProperty(name, value) {
				stats.styleSetCalls += 1
				const key = String(name)
				const next = String(value)
				if (props[key] === next) return
				props[key] = next
				hub.notify(owner, 'attributes', 'style')
			},
			getPropertyValue(name) {
				const key = String(name)
				return Object.prototype.hasOwnProperty.call(props, key) ? props[key] : ''
			},
			removeProperty(name) {
				stats.styleRemoveCalls += 1
				const key = String(name)
				if (!Object.prototype.hasOwnProperty.call(props, key)) return ''
				const old = props[key]
				delete props[key]
				hub.notify(owner, 'attributes', 'style')
				return old
			},
		}
		Object.defineProperty(style, 'opacity', {
			get() { return props.opacity || '' },
			set(value) { props.opacity = String(value) },
		})
		Object.defineProperty(style, 'transition', {
			get() { return props.transition || '' },
			set(value) { props.transition = String(value) },
		})
		return style
	}

	function createElement(tag) {
		const attrs = new Map()
		const el = {
			tagName: String(tag).toUpperCase(),
			nodeName: String(tag).toUpperCase(),
			id: '',
			textContent: '',
			value: '',
			focused: false,
			clickCount: 0,
			children: [],
			childElementCount: 0,
			parentNode: null,
			isConnected: false,
			click() { this.clickCount += 1 },
			focus() { this.focused = true },
		}
		el.style = makeStyle(el)
		el.setAttribute = (name, value) => {
			stats.attrSetCalls += 1
			const key = String(name)
			const next = String(value)
			if (attrs.get(key) === next) return
			attrs.set(key, next)
			hub.notify(el, 'attributes', key)
		}
		el.getAttribute = (name) => {
			const key = String(name)
			return attrs.has(key) ? attrs.get(key) : null
		}
		el.hasAttribute = (name) => attrs.has(String(name))
		el.removeAttribute = (name) => {
			stats.attrRemoveCalls += 1
			const key = String(name)
			if (!attrs.has(key)) return
			attrs.delete(key)
			hub.notify(el, 'attributes', key)
		}
		el.appendChild = (child) => {
			if (child.parentNode) {
				const index = child.parentNode.children.indexOf(child)
				if (index >= 0) child.parentNode.children.splice(index, 1)
				child.parentNode.childElementCount = child.parentNode.children.length
			}
			el.children.push(child)
			child.parentNode = el
			child.isConnected = true
			el.childElementCount = el.children.length
			if (child.id) doc._byId.set(child.id, child)
			hub.notify(el, 'childList', null)
			return child
		}
		el.append = (child) => el.appendChild(child)
		el.remove = () => {
			if (!el.parentNode) return
			const parent = el.parentNode
			const index = parent.children.indexOf(el)
			if (index >= 0) parent.children.splice(index, 1)
			parent.childElementCount = parent.children.length
			el.parentNode = null
			el.isConnected = false
			hub.notify(parent, 'childList', null)
		}
		el.querySelector = () => null
		el.querySelectorAll = () => []
		return el
	}

	const rootEl = createElement('html')
	const headEl = createElement('head')
	rootEl.appendChild(headEl)

	doc._byId = new Map()
	doc._byId.set('root', rootEl)
	doc.documentElement = rootEl
	doc.head = headEl
	doc.readyState = options.readyState || 'complete'
	doc.createElement = (tag) => createElement(tag)
	doc.getElementById = (id) => doc._byId.get(String(id)) || null
	doc.querySelector = () => null
	doc.querySelectorAll = () => []
	doc.addEventListener = (type, fn, opts) => {
		const list = listeners.get(type) || []
		list.push({ fn, once: Boolean(opts && opts.once) })
		listeners.set(type, list)
	}
	doc.removeEventListener = (type, fn) => {
		const list = listeners.get(type) || []
		listeners.set(type, list.filter(entry => entry.fn !== fn))
	}
	doc.fireDomContentLoaded = () => {
		const list = (listeners.get('DOMContentLoaded') || []).slice()
		for (const entry of list) {
			if (entry.once) doc.removeEventListener('DOMContentLoaded', entry.fn)
			entry.fn()
		}
		return list.length
	}
	doc.listenerCount = (type) => (listeners.get(type) || []).length
	Object.defineProperty(doc, 'body', {
		configurable: true,
		get() { return body },
	})
	doc.attachBody = (nextBody) => {
		body = nextBody || createElement('body')
		rootEl.appendChild(body)
		return body
	}
	if (options.withBody !== false) doc.attachBody(createElement('body'))
	return doc
}

function createScheduler() {
	let now = 0
	let nextId = 1
	const timeouts = new Map()
	const intervals = new Map()

	function scheduleTimeout(fn, ms) {
		const id = nextId++
		timeouts.set(id, { fn, due: now + Math.max(0, Number(ms) || 0) })
		return id
	}
	function scheduleInterval(fn, ms) {
		const id = nextId++
		const every = Math.max(1, Number(ms) || 1)
		intervals.set(id, { fn, every, next: now + every })
		return id
	}
	function advance(ms) {
		const end = now + Math.max(0, Number(ms) || 0)
		let guard = 0
		while (true) {
			if (++guard > 2000) throw new Error('timer loop detected')
			let next = null
			let kind = ''
			for (const [id, timer] of timeouts) {
				if (timer.due <= end && (!next || timer.due < next.due)) {
					next = { id, due: timer.due, fn: timer.fn }
					kind = 'timeout'
				}
			}
			for (const [id, timer] of intervals) {
				if (timer.next <= end && (!next || timer.next < next.due)) {
					next = { id, due: timer.next, fn: timer.fn }
					kind = 'interval'
				}
			}
			if (!next) break
			now = next.due
			if (kind === 'timeout') {
				timeouts.delete(next.id)
				next.fn()
			} else {
				const timer = intervals.get(next.id)
				if (!timer) continue
				timer.next += timer.every
				timer.fn()
			}
		}
		now = end
	}
	return {
		setTimeout: scheduleTimeout,
		clearTimeout(id) { timeouts.delete(id) },
		setInterval: scheduleInterval,
		clearInterval(id) { intervals.delete(id) },
		advance,
		pending() { return { timeouts: timeouts.size, intervals: intervals.size } },
		timeoutIds() { return [...timeouts.keys()].sort((a, b) => a - b) },
		intervalIds() { return [...intervals.keys()].sort((a, b) => a - b) },
	}
}

function createMainContext(panelIds = ['learn']) {
	const calls = { selectPanel: [], collapseSidebar: 0 }
	const layout = {
		selectPanel(panelId) { calls.selectPanel.push(panelId) },
		collapseSidebar() { calls.collapseSidebar += 1 },
		toggleSidebar() {},
		openRightbar() {},
		narrowExpanded: false,
	}
	const slots = {
		entriesOfSlot(name) {
			if (name !== 'main') return []
			return panelIds.map(key => ({ options: { key } }))
		},
	}
	const uiSession = {
		adapter: {
			current: {
				getSnapshot() { return { key: 'sess-1' } },
				subscribe() { return () => {} },
			},
		},
		select() {},
		setCurrent() {},
	}
	const ctx = {
		slots,
		get(name) {
			if (name === 'layout') return layout
			if (name === 'uiSession') return uiSession
			return null
		},
	}
	return { ctx, calls, layout, slots }
}

function createRightTabContext() {
	const calls = { selectPanel: [], openTab: [], fullscreen: 0 }
	const layout = {
		selectPanel(panelId) { calls.selectPanel.push(panelId) },
		collapseSidebar() {},
		openRightbar() {},
	}
	const sidebarRight = {
		mounted: { getSnapshot() { return {} } },
		openTab(tabKindId) { calls.openTab.push(tabKindId) },
		enterFullscreen() { calls.fullscreen += 1 },
	}
	const uiSession = {
		adapter: { current: { getSnapshot() { return { key: 'sess-1' } }, subscribe() {} } },
		select() {},
		setCurrent() {},
	}
	const ctx = {
		slots: { entriesOfSlot() { return [] } },
		get(name) {
			if (name === 'layout') return layout
			if (name === 'sidebarRight') return sidebarRight
			if (name === 'uiSession') return uiSession
			return null
		},
	}
	return { ctx, calls }
}

function createIslandEnv(options = {}) {
	const hub = createMutationHub()
	const stats = createStats()
	const doc = createFakeDocument(hub, stats, {
		readyState: options.readyState || 'complete',
		withBody: options.withBody !== false,
	})
	const scheduler = createScheduler()
	const target = {
		mode: 'main',
		panelId: 'learn',
		packageName: 'dsh-learn',
		label: '学习',
		dark: false,
		fontSize: 16,
		...(options.target || {}),
	}
	const bridgeCalls = { ready: 0, catalog: [], navigate: [] }
	const windowObject = {
		__DSHR_ISLAND_TARGET__: target,
		DshrPluginBridge: {
			onIslandReady() { bridgeCalls.ready += 1 },
			onCatalogSnapshot(json) { bridgeCalls.catalog.push(json) },
			onNavigateToSession(sessionId) { bridgeCalls.navigate.push(sessionId) },
		},
		matchMedia: options.matchMedia || (() => ({ matches: false, addEventListener() {}, removeEventListener() {} })),
		fetch: () => Promise.reject(new Error('unexpected fetch')),
	}
	if (options.ctx) windowObject.__dshrCordisCtx = options.ctx
	const storageWrites = []
	const localStorage = {
		getItem(key) { return key === 'dsh.sessions.current' ? null : null },
		setItem(key, value) { storageWrites.push({ key, value }) },
		removeItem() {},
	}
	const env = {
		window: windowObject,
		document: doc,
		navigator: {},
		localStorage,
		MutationObserver: hub.MutationObserver,
		setTimeout: scheduler.setTimeout,
		clearTimeout: scheduler.clearTimeout,
		setInterval: scheduler.setInterval,
		clearInterval: scheduler.clearInterval,
		getComputedStyle: () => ({ backgroundColor: 'rgb(255, 255, 255)' }),
		CSS: { escape: value => String(value) },
	}
	const context = createContext(env)
	const originalMatchMedia = windowObject.matchMedia
	const originalFetch = windowObject.fetch
	return {
		env,
		context,
		window: windowObject,
		doc,
		hub,
		stats,
		scheduler,
		target,
		bridgeCalls,
		storageWrites,
		originalMatchMedia,
		originalFetch,
		run() { runInContext(bridgeSource, context) },
	}
}

function expectedSnapshot(target) {
	const scheme = target.dark ? 'dark' : 'light'
	return {
		colorScheme: scheme,
		themeSource: scheme,
		darkAttr: target.dark,
		fontSize: `${target.fontSize}px`,
	}
}

function snapshot(doc) {
	return {
		colorScheme: doc.documentElement.style.colorScheme,
		themeSource: doc.documentElement.getAttribute('data-ds-theme-source'),
		darkAttr: doc.body ? doc.body.hasAttribute('data-ds-dark-theme') : null,
		fontSize: doc.body ? doc.body.style.getPropertyValue('--dsh-content-font-size') : null,
	}
}

function createWebWriter(doc, options) {
	const { scheme, preference = 'system', fontSize = 14 } = options
	return function writeWebTheme() {
		doc.documentElement.style.colorScheme = scheme
		doc.documentElement.setAttribute('data-ds-theme-source', preference === 'system' ? 'system' : scheme)
		if (!doc.body) return
		if (scheme === 'dark') doc.body.setAttribute('data-ds-dark-theme', '')
		else doc.body.removeAttribute('data-ds-dark-theme')
		doc.body.style.setProperty('--dsh-content-font-size', `${fontSize}px`)
		doc.body.style.setProperty('--dsh-code-font-size', '13px')
	}
}

function assertNativeSnapshot(doc, target) {
	assert.deepEqual(snapshot(doc), expectedSnapshot(target))
}

for (const nativeDark of [false, true]) {
	test(`A1: native ${nativeDark ? 'dark' : 'light'} palette wins over first paint and late web theme republish`, () => {
		const webScheme = nativeDark ? 'light' : 'dark'
		const env = createIslandEnv({
			target: { dark: nativeDark, fontSize: 16 },
		})
		const { doc, hub, stats, target } = env
		// Simulate web boot theme already writing the opposite palette before the bridge runs.
		doc.documentElement.style.colorScheme = webScheme
		doc.documentElement.setAttribute('data-ds-theme-source', 'system')
		if (webScheme === 'dark') doc.body.setAttribute('data-ds-dark-theme', '')
		else doc.body.removeAttribute('data-ds-dark-theme')
		doc.body.style.setProperty('--dsh-content-font-size', '14px')

		env.run()
		hub.flushSync()
		assertNativeSnapshot(doc, target)

		const beforeLateWrite = { ...stats }
		const writeWeb = createWebWriter(doc, { scheme: webScheme, preference: 'system', fontSize: 14 })
		writeWeb()
		hub.flushSync()
		assertNativeSnapshot(doc, target)
		assert.ok(stats.styleSetCalls > beforeLateWrite.styleSetCalls || stats.attrSetCalls > beforeLateWrite.attrSetCalls)

		// Once restored, an additional observer flush must not keep writing.
		const settled = { ...stats }
		hub.flushSync()
		assert.deepEqual(stats, settled)

		assert.equal(env.window.matchMedia, env.originalMatchMedia)
		assert.equal(env.window.fetch, env.originalFetch)
	})
}

test('A1: startup with web preference fixed to the opposite scheme is corrected immediately', () => {
	for (const nativeDark of [false, true]) {
		const env = createIslandEnv({ target: { dark: nativeDark, fontSize: 17 } })
		const { doc, hub, target } = env
		const webScheme = nativeDark ? 'light' : 'dark'
		doc.documentElement.style.colorScheme = webScheme
		doc.documentElement.setAttribute('data-ds-theme-source', webScheme)
		if (webScheme === 'dark') doc.body.setAttribute('data-ds-dark-theme', '')
		else doc.body.removeAttribute('data-ds-dark-theme')
		doc.body.style.setProperty('--dsh-content-font-size', '12px')
		env.run()
		assertNativeSnapshot(doc, target)
		hub.flushSync()
		assertNativeSnapshot(doc, target)
	}
})

test('A2: first injection before body creation applies hints when body appears or DOMContentLoaded fires', () => {
	const env = createIslandEnv({
		readyState: 'loading',
		withBody: false,
		target: { dark: true, fontSize: 18 },
	})
	const { doc, hub, target } = env
	env.run()
	assert.equal(doc.body, null)
	assert.equal(doc.documentElement.style.colorScheme, 'dark')
	assert.equal(doc.documentElement.getAttribute('data-ds-theme-source'), 'dark')

	// Body appended without DOMContentLoaded: the root childList observer attaches the body observer.
	doc.attachBody()
	hub.flushSync()
	assertNativeSnapshot(doc, target)

	// Later DOMContentLoaded is idempotent and removes its one-shot listener.
	const before = { ...env.stats }
	const fired = doc.fireDomContentLoaded()
	hub.flushSync()
	assert.equal(fired, 1)
	assertNativeSnapshot(doc, target)
	assert.deepEqual(env.stats, before)
	assert.equal(doc.listenerCount('DOMContentLoaded'), 0)

	const writeWeb = createWebWriter(doc, { scheme: 'light', preference: 'light', fontSize: 13 })
	writeWeb()
	hub.flushSync()
	assertNativeSnapshot(doc, target)
})

test('A2: repeated same config and duplicate injection are idempotent and do not reactivate or write', () => {
	const main = createMainContext(['learn', 'learn-2'])
	const env = createIslandEnv({
		target: { panelId: 'learn', sessionId: 'sess-1', dark: false, fontSize: 16 },
		ctx: main.ctx,
	})
	const { doc, hub, scheduler, target } = env
	env.run()
	scheduler.advance(100)
	scheduler.advance(80)
	hub.flushSync()
	assert.equal(main.calls.selectPanel.length, 1)
	assert.equal(env.bridgeCalls.ready, 1)
	assertNativeSnapshot(doc, target)
	const settledTimers = scheduler.pending()
	const settledStorage = env.storageWrites.length

	// Re-publishing the same native values through the web writer must not cause a write.
	const beforeNoop = { ...env.stats }
	env.window.__dshrApplyIslandAppearance({ ...target })
	env.window.__dshrApplyIslandAppearance({ ...target })
	env.window.__dshrConfigureIsland({ ...target })
	hub.flushSync()
	assert.deepEqual(env.stats, beforeNoop)
	assert.equal(main.calls.selectPanel.length, 1)
	assert.equal(env.bridgeCalls.ready, 1)
	assert.deepEqual(scheduler.pending(), settledTimers)
	assert.equal(env.storageWrites.length, settledStorage)

	// Duplicate script injection takes the booted fast path and stays inert.
	env.run()
	hub.flushSync()
	assert.deepEqual(env.stats, beforeNoop)
	assert.equal(main.calls.selectPanel.length, 1)
	assert.equal(env.bridgeCalls.ready, 1)
	assert.deepEqual(scheduler.pending(), settledTimers)
	assert.equal(env.storageWrites.length, settledStorage)

	// Target change still activates the new panel and keeps the native palette enforced.
	env.window.__dshrConfigureIsland({
		...target,
		panelId: 'learn-2',
		dark: true,
		fontSize: 20,
	})
	hub.flushSync()
	assertNativeSnapshot(doc, { dark: true, fontSize: 20 })
	scheduler.advance(100)
	scheduler.advance(80)
	assert.deepEqual(main.calls.selectPanel, ['learn', 'learn-2'])
	assert.equal(env.bridgeCalls.ready, 2)
	createWebWriter(doc, { scheme: 'light', preference: 'system', fontSize: 12 })()
	hub.flushSync()
	assertNativeSnapshot(doc, { dark: true, fontSize: 20 })
})

test('A2: changing destination cancels the previous delayed ready callback', () => {
	const main = createMainContext(['learn', 'next'])
	const env = createIslandEnv({ctx: main.ctx})
	env.run()
	env.scheduler.advance(100)
	env.window.__dshrConfigureIsland({...env.target, panelId:'next'})
	env.scheduler.advance(80)
	assert.equal(env.bridgeCalls.ready, 0)
	env.scheduler.advance(100)
	assert.deepEqual(main.calls.selectPanel, ['learn', 'next'])
	assert.equal(env.bridgeCalls.ready, 1)
})

test('A2: continuous appearance changes while loading converge on the latest value', () => {
	const env = createIslandEnv({
		readyState: 'loading',
		withBody: false,
		target: { dark: false, fontSize: 16 },
	})
	const { doc, hub, target } = env
	env.run()
	env.window.__dshrApplyIslandAppearance({ ...target, dark: true, fontSize: 18 })
	env.window.__dshrApplyIslandAppearance({ ...target, dark: false, fontSize: 20 })
	env.window.__dshrApplyIslandAppearance({ ...target, dark: true, fontSize: 22 })
	doc.attachBody()
	hub.flushSync()
	assertNativeSnapshot(doc, { dark: true, fontSize: 22 })
	assert.equal(env.window.__DSHR_ISLAND_TARGET__.dark, true)
	assert.equal(env.window.__DSHR_ISLAND_TARGET__.fontSize, 22)
})

test('A3: appearance-only changes keep page state, focus, scroll, draft, session and timers intact', () => {
	const main = createMainContext(['learn'])
	const env = createIslandEnv({
		target: { panelId: 'learn', sessionId: 'sess-1', dark: false, fontSize: 16 },
		ctx: main.ctx,
	})
	const { doc, hub, scheduler, target } = env
	env.run()
	scheduler.advance(100)
	scheduler.advance(80)
	hub.flushSync()
	assert.equal(main.calls.selectPanel.length, 1)
	assert.equal(env.bridgeCalls.ready, 1)

	const draft = doc.createElement('input')
	draft.value = 'keep this draft'
	draft.focus()
	doc.body.appendChild(draft)
	doc.body.scrollTop = 240
	const rootChildren = doc.documentElement.children.length
	const rootOpacity = doc.documentElement.style.opacity
	const storageBefore = env.storageWrites.length
	const timersBefore = scheduler.pending()
	const selectBefore = main.calls.selectPanel.length

	env.window.__dshrApplyIslandAppearance({ ...target, dark: true, fontSize: 21 })
	hub.flushSync()
	assertNativeSnapshot(doc, { dark: true, fontSize: 21 })
	assert.equal(doc.body.children.includes(draft), true)
	assert.equal(draft.value, 'keep this draft')
	assert.equal(draft.focused, true)
	assert.equal(doc.body.scrollTop, 240)
	assert.equal(doc.documentElement.children.length, rootChildren)
	assert.equal(doc.documentElement.style.opacity, rootOpacity)
	assert.equal(main.calls.selectPanel.length, selectBefore)
	assert.equal(env.bridgeCalls.ready, 1)
	assert.equal(env.storageWrites.length, storageBefore)
	assert.deepEqual(scheduler.pending(), timersBefore)
	assert.equal(env.storageWrites.every(entry => entry.key === 'dsh.sessions.current'), true)

	// A web theme republish after the appearance change is still corrected without reactivation.
	createWebWriter(doc, { scheme: 'light', preference: 'system', fontSize: 12 })()
	hub.flushSync()
	assertNativeSnapshot(doc, { dark: true, fontSize: 21 })
	assert.equal(main.calls.selectPanel.length, selectBefore)
	assert.equal(env.bridgeCalls.ready, 1)
})

test('A4: main panel, right sidebar tab and plugin config share native theme enforcement', () => {
	const cases = [
		{
			name: 'main',
			target: { mode: 'main', panelId: 'learn', packageName: 'dsh-learn', label: '学习', sessionId: 'sess-1', dark: false, fontSize: 16 },
			setup: () => {
				const main = createMainContext(['learn'])
				return { ctx: main.ctx, calls: main.calls, expectActivation: calls => assert.deepEqual(calls.selectPanel, ['learn']) }
			},
			advanceMs: [100, 80],
		},
		{
			name: 'right-tab',
			target: { mode: 'right-tab', tabKindId: 'learn-tab', sessionId: 'sess-1', dark: true, fontSize: 15 },
			setup: () => {
				const right = createRightTabContext()
				return { ctx: right.ctx, calls: right.calls, expectActivation: calls => assert.deepEqual(calls.openTab, ['learn-tab']) }
			},
			advanceMs: [100, 160],
		},
		{
			name: 'plugin-config',
			target: { mode: 'plugin-config', packageName: 'dsh-learn', displayName: '学习', actionId: 'config', slotKind: 'plugins.bundle.config', dark: false, fontSize: 14 },
			setup: () => {
				const main = createMainContext([])
				const button = {
					textContent: '学习插件',
					clickCount: 0,
					click() { this.clickCount += 1 },
				}
				return {
					ctx: main.ctx,
					calls: main.calls,
					button,
					expectActivation: calls => assert.deepEqual(calls.selectPanel, ['plugins']),
				}
			},
			advanceMs: [100, 180],
		},
	]

	for (const entry of cases) {
		const setup = entry.setup()
		const env = createIslandEnv({ target: entry.target, ctx: setup.ctx })
		if (entry.name === 'plugin-config') {
			env.doc.querySelectorAll = (selector) => {
				if (selector === 'button, [role="button"], li') return [setup.button]
				return []
			}
		}
		env.run()
		for (const ms of entry.advanceMs) env.scheduler.advance(ms)
		env.hub.flushSync()
		setup.expectActivation(setup.calls)
		if (entry.name === 'plugin-config') assert.equal(setup.button.clickCount, 1)
		assertNativeSnapshot(env.doc, entry.target)
		assert.equal(env.bridgeCalls.ready, 1)

		// Only appearance changes must not reactivate this mode.
		const callsSnapshot = JSON.stringify(setup.calls)
		env.window.__dshrApplyIslandAppearance({
			...entry.target,
			dark: !entry.target.dark,
			fontSize: entry.target.fontSize + 2,
		})
		env.hub.flushSync()
		assertNativeSnapshot(env.doc, {
			...entry.target,
			dark: !entry.target.dark,
			fontSize: entry.target.fontSize + 2,
		})
		assert.equal(JSON.stringify(setup.calls), callsSnapshot)
		if (entry.name === 'plugin-config') assert.equal(setup.button.clickCount, 1)
		assert.equal(env.bridgeCalls.ready, 1)

		// A later web republish is corrected in every mode.
		const webScheme = entry.target.dark ? 'light' : 'dark'
		createWebWriter(env.doc, { scheme: webScheme, preference: 'system', fontSize: 11 })()
		env.hub.flushSync()
		assertNativeSnapshot(env.doc, {
			...entry.target,
			dark: !entry.target.dark,
			fontSize: entry.target.fontSize + 2,
		})
	}
})

test('A3 lifecycle: teardown disconnects observer and clears timers', () => {
	const main = createMainContext(['learn'])
	const env = createIslandEnv({ target: { panelId: 'learn', sessionId: 'sess-1' }, ctx: main.ctx })
	env.run()
	env.scheduler.advance(100)
	env.scheduler.advance(80)
	env.hub.flushSync()
	assert.ok(env.hub.observerCount > 0)
	assert.equal(typeof env.window.__dshrDisposeIsland, 'function')
	env.window.__dshrDisposeIsland()
	assert.equal(env.hub.observerCount, 0)
	assert.deepEqual(env.scheduler.pending(), { timeouts: 0, intervals: 0 })
	// Further appearance calls after teardown are ignored.
	const before = snapshot(env.doc)
	env.window.__dshrApplyIslandAppearance({ ...env.target, dark: true, fontSize: 30 })
	assert.deepEqual(snapshot(env.doc), before)
})

test('A4 boundary static contract: Kotlin host uses an explicit light/dark WebView context and appearance-only JS path', () => {
	const kotlin = readFileSync(islandKotlinPath, 'utf8')
	const themeKotlin = readFileSync(themeKotlinPath, 'utf8')
	const lightXml = readFileSync(lightThemeXmlPath, 'utf8')
	assert.match(kotlin, /WebView\(\s*themeContext\s*\)/)
	assert.match(kotlin, /__dshrApplyIslandAppearance/)
	assert.match(kotlin, /__dshrDisposeIsland/)
	assert.match(kotlin, /dispatchConfigurationChanged/)
	assert.doesNotMatch(kotlin, /matchMedia/)
	assert.doesNotMatch(kotlin, /setForceDark\s*\(/)
	assert.match(themeKotlin, /ContextThemeWrapper/)
	assert.match(themeKotlin, /UI_MODE_NIGHT_YES/)
	assert.match(themeKotlin, /UI_MODE_NIGHT_NO/)
	assert.match(themeKotlin, /PluginIslandWebLight/)
	assert.match(themeKotlin, /PluginIslandWebDark/)
	assert.match(lightXml, /PluginIslandWebLight/)
	assert.match(lightXml, /PluginIslandWebDark/)
	assert.match(lightXml, /Theme\.Material\.Light/)
	assert.match(lightXml, /Theme\.Material\.NoActionBar/)
})
