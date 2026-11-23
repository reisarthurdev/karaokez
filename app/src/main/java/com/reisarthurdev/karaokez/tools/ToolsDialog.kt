package com.reisarthurdev.karaokez.tools

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * "Atualizar ferramentas": mostra a versão do NewPipeExtractor em uso e instala a mais nova
 * publicada no GitHub, sem reinstalar o app.
 */
@Composable
fun ToolsDialog(viewModel: ToolsViewModel, onDismiss: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val installed by viewModel.installedVersion.collectAsStateWithLifecycle()
    var editingToken by remember { mutableStateOf(false) }
    var tokenInput by remember { mutableStateOf("") }
    val askToken = editingToken || state.result == ToolsCheck.NeedsToken
    val installing = state.installProgress != null

    LaunchedEffect(Unit) { viewModel.check() }

    AlertDialog(
        onDismissRequest = { if (!installing) onDismiss() },
        title = { Text("Ferramentas") },
        text = {
            Column {
                Text(
                    "NewPipeExtractor (busca e download do YouTube): ${installed ?: "carregando…"}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                when {
                    askToken -> TokenForm(tokenInput) { tokenInput = it }
                    state.checking -> CircularProgressIndicator()
                    else -> ResultText(state)
                }
                state.installProgress?.let { progress ->
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
                state.installError?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error)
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
                state.available != null -> TextButton(enabled = !installing, onClick = viewModel::install) { Text("Atualizar") }
                else -> TextButton(onClick = onDismiss) { Text("OK") }
            }
        },
        dismissButton = {
            when {
                askToken && editingToken -> TextButton(onClick = { editingToken = false }) { Text("Cancelar") }
                state.hasToken && !askToken -> TextButton(onClick = { editingToken = true }) { Text("Trocar token") }
                else -> TextButton(enabled = !installing, onClick = onDismiss) { Text("Fechar") }
            }
        },
    )
}

@Composable
private fun ResultText(state: ToolsUiState) {
    when (val result = state.result) {
        null, ToolsCheck.NeedsToken -> Unit
        ToolsCheck.UpToDate -> Text(
            state.justInstalled?.let { "Atualizado para $it." } ?: "Já está na versão mais recente.",
            color = MaterialTheme.colorScheme.primary,
        )
        is ToolsCheck.Available -> Text("Nova versão disponível: ${result.update.version}")
        is ToolsCheck.Failed -> Text("Não deu para verificar: ${result.message}", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun TokenForm(value: String, onChange: (String) -> Unit) {
    Text(
        "O repositório é privado, então o app precisa de um token do GitHub para baixar as " +
            "ferramentas. Crie em github.com/settings/personal-access-tokens um token fine-grained " +
            "só para o repo karaokez com permissão Contents: Read-only.",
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
