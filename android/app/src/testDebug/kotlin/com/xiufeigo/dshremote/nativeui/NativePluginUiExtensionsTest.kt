package com.xiufeigo.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativePluginUiExtensionsTest {

	@Test
	fun parseBootManifestFiltersBuiltinsAndNormalizesRelativePluginUrls() {
		val html = """
			<!doctype html><html><head>
			<script>globalThis["__DSH_BOOT__"] = {"rev":"rev999","entries":[
			  {"id":"@deepseek-ai/dsh-client-ui-layout","url":"plugins/??@deepseek-ai/dsh-client-ui-layout/client.js&rev=1","rev":"1"},
			  {"id":"dsh-remote-plugin","url":"plugins/??dsh-remote-plugin/client.js&rev=2","rev":"2"},
			  {"id":"dsh-meter","url":"plugins/??dsh-meter/client.js&rev=3","rev":"3"},
			  {"id":"dsh-grind","url":"plugins/??dsh-grind/client.js&rev=999999999999","rev":"999999999999"},
			  {"id":"dsh-pstack","url":"./plugins/??dsh-pstack/client.js&rev=777777777777","rev":"777777777777"},
			  {"id":"evil-abs","url":"https://evil.example/plugins/x.js","rev":"4"},
			  {"id":"evil-trav","url":"plugins/../secret","rev":"5"}
			],"batches":[]}<\/script>
			</head><body></body></html>
		""".trimIndent()

		val boot = DshDirectWireParser.parseBootManifestFromIndexHtml(html)
		assertNotNull(boot)
		assertEquals("rev999", boot!!.rev)
		assertEquals(listOf("dsh-grind", "dsh-pstack"), boot.thirdPartyEntries.map { it.id })
		assertEquals("/plugins/??dsh-grind/client.js&rev=999999999999", boot.thirdPartyEntries[0].url)
		assertEquals("/plugins/??dsh-pstack/client.js&rev=777777777777", boot.thirdPartyEntries[1].url)
	}

	@Test
	fun scanUnminifiedConstBindingsAndQuotedLocaleKeys() {
		val js = """
			const zh = { "panelTitle": "工作台", "actionLabel": "配置" };
			const myPanelId = "custom-workbench";
			const PanelIcon = () => (0,r.jsx)("svg",{viewBox:"0 0 16 16",children:(0,r.jsx)("rect",{x:"2",y:"2",width:"12",height:"12"})});
			ctx.slots.register({ name: "sidebar.panellist", id: myPanelId, order: 55, label: () => t.panelTitle }, () => (0,r.jsx)(PanelIcon, {}));
			ctx.slots.register({ name: "plugins.detail.actions", id: "workbench-cfg", label: () => t("actionLabel") }, Cfg);
		""".trimIndent()

		val catalog = DshDirectWireParser.scanClientBundleUiExtensions("dsh-workbench", "Workbench", js)
		assertEquals(1, catalog.sidebarPanels.size)
		assertEquals("custom-workbench", catalog.sidebarPanels[0].panelId)
		assertEquals("工作台", catalog.sidebarPanels[0].label)
		assertNotNull(catalog.sidebarPanels[0].svgMarkup)
		assertEquals(1, catalog.detailActions.size)
		assertEquals("配置", catalog.detailActions[0].label)
	}

	@Test
	fun scanGrindShapedBundleDiscoversPanelSvgRightTabAndMappedTools() {
		val js = """
			const Qe={panelLabel:`Learn`,mirrorTabTitle:`Tutor Board`};
			const ${'$'}e={panelLabel:`学习`,mirrorTabTitle:`导师白板`};
			let v9=`diagnostic-tutor-board`,y9=`diagnostic-tutor-mirror`;
			let hne=[`course_ask`,`course_plan`,`course_quiz`];
			function Ije({size:e,active:t}){
			  return (0,r.jsxs)(`svg`,{width:e,height:e,viewBox:`0 0 16 16`,fill:`none`,children:[
			    (0,r.jsx)(`rect`,{x:`1.5`,y:`2.5`,width:`13`,height:`9`,rx:`1.5`}),
			    (0,r.jsx)(`path`,{d:`M5.5 14 7 11.5M10.5 14 9 11.5M4.5 8.5C6 5 7 9.5 8.5 7`}),
			    o&&(0,r.jsx)(`circle`,{"data-dt2-due":``,cx:`13.4`,cy:`2.9`,r:`2.4`})
			  ]});
			}
			e.sidebarRightTabs.register({id:y9,kind:y9,title:()=>ot().mirrorTabTitle,priority:`extension`});
			e.slots.inject(`sidebar.panellist`,()=>e.slots.register({name:`sidebar.panellist`,id:v9,order:42,label:()=>ot().panelLabel},function(e){return (0,r.jsx)(Ije,{...e})}));
			e.slots.register({name:`tool.call.toolview`,key:`tutor_ask`},tMe);
			...hne.map(t=>e.slots.register({name:`tool.call.toolview`,key:t},gne));
		""".trimIndent()

		val catalog = DshDirectWireParser.scanClientBundleUiExtensions("dsh-grind", "dsh-grind", js)
		assertEquals(1, catalog.sidebarPanels.size)
		val panel = catalog.sidebarPanels[0]
		assertEquals("diagnostic-tutor-board", panel.panelId)
		assertEquals("学习", panel.label)
		assertEquals(42, panel.order)
		assertNotNull(panel.svgMarkup)
		assertTrue(panel.svgMarkup!!.contains("<rect"))
		assertTrue(panel.svgMarkup!!.contains("<path"))
		assertTrue(!panel.svgMarkup!!.contains("data-dt2-due"))

		assertEquals(1, catalog.rightTabs.size)
		assertEquals("diagnostic-tutor-mirror", catalog.rightTabs[0].tabKindId)
		assertEquals("导师白板", catalog.rightTabs[0].title)

		assertEquals(
			setOf("tutor_ask", "course_ask", "course_plan", "course_quiz"),
			catalog.toolViews.map { it.toolName }.toSet(),
		)
		assertTrue(catalog.toolViews.all { it.targetPanelId == "diagnostic-tutor-board" })
	}

	@Test
	fun scanPstackShapedBundleDiscoversDetailAction() {
		val js = """
			const zh={configureAction:"配置"};
			const en={configureAction:"Configure"};
			scope.slots.inject("plugins.detail.actions", () => scope.slots.register({
			  name: "plugins.detail.actions",
			  id: "pstack",
			  order: 20,
			  label: () => translations.config("configureAction")
			}, createPstackConfigAction));
		""".trimIndent()

		val catalog = DshDirectWireParser.scanClientBundleUiExtensions("dsh-pstack", "pstack", js)
		assertEquals(1, catalog.detailActions.size)
		val action = catalog.detailActions[0]
		assertEquals("pstack", action.actionId)
		assertEquals("配置", action.label)
		assertEquals("plugins.detail.actions", action.slotKind)
	}

	@Test
	fun parseAndMergeUiExtensionsCatalogPreservesSvgAndSanitizesUnsafeMarkup() {
		val raw = """
			{
			  "ok": true,
			  "catalog": {
			    "bootRev": "rev1",
			    "sidebarPanels": [
			      {"panelId":"p1","packageName":"pkg1","label":"学习","order":10,"svgMarkup":"<svg viewBox=\"0 0 16 16\"><rect x=\"1\" y=\"1\" width=\"10\" height=\"10\"/></svg>"},
			      {"panelId":"bad","packageName":"bad","label":"坏","order":20,"svgMarkup":"<svg onload=\"alert(1)\"></svg>"}
			    ],
			    "rightTabs": [{"tabKindId":"rt1","packageName":"pkg1","title":"白板"}],
			    "detailActions": [],
			    "toolViews": []
			  }
			}
		""".trimIndent()
		val parsed = DshDirectWireParser.parseUiExtensionsCatalogJson(raw)
		assertNotNull(parsed)
		assertEquals("rev1", parsed!!.bootRev)
		assertEquals(2, parsed.sidebarPanels.size)
		assertNotNull(parsed.sidebarPanels[0].svgMarkup)
		assertEquals(null, parsed.sidebarPanels[1].svgMarkup)

		val base = NativePluginUiCatalog(
			bootRev = "rev1",
			sidebarPanels = listOf(NativePluginSidebarPanel("p1", "pkg1", "Old", 42, null)),
		)
		val merged = NativePluginUiExtensionCache.mergeCatalogs(base, parsed)
		assertEquals("学习", merged.sidebarPanels.first { it.panelId == "p1" }.label)
		assertNotNull(merged.sidebarPanels.first { it.panelId == "p1" }.svgMarkup)
	}
}
