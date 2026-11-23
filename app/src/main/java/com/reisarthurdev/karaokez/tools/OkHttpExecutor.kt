package com.reisarthurdev.karaokez.tools

import com.reisarthurdev.karaokez.ytapi.HttpExecutor
import com.reisarthurdev.karaokez.ytapi.HttpResult
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** HTTP do app emprestado ao plugin do YouTube. */
class OkHttpExecutor(private val client: OkHttpClient) : HttpExecutor {
    override fun execute(
        method: String,
        url: String,
        headers: Map<String, List<String>>,
        body: ByteArray?,
    ): HttpResult {
        // OkHttp exige corpo em POST/PUT/PATCH, mesmo vazio.
        val requestBody = body?.toRequestBody()
            ?: if (method in METHODS_WITH_BODY) ByteArray(0).toRequestBody() else null
        val builder = Request.Builder().url(url).method(method, requestBody)
        headers.forEach { (name, values) ->
            builder.removeHeader(name)
            values.forEach { builder.addHeader(name, it) }
        }
        client.newCall(builder.build()).execute().use { response ->
            return HttpResult(
                response.code,
                response.message,
                response.headers.toMultimap(),
                response.body?.string(),
                response.request.url.toString(),
            )
        }
    }

    private companion object {
        val METHODS_WITH_BODY = setOf("POST", "PUT", "PATCH")
    }
}
