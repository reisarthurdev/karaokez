package com.reisarthurdev.karaokez.data.youtube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.File
import java.io.IOException

data class SongResult(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationSec: Long,
    val thumbnailUrl: String?,
)

data class SearchPage(val items: List<SongResult>, val next: Page?)

enum class SearchMode(val contentFilter: String) {
    SONGS(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
    VIDEOS(YoutubeSearchQueryHandlerFactory.VIDEOS),
}

/**
 * Busca e download de áudio via InnerTube (a API interna do YouTube / YouTube Music),
 * usando o NewPipeExtractor. A YouTube Data API v3 não serve aqui: ela exige chave e não
 * entrega o stream de áudio.
 */
class YouTubeRepository(private val client: OkHttpClient) {
    private val service = ServiceList.YouTube

    init {
        NewPipe.init(NewPipeDownloader(client), Localization("pt", "BR"), ContentCountry("BR"))
    }

    suspend fun search(query: String, mode: SearchMode, page: Page? = null): SearchPage =
        withContext(Dispatchers.IO) {
            val handler = service.searchQHFactory.fromQuery(query, listOf(mode.contentFilter), "")
            val (items, next) = if (page == null) {
                val info = SearchInfo.getInfo(service, handler)
                info.relatedItems to info.nextPage
            } else {
                val more = SearchInfo.getMoreItems(service, handler, page)
                more.items to more.nextPage
            }
            SearchPage(
                items = items.mapNotNull { it.toSongResult() },
                next = next?.takeIf { Page.isValid(it) },
            )
        }

    /** Baixa a melhor trilha de áudio do vídeo para [target]. Retorna o formato baixado. */
    suspend fun downloadAudio(
        videoId: String,
        target: File,
        onProgress: suspend (Float) -> Unit,
    ): MediaFormat? = withContext(Dispatchers.IO) {
        val info = StreamInfo.getInfo(service, "https://www.youtube.com/watch?v=$videoId")
        val stream = pickAudioStream(info.audioStreams)
            ?: throw IOException("Nenhum stream de áudio disponível para este vídeo")
        downloadRanged(stream.content, target, onProgress)
        stream.format
    }

    /** Prefere M4A/AAC (44.1 kHz, que é a taxa do modelo) com maior bitrate e faixa original. */
    private fun pickAudioStream(streams: List<AudioStream>): AudioStream? {
        val candidates = streams.filter {
            it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                (it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL)
        }.ifEmpty { streams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP } }

        return candidates
            .sortedWith(
                compareByDescending<AudioStream> { it.format == MediaFormat.M4A }
                    .thenByDescending { it.averageBitrate },
            )
            .firstOrNull()
    }

    /**
     * Download em blocos usando o parâmetro `range`, do mesmo jeito que o player do NewPipe faz:
     * pedidos grandes de uma vez são estrangulados pelo YouTube.
     */
    private suspend fun downloadRanged(url: String, target: File, onProgress: suspend (Float) -> Unit) {
        val total = Regex("[?&]clen=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()
        val userAgent = if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) {
            YoutubeParsingHelper.getVisionOsUserAgent(null)
        } else {
            NewPipeDownloader.USER_AGENT
        }
        target.parentFile?.mkdirs()
        var position = 0L
        var requestNumber = 0
        target.outputStream().buffered().use { out ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val end = if (total != null) minOf(position + CHUNK_BYTES, total) - 1 else position + CHUNK_BYTES - 1
                if (total != null && position >= total) break
                val request = Request.Builder()
                    .url("$url&rn=${requestNumber++}&range=$position-$end")
                    .header("User-Agent", userAgent)
                    .post(POST_BODY.toRequestBody())
                    .build()
                val received = client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("Falha no download do áudio (HTTP ${response.code})")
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

    private fun InfoItem.toSongResult(): SongResult? {
        if (this !is StreamInfoItem) return null
        val id = runCatching { service.streamLHFactory.getId(url) }.getOrNull() ?: return null
        return SongResult(
            videoId = id,
            title = name,
            artist = uploaderName.orEmpty().removeSuffix(" - Topic"),
            durationSec = duration,
            thumbnailUrl = bestThumbnail(),
        )
    }

    private fun StreamInfoItem.bestThumbnail(): String? {
        val url = thumbnails.maxByOrNull { it.height }?.url ?: return null
        // Capas do YouTube Music vêm minúsculas (=w60-h60); pede uma versão grande.
        return url.replace(Regex("=w\\d+-h\\d+"), "=w720-h720")
    }

    private companion object {
        const val CHUNK_BYTES = 1L shl 20 // 1 MiB por pedido
        val POST_BODY = byteArrayOf(0x78, 0)
    }
}
