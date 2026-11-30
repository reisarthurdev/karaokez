package com.reisarthurdev.karaokez.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.overscroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

/**
 * "Puxadinha" (stretch do Android 12+) mesmo quando a lista é curta demais para rolar.
 *
 * O Compose só aplica o efeito quando há conteúdo para rolar. Aqui o arrasto que a lista não
 * usou (chega via nested scroll) é entregue a um efeito de overscroll próprio. Use no `modifier`
 * da própria LazyColumn.
 *
 * @param listState se informado, o efeito próprio só age quando a lista não rola; quando rola,
 *                  o efeito nativo da lista já faz o trabalho.
 * @param stretchTop false para não esticar ao puxar para baixo (ex.: dentro de bottom sheet,
 *                   onde puxar para baixo precisa continuar fechando a folha).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.stretchOverscroll(listState: LazyListState? = null, stretchTop: Boolean = true): Modifier {
    val effect = ScrollableDefaults.overscrollEffect()
    val currentState by rememberUpdatedState(listState)
    val connection = remember(effect) {
        object : NestedScrollConnection {
            private val active: Boolean
                get() = currentState?.let { !it.canScrollForward && !it.canScrollBackward } ?: true

            @Suppress("DEPRECATION") // NestedScrollSource.Drag = arrasto do dedo
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!active || source != NestedScrollSource.Drag || available.y == 0f) return Offset.Zero
                // Puxar para baixo (y > 0) estica o topo; sem stretchTop, deixa o gesto para o pai.
                if (!stretchTop && available.y > 0f && !effect.isInProgress) return Offset.Zero
                return effect.applyToScroll(Offset(0f, available.y), source) { Offset.Zero }
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                // Também roda ao soltar o dedo sem fling: é o que faz o conteúdo voltar.
                if (!active && !effect.isInProgress) return Velocity.Zero
                effect.applyToFling(Velocity(0f, available.y)) { Velocity.Zero }
                return available
            }
        }
    }
    return this.overscroll(effect).nestedScroll(connection)
}
