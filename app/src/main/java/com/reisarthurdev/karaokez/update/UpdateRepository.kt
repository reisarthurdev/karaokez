package com.reisarthurdev.karaokez.update

import android.content.Context
import androidx.core.content.edit
import com.reisarthurdev.karaokez.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

data class AppUpdate(
    val versionCode: Int,
    val title: String,
    val notes: String,
    val assetId: Long,
    val sizeBytes: Long,
)

sealed interface UpdateCheck {
    data class Available(val update: AppUpdate) : UpdateCheck
    data object UpToDate : UpdateCheck
    /** O repo é privado: a API do GitHub responde 404 sem um token válido. */
    data object NeedsToken : UpdateCheck
    data class Failed(val message: String) : UpdateCheck
}

/**
 * Atualização do próprio app pela release "latest" do GitHub (publicada pelo workflow).
 * A versão é o número do build do Actions, que também é o versionCode do APK.
 */
class UpdateRepository(context: Context, private val client: OkHttpClient) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val downloadDir = File(context.cacheDir, "updates")
    private val json = Json { ignoreUnknownKeys = true }

    val currentVersion: Int get() = BuildConfig.VERSION_CODE

    var token: String?
        get() = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit { putString(KEY_TOKEN, value?.trim()) }

    suspend fun check(): UpdateCheck = withContext(Dispatchers.IO) {
        try {
            val request = apiRequest("$API/releases/tags/$TAG", "application/vnd.github+json")
            client.newCall(request).execute().use { response ->
                when {
                    // Repo privado sem token (ou token inválido/sem acesso) cai aqui.
                    response.code in AUTH_ERRORS -> return@withContext UpdateCheck.NeedsToken
                    !response.isSuccessful -> return@withContext UpdateCheck.Failed("GitHub respondeu HTTP ${response.code}")
                }
                val release = json.decodeFromString<Release>(response.body!!.string())
                val asset = release.assets.firstOrNull { it.name.endsWith(".apk") }
                    ?: return@withContext UpdateCheck.Failed("A release não tem APK")
                val version = VERSION_REGEX.find(release.name.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                    ?: VERSION_REGEX.find(asset.name)?.groupValues?.get(1)?.toIntOrNull()
                    ?: return@withContext UpdateCheck.Failed("Não consegui ler a versão da release")
                if (version <= currentVersion) {
                    UpdateCheck.UpToDate
                } else {
                    UpdateCheck.Available(
                        AppUpdate(version, release.name.orEmpty(), release.body.orEmpty(), asset.id, asset.size),
                    )
                }
            }
        } catch (e: IOException) {
            UpdateCheck.Failed(e.message ?: "Sem conexão")
        }
    }

    /** Baixa o APK (pela API, que funciona com repo privado + token) e devolve o arquivo. */
    suspend fun download(update: AppUpdate, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        downloadDir.deleteRecursively()
        downloadDir.mkdirs()
        val target = File(downloadDir, "karaokez-${update.versionCode}.apk")
        // A API redireciona para um link assinado do S3; o OkHttp não repassa o token nesse redirect.
        val request = apiRequest("$API/releases/assets/${update.assetId}", "application/octet-stream")
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Falha no download (HTTP ${response.code})")
            val body = response.body ?: throw IOException("Download vazio")
            val total = body.contentLength().takeIf { it > 0 } ?: update.sizeBytes
            body.byteStream().use { input ->
                target.outputStream().use { output ->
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
        target
    }

    private fun apiRequest(url: String, accept: String): Request =
        Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("X-GitHub-Api-Version", "2022-11-28")
            .apply { token?.let { header("Authorization", "Bearer $it") } }
            .build()

    @Serializable
    private data class Release(
        val name: String? = null,
        val body: String? = null,
        val assets: List<Asset> = emptyList(),
    )

    @Serializable
    private data class Asset(
        val id: Long,
        val name: String,
        val size: Long = 0,
        @SerialName("browser_download_url") val url: String? = null,
    )

    companion object {
        const val REPO = "reisarthurdev/karaokez"
        private const val API = "https://api.github.com/repos/$REPO"
        private const val TAG = "latest"
        private const val KEY_TOKEN = "github_token"
        private val AUTH_ERRORS = setOf(401, 403, 404)
        private val VERSION_REGEX = Regex("(?:build |karaokez-)(\\d+)")
    }
}
