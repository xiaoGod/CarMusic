package com.xiao.cardmusic.ui

import android.icu.text.Transliterator
import com.xiao.cardmusic.model.Song
import java.util.WeakHashMap

data class SongSearchResult(
    val song: Song,
    val titleHighlight: IntRange? = null,
    val artistHighlight: IntRange? = null,
)

object SongSearchMatcher {
    private val transliterator = runCatching {
        Transliterator.getInstance("Han-Latin/Names; Latin-ASCII")
    }.getOrNull()
    private val indexCache = WeakHashMap<Song, SongIndex>()

    fun filter(songs: List<Song>, query: String): List<SongSearchResult> {
        val searchQuery = SearchQuery.from(query)
        if (searchQuery.isBlank) return songs.map { SongSearchResult(it) }

        return songs
            .mapIndexedNotNull { index, song ->
                val match = matchSong(song, searchQuery) ?: return@mapIndexedNotNull null
                SearchResult(song, match, index)
            }
            .sortedWith(compareBy<SearchResult> { it.match.score }.thenBy { it.index })
            .map { result ->
                SongSearchResult(
                    song = result.song,
                    titleHighlight = result.match.titleHighlight,
                    artistHighlight = result.match.artistHighlight,
                )
            }
    }

    private fun matchSong(song: Song, query: SearchQuery): SongMatch? {
        val index = indexCache.getOrPut(song) { SongIndex.from(song) }
        val titleMatch = index.title.match(query, TITLE_SCORE_OFFSET)
        val artistMatch = index.artist.match(query, ARTIST_SCORE_OFFSET)
        val displayNameMatch = index.displayName.match(query, DISPLAY_NAME_SCORE_OFFSET)
        val best = listOfNotNull(titleMatch, artistMatch, displayNameMatch).minByOrNull { it.score }
            ?: return null

        return SongMatch(
            score = best.score,
            titleHighlight = titleMatch?.highlight?.takeIf { titleMatch.score == best.score },
            artistHighlight = artistMatch?.highlight?.takeIf { artistMatch.score == best.score },
        )
    }

    private data class SearchQuery(
        val raw: String,
        val letters: String,
        val hasChinese: Boolean,
    ) {
        val isBlank: Boolean = raw.isBlank() && letters.isBlank()

        companion object {
            fun from(query: String): SearchQuery {
                val raw = query.lowercase().filterNot { it.isWhitespace() }
                return SearchQuery(
                    raw = raw,
                    letters = pinyin(query).filter { it.isLetterOrDigit() },
                    hasChinese = query.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN },
                )
            }
        }
    }

    private data class SongIndex(
        val title: FieldIndex,
        val artist: FieldIndex,
        val displayName: FieldIndex,
    ) {
        companion object {
            fun from(song: Song): SongIndex {
                return SongIndex(
                    title = FieldIndex.from(song.title),
                    artist = FieldIndex.from(song.artist),
                    displayName = FieldIndex.from(song.displayName),
                )
            }
        }
    }

    private data class FieldIndex(
        val original: String,
        val normalized: String,
        val tokens: List<PinyinToken>,
    ) {
        private val initials: String = tokens.joinToString(separator = "") { it.initial.toString() }
        private val compactPinyin: String = tokens.joinToString(separator = "") { it.pinyin }

        fun match(query: SearchQuery, scoreOffset: Int): FieldMatch? {
            val rawHighlight = originalHighlight(query.raw)
            if (rawHighlight != null) {
                return FieldMatch(scoreOffset + 1, rawHighlight)
            }

            if (!query.hasChinese && query.letters.isNotEmpty()) {
                initialsHighlight(query.letters)?.let { highlight ->
                    return FieldMatch(scoreOffset, highlight)
                }
                fullPinyinPrefixHighlight(query.letters)?.let { highlight ->
                    return FieldMatch(scoreOffset + 4, highlight)
                }
                if (query.letters.length >= MIN_FULL_PINYIN_CONTAINS_LENGTH) {
                    fullPinyinContainsHighlight(query.letters)?.let { highlight ->
                        return FieldMatch(scoreOffset + 5, highlight)
                    }
                }
            }

            if (query.raw.isNotEmpty() && normalized.contains(query.raw)) {
                return FieldMatch(scoreOffset + 6, null)
            }
            if (query.letters.isNotEmpty() && compactPinyin.contains(query.letters) &&
                query.letters.length >= MIN_FULL_PINYIN_CONTAINS_LENGTH
            ) {
                return FieldMatch(scoreOffset + 7, null)
            }
            return null
        }

        private fun originalHighlight(rawQuery: String): IntRange? {
            if (rawQuery.isBlank()) return null
            val start = original.lowercase().indexOf(rawQuery)
            return if (start >= 0) start until start + rawQuery.length else null
        }

        private fun initialsHighlight(query: String): IntRange? {
            val start = initials.indexOf(query)
            if (start < 0) return null
            return tokenRange(start, query.length)
        }

        private fun fullPinyinPrefixHighlight(query: String): IntRange? {
            if (!compactPinyin.startsWith(query)) return null
            return pinyinRangeToOriginal(0, query.length)
        }

        private fun fullPinyinContainsHighlight(query: String): IntRange? {
            val start = compactPinyin.indexOf(query)
            if (start < 0) return null
            return pinyinRangeToOriginal(start, query.length)
        }

        private fun tokenRange(startToken: Int, tokenCount: Int): IntRange? {
            val selected = tokens.drop(startToken).take(tokenCount)
            if (selected.isEmpty()) return null
            return selected.first().originalIndex..selected.last().originalIndex
        }

        private fun pinyinRangeToOriginal(start: Int, length: Int): IntRange? {
            var cursor = 0
            var firstIndex: Int? = null
            var lastIndex: Int? = null
            val end = start + length
            tokens.forEach { token ->
                val tokenStart = cursor
                val tokenEnd = cursor + token.pinyin.length
                if (tokenEnd > start && tokenStart < end) {
                    firstIndex = firstIndex ?: token.originalIndex
                    lastIndex = token.originalIndex
                }
                cursor = tokenEnd
            }
            return if (firstIndex != null && lastIndex != null) firstIndex!!..lastIndex!! else null
        }

        companion object {
            fun from(text: String): FieldIndex {
                return FieldIndex(
                    original = text,
                    normalized = text.lowercase().filterNot { it.isWhitespace() },
                    tokens = text.mapIndexedNotNull { index, char -> PinyinToken.from(index, char) },
                )
            }
        }
    }

    private data class PinyinToken(
        val originalIndex: Int,
        val pinyin: String,
        val initial: Char,
    ) {
        companion object {
            fun from(index: Int, char: Char): PinyinToken? {
                if (!char.isLetterOrDigit()) return null
                val pinyin = pinyin(char.toString()).filter { it.isLetterOrDigit() }
                val normalized = pinyin.ifBlank { char.lowercaseChar().toString() }
                return PinyinToken(
                    originalIndex = index,
                    pinyin = normalized,
                    initial = normalized.first(),
                )
            }
        }
    }

    private data class FieldMatch(
        val score: Int,
        val highlight: IntRange?,
    )

    private data class SongMatch(
        val score: Int,
        val titleHighlight: IntRange?,
        val artistHighlight: IntRange?,
    )

    private data class SearchResult(
        val song: Song,
        val match: SongMatch,
        val index: Int,
    )

    private fun pinyin(text: String): String {
        return (transliterator?.transliterate(text) ?: text).lowercase()
    }

    private const val TITLE_SCORE_OFFSET = 0
    private const val ARTIST_SCORE_OFFSET = 20
    private const val DISPLAY_NAME_SCORE_OFFSET = 40
    private const val MIN_FULL_PINYIN_CONTAINS_LENGTH = 3
}
