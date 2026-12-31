package com.m3u.data.repository.discover

import android.content.Context
import com.m3u.data.api.OkhttpClient
import com.m3u.data.api.ProviderOkhttpClient
import com.m3u.data.parser.xtream.XtreamInput
import com.m3u.data.parser.xtream.XtreamParser
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeToSequence
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.util.PriorityQueue
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** A recently added movie or series, as reported by the Xtream server. */
@Serializable
data class LatestEntry(
    val id: String,
    val added: Long,
    val rating: String? = null,
    val plot: String? = null,
    val genre: String? = null,
    val year: String? = null,
    val backdrop: String? = null,
)

data class ContentEpisode(
    val id: String,
    val season: Int,
    val number: Int,
    val title: String,
    val extension: String,
    val plot: String?,
    val image: String?,
    val minutes: Int? = null,
)

data class ContentDetails(
    /** The number TMDB knows the title by, from the provider or from a search. */
    val tmdbId: Int? = null,
    val originalName: String? = null,
    val plot: String? = null,
    val genre: String? = null,
    val rating: String? = null,
    val year: String? = null,
    val duration: String? = null,
    val backdrop: String? = null,
    val cast: String? = null,
    val videoWidth: Int? = null,
    val episodes: List<ContentEpisode> = emptyList(),
)

/** The newest entries plus a fingerprint that tells whether the catalogue changed at all. */
data class CatalogueCheck(val latest: List<LatestEntry>, val fingerprint: String)

data class GuideEntry(
    val title: String,
    val start: Long,
    val end: Long,
)

data class TrendingEntry(
    val title: String,
    val originalTitle: String?,
    val year: String?,
    val plot: String?,
    val rating: String?,
    val backdrop: String?,
    val series: Boolean,
    val poster: String? = null,
    /** Release day as yyyy-MM-dd. */
    val date: String? = null,
)

data class WeatherDay(
    val date: String,
    val min: Int,
    val max: Int,
    val rainChance: Int,
)

data class WeatherReport(
    val city: String,
    val temperature: Int,
    val code: Int,
    val daylight: Boolean,
    val days: List<WeatherDay>,
)

/** How fast an address delivers, and the size of the whole file when the server tells it. */
data class SpeedSample(val mbps: Float, val totalBytes: Long?)

/**
 * What several connections deliver together. [delivering] is how many of them the server kept
 * serving until the end, so a refused or dropped one is noticed.
 */
data class SharedSpeedSample(val mbps: Float, val delivering: Int, val totalBytes: Long?)

/** A version of this app published for download. */
data class AppRelease(val code: Int, val name: String, val notes: String?, val sha256: String?)

enum class AccountCheck { OK, REJECTED, UNREACHABLE }

/** Read-only lookups that enrich the TV home: new arrivals, details, trends and weather. */
@Singleton
class DiscoverRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @OkhttpClient(false) providerClient: OkHttpClient,
    @ProviderOkhttpClient publicClient: OkHttpClient,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }
    private val providerClient = providerClient.newBuilder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()
    private val publicClient = publicClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /** Slow servers get three chances before the person is told that nothing answered. */
    suspend fun checkAccount(input: XtreamInput): AccountCheck {
        repeat(2) {
            val result = checkAccountOnce(input)
            if (result != AccountCheck.UNREACHABLE) return result
            kotlinx.coroutines.delay(2_000)
        }
        return checkAccountOnce(input)
    }

    private suspend fun checkAccountOnce(
        input: XtreamInput,
    ): AccountCheck = withContext(Dispatchers.IO) {
        try {
            val url = XtreamParser.createInfoUrl(input.basicUrl, input.username, input.password)
            providerClient.newCall(request(url)).execute().use { response ->
                if (response.code == 401 || response.code == 403) {
                    return@withContext AccountCheck.REJECTED
                }
                if (!response.isSuccessful) return@withContext AccountCheck.UNREACHABLE
                val root = json.parseToJsonElement(response.body?.string().orEmpty()) as? JsonObject
                val user = root?.get("user_info") as? JsonObject
                    ?: return@withContext AccountCheck.UNREACHABLE
                if (user.text("auth") == "0") AccountCheck.REJECTED else AccountCheck.OK
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            AccountCheck.UNREACHABLE
        }
    }

    suspend fun cachedLatest(playlistUrl: String): List<LatestEntry> = withContext(Dispatchers.IO) {
        runCatching {
            json.decodeFromString<List<LatestEntry>>(latestFile(playlistUrl).readText())
        }.getOrDefault(emptyList())
    }

    /** Streams the whole catalogue but only ever keeps the newest entries in memory. */
    @OptIn(ExperimentalSerializationApi::class)
    suspend fun checkCatalogue(playlistUrl: String): CatalogueCheck = withContext(Dispatchers.IO) {
        val input = XtreamInput.decodeFromPlaylistUrlOrNull(playlistUrl)
            ?: return@withContext CatalogueCheck(emptyList(), "")
        val series = input.type == XtreamInput.TYPE_SERIES
        val live = input.type == XtreamInput.TYPE_LIVE
        val url = actionUrl(
            input,
            when {
                series -> "get_series"
                live -> "get_live_streams"
                else -> "get_vod_streams"
            },
        )
        var count = 0
        var digest = 0L
        val newest = PriorityQueue<LatestEntry>(compareBy { it.added })
        providerClient.newCall(request(url)).execute().use { response ->
            check(response.isSuccessful) { "Catalogue request failed: ${response.code}" }
            checkNotNull(response.body).byteStream().use { stream ->
                json.decodeToSequence<JsonObject>(stream).forEach { item ->
                    val id = item.text(if (series) "series_id" else "stream_id") ?: return@forEach
                    count++
                    digest += (id + item.text("name").orEmpty()).hashCode().toLong()
                    if (live) return@forEach
                    val added = item.text(if (series) "last_modified" else "added")
                        ?.toLongOrNull() ?: 0L
                    if (newest.size < LATEST_LIMIT || added > (newest.peek()?.added ?: 0L)) {
                        newest += LatestEntry(
                            id = id,
                            added = added,
                            rating = item.rating(),
                            plot = item.text("plot"),
                            genre = item.text("genre"),
                            year = item.year(),
                            backdrop = item.image("backdrop_path"),
                        )
                        if (newest.size > LATEST_LIMIT) newest.poll()
                    }
                }
            }
        }
        val latest = newest.sortedByDescending { it.added }
        if (!live) runCatching { latestFile(playlistUrl).writeText(json.encodeToString(latest)) }
        CatalogueCheck(latest = latest, fingerprint = "$count:$digest")
    }

    /** What is on now and next on a live channel, when the provider has a guide. */
    suspend fun guide(playlistUrl: String, streamId: String): List<GuideEntry> =
        withContext(Dispatchers.IO) {
            val input = XtreamInput.decodeFromPlaylistUrlOrNull(playlistUrl)
                ?: return@withContext emptyList()
            val url = actionUrl(input, "get_short_epg", "stream_id" to streamId, "limit" to 4)
            val now = System.currentTimeMillis()
            (getObject(providerClient, url)?.get("epg_listings") as? JsonArray)
                .orEmpty()
                .mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    GuideEntry(
                        title = item.text("title")?.decodedText() ?: return@mapNotNull null,
                        start = item.text("start_timestamp")?.toLongOrNull()?.times(1000)
                            ?: return@mapNotNull null,
                        end = item.text("stop_timestamp")?.toLongOrNull()?.times(1000)
                            ?: return@mapNotNull null,
                    )
                }
                .filter { it.end > now }
                .sortedBy { it.start }
        }

    /**
     * Fills in what the provider did not send: plot, score and full-size art. The provider's own
     * TMDB number settles it; otherwise every name the title goes by is tried until one has art.
     */
    suspend fun lookup(
        apiKey: String,
        language: String,
        name: String,
        year: String?,
        series: Boolean,
        tmdbId: Int? = null,
        originalName: String? = null,
    ): ContentDetails? = withContext(Dispatchers.IO) {
        val kind = if (series) "tv" else "movie"
        fun JsonObject.toDetails() = ContentDetails(
            tmdbId = text("id")?.toIntOrNull(),
            plot = text("overview"),
            rating = rating(),
            year = year(),
            backdrop = text("backdrop_path")?.let { TMDB_IMAGE + it },
        )

        val known = tmdbId?.let { tmdb(apiKey, language, "$kind/$it") }?.toDetails()
        if (known?.backdrop != null) return@withContext known

        val wantedYear = year?.toIntOrNull()
        fun search(query: String, withYear: Boolean): JsonObject? {
            val parameters = buildList {
                add("query" to query)
                if (withYear) add((if (series) "first_air_date_year" else "year") to year.orEmpty())
            }
            val results = (tmdb(apiKey, language, "search/$kind", parameters)
                ?.get("results") as? JsonArray)
                .orEmpty()
                .mapNotNull { it as? JsonObject }
            fun sameName(item: JsonObject) = listOf("title", "name", "original_title", "original_name")
                .any { key -> item.text(key)?.nameKey() == query.nameKey() }
            fun sameTime(item: JsonObject): Boolean {
                val found = item.year()?.toIntOrNull() ?: return false
                return wantedYear != null && kotlin.math.abs(found - wantedYear) <= 1
            }
            // A picture of the wrong film is worse than none: an unknown name needs a matching year.
            val fitting = results.filter { item ->
                withYear || sameTime(item) || wantedYear == null || series && sameName(item)
            }
            return fitting.sortedByDescending { item ->
                (if (sameName(item)) 2 else 0) + (if (item.text("backdrop_path") != null) 1 else 0)
            }.firstOrNull()
        }

        val names = listOfNotNull(name, originalName).filter { it.isNotBlank() }.distinct()
        var best: ContentDetails? = known
        for (query in names) {
            for (withYear in if (wantedYear != null) listOf(true, false) else listOf(false)) {
                val found = search(query, withYear)?.toDetails() ?: continue
                if (best == null) best = found
                if (found.backdrop != null) return@withContext found
            }
        }
        best
    }

    /**
     * Names, plots and stills of one season, by the episode numbers of the list. [listed] holds
     * the episode numbers of all its seasons, for series that TMDB splits in another way.
     */
    suspend fun seasonEpisodes(
        apiKey: String,
        language: String,
        tmdbId: Int,
        season: Int,
        listed: Map<Int, Set<Int>>,
    ): Map<Int, ContentEpisode>? = withContext(Dispatchers.IO) {
        val show = tmdb(apiKey, language, "tv/$tmdbId")
        val known = (show?.get("seasons") as? JsonArray).orEmpty().mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val number = item.text("season_number")?.toIntOrNull() ?: return@mapNotNull null
            number to (item.text("episode_count")?.toIntOrNull() ?: 0)
        }.toMap()
        val places = SeasonMatch.places(listed, known, season)
            ?: return@withContext tmdbSeason(apiKey, language, tmdbId, season)
                ?.associateBy { it.number }
        val loaded = places.values.map { it.season }.distinct().associateWith { number ->
            tmdbSeason(apiKey, language, tmdbId, number) ?: return@withContext null
        }
        places.mapNotNull { (number, place) ->
            loaded[place.season]?.getOrNull(place.index)?.let { number to it }
        }.toMap()
    }

    /** One season as TMDB has it. Names nobody translated yet come in English. */
    private fun tmdbSeason(
        apiKey: String,
        language: String,
        tmdbId: Int,
        season: Int,
    ): List<ContentEpisode>? {
        fun load(language: String): List<ContentEpisode>? {
            val root = tmdb(apiKey, language, "tv/$tmdbId/season/$season") ?: return null
            return (root["episodes"] as? JsonArray).orEmpty().mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                ContentEpisode(
                    id = item.text("id").orEmpty(),
                    season = season,
                    number = item.text("episode_number")?.toIntOrNull() ?: return@mapNotNull null,
                    title = item.text("name").orEmpty(),
                    extension = "",
                    plot = item.text("overview"),
                    image = item.text("still_path")?.let { TMDB_STILL + it },
                    minutes = item.text("runtime")?.toIntOrNull()?.takeIf { it > 0 },
                )
            }.sortedBy { it.number }
        }
        fun ContentEpisode.unnamed() = title.isBlank() || UNNAMED_EPISODE.matches(title.trim())

        val episodes = load(language) ?: return null
        if (language.startsWith("en") || episodes.none { it.unnamed() }) return episodes
        val english = load("en-US").orEmpty().associateBy { it.number }
        return episodes.map { episode ->
            val name = english[episode.number]?.takeUnless { it.unnamed() }?.title
            if (episode.unnamed() && name != null) episode.copy(title = name) else episode
        }
    }

    private fun tmdb(
        apiKey: String,
        language: String,
        path: String,
        parameters: List<Pair<String, String>> = emptyList(),
    ): JsonObject? {
        val url = "https://api.themoviedb.org/3/$path".toHttpUrlOrNull()!!
            .newBuilder()
            .addQueryParameter("language", language)
            .apply {
                parameters.forEach { (name, value) -> addQueryParameter(name, value) }
                if (apiKey.length < 64) addQueryParameter("api_key", apiKey)
            }
            .build()
        return getObject(publicClient, url.toString(), apiKey.takeIf { it.length >= 64 })
    }

    suspend fun details(playlistUrl: String, id: String): ContentDetails? =
        withContext(Dispatchers.IO) {
            val input = XtreamInput.decodeFromPlaylistUrlOrNull(playlistUrl)
                ?: return@withContext null
            val series = input.type == XtreamInput.TYPE_SERIES
            val url = if (series) {
                actionUrl(input, "get_series_info", "series_id" to id)
            } else {
                actionUrl(input, "get_vod_info", "vod_id" to id)
            }
            val root = getObject(providerClient, url) ?: return@withContext null
            val info = root["info"] as? JsonObject ?: JsonObject(emptyMap())
            ContentDetails(
                tmdbId = info.text("tmdb_id", "tmdb")?.toIntOrNull()?.takeIf { it > 0 },
                originalName = info.text("o_name", "original_name"),
                plot = info.text("plot", "description"),
                genre = info.text("genre"),
                rating = info.rating(),
                year = info.year(),
                duration = info.text("duration")?.takeUnless { it.startsWith("00:00:0") },
                backdrop = info.image("backdrop_path"),
                cast = info.text("cast", "actors"),
                videoWidth = (info["video"] as? JsonObject)?.text("width")?.toIntOrNull(),
                episodes = if (series) root["episodes"].episodes() else emptyList(),
            )
        }

    suspend fun trending(apiKey: String, language: String): List<TrendingEntry> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) return@withContext emptyList()
            listOf("trending/all/week", "movie/now_playing", "tv/on_the_air")
                .flatMap { path ->
                    val url = "https://api.themoviedb.org/3/$path".toHttpUrlOrNull()!!
                        .newBuilder()
                        .addQueryParameter("language", language)
                        .addQueryParameter("region", "BR")
                        .apply { if (apiKey.length < 64) addQueryParameter("api_key", apiKey) }
                        .build()
                    val root = getObject(publicClient, url.toString(), apiKey.takeIf { it.length >= 64 })
                    root.trendingEntries(series = null)
                }
                .distinctBy { it.title to it.series }
        }

    /**
     * What people are watching most on one streaming service in Brazil. TMDB ranks by popularity;
     * the services do not publish their own Top 10 in an open form.
     */
    suspend fun mostWatched(
        apiKey: String,
        language: String,
        provider: Int,
        series: Boolean,
    ): List<TrendingEntry> = withContext(Dispatchers.IO) {
        (1..3).flatMap { page ->
            val url = "https://api.themoviedb.org/3/discover/${if (series) "tv" else "movie"}"
                .toHttpUrlOrNull()!!
                .newBuilder()
                .addQueryParameter("language", language)
                .addQueryParameter("watch_region", "BR")
                .addQueryParameter("with_watch_providers", provider.toString())
                .addQueryParameter("with_watch_monetization_types", "flatrate")
                .addQueryParameter("sort_by", "popularity.desc")
                .addQueryParameter("page", page.toString())
                .apply { if (apiKey.length < 64) addQueryParameter("api_key", apiKey) }
                .build()
            getObject(publicClient, url.toString(), apiKey.takeIf { it.length >= 64 })
                .trendingEntries(series)
        }
    }

    /** Films whose cinema release in Brazil falls between two days, the most popular first. */
    suspend fun cinema(
        apiKey: String,
        language: String,
        from: String,
        to: String,
    ): List<TrendingEntry> = withContext(Dispatchers.IO) {
        tmdb(
            apiKey = apiKey,
            language = language,
            path = "discover/movie",
            parameters = listOf(
                "region" to "BR",
                "with_release_type" to "2|3",
                "release_date.gte" to from,
                "release_date.lte" to to,
                "sort_by" to "popularity.desc",
            ),
        ).trendingEntries(series = false)
    }

    /** Reads for a few seconds, leaving out the first one, which servers often send in a burst. */
    suspend fun speed(
        url: String,
        userAgent: String?,
        offset: Long?,
        millis: Long,
    ): SpeedSample? = withContext(Dispatchers.IO) {
        val client = providerClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
        val call = client.newCall(
            Request.Builder()
                .url(url)
                .apply {
                    userAgent?.let { header("User-Agent", it) }
                    offset?.let { header("Range", "bytes=$it-") }
                }
                .build()
        )
        try {
            val response = call.execute()
            val body = response.body
            if (!response.isSuccessful || body == null) return@withContext null
            val total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                ?: body.contentLength().takeIf { it > 0 && response.code == 200 }
            val stream = body.byteStream()
            val buffer = ByteArray(64 * 1024)
            val warm = System.nanoTime() + 1_000_000_000L
            val end = warm + millis * 1_000_000L
            var counted = 0L
            var from = warm
            while (isActive) {
                val read = stream.read(buffer)
                val now = System.nanoTime()
                if (read < 0) break
                if (now >= warm) {
                    if (counted == 0L) from = now
                    counted += read
                }
                if (now >= end) break
            }
            val seconds = (System.nanoTime() - from) / 1e9f
            if (counted == 0L || seconds < 0.3f) return@withContext null
            SpeedSample(counted * 8 / 1e6f / seconds, total)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } finally {
            // Closing politely would first read what is left of the film.
            call.cancel()
        }
    }

    /**
     * Reads the same file from every one of [offsets] at once, each on a connection of its own.
     * They are all measured over the same [millis], after a first second that servers often send
     * in a burst. Leaving early closes them right away, so they do not hold the account's place.
     */
    suspend fun speedTogether(
        url: String,
        userAgent: String,
        offsets: List<Long>,
        millis: Long,
    ): SharedSpeedSample = withContext(Dispatchers.IO) {
        val pool = ConnectionPool()
        val client = providerClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .connectionPool(pool)
            // HTTP/2 would carry every request over a single connection.
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
        val calls = offsets.map { offset ->
            client.newCall(
                Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Range", "bytes=$offset-")
                    .build()
            )
        }
        try {
            coroutineScope {
                // A blocked read ignores cancellation, closing the call is what ends it.
                val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        calls.forEach { it.cancel() }
                    }
                }
                val responses = calls.map { call ->
                    async {
                        runCatching { call.execute() }.getOrNull()?.takeIf { it.isSuccessful }
                    }
                }.awaitAll().filterNotNull()
                val warm = System.nanoTime() + 1_000_000_000L
                val end = warm + millis * 1_000_000L
                val timer = launch {
                    delay(1_000L + millis)
                    calls.forEach { it.cancel() }
                }
                val counts = responses.map { response ->
                    async {
                        var counted = 0L
                        var dropped = false
                        try {
                            val stream = response.body?.byteStream()
                            val buffer = ByteArray(64 * 1024)
                            while (stream != null && isActive) {
                                val read = stream.read(buffer)
                                val now = System.nanoTime()
                                if (read < 0 || now >= end) break
                                if (now >= warm) counted += read
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // The timer closes the calls at the end, anything before is the server.
                            dropped = System.nanoTime() < end
                        }
                        counted to (counted > 0 && !dropped)
                    }
                }.awaitAll()
                timer.cancel()
                closer.cancel()
                SharedSpeedSample(
                    mbps = counts.sumOf { it.first } * 8 / 1000f / millis,
                    delivering = counts.count { it.second },
                    totalBytes = responses.firstNotNullOfOrNull { response ->
                        response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                            ?: response.header("Content-Length")?.toLongOrNull()
                                ?.takeIf { response.code == 200 }
                    },
                )
            }
        } finally {
            calls.forEach { it.cancel() }
            pool.evictAll()
        }
    }

    suspend fun latestApp(url: String): AppRelease? = withContext(Dispatchers.IO) {
        val root = getObject(publicClient, url) ?: return@withContext null
        AppRelease(
            code = root.text("code")?.toIntOrNull() ?: return@withContext null,
            name = root.text("name") ?: return@withContext null,
            notes = root.text("notes"),
            sha256 = root.text("sha256"),
        )
    }

    /** Saves a file and tells how much arrived. False when it did not arrive whole. */
    suspend fun download(
        url: String,
        target: File,
        sha256: String?,
        onProgress: (Int) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            target.parentFile?.mkdirs()
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            publicClient.newCall(request(url)).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) return@withContext false
                val total = body.contentLength()
                var done = 0L
                var shown = -1
                target.outputStream().use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            done += read
                            val percent = if (total > 0) (done * 100 / total).toInt() else 0
                            if (percent != shown) {
                                shown = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            sha256 != null && actual.equals(sha256, ignoreCase = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private fun JsonObject?.trendingEntries(series: Boolean?): List<TrendingEntry> =
        (this?.get("results") as? JsonArray).orEmpty().mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            TrendingEntry(
                title = item.text("title", "name") ?: return@mapNotNull null,
                originalTitle = item.text("original_title", "original_name"),
                year = item.year(),
                plot = item.text("overview"),
                rating = item.rating(),
                backdrop = item.text("backdrop_path")?.let { TMDB_IMAGE + it },
                series = series ?: (item.text("title") == null),
                poster = item.text("poster_path")?.let { TMDB_POSTER + it },
                date = item.text("release_date"),
            )
        }

    /** Uses the approximate network location, or the given fixed place when there is one. */
    suspend fun weather(fixed: Boolean): WeatherReport? = withContext(Dispatchers.IO) {
        val place = (if (fixed) null else locate()) ?: FALLBACK_PLACE
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("api.open-meteo.com")
            .addPathSegments("v1/forecast")
            .addQueryParameter("latitude", place.latitude.toString())
            .addQueryParameter("longitude", place.longitude.toString())
            .addQueryParameter("current", "temperature_2m,weather_code,is_day")
            .addQueryParameter(
                "daily",
                "temperature_2m_max,temperature_2m_min,precipitation_probability_max",
            )
            .addQueryParameter("forecast_days", "3")
            .addQueryParameter("timezone", "auto")
            .build()
        val root = getObject(publicClient, url.toString()) ?: return@withContext null
        val current = root["current"] as? JsonObject ?: return@withContext null
        val daily = root["daily"] as? JsonObject
        fun column(name: String): List<String> = (daily?.get(name) as? JsonArray)
            .orEmpty()
            .map { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
        val max = column("temperature_2m_max")
        val min = column("temperature_2m_min")
        val rain = column("precipitation_probability_max")
        WeatherReport(
            city = place.city,
            temperature = current.text("temperature_2m").rounded() ?: return@withContext null,
            code = current.text("weather_code")?.toIntOrNull() ?: 0,
            daylight = current.text("is_day")?.toDoubleOrNull() != 0.0,
            days = column("time").mapIndexedNotNull { index, date ->
                WeatherDay(
                    date = date,
                    min = min.getOrNull(index).rounded() ?: return@mapIndexedNotNull null,
                    max = max.getOrNull(index).rounded() ?: return@mapIndexedNotNull null,
                    rainChance = rain.getOrNull(index).rounded() ?: 0,
                )
            },
        )
    }

    private fun locate(): Place? {
        val root = getObject(publicClient, "https://ipwho.is/?fields=success,city,latitude,longitude")
            ?: return null
        return Place(
            city = root.text("city") ?: return null,
            latitude = root.text("latitude")?.toDoubleOrNull() ?: return null,
            longitude = root.text("longitude")?.toDoubleOrNull() ?: return null,
        )
    }

    private fun getObject(
        client: OkHttpClient,
        url: String,
        bearer: String? = null,
    ): JsonObject? = runCatching {
        client.newCall(request(url, bearer)).execute().use { response ->
            if (!response.isSuccessful) return null
            json.parseToJsonElement(response.body?.string().orEmpty()) as? JsonObject
        }
    }.getOrNull()

    private fun request(url: String, bearer: String? = null): Request = Request.Builder()
        .url(url)
        .apply { bearer?.let { header("Authorization", "Bearer $it") } }
        .build()

    private fun actionUrl(
        input: XtreamInput,
        action: String,
        vararg params: Pair<String, Any>,
    ): String = XtreamParser.createInfoUrl(
        input.basicUrl,
        input.username,
        input.password,
        "action" to action,
        *params,
    )

    private fun latestFile(playlistUrl: String): File =
        File(context.cacheDir, "tv-latest-${playlistUrl.hashCode().toUInt()}.json")

    private data class Place(val city: String, val latitude: Double, val longitude: Double)

    companion object {
        const val FALLBACK_CITY = "Senador Canedo"
        private val FALLBACK_PLACE = Place(FALLBACK_CITY, -16.7084, -49.0914)
        private const val TMDB_IMAGE = "https://image.tmdb.org/t/p/original"
        private const val TMDB_POSTER = "https://image.tmdb.org/t/p/w500"
        private const val TMDB_STILL = "https://image.tmdb.org/t/p/w300"
        private const val LATEST_LIMIT = 160
    }
}

private fun JsonObject.text(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
    (this[key] as? JsonPrimitive)
        ?.contentOrNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() && it != "null" }
}

/** Ignores accents, case and punctuation when two names are compared. */
private fun String.nameKey(): String =
    java.text.Normalizer.normalize(this, java.text.Normalizer.Form.NFD)
        .filter { it.isLetterOrDigit() }
        .lowercase(java.util.Locale.ROOT)

/** Xtream guides carry their titles in Base64, though a few servers send them plain. */
private fun String.decodedText(): String = runCatching {
    String(android.util.Base64.decode(this, android.util.Base64.DEFAULT), Charsets.UTF_8)
        .takeIf { decoded -> decoded.isNotBlank() && '\uFFFD' !in decoded }
}.getOrNull() ?: this

private fun JsonObject.image(key: String): String? = when (val value = this[key]) {
    is JsonArray -> value.firstNotNullOfOrNull { element ->
        (element as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("http") }
    }
    is JsonPrimitive -> value.contentOrNull?.takeIf { it.startsWith("http") }
    else -> null
}

private fun JsonObject.rating(): String? = text("rating", "vote_average")
    ?.replace(',', '.')
    ?.toDoubleOrNull()
    ?.takeIf { it > 0.0 && it <= 10.0 }
    ?.let { "%.1f".format(java.util.Locale.ROOT, it) }

private fun JsonObject.year(): String? =
    text("releasedate", "releaseDate", "release_date", "first_air_date", "year")
        ?.let { YEAR.find(it)?.value }

private val UNNAMED_EPISODE = Regex("(epis[oó]dio|episode)\\s*\\d+", RegexOption.IGNORE_CASE)
private val YEAR = Regex("(19|20)\\d{2}")

private fun String?.rounded(): Int? = this?.toDoubleOrNull()?.let { Math.round(it).toInt() }

private fun String.clockSeconds(): Int? = split(':')
    .map { it.trim().toIntOrNull() ?: return null }
    .takeIf { it.size == 3 }
    ?.let { (hours, minutes, seconds) -> hours * 3600 + minutes * 60 + seconds }

private fun JsonElement?.episodes(): List<ContentEpisode> {
    val seasons: List<Pair<Int?, JsonElement>> = when (this) {
        is JsonObject -> entries.map { it.key.toIntOrNull() to it.value }
        is JsonArray -> map { null to it }
        else -> return emptyList()
    }
    return seasons.flatMap { (season, value) ->
        val items = if (value is JsonArray) value else listOf(value)
        items.mapIndexedNotNull { index, element ->
            val item = element as? JsonObject ?: return@mapIndexedNotNull null
            val info = item["info"] as? JsonObject ?: JsonObject(emptyMap())
            ContentEpisode(
                id = item.text("id") ?: return@mapIndexedNotNull null,
                season = item.text("season")?.toIntOrNull() ?: season ?: 1,
                number = item.text("episode_num")?.toIntOrNull() ?: (index + 1),
                title = item.text("title").orEmpty(),
                extension = item.text("container_extension") ?: "mp4",
                plot = info.text("plot", "overview"),
                image = info.image("movie_image"),
                minutes = (
                    info.text("duration_secs")?.toDoubleOrNull()?.toInt()
                        ?: info.text("duration")?.clockSeconds()
                    )?.let { (it + 30) / 60 }?.takeIf { it > 0 },
            )
        }
    }.sortedWith(compareBy({ it.season }, { it.number }))
}
