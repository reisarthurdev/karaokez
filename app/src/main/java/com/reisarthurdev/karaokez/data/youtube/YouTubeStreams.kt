package com.reisarthurdev.karaokez.data.youtube

import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Erro HTTP com o código, para o download decidir se tenta outro stream. */
class HttpStatusException(val code: Int) : IOException("Falha no download do áudio (HTTP $code)")

/**
 * Como pedir URLs `videoplayback` do YouTube, copiado do YoutubeHttpDataSource do NewPipe:
 * POST com corpo "x\u0000", parâmetro `rn` (nº do pedido), User-Agent do cliente que gerou a
 * URL (o plugin informa qual) e sem compressão. O intervalo vai no header Range.
 */
object YouTubeStreams {
    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"
    val POST_BODY = byteArrayOf(0x78, 0)

    fun withRequestNumber(url: String, rn: Int): String =
        if (url.contains("&rn=")) url else "$url&rn=$rn"

    /** Tamanho total, quando a URL traz o parâmetro `clen`. */
    fun contentLength(url: String): Long? =
        Regex("[?&]clen=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()

    fun headers(userAgent: String): Map<String, String> = mapOf(
        "User-Agent" to userAgent,
        "Accept-Encoding" to "identity",
        "TE" to "trailers",
    )

    fun request(url: String, rn: Int, userAgent: String): Request.Builder =
        Request.Builder()
            .url(withRequestNumber(url, rn))
            .apply { headers(userAgent).forEach { (k, v) -> header(k, v) } }
            .post(POST_BODY.toRequestBody())
}
