package com.reisarthurdev.karaokez.ui.library

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reisarthurdev.karaokez.data.db.TrackEntity
import com.reisarthurdev.karaokez.data.db.TrackStatus
import com.reisarthurdev.karaokez.separation.SeparationModel
import com.reisarthurdev.karaokez.ui.components.AppIcons
import com.reisarthurdev.karaokez.ui.components.Artwork
import com.reisarthurdev.karaokez.ui.components.formatDuration
import com.reisarthurdev.karaokez.update.UpdateDialog
import com.reisarthurdev.karaokez.update.UpdateViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    updateViewModel: UpdateViewModel,
    onSearch: () -> Unit,
    onOpen: (TrackEntity) -> Unit,
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val selectedModel by viewModel.selectedModel.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(false) }
    var showUpdates by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<TrackEntity?>(null) }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Karaokez") },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            BadgedBox(badge = { if (updateState.available != null) Badge() }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Menu")
                            }
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Modelo de separação") },
                                leadingIcon = { Icon(AppIcons.Tune, null) },
                                onClick = { menuOpen = false; showSettings = true },
                            )
                            DropdownMenuItem(
                                text = { Text(if (updateState.available != null) "Atualização disponível" else "Verificar atualizações") },
                                leadingIcon = { Icon(Icons.Filled.Refresh, null) },
                                onClick = {
                                    menuOpen = false
                                    if (updateState.available == null) updateViewModel.check()
                                    showUpdates = true
                                },
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onSearch,
                icon = { Icon(Icons.Filled.Search, contentDescription = null) },
                text = { Text("Buscar música") },
            )
        },
    ) { padding ->
        val list = items
        val update = updateState.available
        when {
            list == null -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() && update == null -> EmptyLibrary(Modifier.padding(padding), onSearch)
            else -> LazyColumn(
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + 96.dp,
                ),
            ) {
                if (update != null) {
                    item(key = "update") {
                        UpdateBanner(update.versionCode, onClick = { showUpdates = true })
                    }
                }
                items(list, key = { it.track.videoId }) { item ->
                    LibraryRow(
                        item = item,
                        onClick = { if (item.track.status == TrackStatus.READY) onOpen(item.track) },
                        onRetry = { viewModel.retry(item.track) },
                        onDelete = { pendingDelete = item.track },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    if (showUpdates) {
        UpdateDialog(updateViewModel, onDismiss = { showUpdates = false })
    }

    if (showSettings) {
        ModelDialog(
            selected = selectedModel,
            isDownloaded = viewModel::isModelDownloaded,
            onSelect = viewModel::selectModel,
            onDismiss = { showSettings = false },
        )
    }

    pendingDelete?.let { track ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Apagar \"${track.title}\"?") },
            text = { Text("O instrumental e a letra salvos serão removidos do aparelho.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(track)
                    pendingDelete = null
                }) { Text("Apagar") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun LibraryRow(
    item: LibraryItem,
    onClick: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = item.track
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .animateContentSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(track.thumbnailPath, track.thumbnailUrl, RoundedCornerShape(12.dp), 64.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(track.artist.ifBlank { null }, formatDuration(track.durationMs).takeIf { track.durationMs > 0 })
                    .joinToString(" • "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            StatusLine(item, onRetry)
        }
        Box {
            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Opções") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (track.status != TrackStatus.READY || item.isInterrupted) {
                    DropdownMenuItem(
                        text = { Text("Processar de novo") },
                        leadingIcon = { Icon(Icons.Filled.Refresh, null) },
                        onClick = { menuOpen = false; onRetry() },
                    )
                }
                DropdownMenuItem(
                    text = { Text(if (item.progress != null) "Cancelar e apagar" else "Apagar") },
                    leadingIcon = { Icon(Icons.Filled.Delete, null) },
                    onClick = { menuOpen = false; onDelete() },
                )
            }
        }
    }
}

@Composable
private fun StatusLine(item: LibraryItem, onRetry: () -> Unit) {
    val progress = item.progress
    when {
        progress != null -> {
            val animated by animateFloatAsState(progress.progress, label = "progress")
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { animated }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Text(
                "${progress.stage.label} • ${(progress.progress * 100).toInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        item.isInterrupted || item.track.status == TrackStatus.FAILED -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 4.dp).clickable(onClick = onRetry),
        ) {
            Icon(Icons.Filled.Warning, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(6.dp))
            Text(
                (if (item.isInterrupted) "Interrompido" else item.track.error ?: "Falhou") + " • tocar para tentar de novo",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        item.track.lyrics == null -> Text(
            "Sem letra • abra para buscar",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun UpdateBanner(versionCode: Int, onClick: () -> Unit) {
    ElevatedCard(
        onClick = onClick,
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Refresh, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Nova versão disponível",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    "Build $versionCode • toque para atualizar",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun EmptyLibrary(modifier: Modifier, onSearch: () -> Unit) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(AppIcons.Mic, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Nenhum karaokê ainda", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Busque uma música, o app tira a voz e salva o instrumental com a letra sincronizada.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        TextButton(onClick = onSearch) { Text("Buscar música") }
    }
}

@Composable
private fun ModelDialog(
    selected: SeparationModel,
    isDownloaded: (SeparationModel) -> Boolean,
    onSelect: (SeparationModel) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modelo de separação") },
        text = {
            Column {
                SeparationModel.entries.forEach { model ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = model == selected, role = Role.RadioButton) { onSelect(model) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = model == selected, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(model.label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                model.description + if (isDownloaded(model)) "" else
                                    " Download de ${model.sizeBytes / 1_000_000} MB na primeira vez.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}
