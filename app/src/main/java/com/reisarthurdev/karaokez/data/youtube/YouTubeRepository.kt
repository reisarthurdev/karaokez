package com.reisarthurdev.karaokez.data.youtube

import com.reisarthurdev.karaokez.tools.ToolsManager
import com.reisarthurdev.karaokez.ytapi.AudioStreamInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException

data class SongResult(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationSec: Long,
    val thumbnailUrl: String?,
)

/** [next] é opaco (objeto do plugin); só serve para pedir a página seguinte. */
data class SearchPage(val items: List<SongResult>, val next: Any?)

enum class SearchMode { SONGS, VIDEOS }

/**
 * Busca e download de áudio via InnerTube (a API interna do YouTube / YouTube Music). A parte
 * que conversa com o YouTube é o plugin NewPipeExtractor (atualizável, ver [ToolsManager]);
 * aqui fica só a lógica do app: escolher o stream e baixar.
 */
class YouTubeRepository(private val client: OkHttpClient, private val tools: ToolsManager) {

    suspend fun search(query: String, mode: SearchMode, page: Any? = null): SearchPage =
        withContext(Dispatchers.IO) {
            val result = tools.backend().search(query, mode == SearchMode.SONGS, page)
            SearchPage(
                items = result.items.map {
                    SongResult(it.videoId, it.title, it.artist, it.durationSec, it.thumbnailUrl)
                },
                next = result.nextPage,
            )
        }

    /** Streams de áudio do vídeo, do melhor para o pior (usado no download e na prévia). */
    suspend fun audioStreams(videoId: String): List<AudioStreamInfo> = withContext(Dispatchers.IO) {
        rankAudioStreams(tools.backend().audioStreams(videoId)).ifEmpty {
            throw IOException("Nenhum stream de áudio disponível para este vídeo")
        }
    }

    /** User-Agent exigido pela URL de stream (síncrono: o plugin já está carregado nessa hora). */
    fun userAgentFor(url: String): String =
        tools.loadedBackend()?.userAgentFor(url) ?: YouTubeStreams.BROWSER_USER_AGENT

    /**
     * Baixa a melhor trilha de áudio do vídeo para [target]. Se o YouTube recusar um stream
     * (403), tenta o próximo; se todos falharem, extrai URLs novas uma vez e tenta de novo.
     */
    suspend fun downloadAudio(
        videoId: String,
        target: File,
        onProgress: suspend (Float) -> Unit,
    ): Unit = withContext(Dispatchers.IO) {
        var lastError: IOException? = null
        repeat(EXTRACTION_ATTEMPTS) {
            for (stream in audioStreams(videoId)) {
                try {
                    downloadRanged(stream.url, target, onProgress)
                    return@withContext
                } catch (e: HttpStatusException) {
                    if (e.code != 403 && e.code != 410) throw e
                    lastError = e
                }
            }
        }
        throw lastError ?: IOException("Falha no download do áudio")
    }

    /** Prefere M4A/AAC (44.1 kHz, que é a taxa do modelo) com maior bitrate e faixa original. */
    private fun rankAudioStreams(streams: List<AudioStreamInfo>): List<AudioStreamInfo> {
        val original = streams.filter { it.original }
        return original.ifEmpty { streams }.sortedWith(
            compareByDescending<AudioStreamInfo> { it.format == "m4a" }
                .thenByDescending { it.averageBitrate },
        )
    }

    /**
     * Download em blocos de 1 MiB com header Range, POST e parâmetro `rn`: exatamente o que o
     * player do NewPipe faz com as URLs do cliente visionOS (com `range=` na URL o YouTube dá 403).
     */
    private suspend fun downloadRanged(url: String, target: File, onProgress: suspend (Float) -> Unit) {
        val total = YouTubeStreams.contentLength(url)
        val userAgent = userAgentFor(url)
        target.parentFile?.mkdirs()
        var position = 0L
        var requestNumber = 0
        target.outputStream().buffered().use { out ->
            while (total == null || position < total) {
                currentCoroutineContext().ensureActive()
                val end = position + CHUNK_BYTES - 1
                val request = YouTubeStreams.request(url, requestNumber++, userAgent)
                    .header("Range", "bytes=$position-${if (total != null) minOf(end, total - 1) else end}")
                    .build()
                val received = client.newCall(request).execute().use { response ->
                    if (response.code == 416) return@use 0L // passou do fim (tamanho desconhecido)
                    if (!response.isSuccessful) throw HttpStatusException(response.code)
                    val body = response.body ?: throw IOException("Resposta vazia do YouTube")
                    body.byteStream().use { it.copyTo(out) }
                }
                position += received
                total?.let { onProgress((position.toFloat() / it).coerceIn(0f, 1f)) }
                if (received == 0L || (total == null && received < CHUNK_BYTES)) break
            }
        }
        if (position == 0L) throw IOException("Download do áudio veio vazio")
    }

    private companion object {
        const val CHUNK_BYTES = 1L shl 20 // 1 MiB por pedido
        const val EXTRACTION_ATTEMPTS = 2
    }
}
