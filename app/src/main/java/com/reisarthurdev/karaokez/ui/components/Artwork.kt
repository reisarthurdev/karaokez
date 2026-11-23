package com.reisarthurdev.karaokez.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import java.io.File
import java.util.Locale

/** Capa da música: arquivo local quando existe, senão a URL; ícone de nota como placeholder. */
@Composable
fun Artwork(
    path: String?,
    url: String?,
    shape: Shape,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(AppIcons.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        val model: Any? = path?.let(::File)?.takeIf { it.exists() } ?: url
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.ROOT, "%d:%02d", totalSec / 60, totalSec % 60)
}
