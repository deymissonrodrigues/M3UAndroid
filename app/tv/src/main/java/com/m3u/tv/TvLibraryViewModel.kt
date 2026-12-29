package com.m3u.tv

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.serialization.json.Json
import kotlinx.serialization.Serializable
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import java.util.concurrent.atomic.AtomicInteger
import java.io.File
import androidx.media3.common.PlaybackException
import com.m3u.core.foundation.architecture.preferences.set
import com.m3u.core.foundation.architecture.preferences.Settings
import com.m3u.core.foundation.architecture.preferences.PreferencesKeys
import com.m3u.core.foundation.architecture.preferences.PlaylistStrategy
import com.m3u.data.repository.playlist.PlaylistImportStep
import com.m3u.data.repository.playlist.PlaylistImportProgress
import com.m3u.data.repository.discover.GuideEntry
import com.m3u.data.database.model.Channel
import com.m3u.data.database.model.DataSource
import com.m3u.data.database.model.Playlist
import com.m3u.data.database.model.isSeries
import com.m3u.data.database.model.isVod
import com.m3u.data.parser.xtream.XtreamEpisodeInfo
import com.m3u.data.parser.xtream.XtreamInput
import com.m3u.data.repository.channel.ChannelRepository
import com.m3u.data.repository.discover.AccountCheck
import com.m3u.data.repository.discover.AppRelease
import com.m3u.data.repository.discover.ContentDetails
import com.m3u.data.repository.discover.ContentEpisode
import com.m3u.data.repository.discover.DiscoverRepository
import com.m3u.data.repository.discover.LatestEntry
import com.m3u.data.repository.discover.TrendingEntry
import com.m3u.data.repository.discover.WeatherReport
import com.m3u.data.repository.playlist.PlaylistRepository
import com.m3u.data.service.MediaCommand
import com.m3u.data.service.PlaybackMeter
import com.m3u.data.service.PlayerManager
import com.m3u.data.worker.SubscriptionWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class TvLibraryState(
    /** Null until the database answered for the first time. */
    val hasPlaylists: Boolean? = null,
    val homeReady: Boolean = false,
    val movies: List<TvTitle> = emptyList(),
    val series: List<TvTitle> = emptyList(),
    val live: List<TvTitle> = emptyList(),
    val latestMovies: List<TvTitle> = emptyList(),
    val latestSeries: List<TvTitle> = emptyList(),
    val trending: List<TvTitle> = emptyList(),
    val charts: List<TvChart> = emptyList(),
    val slides: List<TvSlide> = emptyList(),
    /** Counts how often the app was opened, so the highlight starts somewhere else each time. */
    val opening: Int = 0,
    /** Names of the lists by address, only when there is more than one account. */
    val listNames: Map<String, String> = emptyMap(),
    val local: List<TvTitle> = emptyList(),
    val recent: List<TvTitle> = emptyList(),
    /** Where each title of [recent] stopped, by its key. */
    val resume: Map<String, TvResume> = emptyMap(),
    val update: TvAppUpdate? = null,
    /** Kept out of every shared list: only their own folders, at the end, show them. */
    val adults: List<TvTitle> = emptyList(),
    val favoriteIds: Set<Int> = emptySet(),
    val weather: WeatherReport? = null,
    val weatherFixed: Boolean = false,
    val refreshing: Boolean = false,
    val tmdbEnabled: Boolean = false,
    val updateOnOpen: Boolean = true,
    /** False while the catalogue tabs are still being put together. */
    val organized: Boolean = false,
    val sync: TvSync? = null,
) {
    val favorites: List<TvTitle>
        get() = (live + movies + series).filter { title ->
            title.versions.any { it.id in favoriteIds }
        }
}

/** A newer version of this app. [percent] is there while it is being downloaded. */
@Immutable
data class TvAppUpdate(
    val release: AppRelease,
    val percent: Int? = null,
    val failed: Boolean = false,
    val needsPermission: Boolean = false,
)

/** One round of the test. [mbps] stays null when nothing arrived or the round was [skipped]. */
@Immutable
data class TvSpeedLine(
    val connections: Int,
    val mbps: Float? = null,
    val delivering: Int = 0,
    val done: Boolean = false,
    val skipped: Boolean = false,
)

/** The same film asked for over one and then over more connections at once. */
@Immutable
data class TvSpeedTest(
    val lines: List<TvSpeedLine>,
    /** What the film itself needs, from its size and length. */
    val needed: Float? = null,
    val internet: Float? = null,
    val running: Boolean = true,
)

enum class TvSyncStage { CHECKING, CONNECTING, CHANNELS, MOVIES, SERIES, SAVING, ORGANIZING }

/** Work going on behind the screen. [percent] is null while the size is still unknown. */
@Immutable
data class TvSync(val stage: TvSyncStage, val percent: Int?, val count: Int = 0)

/** The ten most watched titles of one streaming service that are also on the list. */
@Immutable
@Serializable
data class TvChart(val service: String, val series: Boolean, val titles: List<TvTitle>)

/** The home as it was last seen, so opening the app never starts from an empty screen. */
@Serializable
private data class TvHomeSnapshot(
    val latestMovies: List<TvTitle>,
    val latestSeries: List<TvTitle>,
    val trending: List<TvTitle>,
    val local: List<TvTitle>,
    val recent: List<TvTitle>,
    val charts: List<TvChart> = emptyList(),
    val slides: List<TvSlide> = emptyList(),
)

enum class TvLoginStatus { IDLE, CHECKING, IMPORTING, INCOMPLETE, REJECTED, UNREACHABLE, FAILED }

@Immutable
data class TvPlayback(
    val title: TvTitle,
    val version: TvItem,
    val episodes: List<ContentEpisode> = emptyList(),
    val episode: ContentEpisode? = null,
    /** Channels that up and down move through while watching live TV. */
    val queue: List<TvTitle> = emptyList(),
    /** Playing small, next to the channel list. */
    val preview: Boolean = false,
    /** Opened from the channel list, so closing goes back to the preview. */
    val fromPreview: Boolean = false,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class TvLibraryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playlistRepository: PlaylistRepository,
    private val channelRepository: ChannelRepository,
    private val discoverRepository: DiscoverRepository,
    private val playerManager: PlayerManager,
    private val settings: Settings,
) : ViewModel() {
    private val preferences = context.getSharedPreferences("tv-home", Context.MODE_PRIVATE)
    private val workManager get() = WorkManager.getInstance(context)

    private val _state = MutableStateFlow(
        TvLibraryState(
            weatherFixed = preferences.getBoolean(KEY_WEATHER_FIXED, false),
            tmdbEnabled = !preferences.getString(KEY_TMDB, null).isNullOrBlank(),
            updateOnOpen = preferences.getBoolean(KEY_UPDATE_ON_OPEN, true),
            opening = preferences.getInt(KEY_OPENING, 0),
        )
    )
    val state: StateFlow<TvLibraryState> = _state.asStateFlow()

    private val _details = MutableStateFlow<Map<String, ContentDetails>>(emptyMap())
    val details: StateFlow<Map<String, ContentDetails>> = _details.asStateFlow()

    private val _login = MutableStateFlow(TvLoginStatus.IDLE)
    val login: StateFlow<TvLoginStatus> = _login.asStateFlow()

    private val _playback = MutableStateFlow<TvPlayback?>(null)
    val playback: StateFlow<TvPlayback?> = _playback.asStateFlow()

    private val _guide = MutableStateFlow<Pair<String, List<GuideEntry>>?>(null)
    val guide: StateFlow<Pair<String, List<GuideEntry>>?> = _guide.asStateFlow()

    /** The copy each series is being watched from, by the number the server gives it. */
    private val _seriesCopy = MutableStateFlow<Map<String, String>>(emptyMap())
    val seriesCopy: StateFlow<Map<String, String>> = _seriesCopy.asStateFlow()

    /** The channel that was on before this one, with the list it came from. */
    private val _lastChannel = MutableStateFlow<Pair<TvTitle, List<TvTitle>>?>(null)
    val lastChannel: StateFlow<Pair<TvTitle, List<TvTitle>>?> = _lastChannel.asStateFlow()
    private var currentChannel: Pair<TvTitle, List<TvTitle>>? = null

    /** Minutes chosen for the sleep timer, or null when it is off. */
    private val _sleep = MutableStateFlow<Int?>(null)
    val sleep: StateFlow<Int?> = _sleep.asStateFlow()
    private val _leaveApp = MutableStateFlow(false)
    val leaveApp: StateFlow<Boolean> = _leaveApp.asStateFlow()

    private val _speedTest = MutableStateFlow<TvSpeedTest?>(null)
    val speedTest: StateFlow<TvSpeedTest?> = _speedTest.asStateFlow()
    private var speedJob: Job? = null
    private var speedResume: Long? = null

    /** A series that could not go on by itself and needs its own screen. */
    private val _openRequest = MutableStateFlow<TvTitle?>(null)
    val openRequest: StateFlow<TvTitle?> = _openRequest.asStateFlow()

    val playbackError: StateFlow<PlaybackException?> = playerManager.playbackException

    private val json = Json { ignoreUnknownKeys = true }
    private val snapshotFile = File(context.filesDir, "tv-home.json")
    private var checkedForUpdates = false
    private var guideJob: Job? = null
    private var playlists: List<Playlist> = emptyList()
    private var trendingEntries: List<TrendingEntry> = emptyList()
    private var cinemaEntries: List<TrendingEntry> = emptyList()
    private var soonEntries: List<TrendingEntry> = emptyList()
    private var watchJob: Job? = null
    private var sleepJob: Job? = null
    private var updateJob: Job? = null
    private var chartEntries: List<Triple<String, Boolean, List<TrendingEntry>>> = emptyList()
    private val latest = java.util.concurrent.ConcurrentHashMap<String, List<LatestEntry>>()
    private val fullyLoaded = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val loadedSeasons = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var latestJob: Job? = null
    private var weatherJob: Job? = null
    private var playJob: Job? = null
    private var loginJob: Job? = null

    init {
        preferences.edit { putInt(KEY_OPENING, state.value.opening + 1) }
        PlaybackMeter.userAgent = preferences.getString(KEY_AGENT, null)
        viewModelScope.launch {
            // The list is refreshed often, and favourites have to survive every refresh.
            settings[PreferencesKeys.PLAYLIST_STRATEGY] = PlaylistStrategy.KEEP
            restoreSnapshot()
            observeLibrary()
        }
        observeWatching()
        observeImport()
        observeFavorites()
        observeEndOfEpisode()
        startWeather()
        loadTrending()
        checkApp(asked = false)
    }

    private suspend fun restoreSnapshot() = withContext(Dispatchers.IO) {
        val saved = runCatching {
            json.decodeFromString<TvHomeSnapshot>(snapshotFile.readText())
        }.getOrNull() ?: return@withContext
        _state.update {
            it.copy(
                hasPlaylists = true,
                homeReady = true,
                latestMovies = saved.latestMovies,
                latestSeries = saved.latestSeries,
                trending = saved.trending,
                local = saved.local.forEdition(),
                recent = saved.recent,
                charts = saved.charts,
                slides = saved.slides,
                resume = resumeOf(saved.recent),
            )
        }
    }

    private suspend fun saveSnapshot() = withContext(Dispatchers.IO) {
        val current = state.value
        val snapshot = TvHomeSnapshot(
            latestMovies = current.latestMovies,
            latestSeries = current.latestSeries,
            trending = current.trending,
            local = current.local.take(ROW_LIMIT),
            recent = current.recent,
            charts = current.charts,
            slides = current.slides,
        )
        runCatching { snapshotFile.writeText(json.encodeToString(snapshot)) }
    }

    private fun observeLibrary() {
        viewModelScope.launch {
            combine(
                playlistRepository.observeAll().map { all ->
                    all.filterNot { it.source == DataSource.EPG }
                }.distinctUntilChanged(),
                channelRepository.observeRevision().distinctUntilChanged(),
            ) { lists, _ -> lists }
                .debounce(300)
                .collectLatest { lists ->
                    playlists = lists
                    val accounts = lists.distinctBy {
                        XtreamInput.decodeFromPlaylistUrlOrNull(it.url)?.copy(type = null) ?: it.url
                    }
                    _state.update {
                        it.copy(
                            hasPlaylists = lists.isNotEmpty(),
                            listNames = if (accounts.size > 1) {
                                lists.associate { list -> list.url to list.title }
                            } else {
                                emptyMap()
                            },
                        )
                    }
                    if (lists.isEmpty()) {
                        withContext(Dispatchers.IO) { snapshotFile.delete() }
                        _state.update {
                            TvLibraryState(
                                hasPlaylists = false,
                                weather = it.weather,
                                weatherFixed = it.weatherFixed,
                                tmdbEnabled = it.tmdbEnabled,
                                updateOnOpen = it.updateOnOpen,
                                opening = it.opening,
                                update = it.update,
                            )
                        }
                        return@collectLatest
                    }
                    // With a home on screen already, the new arrangement can wait for the film.
                    if (state.value.organized) waitWhileWatching()
                    rebuildLibrary(lists)
                    if (!checkedForUpdates) {
                        checkedForUpdates = true
                        checkForUpdates()
                    }
                }
        }
    }

    private fun observeImport() {
        viewModelScope.launch {
            PlaylistImportProgress.step.collect { step ->
                if (step == null) {
                    _state.update { state ->
                        if (state.sync?.stage == TvSyncStage.ORGANIZING) state else state.copy(sync = null)
                    }
                    return@collect
                }
                val expected = preferences.getInt(KEY_TOTAL, 0)
                val downloaded = if (expected > 0) {
                    (step.done * DOWNLOAD_SHARE / expected).coerceAtMost(DOWNLOAD_SHARE)
                } else {
                    null
                }
                val sync = when (step.phase) {
                    PlaylistImportStep.Phase.CONNECTING -> TvSync(TvSyncStage.CONNECTING, downloaded)
                    PlaylistImportStep.Phase.CHANNELS ->
                        TvSync(TvSyncStage.CHANNELS, downloaded, step.done)
                    PlaylistImportStep.Phase.MOVIES ->
                        TvSync(TvSyncStage.MOVIES, downloaded, step.done)
                    PlaylistImportStep.Phase.SERIES ->
                        TvSync(TvSyncStage.SERIES, downloaded, step.done)
                    PlaylistImportStep.Phase.SAVING -> {
                        val total = step.total ?: 0
                        if (total > 0) preferences.edit { putInt(KEY_TOTAL, total) }
                        TvSync(
                            stage = TvSyncStage.SAVING,
                            percent = DOWNLOAD_SHARE +
                                (step.done.toLong() * SAVE_SHARE / total.coerceAtLeast(1)).toInt(),
                            count = step.done,
                        )
                    }
                }
                _state.update { it.copy(sync = sync) }
            }
        }
    }

    private fun organizing(percent: Int) {
        _state.update { it.copy(sync = TvSync(TvSyncStage.ORGANIZING, percent.coerceIn(0, 100))) }
    }

    private suspend fun rebuildLibrary(lists: List<Playlist>) = withContext(Dispatchers.Default) {
        organizing(0)
        val items = ArrayList<TvItem>()
        lists.forEachIndexed { index, playlist ->
            val base = 80 * index / lists.size
            val share = 80 / lists.size
            val seen = HashSet<String>()
            val channels = channelRepository.getByPlaylistUrl(playlist.url)
                .sortedByDescending(Channel::favourite)
                .filter { !it.hidden && seen.add(it.url) }
            organizing(base + share / 3)
            val traits = channels.mapTo(HashSet()) { it.category }
                .associateWith { it to TvFolderTraits(it) }
            val done = AtomicInteger()
            val chunks = channels.chunked(CHUNK)
            items += chunks.map { chunk ->
                async {
                    chunk.map { channel ->
                        val (category, folder) = traits.getValue(channel.category)
                        tvItem(
                            id = channel.id,
                            title = channel.title,
                            category = category,
                            cover = channel.cover,
                            relationId = channel.relationId,
                            playlistUrl = playlist.url,
                            kind = channel.kindIn(playlist),
                            streamId = channel.url.substringAfterLast('/').substringBefore('.'),
                            traits = folder,
                        )
                    }.also {
                        organizing(base + share / 3 + share * 2 / 3 * done.incrementAndGet() / chunks.size)
                    }
                }
            }.awaitAll().flatten()
        }
        // Insertion order is the provider's own order, which is what people expect for channels.
        val live = liveTitles(items.filter { it.kind == TvKind.LIVE }.sortedBy { it.id })
            .forEdition()
        val movies = groupTitles(items.filter { it.kind == TvKind.MOVIE }).dubbedFirst()
        organizing(90)
        val series = groupTitles(items.filter { it.kind == TvKind.SERIES }).dubbedFirst()
        organizing(96)
        lists.filter { it.isVod || it.isSeries }.forEach { playlist ->
            latest[playlist.url] = discoverRepository.cachedLatest(playlist.url)
        }
        _state.update {
            it.copy(
                live = live.filterNot(TvTitle::adult),
                movies = movies.filterNot(TvTitle::adult),
                series = series.filterNot(TvTitle::adult),
                adults = (live + movies + series).filter(TvTitle::adult),
                local = live.filter { title -> !title.adult && isGoiasStation(title.name) },
            )
        }
        arrangeHome()
        _state.update { it.copy(organized = true, homeReady = true, sync = null) }
    }

    private fun List<TvTitle>.forEdition(): List<TvTitle> =
        if (BuildConfig.HD_ONLY) mapNotNull(TvTitle::withinHd) else this

    private fun List<TvTitle>.dubbedFirst(): List<TvTitle> =
        partition { !it.best.subtitled }.let { (dubbed, subtitled) -> dubbed + subtitled }

    private fun Channel.kindIn(playlist: Playlist): TvKind = when {
        playlist.isSeries -> TvKind.SERIES
        playlist.isVod -> TvKind.MOVIE
        playlist.source == DataSource.Xtream -> TvKind.LIVE
        // In a plain M3U every film or episode is its own playable link.
        "/movie/" in url || "/series/" in url -> TvKind.MOVIE
        else -> TvKind.LIVE
    }

    private suspend fun arrangeHome() = withContext(Dispatchers.Default) {
        val current = state.value
        val index = HashMap<String, TvTitle>()
        (current.movies + current.series).forEach { title ->
            title.versions.forEach { item ->
                item.relationId?.let { index["${item.playlistUrl}#$it"] = title }
            }
        }
        fun newest(series: Boolean): List<TvTitle> = playlists
            .filter { if (series) it.isSeries else it.isVod }
            .flatMap { playlist ->
                latest[playlist.url].orEmpty().map { it.added to index["${playlist.url}#${it.id}"] }
            }
            .sortedByDescending { it.first }
            .mapNotNull { it.second }
            .distinctBy { it.key }
            .take(ROW_LIMIT * 2)
            .dubbedFirst()
            .take(ROW_LIMIT)

        val byName = HashMap<String, MutableList<TvTitle>>()
        (current.movies + current.series).forEach { title ->
            byName.getOrPut(title.name.searchKey()) { mutableListOf() } += title
        }
        fun match(entry: TrendingEntry): TvTitle? {
            val kind = if (entry.series) TvKind.SERIES else TvKind.MOVIE
            val candidates = listOfNotNull(entry.title, entry.originalTitle)
                .flatMap { byName[it.searchKey()].orEmpty() }
                .filter { it.kind == kind }
            fun distance(title: TvTitle): Int? {
                val mine = title.year?.toIntOrNull() ?: return null
                return kotlin.math.abs(mine - (entry.year?.toIntOrNull() ?: return null))
            }
            return candidates.filter { (distance(it) ?: 9) <= 1 }.minByOrNull { distance(it) ?: 9 }
                ?: candidates.firstOrNull { it.year == null || entry.year == null }
        }
        val matched = trendingEntries
            .mapNotNull { entry -> match(entry)?.let { it to entry } }
            .distinctBy { it.first.key }
        val charts = chartEntries.mapNotNull { (service, series, entries) ->
            val titles = entries.mapNotNull(::match).distinctBy { it.key }.take(CHART_SIZE)
            TvChart(service, series, titles).takeIf { titles.size >= CHART_MINIMUM }
        }

        _details.update { known ->
            val fromLatest = latest.entries.flatMap { (url, entries) ->
                entries.mapNotNull { entry ->
                    val title = index["$url#${entry.id}"] ?: return@mapNotNull null
                    if (entry.plot == null) return@mapNotNull null
                    title.key to ContentDetails(
                        plot = entry.plot,
                        genre = entry.genre,
                        rating = entry.rating,
                        year = entry.year,
                        backdrop = entry.backdrop,
                    )
                }
            }
            val fromTrends = matched.map { (title, entry) ->
                title.key to ContentDetails(
                    plot = entry.plot,
                    rating = entry.rating,
                    year = entry.year,
                    backdrop = entry.backdrop,
                )
            }
            fromLatest.toMap() + fromTrends + known
        }
        val latestMovies = newest(series = false)
        fun slides(kind: TvSlideKind, entries: List<TrendingEntry>): List<TvSlide> = entries
            .filter { it.backdrop != null && !it.plot.isNullOrBlank() }
            .take(SLIDES_EACH)
            .map { entry ->
                TvSlide(
                    kind = kind,
                    name = entry.title,
                    plot = entry.plot,
                    rating = entry.rating,
                    year = entry.year,
                    backdrop = entry.backdrop,
                    poster = entry.poster,
                    date = entry.date,
                    title = match(entry),
                )
            }
            // Without an answer from TMDB, the films of the last visit are still good company.
            .ifEmpty { current.slides.filter { it.kind == kind } }
        val slides = mixSlides(
            latestMovies.take(SLIDES_EACH).map { title ->
                TvSlide(
                    kind = TvSlideKind.ARRIVED,
                    name = title.name,
                    year = title.year,
                    poster = title.cover,
                    title = title,
                )
            },
            slides(TvSlideKind.CINEMA, cinemaEntries),
            slides(TvSlideKind.SOON, soonEntries),
        )
        val recent = recentTitles(state.value, index)
        val resume = resumeOf(recent)
        _state.update {
            it.copy(
                resume = resume,
                slides = slides,
                latestMovies = latestMovies,
                latestSeries = newest(series = true),
                trending = matched.map { (title, _) -> title }.take(ROW_LIMIT)
                    .ifEmpty { it.trending },
                charts = charts.ifEmpty { it.charts },
                recent = recent,
            )
        }
        saveSnapshot()
    }

    /**
     * Compares the server's catalogue with the one stored here and imports it only when something
     * changed. The current library stays on screen the whole time.
     */
    private fun checkForUpdates() {
        latestJob?.cancel()
        latestJob = viewModelScope.launch {
            val accounts = playlists.filter { it.source == DataSource.Xtream }
            if (accounts.isEmpty()) return@launch
            waitWhilePlaying()
            var changed = false
            accounts.forEachIndexed { index, playlist ->
                waitWhileWatching()
                _state.update {
                    it.copy(sync = TvSync(TvSyncStage.CHECKING, 100 * index / accounts.size))
                }
                val check = try {
                    discoverRepository.checkCatalogue(playlist.url)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The stored library keeps working when the server does not answer.
                    return@forEachIndexed
                }
                if (check.latest.isNotEmpty()) latest[playlist.url] = check.latest
                val key = KEY_FINGERPRINT + playlist.url
                val known = preferences.getString(key, null)
                val justImported = System.currentTimeMillis() -
                    preferences.getLong(KEY_LAST_REFRESH, 0L) < TimeUnit.MINUTES.toMillis(30)
                val outdated = known != check.fingerprint && !justImported
                if (outdated) changed = true
                // With updates off nothing is imported, so the difference has to stay on record.
                if (!outdated || state.value.updateOnOpen) {
                    preferences.edit { putString(key, check.fingerprint) }
                }
            }
            _state.update { it.copy(sync = null) }
            arrangeHome()
            if (changed && state.value.updateOnOpen) refreshLists()
        }
    }

    private suspend fun waitWhileWatching() {
        _playback.first { it == null || it.preview }
    }

    private fun observeWatching() {
        viewModelScope.launch {
            _playback.map { it != null && !it.preview }.distinctUntilChanged().collect { watching ->
                PlaylistImportProgress.setWatching(watching)
            }
        }
    }

    override fun onCleared() {
        PlaylistImportProgress.setWatching(false)
        super.onCleared()
    }

    private suspend fun waitWhilePlaying() {
        _playback.first { it == null }
    }

    fun toggleUpdateOnOpen() {
        val enabled = !state.value.updateOnOpen
        preferences.edit { putBoolean(KEY_UPDATE_ON_OPEN, enabled) }
        _state.update { it.copy(updateOnOpen = enabled) }
        if (enabled && !state.value.refreshing) checkForUpdates()
    }

    private fun observeFavorites() {
        viewModelScope.launch {
            channelRepository.observeAllFavorite().collect { favorites ->
                val ids = favorites.mapTo(HashSet()) { it.id }
                _state.update { it.copy(favoriteIds = ids) }
            }
        }
    }

    private fun loadTrending() {
        val key = preferences.getString(KEY_TMDB, null).orEmpty()
        if (key.isBlank()) return
        viewModelScope.launch {
            val language = Locale.getDefault().toLanguageTag()
            cinemaEntries = discoverRepository.cinema(key, language, dayFromNow(-45), dayFromNow(0))
            soonEntries = discoverRepository.cinema(key, language, dayFromNow(1), dayFromNow(120))
            trendingEntries = discoverRepository.trending(
                apiKey = key,
                language = Locale.getDefault().toLanguageTag(),
            )
            chartEntries = STREAMING_SERVICES
                .flatMap { (service, id) -> listOf(Triple(service, id, true), Triple(service, id, false)) }
                .map { (service, id, series) ->
                    async {
                        Triple(
                            service,
                            series,
                            discoverRepository.mostWatched(
                                apiKey = key,
                                language = Locale.getDefault().toLanguageTag(),
                                provider = id,
                                series = series,
                            ),
                        )
                    }
                }
                .awaitAll()
            if (state.value.organized) arrangeHome()
        }
    }

    private fun dayFromNow(days: Int): String {
        val calendar = java.util.Calendar.getInstance()
        calendar.add(java.util.Calendar.DAY_OF_YEAR, days)
        return java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(calendar.time)
    }

    /** The key lives only on this TV: an APK anyone can download must not carry it. */
    fun saveTmdbKey(value: String) {
        val key = value.trim()
        preferences.edit { putString(KEY_TMDB, key) }
        _state.update { it.copy(tmdbEnabled = key.isNotBlank()) }
        // Whatever was opened without the key deserves another look.
        fullyLoaded.clear()
        loadedSeasons.clear()
        loadTrending()
    }

    private fun startWeather() {
        weatherJob?.cancel()
        weatherJob = viewModelScope.launch {
            while (true) {
                val report = discoverRepository.weather(state.value.weatherFixed)
                if (report != null) _state.update { it.copy(weather = report) }
                delay(if (report == null) WEATHER_RETRY else WEATHER_INTERVAL)
            }
        }
    }

    fun toggleWeatherPlace() {
        val fixed = !state.value.weatherFixed
        preferences.edit { putBoolean(KEY_WEATHER_FIXED, fixed) }
        _state.update { it.copy(weatherFixed = fixed) }
        startWeather()
    }

    suspend fun loadDetails(title: TvTitle) {
        if (title.kind == TvKind.LIVE || title.key in fullyLoaded) return
        val item = copyInUse(title)
        val fromServer = item.relationId?.let { discoverRepository.details(item.playlistUrl, it) }
        val key = preferences.getString(KEY_TMDB, null).orEmpty()
        val fromTmdb = if (key.isNotBlank() && !title.adult) {
            discoverRepository.lookup(
                apiKey = key,
                language = Locale.getDefault().toLanguageTag(),
                name = title.name,
                year = title.year ?: fromServer?.year,
                series = title.kind == TvKind.SERIES,
                tmdbId = fromServer?.tmdbId,
                originalName = fromServer?.originalName,
            )
        } else {
            null
        }
        if (fromServer == null && fromTmdb == null) return
        fullyLoaded += title.key
        _details.update { known ->
            val earlier = known[title.key]
            val loaded = fromServer ?: ContentDetails()
            known + (title.key to loaded.copy(
                tmdbId = fromTmdb?.tmdbId ?: loaded.tmdbId,
                episodes = loaded.episodes.map {
                    it.copy(title = episodeName(it.title, title.name))
                },
                plot = loaded.plot ?: earlier?.plot ?: fromTmdb?.plot,
                genre = loaded.genre ?: earlier?.genre,
                rating = loaded.rating ?: earlier?.rating ?: fromTmdb?.rating,
                year = loaded.year ?: earlier?.year ?: fromTmdb?.year,
                // TMDB has the full-size picture; providers usually link a small copy of it.
                backdrop = fromTmdb?.backdrop ?: loaded.backdrop ?: earlier?.backdrop,
            ))
        }
    }

    /** The copy of a series that was chosen for it, or simply the best one. */
    fun copyInUse(title: TvTitle): TvItem {
        if (title.kind != TvKind.SERIES || title.versions.size < 2) return title.best
        val chosen = _seriesCopy.value[title.key]
            ?: preferences.getString(KEY_SERIES_COPY + title.key, null)
        return title.versions.firstOrNull { it.streamId == chosen } ?: title.best
    }

    /** Moves a series to another copy, keeping names and pictures already found. */
    suspend fun useCopy(title: TvTitle, item: TvItem): Boolean {
        val known = details.value[title.key]
        if (copyInUse(title).streamId == item.streamId && known?.episodes?.isNotEmpty() == true) {
            return true
        }
        val loaded = item.relationId
            ?.let { discoverRepository.details(item.playlistUrl, it) }
            ?.episodes
            .orEmpty()
        if (loaded.isEmpty()) {
            notify(com.m3u.i18n.R.string.tv_copy_empty)
            return false
        }
        val earlier = known?.episodes.orEmpty().associateBy { it.season to it.number }
        val episodes = loaded.map { episode ->
            val same = earlier[episode.season to episode.number]
            episode.copy(
                title = episodeName(episode.title, title.name).ifBlank { same?.title.orEmpty() },
                plot = episode.plot ?: same?.plot,
                image = same?.image ?: episode.image,
                minutes = episode.minutes ?: same?.minutes,
            )
        }
        loadedSeasons.removeAll { it.startsWith("${title.key}#") }
        _details.update {
            it + (title.key to (it[title.key] ?: ContentDetails()).copy(episodes = episodes))
        }
        _seriesCopy.update { it + (title.key to item.streamId) }
        preferences.edit { putString(KEY_SERIES_COPY + title.key, item.streamId) }
        return true
    }

    fun chooseCopy(title: TvTitle, item: TvItem) {
        viewModelScope.launch { useCopy(title, item) }
    }

    private fun notify(message: Int) {
        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
    }

    /** Names, plots and pictures the provider left out of the episodes of one season. */
    suspend fun loadSeason(title: TvTitle, season: Int) {
        val key = preferences.getString(KEY_TMDB, null).orEmpty()
        val tmdbId = details.value[title.key]?.tmdbId
        val mark = "${title.key}#$season"
        if (key.isBlank() || title.adult || tmdbId == null || mark in loadedSeasons) return
        val found = discoverRepository.seasonEpisodes(
            apiKey = key,
            language = Locale.getDefault().toLanguageTag(),
            tmdbId = tmdbId,
            season = season,
        ) ?: return
        loadedSeasons += mark
        _details.update { known ->
            val current = known[title.key] ?: return@update known
            known + (title.key to current.copy(
                episodes = current.episodes.map { episode ->
                    val extra = found[episode.number].takeIf { episode.season == season }
                        ?: return@map episode
                    episode.copy(
                        title = episode.title.ifBlank { episodeName(extra.title, title.name) },
                        plot = episode.plot ?: extra.plot,
                        image = extra.image ?: episode.image,
                        minutes = episode.minutes ?: extra.minutes,
                    )
                },
            ))
        }
    }

    /**
     * Providers often repeat a film under the same name. When neither the name nor the folder
     * tells the copies apart, the server is asked for the real size of each video.
     */
    suspend fun rankVersions(title: TvTitle): TvTitle {
        val leaders = title.versions.takeWhile { it.score == title.best.score }
        if (title.kind != TvKind.MOVIE || leaders.size < 2) return title
        val measured = leaders.take(MAX_MEASURED).map { item ->
            val width = item.relationId
                ?.let { discoverRepository.details(item.playlistUrl, it)?.videoWidth }
                ?: 0
            val quality = when {
                width >= 3000 -> TvQuality.UHD
                width >= 1700 -> TvQuality.FHD
                width >= 1100 -> TvQuality.HD
                width > 0 -> TvQuality.SD
                else -> item.quality
            }
            width to item.copy(quality = quality)
        }
        val order = measured.sortedByDescending { it.first }.map { it.second } +
            leaders.drop(MAX_MEASURED)
        return title.copy(versions = order + title.versions.drop(leaders.size))
    }

    fun play(title: TvTitle, version: TvItem? = null, queue: List<TvTitle> = emptyList()) {
        val current = _playback.value
        if (current?.preview == true && current.title.key == title.key && title.kind == TvKind.LIVE) {
            _playback.value = current.copy(preview = false, fromPreview = true, queue = queue)
            enterChannel(title, queue)
            return
        }
        if (title.kind == TvKind.LIVE) enterChannel(title, queue)
        launchPlayback(TvPlayback(title, version ?: title.best, queue = queue), rank = version == null)
    }

    private fun enterChannel(title: TvTitle, queue: List<TvTitle>) {
        if (title.adult) return
        val before = currentChannel
        if (before != null && before.first.key != title.key) _lastChannel.value = before
        currentChannel = title to queue
    }

    fun playLastChannel() {
        val (title, queue) = _lastChannel.value ?: return
        play(title, queue = queue)
    }

    /**
     * Goes on from where it stopped: a film at its minute, a series at its episode. False when
     * nothing is known about it yet.
     */
    fun resume(title: TvTitle): Boolean {
        val item = title.versions.firstOrNull { resumeAt(it) != null } ?: return false
        val mark = resumeAt(item) ?: return false
        val startAt = mark.position.takeIf { it > 0 }
        if (title.kind != TvKind.SERIES) {
            launchPlayback(TvPlayback(title, item), rank = false, startAt = startAt)
            return true
        }
        playJob?.cancel()
        watchJob?.cancel()
        _playback.value = TvPlayback(title, item)
        playJob = viewModelScope.launch {
            loadDetails(title)
            useCopy(title, item)
            val episodes = details.value[title.key]?.episodes.orEmpty()
            val episode = episodes.firstOrNull { it.id == mark.episodeId }
                ?: episodes.firstOrNull { it.season == mark.season && it.number == mark.number }
            if (episode == null) {
                _playback.value = null
                _openRequest.value = title
            } else {
                begin(TvPlayback(title, item, episodes, episode), rank = false, startAt = startAt)
            }
        }
        return true
    }

    fun openRequestDone() {
        _openRequest.value = null
    }

    /** Off, 30, 60, 90 minutes and off again. */
    fun turnSleepTimer() {
        val next = when (_sleep.value) {
            null -> 30
            30 -> 60
            60 -> 90
            else -> null
        }
        _sleep.value = next
        sleepJob?.cancel()
        if (next == null) return
        sleepJob = viewModelScope.launch {
            delay(TimeUnit.MINUTES.toMillis(next - 1L))
            notify(com.m3u.i18n.R.string.tv_sleep_soon)
            delay(TimeUnit.MINUTES.toMillis(1))
            _sleep.value = null
            stop()
            _leaveApp.value = true
        }
    }

    /**
     * Tells whether asking for the film over several connections adds up. The film stops
     * meanwhile, since most accounts allow a single connection. Nothing here changes how films
     * are played.
     */
    fun testSpeed() {
        val current = _playback.value ?: return
        val address = PlaybackMeter.address ?: return
        if (current.title.kind == TvKind.LIVE || speedJob?.isActive == true) return
        val duration = playerManager.player.value?.duration?.takeIf { it > 0 }
        speedResume = positionToKeep(current)
        playJob?.cancel()
        watchJob?.cancel()
        playerManager.release()
        val lines = SPEED_ROUNDS.map { TvSpeedLine(it) }
        _speedTest.value = TvSpeedTest(lines)
        speedJob = viewModelScope.launch {
            val internet = discoverRepository.speed(INTERNET_TEST, null, null, 2_500)
            _speedTest.update { it?.copy(internet = internet?.mbps) }
            var total: Long? = null
            var refused = false
            lines.forEachIndexed { index, line ->
                val result = if (refused) {
                    // Insisting after a refusal could get the account blocked.
                    line.copy(done = true, skipped = true)
                } else {
                    // The server takes a moment to notice that the last connections are gone.
                    delay(3_000)
                    val sample = discoverRepository.speedTogether(
                        url = address,
                        userAgent = PlaybackMeter.userAgent ?: PlaybackMeter.ownAgent(context),
                        offsets = tvSpeedOffsets(line.connections, total),
                        millis = 6_000,
                    )
                    total = total ?: sample.totalBytes
                    refused = sample.delivering < line.connections
                    line.copy(
                        mbps = sample.mbps.takeIf { it > 0f },
                        delivering = sample.delivering,
                        done = true,
                    )
                }
                val needed = total?.let { bytes -> duration?.let { bytes * 8f / 1000f / it } }
                _speedTest.update { test ->
                    test?.copy(
                        needed = needed,
                        lines = test.lines.mapIndexed { place, old ->
                            if (place == index) result else old
                        },
                    )
                }
            }
            _speedTest.update { it?.copy(running = false) }
        }
    }

    fun closeSpeedTest() {
        speedJob?.cancel()
        _speedTest.value = null
        val current = _playback.value ?: return
        launchPlayback(current, rank = false, startAt = speedResume)
    }

    fun leftApp() {
        _leaveApp.value = false
    }

    /** Waits a moment, so running through the list does not open every channel on the way. */
    fun preview(title: TvTitle, queue: List<TvTitle>) {
        loadGuide(title)
        val current = _playback.value
        if (current?.preview == true && current.title.key == title.key) return
        // Moving on silences the channel left behind, and only stopping opens the next one.
        when {
            current == null -> playJob?.cancel()
            current.preview -> {
                playJob?.cancel()
                _playback.value = null
                playerManager.halt()
            }
            else -> stop()
        }
        playJob = viewModelScope.launch {
            delay(PREVIEW_DELAY)
            begin(TvPlayback(title, title.best, queue = queue, preview = true), rank = false)
        }
    }

    fun leavePreview() {
        if (_playback.value?.preview != false) stop()
    }

    private fun launchPlayback(playback: TvPlayback, rank: Boolean, startAt: Long? = null) {
        playJob?.cancel()
        watchJob?.cancel()
        val zapping = playback.title.kind == TvKind.LIVE && _playback.value != null
        _playback.value = playback
        if (zapping) playerManager.halt()
        playJob = viewModelScope.launch {
            // Several quick presses open only the last channel, once the decoder is free again.
            if (zapping) delay(ZAP_SETTLE)
            begin(playback, rank, startAt)
        }
    }

    private suspend fun begin(playback: TvPlayback, rank: Boolean, startAt: Long? = null) {
        // A slow server must not hold the film back just to tell equal copies apart.
        val ranked = if (rank) {
            // Awaited from outside: a request already under way cannot be interrupted.
            val ranking = viewModelScope.async { rankVersions(playback.title) }
            withTimeoutOrNull(RANK_PATIENCE) { ranking.await() } ?: playback.title
        } else {
            playback.title
        }
        val chosen = if (rank) ranked.best else playback.version
        val current = playback.copy(title = ranked, version = chosen)
        _playback.value = current
        if (current.title.kind == TvKind.LIVE) loadGuide(current.title)
        if (!current.preview) watch(current)
        val id = currentId(chosen)
        val episode = current.episode
        start(
            startAt = startAt,
            command = if (episode == null) {
                MediaCommand.Common(id)
            } else {
                MediaCommand.XtreamEpisode(
                    channelId = id,
                    episode = XtreamEpisodeInfo(
                        containerExtension = episode.extension,
                        episodeNum = episode.number.toString(),
                        id = episode.id,
                        title = episode.title,
                    ),
                )
            },
        )
    }

    /** A refresh gives every channel a new row, so an older card has to be matched again. */
    private suspend fun currentId(item: TvItem): Int {
        if (channelRepository.get(item.id) != null) return item.id
        val current = state.value
        val titles = when (item.kind) {
            TvKind.LIVE -> current.live
            TvKind.MOVIE -> current.movies
            TvKind.SERIES -> current.series
        } + current.adults
        return titles.firstNotNullOfOrNull { title ->
            title.versions.firstOrNull {
                it.streamId == item.streamId && it.playlistUrl == item.playlistUrl
            }
        }?.id ?: item.id
    }

    private fun loadGuide(title: TvTitle) {
        if (_guide.value?.first == title.key) return
        guideJob?.cancel()
        guideJob = viewModelScope.launch {
            delay(150)
            // The guide is often attached to just one of the copies of a channel.
            val entries = title.versions.take(3).firstNotNullOfOrNull { item ->
                discoverRepository.guide(item.playlistUrl, item.streamId).ifEmpty { null }
            }.orEmpty()
            _guide.value = title.key to entries
        }
    }

    fun playEpisode(title: TvTitle, version: TvItem, episodes: List<ContentEpisode>, episode: ContentEpisode) {
        launchPlayback(TvPlayback(title, version, episodes = episodes, episode = episode), rank = false)
    }

    fun retry() {
        val current = _playback.value ?: return
        launchPlayback(current, rank = false, startAt = positionToKeep(current))
    }

    /** Where the film was, so another copy of it goes on from the same minute. */
    private fun positionToKeep(playback: TvPlayback): Long? = playerManager.player.value
        ?.currentPosition
        ?.takeIf { playback.title.kind != TvKind.LIVE && it > 0 }

    private suspend fun start(command: MediaCommand, startAt: Long?) {
        try {
            playerManager.play(command, applyContinueWatching = startAt == null)
            if (startAt != null) playerManager.player.value?.seekTo(startAt)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The player reports its own failure on screen.
        }
    }

    fun playVersion(version: TvItem) {
        val current = _playback.value ?: return
        val episode = current.episode
        if (episode != null) {
            val startAt = positionToKeep(current)
            playJob?.cancel()
            playJob = viewModelScope.launch {
                if (!useCopy(current.title, version)) return@launch
                val episodes = details.value[current.title.key]?.episodes.orEmpty()
                val same = episodes.firstOrNull {
                    it.season == episode.season && it.number == episode.number
                }
                if (same == null) {
                    notify(com.m3u.i18n.R.string.tv_copy_missing)
                    useCopy(current.title, current.version)
                    return@launch
                }
                launchPlayback(
                    playback = current.copy(version = version, episodes = episodes, episode = same),
                    rank = false,
                    startAt = startAt,
                )
            }
            return
        }
        launchPlayback(
            playback = current.copy(version = version),
            rank = false,
            startAt = positionToKeep(current),
        )
    }

    fun zap(step: Int) {
        val current = _playback.value ?: return
        if (current.queue.size < 2) return
        val index = current.queue.indexOfFirst { it.key == current.title.key }
        if (index < 0) return
        play(current.queue[(index + step).mod(current.queue.size)], queue = current.queue)
    }

    fun nextEpisode() {
        val current = _playback.value ?: return
        val index = current.episodes.indexOfFirst { it.id == current.episode?.id }
        val next = current.episodes.getOrNull(index + 1).takeIf { index >= 0 } ?: return
        playEpisode(current.title, current.version, current.episodes, next)
    }

    private fun observeEndOfEpisode() {
        viewModelScope.launch {
            playerManager.playbackState.collect { playbackState ->
                if (playbackState == androidx.media3.common.Player.STATE_ENDED) nextEpisode()
            }
        }
    }

    /** Back from full screen: a channel opened from the list keeps playing beside it. */
    fun close() {
        watchJob?.cancel()
        val current = _playback.value
        if (current?.fromPreview == true) {
            _playback.value = current.copy(preview = true, fromPreview = false)
        } else {
            stop()
        }
    }

    fun stop() {
        playJob?.cancel()
        speedJob?.cancel()
        _speedTest.value = null
        watchJob?.cancel()
        if (_playback.value?.title?.kind?.let { it != TvKind.LIVE } == true) showResume()
        _playback.value = null
        playerManager.release()
    }

    fun toggleFavorite(title: TvTitle) {
        val marked = title.versions.filter { it.id in state.value.favoriteIds }
        viewModelScope.launch {
            // Clearing every copy keeps the heart truthful after a list refresh.
            marked.ifEmpty { listOf(title.best) }.forEach { item ->
                channelRepository.favouriteOrUnfavourite(currentId(item))
            }
        }
    }

    // region recently watched
    // Kept outside the database because refreshing a list replaces its channels.
    /**
     * Follows what is playing. Something opened by mistake is closed soon, so it only joins the
     * row after two minutes; from then on the exact point is kept.
     */
    private fun watch(playback: TvPlayback) {
        watchJob?.cancel()
        val item = playback.version
        val episode = playback.episode
        if (item.adult || playback.title.kind == TvKind.LIVE) return
        val reference = referenceOf(item)
        watchJob = viewModelScope.launch {
            var seconds = 0
            var kept = reference in recentReferences() &&
                resumeAt(item)?.let { it.episodeId == episode?.id } == true
            var finished = false
            while (true) {
                delay(1_000)
                if (!playerManager.isPlaying.value) continue
                seconds++
                if (!kept && seconds < SECONDS_TO_REMEMBER) continue
                if (kept && seconds % SECONDS_BETWEEN_MARKS != 0) continue
                val player = playerManager.player.value ?: continue
                val position = player.currentPosition
                val duration = player.duration.coerceAtLeast(0L)
                if (isFinished(position, duration)) {
                    if (!finished) finish(playback)
                    finished = true
                    kept = true
                    continue
                }
                saveResume(
                    reference,
                    TvResume(
                        position = position,
                        duration = duration,
                        season = episode?.season,
                        number = episode?.number,
                        episodeId = episode?.id,
                        episodeTitle = episode?.title,
                    ),
                )
                if (!kept || finished) remember(playback.title, item, episode)
                kept = true
                finished = false
            }
        }
    }

    /** A film leaves the row at its end; a series moves on to the next episode while it has one. */
    private fun finish(playback: TvPlayback) {
        val item = playback.version
        val index = playback.episodes.indexOfFirst { it.id == playback.episode?.id }
        val next = playback.episodes.getOrNull(index + 1).takeIf { index >= 0 }
        if (next == null) {
            forget(playback.title)
            return
        }
        saveResume(
            referenceOf(item),
            TvResume(0L, 0L, next.season, next.number, next.id, next.title),
        )
        remember(playback.title, item, next)
    }

    private fun saveResume(reference: String, mark: TvResume) {
        preferences.edit { putString(KEY_RESUME + reference, json.encodeToString(mark)) }
    }

    private fun resumeAt(item: TvItem): TvResume? =
        preferences.getString(KEY_RESUME + referenceOf(item), null)
            ?.let { runCatching { json.decodeFromString<TvResume>(it) }.getOrNull() }

    private fun resumeOf(titles: List<TvTitle>): Map<String, TvResume> = titles
        .mapNotNull { title ->
            title.versions.firstNotNullOfOrNull(::resumeAt)?.let { title.key to it }
        }
        .toMap()

    private fun showResume() {
        _state.update { it.copy(resume = resumeOf(it.recent)) }
    }

    fun forget(title: TvTitle) {
        val references = title.versions.mapTo(HashSet(), ::referenceOf)
        val left = recentReferences().filterNot { it in references }
        preferences.edit {
            putString(KEY_RECENT, left.joinToString("\n"))
            references.forEach { remove(KEY_EPISODE + it).remove(KEY_RESUME + it) }
        }
        _state.update { state -> state.copy(recent = state.recent.filterNot { it.key == title.key }) }
        viewModelScope.launch { saveSnapshot() }
    }

    private fun referenceOf(item: TvItem): String =
        "${item.playlistUrl}#${item.relationId ?: item.rawTitle}"

    private fun remember(title: TvTitle, item: TvItem, episode: ContentEpisode?) {
        val reference = referenceOf(item)
        val previous = recentReferences().filterNot { it == reference }
        preferences.edit {
            putString(KEY_RECENT, (listOf(reference) + previous).take(ROW_LIMIT).joinToString("\n"))
            if (episode != null) putString(KEY_EPISODE + reference, episode.id)
        }
        // Only this row changes, so the film does not pay for arranging the whole home again.
        _state.update { state ->
            state.copy(
                recent = (listOf(title) + state.recent.filterNot { it.key == title.key }).take(ROW_LIMIT)
            )
        }
        viewModelScope.launch { saveSnapshot() }
    }

    private fun recentReferences(): List<String> =
        preferences.getString(KEY_RECENT, null)?.split('\n').orEmpty().filter(String::isNotBlank)

    private fun recentTitles(state: TvLibraryState, index: Map<String, TvTitle>): List<TvTitle> {
        val references = recentReferences()
        if (references.isEmpty()) return emptyList()
        val wanted = references.toHashSet()
        // Channels have their own places; this row is for what has an end.
        val live = HashMap<String, TvTitle>()
        state.movies.forEach { title ->
            title.versions.forEach { item ->
                val reference = "${item.playlistUrl}#${item.relationId ?: item.rawTitle}"
                if (reference in wanted) live.putIfAbsent(reference, title)
            }
        }
        return references.mapNotNull { index[it] ?: live[it] }.distinctBy { it.key }
    }

    fun lastEpisodeId(item: TvItem): String? = preferences.getString(
        KEY_EPISODE + "${item.playlistUrl}#${item.relationId ?: item.rawTitle}",
        null,
    )
    // endregion

    fun submitLogin(address: String, username: String, password: String) {
        if (loginJob?.isActive == true) return
        loginJob = viewModelScope.launch {
            val typed = address.trim().replace("&amp;", "&")
            val link = if ("://" in typed) typed else "http://$typed"
            val fromLink = XtreamInput.decodeFromPlaylistUrlOrNull(link.substringBefore(' '))
            if (typed.isBlank() || fromLink == null) {
                _login.value = TvLoginStatus.INCOMPLETE
                return@launch
            }
            val input = XtreamInput(
                basicUrl = fromLink.basicUrl,
                username = credentialIn(link, "username") ?: username.trim(),
                password = credentialIn(link, "password") ?: password.trim(),
            )
            val plainList = input.username.isBlank() && input.password.isBlank() &&
                link.substringAfter("://").trimEnd('/').contains('/')
            if (!plainList && (input.username.isBlank() || input.password.isBlank())) {
                _login.value = TvLoginStatus.INCOMPLETE
                return@launch
            }
            val title = context.getString(com.m3u.i18n.R.string.tv_login_list_name)
            _login.value = TvLoginStatus.CHECKING
            val id = if (plainList) {
                SubscriptionWorker.m3u(workManager = workManager, title = title, url = link)
            } else {
                when (discoverRepository.checkAccount(input)) {
                    AccountCheck.REJECTED -> {
                        _login.value = TvLoginStatus.REJECTED
                        return@launch
                    }
                    AccountCheck.UNREACHABLE -> {
                        _login.value = TvLoginStatus.UNREACHABLE
                        return@launch
                    }
                    AccountCheck.OK -> importXtream(title, input)
                }
            }
            _login.value = TvLoginStatus.IMPORTING
            _login.value = if (awaitWork(id)) TvLoginStatus.IDLE else TvLoginStatus.FAILED
        }
    }

    private fun importXtream(title: String, input: XtreamInput): UUID = SubscriptionWorker.xtream(
        workManager = workManager,
        title = title,
        url = "",
        basicUrl = input.basicUrl,
        username = input.username,
        password = input.password,
    )

    private suspend fun awaitWork(id: UUID): Boolean {
        val finished = workManager.getWorkInfoByIdFlow(id).first { it == null || it.state.isFinished }
        val succeeded = finished?.state == WorkInfo.State.SUCCEEDED
        if (succeeded) {
            preferences.edit { putLong(KEY_LAST_REFRESH, System.currentTimeMillis()) }
        }
        return succeeded
    }

    fun refreshLists() {
        if (state.value.refreshing) return
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            try {
                waitWhilePlaying()
                // One import covers live, films and series, so each account is refreshed once.
                val works = playlists
                    .mapNotNull { playlist ->
                        when (playlist.source) {
                            DataSource.Xtream -> XtreamInput
                                .decodeFromPlaylistUrlOrNull(playlist.url)
                                ?.copy(type = null)
                                ?.let { playlist.title to it }
                            else -> {
                                playlistRepository.refresh(playlist.url)
                                null
                            }
                        }
                    }
                    .distinctBy { it.second }
                    .map { (title, input) -> importXtream(title, input) }
                if (works.map { awaitWork(it) }.any { imported -> !imported }) {
                    // Forgetting the fingerprints makes the next start try again.
                    preferences.edit { playlists.forEach { remove(KEY_FINGERPRINT + it.url) } }
                }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    fun removeLists() {
        viewModelScope.launch {
            playlists.forEach { playlistRepository.unsubscribe(it.url) }
            preferences.edit { remove(KEY_RECENT).remove(KEY_LAST_REFRESH).remove(KEY_TOTAL) }
            _login.value = TvLoginStatus.IDLE
        }
    }

    // region app update
    fun checkApp(asked: Boolean) {
        if (updateJob?.isActive == true) return
        updateJob = viewModelScope.launch {
            val release = discoverRepository.latestApp(APP_BASE + BuildConfig.UPDATE_FILE + ".json")
            when {
                release != null && release.code > BuildConfig.VERSION_CODE ->
                    _state.update { it.copy(update = TvAppUpdate(release)) }
                asked && release == null -> notify(com.m3u.i18n.R.string.tv_update_unknown)
                asked -> notify(com.m3u.i18n.R.string.tv_update_none)
            }
        }
    }

    fun postponeUpdate() {
        updateJob?.cancel()
        _state.update { it.copy(update = null) }
    }

    /** Downloads the new version and hands it to Android, which asks the person to confirm. */
    fun installUpdate() {
        val update = state.value.update ?: return
        if (updateJob?.isActive == true) return
        if (!context.packageManager.canRequestPackageInstalls()) {
            _state.update { it.copy(update = update.copy(needsPermission = true, failed = false)) }
            val permission = Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(permission) }
            return
        }
        updateJob = viewModelScope.launch {
            fun show(change: TvAppUpdate) = _state.update { it.copy(update = change) }
            show(TvAppUpdate(update.release, percent = 0))
            val file = File(context.cacheDir, "update/tv.apk")
            val complete = discoverRepository.download(
                url = APP_BASE + BuildConfig.UPDATE_FILE + ".apk",
                target = file,
                sha256 = update.release.sha256,
                onProgress = { show(TvAppUpdate(update.release, percent = it)) },
            )
            val opened = complete && runCatching {
                val address = androidx.core.content.FileProvider.getUriForFile(
                    context, "${context.packageName}.files", file,
                )
                context.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(address, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
            }.isSuccess
            show(TvAppUpdate(update.release, failed = !opened))
        }
    }
    // endregion

    private companion object {
        const val APP_BASE = "https://github.com/deymissonrodrigues/M3UAndroid/releases/download/tv/"
        const val KEY_AGENT = "player-agent"
        const val INTERNET_TEST = "https://speed.cloudflare.com/__down?bytes=100000000"
        val SPEED_ROUNDS = listOf(1, 2, 4)
        const val KEY_RESUME = "resume:"
        const val KEY_SERIES_COPY = "series-copy:"
        const val KEY_WEATHER_FIXED = "weather-fixed"
        const val KEY_LAST_REFRESH = "last-refresh"
        const val KEY_RECENT = "recent"
        const val KEY_TMDB = "tmdb-key"
        const val KEY_EPISODE = "episode:"
        const val ROW_LIMIT = 40
        const val MAX_MEASURED = 5
        const val CHART_SIZE = 10
        const val CHART_MINIMUM = 3

        /** Service numbers used by TMDB for Brazil. */
        val STREAMING_SERVICES = listOf(
            "Netflix" to 8,
            "Prime Video" to 119,
            "Disney+" to 337,
            "HBO Max" to 1899,
            "Globoplay" to 307,
        )
        const val KEY_OPENING = "opening"
        const val SLIDES_EACH = 5
        const val SECONDS_TO_REMEMBER = 120
        const val SECONDS_BETWEEN_MARKS = 5
        const val KEY_TOTAL = "last-total"
        const val KEY_FINGERPRINT = "fingerprint:"
        const val KEY_UPDATE_ON_OPEN = "update-on-open"
        const val PREVIEW_DELAY = 800L
        const val ZAP_SETTLE = 300L
        const val RANK_PATIENCE = 3_000L
        const val DOWNLOAD_SHARE = 55
        const val SAVE_SHARE = 45
        const val CHUNK = 1_000
        val WEATHER_INTERVAL = TimeUnit.MINUTES.toMillis(30)
        val WEATHER_RETRY = TimeUnit.MINUTES.toMillis(2)
    }
}

/** Reads a credential straight from the pasted link, whatever else the link carries. */
internal fun credentialIn(link: String, name: String): String? =
    Regex("[?&]$name=([^&\\s]+)", RegexOption.IGNORE_CASE).find(link)
        ?.groupValues?.get(1)
        ?.let { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
        ?.takeIf { it.isNotBlank() }
