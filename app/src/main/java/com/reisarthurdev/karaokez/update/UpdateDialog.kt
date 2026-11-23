package com.reisarthurdev.karaokez.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Tela de atualização: verificar, baixar e abrir o instalador do APK novo. */
@Composable
fun UpdateDialog(viewModel: UpdateViewModel, onDismiss: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var editingToken by remember { mutableStateOf(false) }
    var tokenInput by remember { mutableStateOf("") }
    val askToken = editingToken || state.result == UpdateCheck.NeedsToken

    val install = install@{
        val apk = state.downloaded ?: return@install
        if (ApkInstaller.canInstall(context)) ApkInstaller.install(context, apk)
        else ApkInstaller.openInstallPermissionSettings(context)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Atualizações") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text("Versão instalada: build ${viewModel.currentVersion}", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                when {
                    askToken -> TokenForm(tokenInput) { tokenInput = it }
                    state.checking -> CircularProgressIndicator()
                    else -> ResultContent(state)
                }
                state.downloadProgress?.let { progress ->
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("Baixando… ${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                }
                state.downloadError?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
                if (state.downloaded != null && !ApkInstaller.canInstall(context)) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Libere \"instalar apps desconhecidos\" para o karaokez e toque em Instalar de novo.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            when {
                askToken -> TextButton(
                    enabled = tokenInput.isNotBlank(),
                    onClick = {
                        viewModel.saveToken(tokenInput)
                        editingToken = false
                        tokenInput = ""
                    },
                ) { Text("Salvar e verificar") }
                state.downloaded != null -> TextButton(onClick = install) { Text("Instalar") }
                state.available != null -> TextButton(
                    enabled = state.downloadProgress == null,
                    onClick = viewModel::download,
                ) { Text("Baixar e instalar") }
                else -> TextButton(enabled = !state.checking, onClick = viewModel::check) { Text("Verificar") }
            }
        },
        dismissButton = {
            if (state.hasToken && !askToken) {
                TextButton(onClick = { editingToken = true }) { Text("Trocar token") }
            } else {
                TextButton(onClick = { if (editingToken) editingToken = false else onDismiss() }) { Text("Fechar") }
            }
        },
    )
}

@Composable
private fun ResultContent(state: UpdateUiState) {
    when (val result = state.result) {
        null -> Unit
        UpdateCheck.UpToDate -> Text("Você está na versão mais recente.")
        UpdateCheck.NeedsToken -> Unit // tratado pelo formulário de token
        is UpdateCheck.Failed -> Text("Não deu para verificar: ${result.message}", color = MaterialTheme.colorScheme.error)
        is UpdateCheck.Available -> {
            Text("Build ${result.update.versionCode} disponível", style = MaterialTheme.typography.titleMedium)
            if (result.update.notes.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(result.update.notes, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "${result.update.sizeBytes / 1_000_000} MB",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TokenForm(value: String, onChange: (String) -> Unit) {
    Text(
        "O repositório é privado, então o app precisa de um token do GitHub para ler as releases. " +
            "Crie em github.com/settings/personal-access-tokens um token fine-grained só para o repo " +
            "karaokez com permissão Contents: Read-only.",
        style = MaterialTheme.typography.bodySmall,
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        label = { Text("Token (github_pat_…)") },
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
}
