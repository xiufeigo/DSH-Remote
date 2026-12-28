package top.d1studio.dshremote.glassspike.demo

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.d1studio.dshremote.glassspike.GlassBackdropState
import top.d1studio.dshremote.glassspike.GlassMode
import top.d1studio.dshremote.glassspike.GlassSurface
import top.d1studio.dshremote.glassspike.GlassTokens
import top.d1studio.dshremote.glassspike.benchmark.FrameStats
import top.d1studio.dshremote.glassspike.benchmark.GlassBenchmarkRequest
import top.d1studio.dshremote.glassspike.benchmark.GlassBenchmarkRunner
import top.d1studio.dshremote.glassspike.benchmark.GlassScenario
import top.d1studio.dshremote.glassspike.glassBackdropSource
import top.d1studio.dshremote.glassspike.rememberGlassBackdropState

class GlassDemoActivity : ComponentActivity() {
	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val request = GlassBenchmarkRequest.parse(
			autoBenchmark = intent?.getBooleanExtra(EXTRA_AUTO_BENCHMARK, false) ?: false,
			modeRaw = intent?.getStringExtra(EXTRA_MODE),
			scenarioRaw = intent?.getStringExtra(EXTRA_SCENARIO),
			durationMs = intent?.getIntExtra(EXTRA_DURATION_MS, 0)?.takeIf { it > 0 },
		)
		setContent {
			GlassDemoScreen(initialRequest = request)
		}
	}

	companion object {
		const val EXTRA_AUTO_BENCHMARK = "glass_auto_benchmark"
		const val EXTRA_MODE = "glass_mode"
		const val EXTRA_SCENARIO = "glass_scenario"
		const val EXTRA_DURATION_MS = "glass_benchmark_ms"
	}
}

private data class BenchmarkResult(
	val mode: GlassMode,
	val scenario: GlassScenario,
	val stats: FrameStats,
)

private val CardPalette: List<Color> = listOf(
	Color(0xFF0EA5E9),
	Color(0xFF6366F1),
	Color(0xFFA855F7),
	Color(0xFFEC4899),
	Color(0xFFF97316),
	Color(0xFF10B981),
	Color(0xFF14B8A6),
	Color(0xFFEF4444),
)

@Composable
fun GlassDemoScreen(initialRequest: GlassBenchmarkRequest? = null) {
	var mode by remember { mutableStateOf(initialRequest?.mode ?: GlassMode.G2) }
	var scenario by remember { mutableStateOf(initialRequest?.scenario ?: GlassScenario.BOTH) }
	var animateHighlight by remember { mutableStateOf(true) }
	var phase by remember { mutableFloatStateOf(0f) }
	var running by remember { mutableStateOf(initialRequest != null) }
	var benchDurationMs by remember { mutableIntStateOf(initialRequest?.durationMs?.toInt() ?: 5000) }
	var lastResult by remember { mutableStateOf<BenchmarkResult?>(null) }
	var composerText by remember { mutableStateOf("") }

	val backdrop = rememberGlassBackdropState()
	val listState = rememberLazyListState()
	val highlightPhase: () -> Float = remember { { phase } }

	// Dynamic highlight time: written on frame, read only in the G2 draw phase (no recompose).
	LaunchedEffect(animateHighlight) {
		if (!animateHighlight) return@LaunchedEffect
		val start = withFrameNanos { it }
		while (true) {
			withFrameNanos { now ->
				phase = ((now - start) / 1_000_000_000f) * 1.4f
			}
		}
	}

	LaunchedEffect(running) {
		if (!running) return@LaunchedEffect
		val benchMode = mode
		val benchScenario = scenario
		val scrollJob = launch {
			var direction = 1f
			while (isActive) {
				val consumed = listState.scrollBy(18f * direction)
				if (consumed == 0f) direction = -direction
				withFrameNanos { }
			}
		}
		try {
			val stats = GlassBenchmarkRunner.measure(
				mode = benchMode,
				scenario = benchScenario,
				durationMs = benchDurationMs.toLong(),
			)
			Log.i("GlassSpikeBenchmark", stats.toLogLine(benchMode, benchScenario))
			lastResult = BenchmarkResult(benchMode, benchScenario, stats)
		} finally {
			scrollJob.cancel()
			running = false
		}
	}

	Box(
		modifier = Modifier
			.fillMaxSize()
			.background(GlassTokens.SceneBackground),
	) {
		// Backdrop source: vivid content + long list captured into a background GraphicsLayer.
		Box(
			modifier = Modifier
				.fillMaxSize()
				.glassBackdropSource(backdrop),
		) {
			Box(
				modifier = Modifier
					.fillMaxSize()
					.background(
						Brush.linearGradient(
							colors = listOf(
								Color(0xFF172554),
								Color(0xFF4C1D95),
								Color(0xFF9D174D),
								Color(0xFFB45309),
							),
							start = Offset.Zero,
							end = Offset(1400f, 2400f),
						),
					),
			)
			Canvas(modifier = Modifier.fillMaxSize()) {
				drawCircle(
					color = Color(0x99F97316),
					radius = size.minDimension * 0.30f,
					center = Offset(size.width * 0.12f, size.height * 0.22f),
				)
				drawCircle(
					color = Color(0x9922D3EE),
					radius = size.minDimension * 0.24f,
					center = Offset(size.width * 0.88f, size.height * 0.52f),
				)
				drawCircle(
					color = Color(0x99A855F7),
					radius = size.minDimension * 0.27f,
					center = Offset(size.width * 0.38f, size.height * 0.84f),
				)
				drawCircle(
					color = Color(0x9910B981),
					radius = size.minDimension * 0.18f,
					center = Offset(size.width * 0.78f, size.height * 0.16f),
				)
			}
			LazyColumn(
				state = listState,
				modifier = Modifier.fillMaxSize(),
				contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 220.dp, bottom = 132.dp),
				verticalArrangement = Arrangement.spacedBy(12.dp),
			) {
				items(240) { index ->
					DemoListCard(index)
				}
			}
		}

		Column(
			modifier = Modifier
				.align(Alignment.TopCenter)
				.fillMaxWidth()
				.padding(horizontal = 12.dp, vertical = 12.dp),
		) {
			DemoControlBar(
				mode = mode,
				scenario = scenario,
				running = running,
				animateHighlight = animateHighlight,
				lastResult = lastResult,
				onModeChange = { mode = it },
				onScenarioChange = { scenario = it },
				onToggleHighlight = { animateHighlight = !animateHighlight },
				onRunBenchmark = { if (!running) running = true },
			)
			if (scenario != GlassScenario.COMPOSER) {
				Spacer(Modifier.height(8.dp))
				GlassTopBar(
					mode = mode,
					backdrop = backdrop,
					highlightPhase = highlightPhase,
				)
			}
		}

		if (scenario != GlassScenario.LONG_LIST_TOP_BAR) {
			GlassComposer(
				mode = mode,
				backdrop = backdrop,
				highlightPhase = highlightPhase,
				text = composerText,
				onTextChange = { composerText = it },
				modifier = Modifier
					.align(Alignment.BottomCenter)
					.padding(horizontal = 12.dp, vertical = 14.dp)
					.fillMaxWidth()
					.height(76.dp),
			)
		}
	}
}

@Composable
private fun GlassTopBar(
	mode: GlassMode,
	backdrop: GlassBackdropState,
	highlightPhase: () -> Float,
) {
	GlassSurface(
		modifier = Modifier
			.fillMaxWidth()
			.height(72.dp),
		mode = mode,
		backdrop = backdrop,
		cornerRadius = 24.dp,
		highlightPhase = highlightPhase,
	) {
		Row(
			modifier = Modifier
				.fillMaxSize()
				.padding(horizontal = 18.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Column(modifier = Modifier.weight(1f)) {
				BasicText(
					text = "Liquid Glass · ${mode.name}",
					style = TextStyle(
						color = GlassTokens.Foreground,
						fontSize = 18.sp,
						fontWeight = FontWeight.Bold,
					),
				)
				BasicText(
					text = mode.description,
					style = TextStyle(
						color = GlassTokens.SecondaryForeground,
						fontSize = 11.sp,
					),
					maxLines = 1,
				)
			}
			BasicText(
				text = "17",
				style = TextStyle(
					color = GlassTokens.Accent,
					fontSize = 22.sp,
					fontWeight = FontWeight.Black,
				),
			)
		}
	}
}

@Composable
private fun GlassComposer(
	mode: GlassMode,
	backdrop: GlassBackdropState,
	highlightPhase: () -> Float,
	text: String,
	onTextChange: (String) -> Unit,
	modifier: Modifier = Modifier,
) {
	GlassSurface(
		modifier = modifier,
		mode = mode,
		backdrop = backdrop,
		cornerRadius = 26.dp,
		highlightPhase = highlightPhase,
		contentPadding = PaddingValues(horizontal = 14.dp),
	) {
		Row(
			modifier = Modifier.fillMaxSize(),
			verticalAlignment = Alignment.CenterVertically,
		) {
			BasicTextField(
				value = text,
				onValueChange = onTextChange,
				modifier = Modifier.weight(1f),
				textStyle = TextStyle(
					color = GlassTokens.Foreground,
					fontSize = 15.sp,
				),
				cursorBrush = SolidColor(GlassTokens.Accent),
				decorationBox = { innerTextField ->
					Box(
						modifier = Modifier
							.fillMaxWidth()
							.padding(vertical = 12.dp),
					) {
						if (text.isEmpty()) {
							BasicText(
								text = "Message composer…",
								style = TextStyle(
									color = GlassTokens.SecondaryForeground.copy(alpha = 0.75f),
									fontSize = 15.sp,
								),
							)
						}
						innerTextField()
					}
				},
			)
			Spacer(Modifier.width(8.dp))
			Box(
				modifier = Modifier
					.clip(RoundedCornerShape(50))
					.background(GlassTokens.Accent)
					.clickable { if (text.isNotBlank()) onTextChange("") }
					.padding(horizontal = 14.dp, vertical = 10.dp),
			) {
				BasicText(
					text = "Send",
					style = TextStyle(
						color = Color(0xFF0B1220),
						fontSize = 13.sp,
						fontWeight = FontWeight.Bold,
					),
				)
			}
		}
	}
}

@Composable
private fun DemoControlBar(
	mode: GlassMode,
	scenario: GlassScenario,
	running: Boolean,
	animateHighlight: Boolean,
	lastResult: BenchmarkResult?,
	onModeChange: (GlassMode) -> Unit,
	onScenarioChange: (GlassScenario) -> Unit,
	onToggleHighlight: () -> Unit,
	onRunBenchmark: () -> Unit,
) {
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clip(RoundedCornerShape(18.dp))
			.background(Color(0xE612151C))
			.padding(horizontal = 10.dp, vertical = 8.dp),
	) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(6.dp),
		) {
			BasicText(
				text = "Mode",
				style = TextStyle(color = GlassTokens.SecondaryForeground, fontSize = 11.sp),
			)
			GlassMode.entries.forEach { candidate ->
				SmallChip(
					label = candidate.name,
					selected = candidate == mode,
					enabled = !running,
					onClick = { onModeChange(candidate) },
				)
			}
			Spacer(Modifier.weight(1f))
			SmallChip(
				label = if (running) "Measuring…" else "Bench 5s",
				selected = running,
				enabled = !running,
				onClick = onRunBenchmark,
			)
		}
		Spacer(Modifier.height(6.dp))
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(6.dp),
		) {
			BasicText(
				text = "Scene",
				style = TextStyle(color = GlassTokens.SecondaryForeground, fontSize = 11.sp),
			)
			GlassScenario.entries.forEach { candidate ->
				SmallChip(
					label = candidate.label,
					selected = candidate == scenario,
					enabled = !running,
					onClick = { onScenarioChange(candidate) },
				)
			}
			Spacer(Modifier.weight(1f))
			SmallChip(
				label = if (animateHighlight) "Shimmer" else "Static",
				selected = animateHighlight,
				onClick = onToggleHighlight,
			)
		}
		lastResult?.let { result ->
			Spacer(Modifier.height(6.dp))
			BasicText(
				text = "${result.mode.name}/${result.scenario.label} · ${result.stats.summary()}",
				style = TextStyle(color = GlassTokens.Accent, fontSize = 11.sp),
			)
		}
	}
}

@Composable
private fun SmallChip(
	label: String,
	selected: Boolean,
	enabled: Boolean = true,
	onClick: () -> Unit,
) {
	val background = if (selected) GlassTokens.Accent else Color(0xFF262B36)
	val foreground = if (selected) Color(0xFF0B1220) else GlassTokens.Foreground
	Box(
		modifier = Modifier
			.clip(RoundedCornerShape(50))
			.background(background)
			.clickable(enabled = enabled, onClick = onClick)
			.padding(horizontal = 9.dp, vertical = 5.dp),
	) {
		BasicText(
			text = label,
			style = TextStyle(
				color = foreground.copy(alpha = if (enabled) 1f else 0.45f),
				fontSize = 11.sp,
				fontWeight = FontWeight.SemiBold,
			),
		)
	}
}

@Composable
private fun DemoListCard(index: Int) {
	val start = CardPalette[index % CardPalette.size]
	val end = CardPalette[(index * 5 + 3) % CardPalette.size]
	Box(
		modifier = Modifier
			.fillMaxWidth()
			.height(96.dp)
			.clip(RoundedCornerShape(22.dp))
			.background(
				Brush.linearGradient(
					colors = listOf(start, end),
					start = Offset.Zero,
					end = Offset(900f, 220f),
				),
			),
	) {
		Box(
			modifier = Modifier
				.fillMaxSize()
				.background(
					Brush.verticalGradient(
						colors = listOf(Color.Transparent, Color(0x66000000)),
					),
				),
		)
		Column(
			modifier = Modifier
				.align(Alignment.CenterStart)
				.padding(horizontal = 18.dp, vertical = 14.dp),
		) {
			BasicText(
				text = "Session ${index.toString().padStart(3, '0')}",
				style = TextStyle(
					color = Color.White,
					fontSize = 17.sp,
					fontWeight = FontWeight.Bold,
				),
			)
			Spacer(Modifier.height(4.dp))
			BasicText(
				text = "streaming tokens · turn $index · latency ok",
				style = TextStyle(
					color = Color.White.copy(alpha = 0.86f),
					fontSize = 12.sp,
				),
			)
		}
		Box(
			modifier = Modifier
				.align(Alignment.TopEnd)
				.padding(14.dp)
				.size(14.dp)
				.clip(CircleShape)
				.background(Color.White.copy(alpha = 0.85f)),
		)
	}
}
