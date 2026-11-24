package com.reisarthurdev.karaokez.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reisarthurdev.karaokez.ui.components.AppIcons

private val ButtonHeight = 72.dp
private val ButtonGap = 10.dp

/** Mola "bouncy" das animações de toque (parecida com a dos botões do Material 3 Expressive). */
private val PressSpring = spring<Float>(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)
private val PressSpringDp = spring<androidx.compose.ui.unit.Dp>(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)

/**
 * Anterior | Tocar/Pausar | Próximo, no estilo do Metrolist (Material 3 Expressive):
 * laterais quase redondos e o central em pílula com ícone + texto.
 *
 * Animação de toque: o botão pressionado alarga (os vizinhos cedem espaço), encolhe um pouco
 * e arredonda menos; ao soltar, volta com uma mola. O ícone/texto do central troca com zoom.
 */
@Composable
fun TransportButtons(
    isPlaying: Boolean,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val previousInteraction = remember { MutableInteractionSource() }
    val playInteraction = remember { MutableInteractionSource() }
    val nextInteraction = remember { MutableInteractionSource() }
    val previousPressed by previousInteraction.collectIsPressedAsState()
    val playPressed by playInteraction.collectIsPressedAsState()
    val nextPressed by nextInteraction.collectIsPressedAsState()

    // Pesos da largura: o pressionado ganha espaço, tirado dos outros.
    val previousWeight by animateFloatAsState(if (previousPressed) 1.35f else 1f, PressSpring, label = "prevW")
    val playWeight by animateFloatAsState(if (playPressed) 2.9f else 2.6f, PressSpring, label = "playW")
    val nextWeight by animateFloatAsState(if (nextPressed) 1.35f else 1f, PressSpring, label = "nextW")

    Row(
        modifier = modifier.fillMaxWidth().height(ButtonHeight),
        horizontalArrangement = Arrangement.spacedBy(ButtonGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MorphButton(
            onClick = onPrevious,
            interactionSource = previousInteraction,
            pressed = previousPressed,
            container = Color.White.copy(alpha = 0.12f),
            content = Color.White,
            modifier = Modifier.weight(previousWeight),
        ) {
            Icon(AppIcons.SkipPrevious, "Linha anterior", Modifier.size(30.dp))
        }
        MorphButton(
            onClick = onToggle,
            interactionSource = playInteraction,
            pressed = playPressed,
            container = Color.White,
            content = Color.Black,
            modifier = Modifier.weight(playWeight),
        ) {
            AnimatedContent(
                targetState = isPlaying,
                transitionSpec = {
                    (scaleIn(tween(220), initialScale = 0.6f) + fadeIn(tween(220)))
                        .togetherWith(scaleOut(tween(150), targetScale = 0.6f) + fadeOut(tween(150)))
                },
                label = "playPause",
            ) { playing ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (playing) AppIcons.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (playing) "Pausar" else "Tocar",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        MorphButton(
            onClick = onNext,
            interactionSource = nextInteraction,
            pressed = nextPressed,
            container = Color.White.copy(alpha = 0.12f),
            content = Color.White,
            modifier = Modifier.weight(nextWeight),
        ) {
            Icon(AppIcons.SkipNext, "Próxima linha", Modifier.size(30.dp))
        }
    }
}

/** Botão que, pressionado, perde arredondamento e encolhe levemente, voltando com mola. */
@Composable
private fun MorphButton(
    onClick: () -> Unit,
    interactionSource: MutableInteractionSource,
    pressed: Boolean,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    body: @Composable RowScope.() -> Unit,
) {
    val corner by animateDpAsState(if (pressed) 16.dp else ButtonHeight / 2, PressSpringDp, label = "corner")
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, PressSpring, label = "scale")
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(corner),
        color = container,
        contentColor = content,
        modifier = modifier
            .fillMaxHeight()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            content = body,
        )
    }
}
