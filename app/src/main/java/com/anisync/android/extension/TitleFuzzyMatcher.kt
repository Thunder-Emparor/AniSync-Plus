package com.anisync.android.extension

import com.anisync.android.domain.LibraryEntry
import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min

/**
 * Unified fuzzy title matcher combining:
 * - Yugen's `TitleMatcher.kt` (NFKD diacritic removal, bracket/release-noise stripping,
 *   token Jaccard, substring containment, Levenshtein edit similarity, progressive search variants)
 * - AnymeX's `SourceMapper.dart` (`tokenSetRatio` + `partialRatio` + `ratio` blend and
 *   explicit season-number extraction/agreement scoring).
 */
object TitleFuzzyMatcher {

    private val diacritics = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val brackets = Regex("[(\\[{【「『][^)\\]}】」』]*[)\\]}】」』]")
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private val releaseNoise = Regex(
        "(?i)\\b(seasons?\\s*\\d+|s\\d{1,2}(?:\\s*e\\d{1,3})?|part\\s*\\d+|cour\\s*\\d+|" +
            "\\d{3,4}p|hevc|x26[45]|h26[45]|10bit|bluray|bdrip|web\\s*dl|webrip|hdrip|" +
            "dual\\s*audio|multi\\s*audio|uncensored|official|colored|full\\s*color|raw|" +
            "dubbed|subbed|dub|sub|tv|hd|ova|ona|special|complete|series)\\b"
    )
    private val stopWords = setOf(
        "the", "a", "an", "of", "and", "or", "in", "on", "to", "for", "with", "no", "wa", "ga", "wo"
    )

    private val seasonPatterns = listOf(
        Regex("(?i)\\b(?:season|s)\\s*(\\d{1,2})\\b"),
        Regex("(?i)\\b(\\d{1,2})(?:st|nd|rd|th)\\s*season\\b"),
        Regex("(?i)\\bpart\\s*(\\d{1,2})\\b"),
        Regex("\\s(\\d{1,2})(?:st|nd|rd|th)?\\s*$")
    )

    private val romanSeasonMap = mapOf(
        "ii" to 2, "iii" to 3, "iv" to 4, "v" to 5, "vi" to 6
    )

    fun isInvalidTitle(title: String?): Boolean {
        val t = title.orEmpty().trim().lowercase()
        return t.isEmpty() || t == "?" || t == "??" || t == "null" || t == "n/a"
    }

    fun normalize(title: String): String {
        var t = Normalizer.normalize(title, Normalizer.Form.NFKD).replace(diacritics, "")
        t = t.replace(brackets, " ").lowercase()
        t = t.replace(separators, " ").trim()
        return t.removePrefix("the ").trim()
    }

    fun normalizeRelease(title: String): String {
        val base = normalize(title)
        val stripped = base.replace(releaseNoise, " ")
            .replace(separators, " ")
            .trim()
            .replace(Regex("\\s(19|20)\\d{2}$"), "")
            .trim()
        return stripped.ifEmpty { base }
    }

    fun extractSeasonNumber(title: String): Int? {
        val cleaned = title.replace(brackets, " ").trim()
        for (pattern in seasonPatterns) {
            pattern.find(cleaned)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        }
        val lastToken = normalize(cleaned).split(' ').lastOrNull()
        return romanSeasonMap[lastToken]
    }

    /**
     * Generates progressive fallback queries from specific -> cleaned -> franchise root -> key words.
     */
    fun searchVariants(rawTitle: String): List<String> {
        if (isInvalidTitle(rawTitle)) return emptyList()
        val variants = LinkedHashSet<String>()
        val trimmed = rawTitle.trim()
        variants += trimmed

        val withoutBrackets = trimmed.replace(brackets, " ").trim()
        val releaseClean = withoutBrackets
            .replace(releaseNoise, " ")
            .replace(Regex("[:：\\u2013\\u2014\\-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (releaseClean.length >= 2) variants += releaseClean

        // Franchise title before ':' or ' - ' or ' — ' (e.g. "Frieren: Beyond Journey's End")
        withoutBrackets
            .split(Regex("\\s*[:：\\u2013\\u2014]\\s*|\\s+-\\s+"))
            .firstOrNull()
            ?.trim()
            ?.takeIf { it.length >= 3 }
            ?.let { variants += it }

        // Key meaningful words (non-stopwords) for partial matching fallback
        val keywords = normalizeRelease(trimmed)
            .split(' ')
            .filter { it.length >= 2 && it !in stopWords }

        if (keywords.size >= 3) {
            variants += keywords.take(3).joinToString(" ")
        }
        if (keywords.size >= 2) {
            variants += keywords.take(2).joinToString(" ")
        }
        keywords.firstOrNull { it.length >= 4 }?.let { variants += it }

        return variants.filter { it.length >= 2 }.distinct()
    }

    /**
     * Computes similarity score in [0f..1f] between two titles using both Yugen and AnymeX signals.
     */
    fun score(sourceTitle: String, targetTitle: String): Float {
        if (isInvalidTitle(sourceTitle) || isInvalidTitle(targetTitle)) return 0f
        val baseScore = scorePair(normalize(sourceTitle), normalize(targetTitle))
        val ra = normalizeRelease(sourceTitle)
        val rb = normalizeRelease(targetTitle)
        val cleanScore = if (ra != normalize(sourceTitle) || rb != normalize(targetTitle)) {
            scorePair(ra, rb)
        } else {
            baseScore
        }
        var best = max(baseScore, cleanScore)

        val sSeason = extractSeasonNumber(sourceTitle)
        val tSeason = extractSeasonNumber(targetTitle)
        if (sSeason != null || tSeason != null) {
            best = when {
                sSeason != null && tSeason != null && sSeason == tSeason -> (best + 0.12f).coerceAtMost(1f)
                sSeason != null && tSeason != null && sSeason != tSeason -> (best - 0.18f).coerceAtLeast(0f)
                else -> (best - 0.06f).coerceAtLeast(0f)
            }
        }
        return best.coerceIn(0f, 1f)
    }

    fun bestScore(sourceTitles: Collection<String>, targetTitles: Collection<String>): Float {
        var best = 0f
        for (src in sourceTitles) {
            if (isInvalidTitle(src)) continue
            for (tgt in targetTitles) {
                if (isInvalidTitle(tgt)) continue
                val s = score(src, tgt)
                if (s > best) best = s
                if (best >= 0.99f) return best
            }
        }
        return best
    }

    fun allNamesOf(entry: LibraryEntry): List<String> = listOfNotNull(
        entry.titleUserPreferred,
        entry.titleEnglish,
        entry.titleRomaji,
        entry.titleNative
    ).filter { !isInvalidTitle(it) }.distinct()

    private fun scorePair(x: String, y: String): Float {
        if (x.isEmpty() || y.isEmpty()) return 0f
        if (x == y || x.replace(" ", "") == y.replace(" ", "")) return 1f

        val tokensX = x.split(' ').filter { it.isNotEmpty() }.toSet()
        val tokensY = y.split(' ').filter { it.isNotEmpty() }.toSet()
        val overlap = tokensX.intersect(tokensY).size.toFloat()
        val union = tokensX.union(tokensY).size.coerceAtLeast(1)
        val jaccard = overlap / union

        // AnymeX tokenSetRatio-style coverage: how fully the shorter token set appears in the longer
        val minTokens = min(tokensX.size, tokensY.size).coerceAtLeast(1)
        val tokenContainment = overlap / minTokens

        // Partial substring containment ("Frieren" inside "Frieren Beyond Journeys End")
        val partial = if (min(x.length, y.length) >= 4 && (x.contains(y) || y.contains(x))) {
            (min(x.length, y.length).toFloat() / max(x.length, y.length).toFloat()) * 0.45f + 0.48f
        } else {
            0f
        }

        val edit = 1f - levenshtein(x, y).toFloat() / max(x.length, y.length).coerceAtLeast(1)

        val anymexBlend = (tokenContainment * 0.40f) + (max(partial, jaccard) * 0.30f) + (edit * 0.30f)
        return maxOf(jaccard * 0.92f, partial, edit * 0.95f, anymexBlend).coerceIn(0f, 0.99f)
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val tmp = prev
            prev = cur
            cur = tmp
        }
        return prev[b.length]
    }
}
