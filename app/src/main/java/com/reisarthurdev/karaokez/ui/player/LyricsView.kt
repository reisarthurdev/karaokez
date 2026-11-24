package com.reisarthurdev.karaokez.ui.player

import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.reisarthurdev.karaokez.data.lyrics.LyricLine
import com.reisarthurdev.karaokez.ui.components.stretchOverscroll
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

// Valores padrão do Metrolist (Settings.kt / Lines.kt): 36sp em negrito, entrelinha 1,3x,
// texto centralizado, linha ativa no meio da tela, linhas apagadas com alpha 0,35.
private val SyncedStyle = TextStyle(
    fontSize = 36.sp,
    lineHeight = (36 * 1.3).sp,
    fontWeight = FontWeight.Bold,
    letterSpacing = (-0.5).sp,
    textAlign = TextAlign.Center,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)
private val PlainStyle = SyncedStyle.copy(fontSize = 26.sp, lineHeight = (26 * 1.3).sp)

private const val UNLIT_ALPHA = 0.35f
private const val ANCHOR_FRACTION = 0.5f
private const val LINE_ALPHA_MS = 750
private const val LINE_SCALE_MS = 800
private val MAX_DISTANCE_BLUR = 8.dp
private const val RESUME_AUTO_SCROLL_MS = 2_500L

// Brilho no estilo Metrolist (Braccato.kt: raio 0,8rem ≈ sigma 6,4dp, alpha 0,5, fade 330/500 ms).
private val GLOW_RADIUS = 7.dp
private val GLOW_BLEED = GLOW_RADIUS * 3
private const val GLOW_ALPHA = 0.6f
private const val GLOW_FADE_IN_MS = 330
private const val GLOW_FADE_OUT_MS = 500
private val FILL_FEATHER = 28.dp

/**
 * Letra sincronizada no estilo Metrolist: linhas grandes e em negrito, a atual em destaque
 * com preenchimento karaokê suave, as outras apagadas (e desfocadas no Android 12+), rolagem
 * com mola, toque na linha para pular até ela.
 *
 * @param positionMs posição do player, lida a cada frame (não causa recomposição: só o
 *                   desenho da linha ativa e o índice ativo dependem dela).
 */
@Composable
fun SyncedLyrics(
    lines: List<LyricLine>,
    offsetMs: Long,
    positionMs: () -> Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentPositionProvider by rememberUpdatedState(positionMs)
    val position = remember { mutableLongStateOf(0L) }
    LaunchedEffect(offsetMs) {
        while (true) withFrameMillis { position.longValue = currentPositionProvider() - offsetMs }
    }

    val activeIndex by remember(lines) {
        derivedStateOf { lines.indexOfLast { it.startMs <= position.longValue } }
    }

    val listState = rememberLazyListState()
    var userScrolling by remember { mutableStateOf(false) }
    var lastUserScroll by remember { mutableLongStateOf(0L) }

    // Usuário arrastou: pausa a rolagem automática e retoma alguns segundos depois de soltar.
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> userScrolling = true
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    userScrolling = false
                    lastUserScroll = System.currentTimeMillis()
                }
            }
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val topPadding = maxHeight * ANCHOR_FRACTION
        val bottomPadding = maxHeight * (1 - ANCHOR_FRACTION)

        LaunchedEffect(activeIndex, userScrolling, lastUserScroll) {
            if (userScrolling || activeIndex < 0) return@LaunchedEffect
            val sinceUser = System.currentTimeMillis() - lastUserScroll
            if (sinceUser < RESUME_AUTO_SCROLL_MS) delay(RESUME_AUTO_SCROLL_MS - sinceUser)
            // Item fora da tela: chega perto primeiro (sem animação longa), depois centraliza.
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == activeIndex }) {
                listState.scrollToItem(activeIndex)
            }
            val target = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex }
                ?: return@LaunchedEffect
            // Com o padding de cima igual a ANCHOR_FRACTION da altura, offset 0 põe o TOPO da
            // linha na âncora; somar metade da altura dela põe o CENTRO da linha na âncora.
            listState.animateScrollBy(
                target.offset + target.size / 2f,
                spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessVeryLow * 3),
            )
        }

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
            modifier = Modifier
                .fillMaxSize()
                .fadingEdges()
                .stretchOverscroll(listState),
        ) {
            itemsIndexed(lines, key = { i, line -> "$i-${line.startMs}" }) { index, line ->
                LyricLineItem(
                    line = line,
                    isActive = index == activeIndex,
                    distance = if (activeIndex < 0) index + 1 else abs(index - activeIndex),
                    position = position,
                    onClick = { onSeek(line.startMs + offsetMs) },
                )
            }
        }
    }
}

/** Letra sem tempo: só rola, sem destaque. */
@Composable
fun PlainLyrics(lines: List<LyricLine>, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(vertical = 48.dp),
        modifier = modifier.fillMaxSize().fadingEdges().stretchOverscroll(listState),
    ) {
        itemsIndexed(lines) { _, line ->
            Text(
                line.text,
                style = PlainStyle,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun LyricLineItem(
    line: LyricLine,
    isActive: Boolean,
    distance: Int,
    position: State<Long>,
    onClick: () -> Unit,
) {
    // Como no Metrolist: a linha inteira acende/apaga (750 ms) e as outras encolhem conforme a
    // distância da atual (800 ms), as duas com FastOutSlowIn.
    val alpha by animateFloatAsState(
        if (isActive) 1f else UNLIT_ALPHA,
        tween(LINE_ALPHA_MS, easing = FastOutSlowInEasing),
        label = "alpha",
    )
    val scale by animateFloatAsState(
        when {
            isActive -> 1f
            distance <= 1 -> 0.97f
            distance <= 3 -> 0.93f
            distance == 4 -> 0.90f
            else -> 0.85f
        },
        tween(LINE_SCALE_MS, easing = FastOutSlowInEasing),
        label = "scale",
    )
    // Desfoque progressivo: cresce com a distância até 8 dp (o máximo do Metrolist).
    val blur by animateDpAsState(
        if (isActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) 0.dp else MAX_DISTANCE_BLUR * (min(distance, 5) / 5f),
        tween(LINE_ALPHA_MS, easing = FastOutSlowInEasing),
        label = "blur",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin.Center
            }
            .then(if (blur > 0.dp) Modifier.blur(blur, BlurredEdgeTreatment.Unbounded) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (line.isInterlude) {
            InterludeDots(line, isActive, position)
        } else {
            KaraokeText(line, isActive, position)
        }
    }
}

/**
 * Linha da letra no estilo Metrolist.
 *
 * - Letra sincronizada por linha (LRCLIB comum): a linha inteira acende de uma vez; não há
 *   preenchimento da esquerda para a direita, igual ao Metrolist com LRC.
 * - Letra com tempo por palavra (LRC "enhanced"): o trecho cantado vai sendo preenchido.
 *
 * Nos dois casos a linha ativa ganha um brilho (cópia desfocada do texto aceso), que acende em
 * 330 ms e apaga em 500 ms quando a linha termina. O brilho usa RenderEffect (Android 12+).
 */
@Composable
private fun KaraokeText(line: LyricLine, isActive: Boolean, position: State<Long>) {
    val featherPx = with(LocalDensity.current) { FILL_FEATHER.toPx() }
    val glow by animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = tween(if (isActive) GLOW_FADE_IN_MS else GLOW_FADE_OUT_MS),
        label = "glow",
    )
    val wordSynced = line.words != null
    // Sem tempo por palavra, a linha ativa está "toda cantada".
    val progress = { if (isActive && wordSynced) line.progressAt(position.value) else 1f }

    Box(Modifier.fillMaxWidth()) {
        if (glow > 0.01f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SungLayer(
                text = line.text,
                progress = progress,
                featherPx = featherPx,
                alpha = { GLOW_ALPHA * glow },
                // Margem invisível em volta: o desfoque precisa de espaço para se espalhar,
                // senão a camada corta o brilho num retângulo do tamanho do texto.
                modifier = Modifier
                    .bleed(GLOW_BLEED)
                    .blur(GLOW_RADIUS, BlurredEdgeTreatment.Unbounded)
                    .padding(GLOW_BLEED),
            )
        }
        Text(
            text = line.text,
            style = SyncedStyle,
            // Palavra a palavra: o texto base fica apagado e o trecho cantado é pintado por cima.
            color = if (isActive && wordSynced) Color.White.copy(alpha = UNLIT_ALPHA) else Color.White,
            modifier = Modifier.fillMaxWidth(),
        )
        if (isActive && wordSynced) SungLayer(text = line.text, progress = progress, featherPx = featherPx)
    }
}

/**
 * Só o trecho já cantado, em branco; usado para o preenchimento e (desfocado) para o brilho.
 * O texto em si nunca é desenhado (sem drawContent): o layout serve só de molde.
 */
@Composable
private fun SungLayer(
    text: String,
    progress: () -> Float,
    featherPx: Float,
    modifier: Modifier = Modifier,
    alpha: () -> Float = { 1f },
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = text,
        style = SyncedStyle,
        color = Color.White,
        onTextLayout = { layout = it },
        modifier = modifier.fillMaxWidth().drawWithContent {
            // Opacidade no próprio desenho (não em graphicsLayer): camada com alpha é
            // composta numa área do tamanho do texto e cortaria o brilho.
            layout?.let { drawSungFill(it, progress(), featherPx, alpha()) }
        },
    )
}

/** Desenha em branco pleno o trecho já cantado, com borda em degradê na posição atual. */
private fun DrawScope.drawSungFill(layout: TextLayoutResult, progress: Float, featherPx: Float, alpha: Float) {
    val sungChars = sungChars(layout, progress) ?: return
    for (i in 0 until layout.lineCount) {
        if (sungChars <= layout.getLineStart(i)) break
        clipRect(
            left = layout.getLineLeft(i) - 2f,
            top = layout.getLineTop(i),
            right = layout.getLineRight(i) + 2f,
            bottom = layout.getLineBottom(i),
        ) {
            // alpha explícito: sem ele o Compose herda a opacidade da cor do layout.
            drawText(layout, brush = sungMask(layout, i, sungChars, featherPx, Color.White), alpha = alpha)
        }
    }
}

/**
 * Aumenta a área do elemento em [bleed] de cada lado sem mudar o tamanho que ele ocupa no
 * layout (o conteúdo fica na mesma posição). Usado com `.padding(bleed)` logo depois.
 */
private fun Modifier.bleed(bleed: Dp): Modifier = layout { measurable, constraints ->
    val px = bleed.roundToPx()
    fun grow(max: Int) = if (max == Constraints.Infinity) max else max + 2 * px
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = constraints.minWidth + 2 * px,
            minHeight = constraints.minHeight + 2 * px,
            maxWidth = grow(constraints.maxWidth),
            maxHeight = grow(constraints.maxHeight),
        ),
    )
    layout(placeable.width - 2 * px, placeable.height - 2 * px) { placeable.place(-px, -px) }
}

private fun sungChars(layout: TextLayoutResult, progress: Float): Float? {
    val length = layout.layoutInput.text.length
    if (length == 0 || progress <= 0f) return null
    return progress * length
}

/** Pincel da linha visual [line]: [color] no trecho cantado, transparente depois. */
private fun sungMask(layout: TextLayoutResult, line: Int, sungChars: Float, featherPx: Float, color: Color): Brush {
    val start = layout.getLineStart(line)
    val end = layout.getLineEnd(line, visibleEnd = true)
    return when {
        sungChars >= end -> SolidColor(color)
        sungChars <= start -> SolidColor(Color.Transparent)
        else -> {
            val idx = floor(sungChars).toInt().coerceIn(start, end)
            val x0 = layout.getHorizontalPosition(idx, usePrimaryDirection = true)
            val x1 = layout.getHorizontalPosition((idx + 1).coerceAtMost(end), usePrimaryDirection = true)
            val x = x0 + (x1 - x0) * (sungChars - idx)
            Brush.horizontalGradient(0f to color, 1f to Color.Transparent, startX = x - featherPx / 2, endX = x + featherPx / 2)
        }
    }
}

/** Intervalo instrumental: três pontos que "enchem" durante a pausa. */
@Composable
private fun InterludeDots(line: LyricLine, isActive: Boolean, position: State<Long>) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(38.dp).padding(top = 12.dp)) {
        repeat(3) { dot ->
            Box(
                Modifier
                    .size(12.dp)
                    .graphicsLayer {
                        val p = if (isActive) line.progressAt(position.value) else 0f
                        val local = ((p * 3f) - dot).coerceIn(0f, 1f)
                        alpha = 0.35f + 0.65f * local
                        val s = 0.8f + 0.4f * local
                        scaleX = s
                        scaleY = s
                    }
                    .background(Color.White, CircleShape),
            )
        }
    }
}

/** Esmaece o topo e a base da lista, como no Metrolist. */
private fun Modifier.fadingEdges(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                0.12f to Color.Black,
                0.82f to Color.Black,
                1f to Color.Transparent,
                startY = 0f,
                endY = size.height,
            ),
            topLeft = Offset.Zero,
            size = size,
            blendMode = BlendMode.DstIn,
        )
    }
