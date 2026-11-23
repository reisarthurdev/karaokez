package com.reisarthurdev.karaokez.data.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.abs

@Serializable
data class LrcLibTrack(
    val id: Long,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean = false,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
)

data class FetchedLyrics(val text: String, val synced: Boolean)

/** Letras do LRCLIB (gratuito, sem chave), a mesma fonte principal que o Metrolist usa. */
class LyricsRepository(private val client: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Tenta achar a melhor letra para a música; prefere sincronizada e duração próxima. */
    suspend fun find(title: String, artist: String, durationSec: Long): FetchedLyrics? =
        withContext(Dispatchers.IO) {
            val cleanTitle = TitleCleaner.cleanTitle(title)
            val cleanArtist = TitleCleaner.cleanArtist(artist)
            val (splitArtist, splitTitle) = TitleCleaner.splitArtistTitle(cleanTitle) ?: (cleanArtist to cleanTitle)

            val attempts = listOf(
                { exact(cleanTitle, cleanArtist, durationSec) },
                { best(search(trackName = cleanTitle, artistName = cleanArtist), durationSec) },
                { best(search(trackName = splitTitle, artistName = splitArtist), durationSec) },
                { best(search(query = "$cleanArtist $cleanTitle"), durationSec) },
            )
            for (attempt in attempts) {
                val track = runCatching { attempt() }.getOrNull() ?: continue
                track.toFetched()?.let { return@withContext it }
            }
            null
        }

    /** Busca livre (usada pela tela "buscar letra" do player). */
    suspend fun searchManual(query: String): List<LrcLibTrack> = withContext(Dispatchers.IO) {
        search(query = query).filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
    }

    private fun exact(title: String, artist: String, durationSec: Long): LrcLibTrack? {
        val url = BASE.newBuilder().addPathSegments("api/get")
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .apply { if (durationSec > 0) addQueryParameter("duration", durationSec.toString()) }
            .build()
        return get(url)?.let { json.decodeFromString<LrcLibTrack>(it) }
    }

    private fun search(query: String? = null, trackName: String? = null, artistName: String? = null): List<LrcLibTrack> {
        val url = BASE.newBuilder().addPathSegments("api/search").apply {
            query?.let { addQueryParameter("q", it) }
            trackName?.let { addQueryParameter("track_name", it) }
            artistName?.takeIf { it.isNotBlank() }?.let { addQueryParameter("artist_name", it) }
        }.build()
        return get(url)?.let { json.decodeFromString<List<LrcLibTrack>>(it) }.orEmpty()
    }

    private fun best(results: List<LrcLibTrack>, durationSec: Long): LrcLibTrack? {
        val usable = results.filter { !it.instrumental && (it.syncedLyrics != null || it.plainLyrics != null) }
        fun durationDiff(t: LrcLibTrack) = if (durationSec > 0 && t.duration != null) abs(t.duration - durationSec) else 0.0
        return usable
            .filter { durationSec <= 0 || it.duration == null || durationDiff(it) <= MAX_DURATION_DIFF_SEC }
            .sortedWith(compareBy<LrcLibTrack> { it.syncedLyrics.isNullOrBlank() }.thenBy { durationDiff(it) })
            .firstOrNull()
    }

    private fun get(url: HttpUrl): String? {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return response.body?.string()
        }
    }

    companion object {
        private val BASE = "https://lrclib.net".toHttpUrl()
        private const val USER_AGENT = "Karaokez/1.0 (https://github.com/reisarthurdev/karaokez)"
        private const val MAX_DURATION_DIFF_SEC = 8.0

        fun LrcLibTrack.toFetched(): FetchedLyrics? = when {
            !syncedLyrics.isNullOrBlank() -> FetchedLyrics(syncedLyrics, synced = true)
            !plainLyrics.isNullOrBlank() -> FetchedLyrics(plainLyrics, synced = false)
            else -> null
        }
    }
}
