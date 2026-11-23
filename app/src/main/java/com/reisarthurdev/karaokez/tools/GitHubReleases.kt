package com.reisarthurdev.karaokez.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

@Serializable
data class GitHubRelease(
    val name: String? = null,
    val body: String? = null,
    val assets: List<GitHubAsset> = emptyList(),
)

@Serializable
data class GitHubAsset(val id: Long, val name: String, val size: Long = 0)

/** Repo privado sem token (ou token inválido/sem acesso): a API responde 401/403/404. */
class GitHubAuthException : IOException("Sem acesso ao repositório")

/**
 * Leitura de releases do repo do app pela API do GitHub. Funciona com repo público e, com
 * token fine-grained (Contents: Read-only), com repo privado.
 */
class GitHubReleases(private val client: OkHttpClient, private val token: () -> String?) {
    private val json = Json { ignoreUnknownKeys = true }

    /** @throws GitHubAuthException se o repo for privado e faltar token (ou a release não existir). */
    suspend fun release(tag: String): GitHubRelease = withContext(Dispatchers.IO) {
        client.newCall(request("$API/releases/tags/$tag", "application/vnd.github+json")).execute().use { response ->
            if (response.code in AUTH_ERRORS) throw GitHubAuthException()
            if (!response.isSuccessful) throw IOException("GitHub respondeu HTTP ${response.code}")
            json.decodeFromString<GitHubRelease>(response.body!!.string())
        }
    }

    /** Baixa um asset. A API redireciona para um link do S3; o OkHttp não repassa o token. */
    suspend fun download(asset: GitHubAsset, target: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        client.newCall(request("$API/releases/assets/${asset.id}", "application/octet-stream")).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Falha no download (HTTP ${response.code})")
            val body = response.body ?: throw IOException("Download vazio")
            val total = body.contentLength().takeIf { it > 0 } ?: asset.size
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
                        if (total > 0) onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
    }

    private fun request(url: String, accept: String): Request =
        Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("X-GitHub-Api-Version", "2022-11-28")
            .apply { token()?.let { header("Authorization", "Bearer $it") } }
            .build()

    private companion object {
        const val API = "https://api.github.com/repos/reisarthurdev/karaokez"
        val AUTH_ERRORS = setOf(401, 403, 404)
    }
}
