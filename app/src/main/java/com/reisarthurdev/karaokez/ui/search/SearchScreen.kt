package com.reisarthurdev.karaokez.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reisarthurdev.karaokez.data.db.TrackEntity
import com.reisarthurdev.karaokez.data.db.TrackStatus
import com.reisarthurdev.karaokez.data.youtube.SearchMode
import com.reisarthurdev.karaokez.data.youtube.SongResult
import com.reisarthurdev.karaokez.player.PreviewState
import com.reisarthurdev.karaokez.ui.components.AppIcons
import com.reisarthurdev.karaokez.ui.components.Artwork
import com.reisarthurdev.karaokez.ui.components.OverscrollBox
import com.reisarthurdev.karaokez.ui.components.SongArtSize
import com.reisarthurdev.karaokez.ui.components.songCard
import com.reisarthurdev.karaokez.ui.components.stretchOverscroll
import com.reisarthurdev.karaokez.ui.components.formatDuration
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onBack: () -> Unit,
    onOpenTrack: (String) -> Unit,
    onQueued: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val library by viewModel.library.collectAsStateWithLifecycle()
    val preview by viewModel.previewState.collectAsStateWithLifecycle()
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    // Abrir a folha com o teclado aberto faz os dois disputarem o espaço (folha cortada/pulando).
    // Então: fecha o teclado e só mostra a folha quando ele terminar de sumir.
    var pendingSelection by remember { mutableStateOf<SongResult?>(null) }
    val imeVisible = WindowInsets.isImeVisible
    var selected by remember { mutableStateOf<SongResult?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) { if (!state.searched) focusRequester.requestFocus() }

    // Rolagem infinita: carrega mais quando faltam poucos itens.
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 4
        }
    }
    LaunchedEffect(nearEnd, state.canLoadMore) { if (nearEnd && state.canLoadMore) viewModel.loadMore() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
            TextField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                placeholder = { Text("Música ou artista") },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onQueryChange("") }) { Icon(Icons.Filled.Clear, "Limpar") }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    keyboard?.hide()
                    viewModel.search()
                }),
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
            )
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.mode == SearchMode.SONGS,
                onClick = { viewModel.onModeChange(SearchMode.SONGS) },
                label = { Text("Músicas") },
            )
            FilterChip(
                selected = state.mode == SearchMode.VIDEOS,
                onClick = { viewModel.onModeChange(SearchMode.VIDEOS) },
                label = { Text("Vídeos") },
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.loading -> OverscrollBox { CircularProgressIndicator() }
                state.error != null -> OverscrollBox { Message("Não deu pra buscar: ${state.error}") }
                state.searched && state.results.isEmpty() -> OverscrollBox { Message("Nada encontrado.") }
                else -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize().navigationBarsPadding().stretchOverscroll(listState),
                ) {
                    items(state.results, key = { it.videoId }) { song ->
                        ResultRow(
                            song = song,
                            existing = library[song.videoId],
                            preview = preview.takeIf { it.videoId == song.videoId },
                            onPreview = { viewModel.togglePreview(song) },
                            onClick = {
                                keyboard?.hide()
                                focusManager.clearFocus()
                                pendingSelection = song
                            },
                        )
                    }
                    if (state.loadingMore) {
                        item { Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { CircularProgressIndicator() } }
                    }
                }
            }
        }
    }

    LaunchedEffect(pendingSelection, imeVisible) {
        val song = pendingSelection ?: return@LaunchedEffect
        if (!imeVisible) {
            selected = song
            pendingSelection = null
        }
    }

    selected?.let { song ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        val existing = library[song.videoId]
        ModalBottomSheet(onDismissRequest = { selected = null }, sheetState = sheetState) {
            ConfirmSheet(
                song = song,
                existing = existing,
                onCreate = {
                    viewModel.createKaraoke(song)
                    scope.launch { sheetState.hide() }.invokeOnCompletion {
                        selected = null
                        onQueued()
                    }
                },
                onOpen = {
                    selected = null
                    onOpenTrack(song.videoId)
                },
            )
        }
    }
}

@Composable
private fun ResultRow(
    song: SongResult,
    existing: TrackEntity?,
    preview: PreviewState?,
    onPreview: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.songCard().clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PreviewArtwork(song.thumbnailUrl, preview, onPreview)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                preview?.error ?: listOfNotNull(
                    song.artist.ifBlank { null },
                    formatDuration(song.durationSec * 1000).takeIf { song.durationSec > 0 },
                ).joinToString(" • "),
                style = MaterialTheme.typography.bodyMedium,
                color = if (preview?.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (existing?.status == TrackStatus.READY) {
            Icon(Icons.Filled.CheckCircle, "Já na biblioteca", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/**
 * Capa com botão de prévia por cima: toca 15 s da música. O anel mostra quanto da prévia já
 * tocou; tocar de novo para.
 */
@Composable
private fun PreviewArtwork(thumbnailUrl: String?, preview: PreviewState?, onPreview: () -> Unit) {
    Box(
        modifier = Modifier.size(SongArtSize).clip(RoundedCornerShape(14.dp)).clickable(onClick = onPreview),
        contentAlignment = Alignment.Center,
    ) {
        Artwork(null, thumbnailUrl, RoundedCornerShape(14.dp), SongArtSize)
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = if (preview != null) 0.55f else 0.25f)))
        when {
            preview?.loading == true -> CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
            preview != null && preview.error == null -> {
                CircularProgressIndicator(
                    progress = { preview.progress },
                    modifier = Modifier.size(40.dp),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.25f),
                    strokeWidth = 3.dp,
                )
                Icon(AppIcons.Pause, "Parar prévia", tint = Color.White, modifier = Modifier.size(22.dp))
            }
            else -> Icon(Icons.Filled.PlayArrow, "Ouvir prévia", tint = Color.White, modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
private fun ConfirmSheet(song: SongResult, existing: TrackEntity?, onCreate: () -> Unit, onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Artwork(null, song.thumbnailUrl, RoundedCornerShape(20.dp), 200.dp)
        Spacer(Modifier.height(20.dp))
        Text(song.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(song.artist, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        when (existing?.status) {
            TrackStatus.READY -> {
                Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Abrir karaokê") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onCreate, modifier = Modifier.fillMaxWidth()) { Text("Processar de novo") }
            }
            TrackStatus.PROCESSING -> Text("Já está sendo processada.", color = MaterialTheme.colorScheme.primary)
            else -> Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(AppIcons.Mic, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Gerar karaokê")
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        modifier = Modifier.padding(32.dp),
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
