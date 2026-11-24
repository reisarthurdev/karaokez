package com.reisarthurdev.karaokez.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reisarthurdev.karaokez.ui.components.AppIcons

private val ButtonHeight = 72.dp
private val PressedCorner = 22.dp
private const val PRESS_MS = 120

/**
 * Anterior | Tocar/Pausar | Próximo, no estilo do Metrolist: laterais quase redondos e o
 * central em pílula com ícone + texto.
 *
 * Animação discreta: ao pressionar, os cantos arredondam menos (120 ms, sem mola); o conteúdo
 * do botão central troca com um crossfade.
 */
@Composable
fun TransportButtons(
    isPlaying: Boolean,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().height(ButtonHeight),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PressButton(onPrevious, Color.White.copy(alpha = 0.12f), Color.White, Modifier.weight(1f)) {
            Icon(AppIcons.SkipPrevious, "Linha anterior", Modifier.size(30.dp))
        }
        PressButton(onToggle, Color.White, Color.Black, Modifier.weight(2.6f)) {
            Crossfade(targetState = isPlaying, animationSpec = tween(150), label = "playPause") { playing ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (playing) AppIcons.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(if (playing) "Pausar" else "Tocar", fontSize = 20.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        PressButton(onNext, Color.White.copy(alpha = 0.12f), Color.White, Modifier.weight(1f)) {
            Icon(AppIcons.SkipNext, "Próxima linha", Modifier.size(30.dp))
        }
    }
}

@Composable
private fun PressButton(
    onClick: () -> Unit,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    body: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) PressedCorner else ButtonHeight / 2, tween(PRESS_MS), label = "corner")
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(corner),
        color = container,
        contentColor = content,
        modifier = modifier.fillMaxHeight(),
    ) {
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, content = body)
    }
}
