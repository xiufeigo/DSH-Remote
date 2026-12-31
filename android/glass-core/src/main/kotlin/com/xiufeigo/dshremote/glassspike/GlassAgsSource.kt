package com.xiufeigo.dshremote.glassspike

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

		float2 sdRoundBoxGrad(float2 p, float2 b, float r) {
			float2 q = abs(p) - b + float2(r);
			float2 s = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
			if (q.x > 0.0 && q.y > 0.0) {
				return s * normalize(q + float2(0.0001));
			}
			return (q.x > q.y) ? float2(s.x, 0.0) : float2(0.0, s.y);
		}

		float3 sampleUnpremul(float2 uv, float2 maxUv) {
			float2 clamped = clamp(uv, float2(0.5), maxUv);
			half4 c = content.eval(clamped);
			float a = float(c.a);
			if (a <= 0.001) return tintColor;
			return clamp(float3(c.rgb) / a, float3(0.0), float3(1.0));
		}

		half4 main(float2 coord) {
			float2 halfSize = size * 0.5;
			float r = clamp(cornerRadius, 0.0, min(halfSize.x, halfSize.y));
			float2 p = coord - halfSize;
			float d = sdRoundBox(p, halfSize, r);
			float2 n = sdRoundBoxGrad(p, halfSize, r);
			float2 maxUv = max(size - float2(0.5), float2(0.5));

			float safeEdge = max(edgeWidth, 1.0);
			float inset = clamp(-d / safeEdge, 0.0, 1.0);
			// Quarter-circle convex glass bezel slope: concentrated smoothly near the curved rim.
			float bezel = pow(1.0 - inset, 2.35);

			float2 sampleCoord = coord - n * (refraction * bezel);
			float3 rgb = sampleUnpremul(sampleCoord, maxUv);

			if (bezel > 0.002 && refraction > 0.05 && dispersion > 0.0001) {
				float2 disp = n * (refraction * bezel * dispersion);
				rgb.r = sampleUnpremul(sampleCoord + disp, maxUv).r;
				rgb.b = sampleUnpremul(sampleCoord - disp, maxUv).b;
			}

			// Milky crystal body with clearer optical rim so refracted background colors shine at the curved edge.
			float baseTint = clamp(tintAlpha, 0.0, 1.0);
			float localTint = (refraction > 0.05) ? (baseTint * (1.0 - 0.28 * bezel)) : baseTint;
			rgb = mix(rgb, tintColor, localTint);

			// Dual Fresnel inner specular rim (overhead top-left studio light + soft bottom-right bounce, zero harsh body stripes).
			float rimThickness = max(safeEdge * 0.30, 1.5);
			float rim = pow(clamp(1.0 + d / rimThickness, 0.0, 1.0), 2.1);
			float2 lightDir = normalize(float2(-0.46 + 0.16 * cos(highlightPhase), -0.88 + 0.10 * sin(highlightPhase)));
			float primarySpec = pow(max(dot(n, lightDir), 0.0), 2.8);
			float bounceSpec = pow(max(dot(n, -lightDir), 0.0), 3.6) * 0.38;
			float fresnel = rim * (0.16 + 0.64 * primarySpec + bounceSpec);
			float topCrown = clamp((-p.y / max(halfSize.y, 1.0)), 0.0, 1.0) * 0.04;
			float glow = (fresnel + topCrown) * max(highlight, 0.0);

			rgb = clamp(rgb + float3(glow), float3(0.0), float3(1.0));
			return half4(half3(rgb), 1.0);
		}
	""".trimIndent()
}
