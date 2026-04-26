package com.xiao.cardmusic.data

import com.xiao.cardmusic.model.LyricLine

object LyricParser {
    private val lineRegex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?](.*)""")

    fun parse(content: String): List<LyricLine> {
        return content
            .lineSequence()
            .mapNotNull { rawLine ->
                val line = rawLine.trim()
                if (!line.startsWith("[")) return@mapNotNull null
                val match = lineRegex.matchEntire(line) ?: return@mapNotNull null
                val minutes = match.groupValues[1].toInt()
                val seconds = match.groupValues[2].toInt()
                val fraction = match.groupValues[3].padEnd(3, '0').take(3).ifBlank { "0" }.toInt()
                val text = match.groupValues[4].trim()
                if (text.isBlank()) return@mapNotNull null
                LyricLine(timeMs = minutes * 60_000 + seconds * 1000 + fraction, text = text)
            }
            .sortedBy { it.timeMs }
            .toList()
    }
}
