package com.reisarthurdev.karaokez.separation

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Baixa (uma vez) e guarda os modelos ONNX, e lembra qual modelo o usuário escolheu. */
class ModelManager(context: Context, private val client: OkHttpClient) {
    private val appContext = context.applicationContext
    private val dir = File(context.filesDir, "models").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val downloadLock = Mutex()

    private val _selected = MutableStateFlow(
        prefs.getString(KEY_MODEL, null)
            ?.let { name -> SeparationModel.entries.firstOrNull { it.name == name } }
            ?: SeparationModel.DEFAULT,
    )
    val selected: StateFlow<SeparationModel> = _selected.asStateFlow()

    fun select(model: SeparationModel) {
        prefs.edit { putString(KEY_MODEL, model.name) }
        _selected.value = model
    }

    fun isDownloaded(model: SeparationModel): Boolean =
        File(dir, model.fileName).let { it.exists() && it.length() == model.sizeBytes }

    /** Garante o modelo em disco, baixando se preciso. Seguro para chamadas concorrentes. */
    suspend fun ensure(model: SeparationModel, onProgress: suspend (Float) -> Unit): File = downloadLock.withLock {
        val file = File(dir, model.fileName)
        if (file.exists() && file.length() == model.sizeBytes) return@withLock file

        withContext(Dispatchers.IO) {
            val part = File(dir, "${model.fileName}.part")
            val request = Request.Builder().url(model.url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Falha ao baixar o modelo (HTTP ${response.code})")
                val body = response.body ?: throw IOException("Resposta vazia ao baixar o modelo")
                val total = body.contentLength().takeIf { it > 0 } ?: model.sizeBytes
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var copied = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            if (part.length() != model.sizeBytes) {
                part.delete()
                throw IOException("Modelo baixado incompleto, tente de novo")
            }
            if (!part.renameTo(file)) throw IOException("Não consegui salvar o modelo")
        }
        file
    }

    /**
     * Versão fp16 do modelo, copiada dos assets do APK na primeira vez. Null se o modelo não
     * tiver fp16 ou se o APK foi compilado sem ela (build local).
     */
    suspend fun fp16(model: SeparationModel): File? = withContext(Dispatchers.IO) {
        val asset = model.fp16Asset ?: return@withContext null
        val file = File(dir, asset.substringAfterLast('/'))
        if (file.exists()) return@withContext file
        runCatching {
            val tmp = File(dir, "${file.name}.part")
            appContext.assets.open(asset).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(file)) throw IOException("Não consegui salvar o modelo fp16")
            file
        }.getOrNull()
    }

    private companion object {
        const val KEY_MODEL = "separation_model"
    }
}
