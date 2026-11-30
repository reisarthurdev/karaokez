package com.reisarthurdev.karaokez.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class MenuEntry(val text: String, val icon: ImageVector, val onClick: () -> Unit)

/** Emphasized easing do Material 3: cubic-bezier(0.2, 0, 0, 1). */
private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
/** Emphasized accelerate (acelera no fim), para a saída. */
private val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

private const val REVEAL_MS = 260
private const val REVEAL_START = 0.25f
private const val ITEM_MS = 180
private const val ITEM_FIRST_DELAY_MS = 30L
private const val ITEM_STEP_DELAY_MS = 22L
private const val EXIT_MS = 110
private val ITEM_SHIFT = 6.dp
private val MENU_CORNER = 12.dp
private val MENU_ELEVATION = 8.dp
private val SCREEN_MARGIN = 8.dp

/**
 * Menu suspenso com a animação de menus do Material 3:
 *
 * - Entrada (260 ms, emphasized): "desenrola" a partir do botão por clip reveal. O conteúdo
 *   fica no tamanho final; o que cresce é a área visível (de 25% a 100% da altura), recortada
 *   pelo contorno arredondado, na direção oposta ao botão. A sombra segue o recorte.
 * - Itens: escalonados a partir do mais próximo do botão (30 ms + 22 ms por item), cada um indo
 *   de opacidade 0 e 6 dp deslocado em direção ao botão até a posição final em 180 ms.
 * - Saída (110 ms): só fade out do menu inteiro, acelerando no fim.
 *
 * Abre abaixo do botão, alinhado pela borda direita; se não couber, abre acima.
 */
@Composable
fun AnimatedMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    entries: List<MenuEntry>,
) {
    var showPopup by remember { mutableStateOf(false) }
    var opensDownward by remember { mutableStateOf(true) }
    val reveal = remember { Animatable(REVEAL_START) }
    val alpha = remember { Animatable(1f) }
    val items = remember(entries.size) { List(entries.size) { Animatable(0f) } }

    LaunchedEffect(expanded) {
        if (expanded) {
            reveal.snapTo(REVEAL_START)
            alpha.snapTo(1f)
            items.forEach { it.snapTo(0f) }
            showPopup = true
            coroutineScope {
                launch { reveal.animateTo(1f, tween(REVEAL_MS, easing = Emphasized)) }
                items.indices.forEach { order ->
                    launch {
                        delay(ITEM_FIRST_DELAY_MS + ITEM_STEP_DELAY_MS * order)
                        // order 0 = item mais perto do botão (o de cima quando abre para baixo).
                        val index = if (opensDownward) order else items.lastIndex - order
                        items[index].animateTo(1f, tween(ITEM_MS, easing = Emphasized))
                    }
                }
            }
        } else if (showPopup) {
            alpha.animateTo(0f, tween(EXIT_MS, easing = EmphasizedAccelerate))
            showPopup = false
        }
    }

    if (!showPopup) return

    val density = LocalDensity.current
    val positionProvider = remember(density) {
        MenuPositionProvider(density) { downward -> opensDownward = downward }
    }
    val currentDismiss by rememberUpdatedState(onDismissRequest)
    val shiftPx = with(density) { ITEM_SHIFT.toPx() }
    val cornerPx = with(density) { MENU_CORNER.toPx() }
    val container = MaterialTheme.colorScheme.surfaceContainer

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = { currentDismiss() },
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier = Modifier
                .padding(MENU_ELEVATION) // espaço para a sombra não ser cortada pela janela do popup
                .graphicsLayer {
                    this.alpha = alpha.value
                    shape = RevealShape(reveal.value, fromTop = opensDownward, cornerPx = cornerPx)
                    clip = true
                    shadowElevation = MENU_ELEVATION.toPx()
                }
                .drawBehind { drawRect(container) } // fundo dentro do recorte
                .width(IntrinsicSize.Max)
                .widthIn(min = 168.dp)
                .padding(vertical = 8.dp),
        ) {
            entries.forEachIndexed { index, entry ->
                MenuItem(
                    entry = entry,
                    onClick = {
                        currentDismiss()
                        entry.onClick()
                    },
                    modifier = Modifier.graphicsLayer {
                        val p = items.getOrNull(index)?.value ?: 1f
                        this.alpha = p
                        // Começa deslocado em direção ao botão e vai para a posição final.
                        val towardButton = if (opensDownward) -shiftPx else shiftPx
                        translationY = towardButton * (1f - p)
                    },
                )
            }
        }
    }
}

@Composable
private fun MenuItem(entry: MenuEntry, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(entry.icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(entry.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * Retângulo arredondado que mostra só [fraction] da altura, a partir de cima ([fromTop]) ou
 * de baixo. Usado como forma da camada: recorta o conteúdo e define o contorno da sombra.
 */
private class RevealShape(
    private val fraction: Float,
    private val fromTop: Boolean,
    private val cornerPx: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val visible = size.height * fraction.coerceIn(0f, 1f)
        val top = if (fromTop) 0f else size.height - visible
        return Outline.Rounded(
            RoundRect(0f, top, size.width, top + visible, CornerRadius(cornerPx)),
        )
    }
}

/**
 * Posiciona o menu abaixo do botão alinhado pela borda direita (ou esquerda, se não couber);
 * se não houver espaço abaixo, abre acima. Avisa a direção para a animação.
 */
private class MenuPositionProvider(
    private val density: Density,
    private val onDirection: (downward: Boolean) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val margin = with(density) { SCREEN_MARGIN.roundToPx() }
        val inset = with(density) { MENU_ELEVATION.roundToPx() } // padding da sombra
        val width = popupContentSize.width
        val height = popupContentSize.height

        val alignedRight = anchorBounds.right - width + inset
        val x = (if (alignedRight >= margin - inset) alignedRight else anchorBounds.left - inset)
            .coerceIn(margin - inset, (windowSize.width - width - margin + inset).coerceAtLeast(margin - inset))

        val below = anchorBounds.bottom - inset
        val fitsBelow = below + height - inset <= windowSize.height - margin
        val y = if (fitsBelow) below else (anchorBounds.top - height + inset).coerceAtLeast(margin - inset)
        onDirection(fitsBelow)
        return IntOffset(x, y)
    }
}
