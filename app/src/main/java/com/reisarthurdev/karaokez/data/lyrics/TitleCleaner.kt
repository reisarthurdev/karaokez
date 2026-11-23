package com.reisarthurdev.karaokez.data.lyrics

/** Limpa títulos de vídeo do YouTube ("Artista - Música (Official Video) [4K]") para buscar letra. */
object TitleCleaner {
    private val bracketJunk = Regex(
        "[(\\[][^)\\]]*(official|oficial|video|vídeo|clipe|clip|audio|áudio|lyric|letra|visualizer|" +
            "remaster|hd|4k|mv|live|ao vivo|ft\\.|feat\\.)[^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE,
    )
    private val trailingFeat = Regex("\\s+(ft\\.?|feat\\.?|featuring)\\s+.*$", RegexOption.IGNORE_CASE)
    private val separators = Regex("\\s+[-–—|]\\s+")

    fun cleanTitle(title: String): String =
        title.replace(bracketJunk, "")
            .replace(trailingFeat, "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()

    fun cleanArtist(artist: String): String =
        artist.removeSuffix(" - Topic")
            .replace(Regex("\\s*VEVO$", RegexOption.IGNORE_CASE), "")
            .split(",", " & ", " e ", " x ", " • ").first()
            .trim()

    /** "Artista - Música" → (Artista, Música). Null se o título não tiver esse formato. */
    fun splitArtistTitle(title: String): Pair<String, String>? {
        val parts = title.split(separators, limit = 2)
        if (parts.size != 2 || parts.any { it.isBlank() }) return null
        return parts[0].trim() to parts[1].trim()
    }
}
