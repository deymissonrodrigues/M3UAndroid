package com.m3u.tv

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.m3u.data.database.model.Channel
import com.m3u.data.database.model.DataSource
import com.m3u.data.database.model.Playlist
import com.m3u.data.database.model.isSeries
import com.m3u.data.database.model.isVod
import com.m3u.data.parser.xtream.XtreamEpisodeInfo
import com.m3u.data.parser.xtream.XtreamInput
import com.m3u.data.repository.channel.ChannelRepository
import com.m3u.data.repository.discover.AccountCheck
import com.m3u.data.repository.discover.ContentDetails
import com.m3u.data.repository.discover.ContentEpisode
import com.m3u.data.repository.discover.DiscoverRepository
import com.m3u.data.repository.discover.LatestEntry
import com.m3u.data.repository.discover.TrendingEntry
import com.m3u.data.repository.discover.WeatherReport
import com.m3u.data.repository.playlist.PlaylistRepository
import com.m3u.data.service.MediaCommand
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
    val local: List<TvTitle> = emptyList(),
    val recent: List<TvTitle> = emptyList(),
    val favoriteIds: Set<Int> = emptySet(),
    val weather: WeatherReport? = null,
    val weatherFixed: Boolean = false,
    val refreshing: Boolean = false,
    val tmdbEnabled: Boolean = false,
) {
    val favorites: List<TvTitle>
        get() = (live + movies + series).filter { title ->
            title.versions.any { it.id in favoriteIds }
        }
}

enum class TvLoginStatus { IDLE, CHECKING, IMPORTING, INCOMPLETE, REJECTED, UNREACHABLE, FAILED }

@Immutable
data class TvPlayback(
    val title: TvTitle,
    val version: TvItem,
    val episodes: List<ContentEpisode> = emptyList(),
    val episode: ContentEpisode? = null,
    /** Channels that up and down move through while watching live TV. */
    val queue: List<TvTitle> = emptyList(),
)

@OptIn(FlowPreview::class)
@HiltViewModel
class TvLibraryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playlistRepository: PlaylistRepository,
    private val channelRepository: ChannelRepository,
    private val discoverRepository: DiscoverRepository,
    private val playerManager: PlayerManager,
) : ViewModel() {
    private val preferences = context.getSharedPreferences("tv-home", Context.MODE_PRIVATE)
    private val workManager get() = WorkManager.getInstance(context)

    private val _state = MutableStateFlow(
        TvLibraryState(
            weatherFixed = preferences.getBoolean(KEY_WEATHER_FIXED, false),
            tmdbEnabled = !preferences.getString(KEY_TMDB, null).isNullOrBlank(),
        )
    )
    val state: StateFlow<TvLibraryState> = _state.asStateFlow()

    private val _details = MutableStateFlow<Map<String, ContentDetails>>(emptyMap())
    val details: StateFlow<Map<String, ContentDetails>> = _details.asStateFlow()

    private val _login = MutableStateFlow(TvLoginStatus.IDLE)
    val login: StateFlow<TvLoginStatus> = _login.asStateFlow()

    private val _playback = MutableStateFlow<TvPlayback?>(null)
    val playback: StateFlow<TvPlayback?> = _playback.asStateFlow()

    private var playlists: List<Playlist> = emptyList()
    private var trendingEntries: List<TrendingEntry> = emptyList()
    private val latest = java.util.concurrent.ConcurrentHashMap<String, List<LatestEntry>>()
    private val fullyLoaded = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var latestJob: Job? = null
    private var weatherJob: Job? = null
    private var playJob: Job? = null
    private var loginJob: Job? = null

    init {
        observeLibrary()
        observeFavorites()
        observeEndOfEpisode()
        startWeather()
        loadTrending()
    }

    private fun observeLibrary() {
        viewModelScope.launch {
            combine(
                playlistRepository.observeAll().map { all ->
                    all.filterNot { it.source == DataSource.EPG }
                }.distinctUntilChanged(),
                channelRepository.observeRevision().distinctUntilChanged(),
            ) { lists, _ -> lists }
                .debounce(400)
                .collectLatest { lists ->
                    playlists = lists
                    rebuildLibrary(lists)
                    refreshLatest()
                }
        }
        viewModelScope.launch {
            // Never keep the home waiting on a slow server.
            state.first { it.hasPlaylists == true }
            delay(HOME_PATIENCE)
            _state.update { it.copy(homeReady = true) }
        }
        viewModelScope.launch {
            state.first { it.hasPlaylists == true }
            val last = preferences.getLong(KEY_LAST_REFRESH, 0L)
            if (last != 0L && System.currentTimeMillis() - last > LIST_MAX_AGE) refreshLists()
        }
    }

    private suspend fun rebuildLibrary(lists: List<Playlist>) = withContext(Dispatchers.Default) {
        val live = mutableListOf<TvItem>()
        val movies = mutableListOf<TvItem>()
        val series = mutableListOf<TvItem>()
        lists.forEach { playlist ->
            val categories = HashMap<String, String>()
            val seen = HashSet<String>()
            channelRepository.getByPlaylistUrl(playlist.url)
                .sortedByDescending(Channel::favourite)
                .forEach { channel ->
                    if (channel.hidden || !seen.add(channel.url)) return@forEach
                    val kind = channel.kindIn(playlist)
                    val item = tvItem(
                        id = channel.id,
                        title = channel.title,
                        category = categories.getOrPut(channel.category) { channel.category },
                        cover = channel.cover,
                        relationId = channel.relationId,
                        playlistUrl = playlist.url,
                        kind = kind,
                    )
                    when (kind) {
                        TvKind.LIVE -> live += item
                        TvKind.MOVIE -> movies += item
                        TvKind.SERIES -> series += item
                    }
                }
        }
        // Insertion order is the provider's own order, which is what people expect for channels.
        val liveTitles = live.sortedBy { it.id }.map(::liveTitle)
        val movieTitles = groupTitles(movies).sortedBy { it.name.searchKey() }
        val seriesTitles = groupTitles(series).sortedBy { it.name.searchKey() }
        _state.update {
            it.copy(
                hasPlaylists = lists.isNotEmpty(),
                live = liveTitles,
                movies = movieTitles,
                series = seriesTitles,
                local = liveTitles.filter { title -> isGoiasStation(title.name) },
            )
        }
        latest.clear()
        lists.filter { it.isVod || it.isSeries }.forEach { playlist ->
            latest[playlist.url] = discoverRepository.cachedLatest(playlist.url)
        }
        arrangeHome()
    }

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
            .take(ROW_LIMIT)

        val byName = HashMap<String, MutableList<TvTitle>>()
        (current.movies + current.series).forEach { title ->
            byName.getOrPut(title.name.searchKey()) { mutableListOf() } += title
        }
        val matched = trendingEntries.mapNotNull { entry ->
            val kind = if (entry.series) TvKind.SERIES else TvKind.MOVIE
            val candidates = listOfNotNull(entry.title, entry.originalTitle)
                .flatMap { byName[it.searchKey()].orEmpty() }
                .filter { it.kind == kind }
            val title = candidates.firstOrNull { it.year != null && it.year == entry.year }
                ?: candidates.firstOrNull { it.year == null || entry.year == null }
            title?.let { it to entry }
        }.distinctBy { it.first.key }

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
        _state.update {
            it.copy(
                latestMovies = newest(series = false),
                latestSeries = newest(series = true),
                trending = matched.map { (title, _) -> title }.take(ROW_LIMIT),
                recent = recentTitles(it, index),
                homeReady = it.homeReady || latest.values.any { entries -> entries.isNotEmpty() },
            )
        }
    }

    private fun refreshLatest(force: Boolean = false) {
        latestJob?.cancel()
        latestJob = viewModelScope.launch {
            playlists.filter { it.isVod || it.isSeries }.forEach { playlist ->
                if (force || discoverRepository.isLatestStale(playlist.url)) {
                    try {
                        latest[playlist.url] = discoverRepository.fetchLatest(playlist.url)
                        arrangeHome()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // The cached arrivals stay on screen when the server does not answer.
                    }
                }
            }
            if (playlists.isNotEmpty()) _state.update { it.copy(homeReady = true) }
        }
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
            trendingEntries = discoverRepository.trending(
                apiKey = key,
                language = Locale.getDefault().toLanguageTag(),
            )
            if (trendingEntries.isNotEmpty()) arrangeHome()
        }
    }

    /** The key lives only on this TV: an APK anyone can download must not carry it. */
    fun saveTmdbKey(value: String) {
        val key = value.trim()
        preferences.edit { putString(KEY_TMDB, key) }
        _state.update { it.copy(tmdbEnabled = key.isNotBlank()) }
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
        if (title.kind == TvKind.LIVE) return
        if (title.key in fullyLoaded) return
        val item = title.best
        val id = item.relationId ?: return
        val loaded = discoverRepository.details(item.playlistUrl, id) ?: return
        fullyLoaded += title.key
        _details.update { known ->
            val earlier = known[title.key]
            known + (title.key to loaded.copy(
                plot = loaded.plot ?: earlier?.plot,
                genre = loaded.genre ?: earlier?.genre,
                rating = loaded.rating ?: earlier?.rating,
                year = loaded.year ?: earlier?.year,
                backdrop = loaded.backdrop ?: earlier?.backdrop,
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
        playJob?.cancel()
        _playback.value = TvPlayback(title, version ?: title.best, queue = queue)
        playJob = viewModelScope.launch {
            val ranked = if (version == null) rankVersions(title) else title
            val chosen = version ?: ranked.best
            _playback.value = TvPlayback(ranked, chosen, queue = queue)
            remember(chosen, null)
            start(MediaCommand.Common(chosen.id))
        }
    }

    fun playEpisode(title: TvTitle, version: TvItem, episodes: List<ContentEpisode>, episode: ContentEpisode) {
        playJob?.cancel()
        _playback.value = TvPlayback(title, version, episodes = episodes, episode = episode)
        playJob = viewModelScope.launch {
            remember(version, episode)
            start(
                MediaCommand.XtreamEpisode(
                    channelId = version.id,
                    episode = XtreamEpisodeInfo(
                        containerExtension = episode.extension,
                        episodeNum = episode.number.toString(),
                        id = episode.id,
                        title = episode.title,
                    ),
                )
            )
        }
    }

    private suspend fun start(command: MediaCommand) {
        try {
            playerManager.play(command)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The player reports its own failure on screen.
        }
    }

    fun nextVersion() {
        val current = _playback.value ?: return
        val versions = current.title.versions
        if (versions.size < 2) return
        val index = versions.indexOfFirst { it.id == current.version.id }
        play(current.title, versions[(index + 1) % versions.size], current.queue)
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

    fun stop() {
        playJob?.cancel()
        _playback.value = null
        playerManager.release()
    }

    fun toggleFavorite(title: TvTitle) {
        val marked = title.versions.filter { it.id in state.value.favoriteIds }
        viewModelScope.launch {
            // Clearing every copy keeps the heart truthful after a list refresh.
            marked.ifEmpty { listOf(title.best) }.forEach { item ->
                channelRepository.favouriteOrUnfavourite(item.id)
            }
        }
    }

    // region recently watched
    // Kept outside the database because refreshing a list replaces its channels.
    private fun remember(item: TvItem, episode: ContentEpisode?) {
        val reference = "${item.playlistUrl}#${item.relationId ?: item.rawTitle}"
        val previous = recentReferences().filterNot { it == reference }
        preferences.edit {
            putString(KEY_RECENT, (listOf(reference) + previous).take(ROW_LIMIT).joinToString("\n"))
            if (episode != null) putString(KEY_EPISODE + reference, episode.id)
        }
        viewModelScope.launch { arrangeHome() }
    }

    private fun recentReferences(): List<String> =
        preferences.getString(KEY_RECENT, null)?.split('\n').orEmpty().filter(String::isNotBlank)

    private fun recentTitles(state: TvLibraryState, index: Map<String, TvTitle>): List<TvTitle> {
        val references = recentReferences()
        if (references.isEmpty()) return emptyList()
        val wanted = references.toHashSet()
        val live = HashMap<String, TvTitle>()
        (state.live + state.movies).forEach { title ->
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
            val typed = address.trim()
            val link = if ("://" in typed) typed else "http://$typed"
            val fromLink = XtreamInput.decodeFromPlaylistUrlOrNull(link)
            if (typed.isBlank() || fromLink == null) {
                _login.value = TvLoginStatus.INCOMPLETE
                return@launch
            }
            val input = XtreamInput(
                basicUrl = fromLink.basicUrl,
                username = username.trim().ifBlank { fromLink.username },
                password = password.trim().ifBlank { fromLink.password },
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
                works.forEach { awaitWork(it) }
                refreshLatest(force = true)
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    fun removeLists() {
        viewModelScope.launch {
            playlists.forEach { playlistRepository.unsubscribe(it.url) }
            preferences.edit { remove(KEY_RECENT).remove(KEY_LAST_REFRESH) }
            _login.value = TvLoginStatus.IDLE
        }
    }

    private companion object {
        const val KEY_WEATHER_FIXED = "weather-fixed"
        const val KEY_LAST_REFRESH = "last-refresh"
        const val KEY_RECENT = "recent"
        const val KEY_TMDB = "tmdb-key"
        const val KEY_EPISODE = "episode:"
        const val ROW_LIMIT = 40
        const val MAX_MEASURED = 5
        const val HOME_PATIENCE = 12_000L
        val WEATHER_INTERVAL = TimeUnit.MINUTES.toMillis(30)
        val WEATHER_RETRY = TimeUnit.MINUTES.toMillis(2)
        val LIST_MAX_AGE = TimeUnit.HOURS.toMillis(12)
    }
}
