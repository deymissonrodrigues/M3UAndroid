package com.m3u.tv

import androidx.compose.runtime.Immutable
import java.text.Normalizer
import java.util.Locale
import kotlinx.serialization.Serializable

enum class TvKind { LIVE, MOVIE, SERIES }

enum class TvQuality(val label: String?, internal val score: Int) {
    UHD("4K", 40),
    FHD("Full HD", 30),
    UNKNOWN(null, 22),
    HD("HD", 20),
    SD("SD", 10),
}

@Immutable
@Serializable
data class TvItem(
    val id: Int,
    val rawTitle: String,
    val name: String,
    val year: String?,
    val category: String,
    val cover: String?,
    val relationId: String?,
    val playlistUrl: String,
    val kind: TvKind,
    val quality: TvQuality,
    val subtitled: Boolean,
    val cinemaRecording: Boolean,
    /** The number the server knows it by. Unlike [id], it survives a list refresh. */
    val streamId: String,
    val adult: Boolean = false,
) {
    /** Portuguese audio wins over resolution, and cinema recordings always come last. */
    val score: Int
        get() = quality.score + (if (subtitled) 0 else 100) - (if (cinemaRecording) 1000 else 0)
}

/** One movie, series or channel, with every version the provider has of it, best first. */
@Immutable
@Serializable
data class TvTitle(
    val key: String,
    val name: String,
    val year: String?,
    val kind: TvKind,
    val versions: List<TvItem>,
) {
    val best: TvItem get() = versions.first()
    val cover: String? get() = versions.firstNotNullOfOrNull { it.cover?.takeIf(String::isNotBlank) }
    val category: String get() = best.category
    val adult: Boolean get() = best.adult
}

private val ADULT = Regex("ADULT|\\bXXX\\b|\\+\\s?18|\\b18\\s?\\+|PORN|EROTIC|ERÓTIC")
private val BRACKETS = Regex("[\\[(]([^\\])]*)[\\])]")
private val YEAR = Regex("(?:[\\[(]|\\s[-–]\\s)((?:19|20)\\d{2})(?:[\\])]|(?=\\s|$))")
private val QUALITY_TOKENS = listOf(
    TvQuality.UHD to Regex("\\b(4K|UHD|ULTRA\\s?HD|2160P?)\\b"),
    TvQuality.FHD to Regex("\\b(FHD|FULL\\s?HD|1080P?)\\b"),
    TvQuality.HD to Regex("\\b(HD|720P?)\\b"),
    TvQuality.SD to Regex("\\b(SD|480P?)\\b"),
)
private val CINEMA = Regex("\\b(CAM|CAMRIP|HD-?CAM|HD-?TS|TELESYNC|TELECINE)\\b")
private val CINEMA_BRACKETED = Regex("[\\[(]\\s*(CINEMA|TS|TC|CAM)\\s*[\\])]")
private val SUBTITLED = Regex("[\\[(]\\s*(L|LEG)\\s*[\\])]|\\b(LEG|LEGENDADO|LEGENDADOS|LEGENDADA|LEGENDADAS)\\b")
private val NOISE = Regex(
    "\\b(4K|UHD|ULTRA\\s?HD|2160P|FHD|FULL\\s?HD|1080P|HD|720P|SD|480P|H\\.?26[45]|X26[45]|HEVC|HDR(10)?|" +
        "BLU-?RAY|WEB-?DL|WEBRIP|CAM|CAMRIP|HD-?CAM|HD-?TS|TELESYNC|LEG|LEGENDADO|DUB|DUBLADO|DUAL)\\b",
    RegexOption.IGNORE_CASE,
)
private val SPACES = Regex("\\s+")
private val NOT_WORD = Regex("[^A-Z0-9]+")
private val MARKS = Regex("\\p{Mn}+")

internal fun String.folded(): String = if (all { it.code < 128 }) {
    uppercase(Locale.ROOT)
} else {
    Normalizer.normalize(this, Normalizer.Form.NFD).replace(MARKS, "").uppercase(Locale.ROOT)
}

/** What a folder name says about everything inside it. Worked out once per folder. */
internal class TvFolderTraits(category: String) {
    private val name = category.uppercase(Locale.ROOT)
    val quality: TvQuality? =
        QUALITY_TOKENS.firstOrNull { (_, token) -> token.containsMatchIn(name) }?.first
    val subtitled: Boolean = SUBTITLED.containsMatchIn(name)
    val cinema: Boolean = CINEMA.containsMatchIn(name)
    val adult: Boolean = ADULT.containsMatchIn(name)
}

internal fun String.searchKey(): String = folded().replace(NOT_WORD, " ").trim()

internal fun tvItem(
    id: Int,
    title: String,
    category: String,
    cover: String?,
    relationId: String?,
    playlistUrl: String,
    kind: TvKind,
    streamId: String = id.toString(),
    traits: TvFolderTraits = TvFolderTraits(category),
): TvItem {
    if (kind == TvKind.LIVE) {
        val shown = Normalizer.normalize(title, Normalizer.Form.NFKC).uppercase(Locale.ROOT)
        return TvItem(
            id = id,
            rawTitle = title,
            name = title.trim(),
            year = null,
            category = category,
            cover = cover,
            relationId = relationId,
            playlistUrl = playlistUrl,
            kind = kind,
            quality = QUALITY_TOKENS.firstOrNull { (_, token) -> token.containsMatchIn(shown) }?.first
                ?: traits.quality
                ?: TvQuality.UNKNOWN,
            subtitled = false,
            cinemaRecording = false,
            streamId = streamId,
            adult = traits.adult,
        )
    }
    val year = YEAR.find(title)?.groupValues?.get(1)
    val cleaned = title
        .replace(YEAR, " ")
        .replace(BRACKETS, " ")
        .replace(NOISE, " ")
        .replace(SPACES, " ")
        .trim(' ', '-', '–', '|', ':', '.')
    // A film can be called "Cam" or "HD": when nothing is left, those words were the title.
    val name = cleaned.ifBlank { title.trim() }
    val markers = if (cleaned.isBlank()) "" else title.uppercase(Locale.ROOT)
    val quality = QUALITY_TOKENS.firstOrNull { (_, token) -> token.containsMatchIn(markers) }?.first
        ?: traits.quality
        ?: TvQuality.UNKNOWN
    return TvItem(
        id = id,
        rawTitle = title,
        name = name,
        year = year,
        category = category,
        cover = cover,
        relationId = relationId,
        playlistUrl = playlistUrl,
        kind = kind,
        quality = quality,
        subtitled = SUBTITLED.containsMatchIn(markers) || traits.subtitled,
        cinemaRecording = CINEMA.containsMatchIn(markers) ||
            CINEMA_BRACKETED.containsMatchIn(markers) ||
            traits.cinema,
        streamId = streamId,
        adult = traits.adult,
    )
}

/** Joins the copies of each title, in name order. Remakes stay apart by their years. */
internal fun groupTitles(items: List<TvItem>): List<TvTitle> = items
    .groupBy { it.name.searchKey().ifBlank { it.name } }
    // The key is the clean name already: sorting by it must not clean every name again.
    .toSortedMap()
    .flatMap { (key, copies) ->
        val years = copies.mapNotNull { it.year }.distinct()
        if (years.size <= 1) {
            listOf(title(key, years.firstOrNull(), copies))
        } else {
            val newest = years.max()
            copies
                .groupBy { it.year ?: newest }
                .map { (year, sameYear) -> title("$key $year", year, sameYear) }
        }
    }

private fun title(key: String, year: String?, copies: List<TvItem>): TvTitle {
    val versions = copies.sortedByDescending { it.score }
    val best = versions.first()
    return TvTitle(
        key = "${best.kind.name}:$key",
        name = best.name,
        year = year,
        kind = best.kind,
        versions = versions,
    )
}

private val LIVE_QUALITY = Regex(
    "\\b(4K|UHD|ULTRA\\s?HD|2160P?|FHD|FULL\\s?HD|1080P?|HD|720P?|SD|480P?|H\\.?26[45]|HEVC)\\b"
)

/**
 * One entry per channel, opening in its best picture: 4K, and HD only where there is no 4K. The
 * other copies stay as versions, in the provider's own channel order.
 */
internal fun liveTitles(items: List<TvItem>): List<TvTitle> = items
    .groupBy { item ->
        val name = Normalizer.normalize(item.name, Normalizer.Form.NFKC).folded()
        val station = name.replace(LIVE_QUALITY, " ").searchKey().ifBlank { name }
        Triple(item.playlistUrl, item.adult, station)
    }
    .values
    .map { copies ->
        val versions = copies.sortedByDescending { it.score }
        val best = versions.first()
        TvTitle(
            key = "LIVE:${best.streamId}:${best.playlistUrl.hashCode()}",
            name = best.name,
            year = null,
            kind = TvKind.LIVE,
            versions = versions,
        )
    }

/**
 * For the HD edition: opens in the best picture up to 1080p. A 4K copy goes last instead of away,
 * because a favourite may be marked on it. Null when the channel only exists in 4K.
 */
internal fun TvTitle.withinHd(): TvTitle? {
    if (kind != TvKind.LIVE) return this
    val (uhd, lighter) = versions.partition { it.quality == TvQuality.UHD }
    val best = lighter.firstOrNull() ?: return null
    // The key stays, so what was remembered about the channel still finds it.
    return if (uhd.isEmpty()) this else copy(name = best.name, versions = lighter + uhd)
}

private val GOIAS_STATION = Regex(
    "ANHANGUERA|SERRA DOURADA|BRASIL CENTRAL|\\bTBC\\b|\\bGOIANIA\\b|\\bGOIAS\\b|" +
        "\\bPUC TV\\b|\\bFONTE TV\\b|\\b(GLOBO|SBT|RECORD|BAND|REDE ?TV|CULTURA)\\b.*\\bGO\\b"
)
private val OTHER_STATE = Regex("\\b(TO|TOCANTINS|PALMAS|ARAGUAINA|GURUPI)\\b")

/** Open TV stations that serve Goiânia and its surroundings, such as Senador Canedo. */
internal fun isGoiasStation(name: String): Boolean {
    val folded = name.searchKey()
    return GOIAS_STATION.containsMatchIn(folded) && !OTHER_STATE.containsMatchIn(folded)
}

internal fun versionLabel(item: TvItem, dubbed: String, subtitled: String, cinema: String): String =
    listOfNotNull(
        item.quality.label,
        if (item.subtitled) subtitled else dubbed,
        cinema.takeIf { item.cinemaRecording },
    ).joinToString(" · ")

private val EPISODE_MARK = Regex(
    "\\b[ST]\\s?\\d{1,3}\\s?[.:|-]?\\s?(?:EP?|X)\\s?\\d{1,4}\\b|\\b\\d{1,2}X\\d{1,3}\\b",
    RegexOption.IGNORE_CASE,
)
private val EPISODE_ONLY = Regex("(EPISODIO|EPISODE|EPISODIOS|EP|CAPITULO|CAP|AULA)?\\s*\\d{0,4}")

/** The name of the episode itself: servers send "Series S01E01 Name", or no name at all. */
internal fun episodeName(raw: String, series: String): String {
    val mark = EPISODE_MARK.findAll(raw).lastOrNull()
    var name = if (mark != null) raw.substring(mark.range.last + 1) else raw
    name = name.replace(BRACKETS, " ").replace(SPACES, " ").trim(' ', '-', '–', '|', ':', '.')
    if (mark == null && name.startsWith(series, ignoreCase = true)) {
        name = name.drop(series.length).trim(' ', '-', '–', '|', ':', '.')
    }
    return name.takeUnless { EPISODE_ONLY.matches(it.searchKey()) }.orEmpty()
}

enum class TvSlideKind { ARRIVED, CINEMA, SOON }

/** One film of the big highlight at the top of the home, on the list or still in cinemas. */
@Immutable
@Serializable
data class TvSlide(
    val kind: TvSlideKind,
    val name: String,
    val plot: String? = null,
    val rating: String? = null,
    val year: String? = null,
    val backdrop: String? = null,
    val poster: String? = null,
    val date: String? = null,
    /** The same film on the list, when it is there. */
    val title: TvTitle? = null,
) {
    val key: String get() = title?.key ?: "$kind:$name"
}

/** One of each kind in turn, never the same film twice. */
internal fun mixSlides(vararg groups: List<TvSlide>): List<TvSlide> =
    (0 until (groups.maxOfOrNull { it.size } ?: 0))
        .flatMap { index -> groups.mapNotNull { it.getOrNull(index) } }
        .distinctBy { it.name.searchKey() }
        .distinctBy { it.key }

/** Episode pictures come small for the list; behind the text they need their full size. */
internal fun fullSizeStill(url: String): String = url.replace("/t/p/w300/", "/t/p/original/")

/** Where somebody stopped. At position zero, a series is waiting on its next episode. */
@Immutable
@Serializable
data class TvResume(
    val position: Long,
    val duration: Long,
    val season: Int? = null,
    val number: Int? = null,
    val episodeId: String? = null,
    val episodeTitle: String? = null,
) {
    val fraction: Float
        get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val finished: Boolean get() = isFinished(position, duration)
}

/** The closing credits do not count as something left to watch. */
internal fun isFinished(position: Long, duration: Long): Boolean =
    duration > 0 && position >= duration * 95 / 100

/** 14 min, 1h05. */
internal fun shortTime(millis: Long): String {
    val minutes = (millis / 60_000).coerceAtLeast(0)
    return if (minutes < 60) "$minutes min" else "${minutes / 60}h%02d".format(minutes % 60)
}
