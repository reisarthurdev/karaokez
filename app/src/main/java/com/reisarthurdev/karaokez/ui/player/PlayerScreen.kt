package com.reisarthurdev.karaokez.ui.player

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.reisarthurdev.karaokez.data.db.TrackEntity
import com.reisarthurdev.karaokez.data.db.TrackStatus
import com.reisarthurdev.karaokez.data.lyrics.LrcLibTrack
import com.reisarthurdev.karaokez.ui.components.AppIcons
import com.reisarthurdev.karaokez.ui.components.Artwork
import com.reisarthurdev.karaokez.ui.components.OverscrollBox
import com.reisarthurdev.karaokez.ui.components.stretchOverscroll
import com.reisarthurdev.karaokez.ui.components.formatDuration
import java.io.File
import java.util.Locale

private const val LIT_TINT = 0.35f
private val SHEET_BUTTON_HEIGHT = 64.dp

@Composable
fun PlayerScreen(viewModel: PlayerViewModel, onBack: () -> Unit) {
    val track by viewModel.track.collectAsStateWithLifecycle()
    val lyrics by viewModel.lyrics.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val colors by viewModel.colors.collectAsStateWithLifecycle()
    val processing by viewModel.processing.collectAsStateWithLifecycle()
    // Tela não apaga enquanto o player está aberto (dá para cantar sem tocar no celular).
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    // Trecho cantado: branco puxado para a cor da capa (como o rosa do Metrolist).
    val litColor by animateColorAsState(
        colors?.top?.let { lerp(Color.White, it, LIT_TINT) } ?: Color.White,
        tween(800),
        label = "litColor",
    )
    val playingLive by viewModel.playingLive.collectAsStateWithLifecycle()
    var showLyricsMenu by remember { mutableStateOf(false) }
    var showLyricsSearch by remember { mutableStateOf(false) }

    // O player é sempre escuro, independente do tema do sistema (texto branco sobre a capa).
    androidx.compose.material3.MaterialTheme(colorScheme = darkColorScheme(primary = Color.White, onPrimary = Color.Black)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            PlayerBackground(track, colors)

            // Os blocos são os mesmos nas duas orientações; só muda a disposição.
            val header: @Composable () -> Unit = {
                Column {
                    Header(track, onBack, onLyricsMenu = { showLyricsMenu = true })
                    ProcessingBanner(
                        visible = track?.status == TrackStatus.PROCESSING,
                        description = processing?.description,
                        playingLive = playingLive,
                    )
                }
            }
            val lyricsArea: @Composable (Modifier) -> Unit = { modifier ->
                Box(modifier) {
                    val content = lyrics
                    val current = track
                    when {
                        current == null || content == null -> Unit
                        content.lines.isEmpty() && current.status == TrackStatus.PROCESSING ->
                            CenterMessage("Buscando a letra…")
                        content.lines.isEmpty() -> NoLyrics(onSearch = { showLyricsSearch = true })
                        content.synced -> SyncedLyrics(
                            lines = content.lines,
                            offsetMs = current.lyricsOffsetMs,
                            positionMs = viewModel::positionMs,
                            onSeek = viewModel::seekTo,
                            litColor = litColor,
                        )
                        else -> PlainLyrics(content.lines)
                    }
                }
            }
            val controls: @Composable () -> Unit = {
                Controls(
                    isPlaying = playback.isPlaying,
                    durationMs = playback.durationMs.takeIf { it > 0 } ?: track?.durationMs ?: 0L,
                    positionMs = viewModel::positionMs,
                    onToggle = viewModel::togglePlay,
                    onSeek = viewModel::seekTo,
                    onPrevious = viewModel::previousLine,
                    onNext = viewModel::nextLine,
                )
            }

            BoxWithConstraints(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().displayCutoutPadding(),
            ) {
                val landscape = maxWidth > maxHeight
                val landscapeArtSize = minOf(maxHeight * 0.38f, 220.dp)
                if (landscape) {
                    // Horizontal: capa, título e controles à esquerda; letra ocupando a direita.
                    Row(Modifier.fillMaxSize()) {
                        Column(
                            Modifier.weight(0.42f).fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            header()
                            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                                Artwork(
                                    track?.thumbnailPath,
                                    track?.thumbnailUrl,
                                    RoundedCornerShape(16.dp),
                                    size = landscapeArtSize,
                                )
                            }
                            controls()
                        }
                        lyricsArea(Modifier.weight(0.58f).fillMaxHeight())
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        header()
                        lyricsArea(Modifier.weight(1f).fillMaxWidth())
                        controls()
                    }
                }
            }
        }

        if (showLyricsMenu) {
            LyricsMenuSheet(
                offsetMs = track?.lyricsOffsetMs ?: 0L,
                hasSyncedLyrics = lyrics?.synced == true,
                onAdjust = { viewModel.adjustOffset(it) },
                onSearch = {
                    showLyricsMenu = false
                    showLyricsSearch = true
                },
                onDismiss = { showLyricsMenu = false },
            )
        }
        if (showLyricsSearch) {
            LyricsSearchDialog(
                viewModel = viewModel,
                onDismiss = {
                    showLyricsSearch = false
                    viewModel.resetLyricsSearch()
                },
            )
        }
    }
}

@Composable
private fun PlayerBackground(track: TrackEntity?, colors: BackgroundColors?) {
    val top by animateColorAsState(colors?.top ?: Color(0xFF303030), tween(800), label = "top")
    val bottom by animateColorAsState(colors?.bottom ?: Color(0xFF101010), tween(800), label = "bottom")
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(top, bottom))))
    // Capa desfocada por cima do degradê (blur só existe no Android 12+).
    val cover = track?.thumbnailPath?.let(::File)?.takeIf { it.exists() }
    if (cover != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        AsyncImage(
            model = cover,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 0.55f }
                .blur(90.dp),
        )
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.6f)))))
}

@Composable
private fun Header(track: TrackEntity?, onBack: () -> Unit, onLyricsMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = Color.White) }
        Artwork(track?.thumbnailPath, track?.thumbnailUrl, RoundedCornerShape(8.dp), 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track?.title.orEmpty(), color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track?.artist.orEmpty(), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        IconButton(onClick = onLyricsMenu) { Icon(AppIcons.Lyrics, "Opções da letra", tint = Color.White) }
    }
}

/**
 * Aviso enquanto a voz ainda está sendo separada. O instrumental já toca até onde foi separado
 * (se a música alcançar esse ponto, espera). Some quando termina: o player troca para o
 * arquivo final na mesma posição.
 */
@Composable
private fun ProcessingBanner(visible: Boolean, description: String?, playingLive: Boolean) {
    AnimatedVisibility(visible = visible, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Surface(
            color = Color.White.copy(alpha = 0.14f),
            contentColor = Color.White,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(description ?: "Na fila", style = MaterialTheme.typography.labelLarge)
                    Text(
                        if (playingLive) "Tocando o que já foi separado"
                        else "O instrumental começa a tocar quando a separação começar",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.75f),
                    )
                }
            }
        }
    }
}

@Composable
private fun Controls(
    isPlaying: Boolean,
    durationMs: Long,
    positionMs: () -> Long,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    var position by remember { mutableLongStateOf(0L) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(Unit) { while (true) withFrameMillis { position = positionMs() } }

    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
        WavySeekBar(
            progress = { if (durationMs > 0) position.toFloat() / durationMs else 0f },
            playing = isPlaying,
            onDragFraction = { dragFraction = it },
            onSeek = { onSeek((it * durationMs).toLong()) },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val shown = dragFraction?.let { (it * durationMs).toLong() } ?: position
            Text(formatDuration(shown), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
            Text(formatDuration(durationMs), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(12.dp))
        TransportButtons(
            isPlaying = isPlaying,
            onToggle = onToggle,
            onPrevious = onPrevious,
            onNext = onNext,
        )
    }
}

@Composable
private fun NoLyrics(onSearch: () -> Unit) {
    OverscrollBox {
        Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Letra não encontrada", color = Color.White, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(
                "Tente buscar manualmente com outro título ou artista.",
                color = Color.White.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            FilledTonalButton(onClick = onSearch) {
                Icon(Icons.Filled.Search, null)
                Spacer(Modifier.width(8.dp))
                Text("Buscar letra")
            }
        }
    }
}

@Composable
private fun CenterMessage(text: String) {
    OverscrollBox {
        Text(text, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsMenuSheet(
    offsetMs: Long,
    hasSyncedLyrics: Boolean,
    onAdjust: (Long) -> Unit,
    onSearch: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        // Lista de um item só para ter a "puxadinha" ao arrastar para cima; puxar para baixo
        // continua fechando a folha.
        LazyColumn(Modifier.fillMaxWidth().stretchOverscroll(stretchTop = false)) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
                    Text("Letra", style = MaterialTheme.typography.titleLarge)
                    if (hasSyncedLyrics) {
                        Spacer(Modifier.height(16.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onAdjust(-250) }) { Text("−0,25s") }
                            Text(
                                String.format(Locale("pt", "BR"), "%+.2fs", offsetMs / 1000f),
                                modifier = Modifier.weight(1f).clickable { onAdjust(0) },
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            OutlinedButton(onClick = { onAdjust(250) }) { Text("+0,25s") }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    // Zerar e Buscar lado a lado, dividindo a largura.
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (hasSyncedLyrics) {
                            FilledTonalButton(onClick = { onAdjust(0) }, modifier = Modifier.weight(1f).height(SHEET_BUTTON_HEIGHT)) {
                                Text("Zerar")
                            }
                        }
                        FilledTonalButton(onClick = onSearch, modifier = Modifier.weight(1f).height(SHEET_BUTTON_HEIGHT)) {
                            Icon(Icons.Filled.Search, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Buscar letra")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsSearchDialog(viewModel: PlayerViewModel, onDismiss: () -> Unit) {
    val state by viewModel.lyricsSearch.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf(viewModel.defaultLyricsQuery()) }
    LaunchedEffect(Unit) { viewModel.searchLyrics(query) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buscar letra") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text("Artista e música") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { viewModel.searchLyrics(query) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(320.dp)) {
                    when (val s = state) {
                        LyricsSearchState.Idle -> Unit
                        LyricsSearchState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                        is LyricsSearchState.Error -> Text(s.message, Modifier.align(Alignment.Center))
                        is LyricsSearchState.Results ->
                            if (s.items.isEmpty()) {
                                Text("Nada encontrado.", Modifier.align(Alignment.Center))
                            } else {
                                LazyColumn { items(s.items, key = { it.id }) { LyricsResultRow(it) { viewModel.applyLyrics(it); onDismiss() } } }
                            }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { viewModel.searchLyrics(query) }) { Text("Buscar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}

@Composable
private fun LyricsResultRow(item: LrcLibTrack, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
        Text(item.trackName.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val details = listOfNotNull(
            item.artistName,
            item.duration?.let { formatDuration((it * 1000).toLong()) },
            if (!item.syncedLyrics.isNullOrBlank()) "sincronizada" else "só texto",
        ).joinToString(" • ")
        Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}
