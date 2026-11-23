package com.reisarthurdev.karaokez.data.youtube

import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.io.IOException

/** Erro HTTP com o código, para o download decidir se tenta outro stream. */
class HttpStatusException(val code: Int) : IOException("Falha no download do áudio (HTTP $code)")

/**
 * Como pedir URLs `videoplayback` do YouTube, copiado do YoutubeHttpDataSource do NewPipe:
 * POST com corpo "x\u0000", parâmetro `rn` (nº do pedido), User-Agent do cliente que gerou a
 * URL (visionOS) e sem compressão. O intervalo vai no header Range.
 */
object YouTubeStreams {
    val POST_BODY = byteArrayOf(0x78, 0)

    fun userAgentFor(url: String): String =
        if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) {
            YoutubeParsingHelper.getVisionOsUserAgent(null)
        } else {
            NewPipeDownloader.USER_AGENT
        }

    fun withRequestNumber(url: String, rn: Int): String =
        if (url.contains("&rn=")) url else "$url&rn=$rn"

    /** Tamanho total, quando a URL traz o parâmetro `clen`. */
    fun contentLength(url: String): Long? =
        Regex("[?&]clen=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()

    fun headers(url: String): Map<String, String> = mapOf(
        "User-Agent" to userAgentFor(url),
        "Accept-Encoding" to "identity",
        "TE" to "trailers",
    )

    fun request(url: String, rn: Int): Request.Builder =
        Request.Builder()
            .url(withRequestNumber(url, rn))
            .apply { headers(url).forEach { (k, v) -> header(k, v) } }
            .post(POST_BODY.toRequestBody())
}
