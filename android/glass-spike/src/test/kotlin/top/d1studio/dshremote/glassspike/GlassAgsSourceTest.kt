package top.d1studio.dshremote.glassspike

import org.junit.Assert.assertTrue
import org.junit.Test

class GlassAgsSourceTest {
	private val source = GlassAgsSource.SOURCE

	@Test
	fun sourcesBackdropThroughNamedShaderInput() {
		assertTrue(source.contains("uniform shader content;"))
		assertTrue(source.contains("content.eval("))
		assertTrue(GlassAgsSource.INPUT_SHADER_NAME == "content")
	}

	@Test
	fun declaresAllUniformsUsedByEffectFactory() {
		val uniforms = listOf(
			GlassAgsSource.U_SIZE,
			GlassAgsSource.U_CORNER_RADIUS,
			GlassAgsSource.U_EDGE_WIDTH,
			GlassAgsSource.U_REFRACTION,
			GlassAgsSource.U_DISPERSION,
			GlassAgsSource.U_HIGHLIGHT,
			GlassAgsSource.U_HIGHLIGHT_PHASE,
			GlassAgsSource.U_TINT_COLOR,
			GlassAgsSource.U_TINT_ALPHA,
		)
		uniforms.forEach { name ->
			assertTrue("missing uniform $name", source.contains("uniform ") && source.contains(" $name;"))
		}
	}

	@Test
	fun implementsEdgeRefractionAndDynamicHighlight() {
		assertTrue(source.contains("sdRoundBox"))
		assertTrue(source.contains("edgeBand"))
		assertTrue(source.contains("refraction"))
		assertTrue(source.contains("dispersion"))
		assertTrue(source.contains("highlightPhase"))
		assertTrue(source.contains("cos(highlightPhase)"))
		assertTrue(source.contains("sin(highlightPhase)"))
		assertTrue(source.contains("mix(rgb"))
		assertTrue(source.contains("half4 main(float2 coord)"))
	}

	@Test
	fun doesNotUseAndroidImportsInPureSourceFile() {
		// The shader source object stays JVM-testable; runtime creation lives in GlassLensEffect.
		assertTrue(!source.contains("android."))
		assertTrue(GlassApiLevels.RUNTIME_SHADER == 33)
		assertTrue(GlassApiLevels.OPTIONAL_NATIVE_BACKDROP_QPR2 >= 37)
	}
}
