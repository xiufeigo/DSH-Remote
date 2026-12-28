package top.d1studio.dshremote.glassspike

/**
 * AGSL source + uniform names for G2. Kept free of Android imports so JVM unit tests can
 * inspect it without loading android.graphics.RuntimeShader.
 *
 * The shader receives the captured, blurred backdrop as `uniform shader content` (applied
 * via android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")).
 * It displaces samples near the rounded-rect edge (refraction), adds subtle chromatic
 * dispersion at the rim, applies the glass tint, and adds a moving specular highlight.
 */
object GlassAgsSource {
	const val INPUT_SHADER_NAME: String = "content"

	const val U_SIZE: String = "size"
	const val U_CORNER_RADIUS: String = "cornerRadius"
	const val U_EDGE_WIDTH: String = "edgeWidth"
	const val U_REFRACTION: String = "refraction"
	const val U_DISPERSION: String = "dispersion"
	const val U_HIGHLIGHT: String = "highlight"
	const val U_HIGHLIGHT_PHASE: String = "highlightPhase"
	const val U_TINT_COLOR: String = "tintColor"
	const val U_TINT_ALPHA: String = "tintAlpha"

	val SOURCE: String = """
		uniform shader content;
		uniform float2 size;
		uniform float cornerRadius;
		uniform float edgeWidth;
		uniform float refraction;
		uniform float dispersion;
		uniform float highlight;
		uniform float highlightPhase;
		uniform float3 tintColor;
		uniform float tintAlpha;

		float sdRoundBox(float2 p, float2 b, float r) {
			float2 q = abs(p) - b + float2(r);
			return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
		}

		half4 main(float2 coord) {
			float2 halfSize = size * 0.5;
			float2 p = coord - halfSize;
			float d = sdRoundBox(p, halfSize, max(cornerRadius, 0.0));

			float safeEdge = max(edgeWidth, 1.0);
			float edgeBand = clamp(1.0 + d / safeEdge, 0.0, 1.0);
			edgeBand = edgeBand * edgeBand * (3.0 - 2.0 * edgeBand);

			float2 q = abs(p) - halfSize + float2(max(cornerRadius, 0.0));
			float2 nRaw = sign(p) * max(q, float2(0.0));
			float nLen = length(nRaw);
			float2 n = nLen > 0.0001 ? (nRaw / nLen) : normalize(p + float2(0.0001));

			// Shift samples toward the interior near the rim: the backdrop appears bent
			// through the glass edge without reading outside the captured layer.
			float2 sampleCoord = coord - n * (refraction * edgeBand);
			half4 base = content.eval(sampleCoord);
			float3 rgb = float3(base.rgb);

			if (edgeBand > 0.001 && dispersion > 0.0001) {
				float2 disp = n * (refraction * edgeBand * dispersion);
				half4 rSample = content.eval(sampleCoord + disp);
				half4 bSample = content.eval(sampleCoord - disp);
				rgb.r = float(rSample.r);
				rgb.b = float(bSample.b);
			}

			float rimWidth = max(safeEdge * 0.6, 1.0);
			float rim = smoothstep(-rimWidth, 0.0, d);
			float2 lightDir = float2(cos(highlightPhase), sin(highlightPhase));
			float facing = max(dot(n, lightDir), 0.0);
			float specular = rim * (0.25 + 0.75 * pow(facing, 4.0));
			float sweep = 0.5 + 0.5 * sin((coord.x * 0.018 + coord.y * 0.011) - highlightPhase * 2.0);
			float sheen = pow(sweep, 6.0) * 0.22;
			float glow = (specular + sheen) * max(highlight, 0.0);

			float tAlpha = clamp(tintAlpha, 0.0, 1.0);
			rgb = mix(rgb, float3(tintColor), tAlpha);
			rgb = clamp(rgb + float3(glow), float3(0.0), float3(1.0));

			return half4(half3(rgb), 1.0);
		}
	""".trimIndent()
}
