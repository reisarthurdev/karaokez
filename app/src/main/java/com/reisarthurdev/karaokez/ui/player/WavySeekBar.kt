package com.reisarthurdev.karaokez.ui.player

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

private val Height = 40.dp
private val TrackStroke = 4.dp
private val InactiveStroke = 3.dp
private val Amplitude = 3.dp
private val Wavelength = 28.dp
private val ThumbWidth = 4.dp
private val ThumbHeight = 22.dp
private val ThumbGap = 6.dp
/** Velocidade da onda: uma volta a cada 1,6 s. */
private const val WAVE_PERIOD_NS = 1_600_000_000f
private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * Linha do tempo no estilo do player de mídia do Android: até o marcador a trilha é uma onda
 * que corre enquanto toca; depois dele, uma linha reta fina. Pausado, a onda achata até virar
 * reta (400 ms). Toque ou arraste para buscar; a busca só acontece ao soltar.
 *
 * @param progress fração tocada (0..1), lida a cada quadro só no desenho.
 * @param onDragFraction fração durante o arraste (null quando não está arrastando).
 */
@Composable
fun WavySeekBar(
    progress: () -> Float,
    playing: Boolean,
    onDragFraction: (Float?) -> Unit,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    val amplitude by animateFloatAsState(
        targetValue = if (playing) 1f else 0f,
        animationSpec = tween(400, easing = Emphasized),
        label = "waveAmplitude",
    )
    // Fase contínua: pausar não "pula" a onda, ela só para e achata.
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                phase.floatValue = (phase.floatValue + (now - last) / WAVE_PERIOD_NS * 2f * PI.toFloat()) % (2f * PI.toFloat())
                last = now
            }
        }
    }

    val dragFraction = remember { mutableFloatStateOf(-1f) }
    val currentOnDrag by rememberUpdatedState(onDragFraction)
    val currentOnSeek by rememberUpdatedState(onSeek)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(Height)
            .pointerInput(Unit) {
                fun fractionAt(x: Float) = (x / size.width).coerceIn(0f, 1f)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    dragFraction.floatValue = fractionAt(down.position.x)
                    currentOnDrag(dragFraction.floatValue)
                    horizontalDrag(down.id) { change ->
                        change.consume()
                        dragFraction.floatValue = fractionAt(change.position.x)
                        currentOnDrag(dragFraction.floatValue)
                    }
                    currentOnSeek(dragFraction.floatValue)
                    dragFraction.floatValue = -1f
                    currentOnDrag(null)
                }
            },
    ) {
        val fraction = dragFraction.floatValue.takeIf { it >= 0f } ?: progress().coerceIn(0f, 1f)
        val cy = size.height / 2
        val thumbX = size.width * fraction
        val gap = ThumbGap.toPx()
        val stroke = TrackStroke.toPx()

        // Parte não tocada: reta fina e apagada, depois do marcador.
        val inactiveStart = thumbX + gap
        if (inactiveStart < size.width) {
            drawLine(
                color = color.copy(alpha = 0.3f),
                start = Offset(inactiveStart, cy),
                end = Offset(size.width, cy),
                strokeWidth = InactiveStroke.toPx(),
                cap = StrokeCap.Round,
            )
        }

        // Parte tocada: onda (amplitude 0 = reta).
        val activeEnd = thumbX - gap
        if (activeEnd > stroke / 2) {
            val amp = Amplitude.toPx() * amplitude
            val k = 2f * PI.toFloat() / Wavelength.toPx()
            val path = Path().apply {
                moveTo(stroke / 2, cy + amp * sin(stroke / 2 * k - phase.floatValue))
                var x = stroke / 2
                while (x < activeEnd) {
                    x = minOf(x + 2f, activeEnd)
                    lineTo(x, cy + amp * sin(x * k - phase.floatValue))
                }
            }
            drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round))
        }

        // Marcador: barra vertical arredondada.
        val thumbW = ThumbWidth.toPx()
        val thumbH = ThumbHeight.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(thumbX - thumbW / 2, cy - thumbH / 2),
            size = Size(thumbW, thumbH),
            cornerRadius = CornerRadius(thumbW / 2),
        )
    }
}
