package com.reisarthurdev.karaokez.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * Caixa do tamanho da tela que ainda assim "estica" ao arrastar (overscroll stretch do
 * Android 12+). Usada em telas sem lista (vazio, carregando, erro), pra todas as telas
 * reagirem igual ao arrastar.
 */
@Composable
fun OverscrollBox(
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    LazyColumn(modifier.fillMaxSize()) {
        item {
            Box(Modifier.fillParentMaxSize(), contentAlignment = contentAlignment, content = content)
        }
    }
}
