package com.reisarthurdev.karaokez.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/** Tamanho da capa nas listas de músicas (biblioteca e busca). */
val SongArtSize = 72.dp

/**
 * Fundo de "cartão" das músicas nas listas: um tom mais claro que o fundo da tela (Material
 * You), com cantos arredondados e um respiro entre um e outro. Aplicar antes do clickable,
 * para o toque também ficar dentro do cartão.
 */
@Composable
fun Modifier.songCard(): Modifier = this
    .padding(horizontal = 12.dp, vertical = 4.dp)
    .fillMaxWidth()
    .clip(RoundedCornerShape(20.dp))
    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
