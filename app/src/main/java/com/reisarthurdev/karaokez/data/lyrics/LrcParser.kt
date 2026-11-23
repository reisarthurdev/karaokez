package com.reisarthurdev.karaokez.data.lyrics

import androidx.compose.runtime.Immutable

@Immutable
data class LyricWord(val startMs: Long, val text: String)

/**
 * Uma linha da letra. [endMs] é quando o "preenchimento" karaokê termina; [words] só existe
 * quando o LRC é do tipo enhanced (`<mm:ss.xx>palavra`).
 */
@Immutable
data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<LyricWord>? = null,
) {
    val isInterlude: Boolean get() = text.isBlank()

    /** Fração (0..1) de caracteres já cantados em [positionMs]. */
    fun progressAt(positionMs: Long): Float {
        if (positionMs <= startMs) return 0f
        if (positionMs >= endMs) return 1f
        val w = words
        if (w.isNullOrEmpty()) return (positionMs - startMs).toFloat() / (endMs - startMs)
        // Com tempo por palavra: interpola dentro da palavra atual.
        var chars = 0
        for (i in w.indices) {
            val word = w[i]
            val wordEnd = w.getOrNull(i + 1)?.startMs ?: endMs
            if (positionMs < word.startMs) break
            if (positionMs < wordEnd) {
                val f = (positionMs - word.startMs).toFloat() / (wordEnd - word.startMs).coerceAtLeast(1)
                return (chars + word.text.length * f) / text.length.coerceAtLeast(1)
            }
            chars += word.text.length
        }
        return chars.toFloat() / text.length.coerceAtLeast(1)
    }
}

object LrcParser {
    private val timeTag = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val wordTag = Regex("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>")
    private val offsetTag = Regex("\\[offset:\\s*([+-]?\\d+)\\s*]", RegexOption.IGNORE_CASE)

    /** Tempo estimado de canto por caractere, para não "arrastar" o preenchimento em pausas longas. */
    private const val MS_PER_CHAR = 90L
    private const val MIN_LINE_MS = 1_200L

    fun parse(lrc: String, trackDurationMs: Long): List<LyricLine> {
        val offset = offsetTag.find(lrc)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        data class Raw(val time: Long, val text: String, val words: List<LyricWord>?)

        val raw = mutableListOf<Raw>()
        for (line in lrc.lineSequence()) {
            val tags = timeTag.findAll(line).toList()
            if (tags.isEmpty()) continue
            val content = line.substring(tags.last().range.last + 1)
            val words = parseWords(content, offset)
            val text = content.replace(wordTag, "").trim()
            for (tag in tags) {
                // offset positivo no LRC = letra aparece antes
                raw += Raw((toMs(tag) - offset).coerceAtLeast(0), text, words)
            }
        }
        raw.sortBy { it.time }

        return raw.mapIndexed { i, r ->
            val next = raw.getOrNull(i + 1)?.time ?: trackDurationMs.takeIf { it > r.time } ?: (r.time + 5_000)
            val estimate = maxOf(MIN_LINE_MS, r.text.length * MS_PER_CHAR * 2)
            val end = if (r.words != null) next else minOf(next, r.time + estimate)
            LyricLine(r.time, end, r.text, r.words)
        }.dropWhile { it.isInterlude && it.startMs == 0L }
    }

    /** Letra sem tempo: uma linha por linha de texto, sem destaque. */
    fun plain(text: String): List<LyricLine> =
        text.lines().map { LyricLine(-1, -1, it.trim()) }

    private fun parseWords(content: String, offset: Long): List<LyricWord>? {
        val matches = wordTag.findAll(content).toList()
        if (matches.isEmpty()) return null
        return matches.mapIndexed { i, m ->
            val textEnd = matches.getOrNull(i + 1)?.range?.first ?: content.length
            LyricWord((toMs(m) - offset).coerceAtLeast(0), content.substring(m.range.last + 1, textEnd))
        }.filter { it.text.isNotEmpty() }.let { words ->
            // Ajusta para que a soma bata com o texto "trimado" da linha.
            val trimmedLead = words.firstOrNull()?.text?.takeWhile { it.isWhitespace() }?.length ?: 0
            if (trimmedLead == 0) words else listOf(words[0].copy(text = words[0].text.drop(trimmedLead))) + words.drop(1)
        }
    }

    private fun toMs(m: MatchResult): Long {
        val min = m.groupValues[1].toLong()
        val sec = m.groupValues[2].toLong()
        val frac = m.groupValues[3]
        val ms = when (frac.length) {
            0 -> 0L
            1 -> frac.toLong() * 100
            2 -> frac.toLong() * 10
            else -> frac.take(3).toLong()
        }
        return (min * 60 + sec) * 1000 + ms
    }
}
