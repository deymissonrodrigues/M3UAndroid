package com.m3u.tv

import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.tv.material3.Text
import com.m3u.data.repository.discover.ContentDetails
import com.m3u.data.tv.model.keyCode
import com.m3u.i18n.R.string

@Composable
fun App(
    viewModel: TvHomeViewModel = hiltViewModel(),
    libraryViewModel: TvLibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val player by viewModel.player.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val remoteControlCode by viewModel.remoteControlCode.collectAsStateWithLifecycle()
    val view = LocalView.current
    val localeTag = LocalConfiguration.current.locales[0].toLanguageTag()
    val context = LocalContext.current
    val diagnosticsShareTitle = stringResource(string.feat_setting_extension_diagnostics_share_title)
    val currentDiagnosticsShareTitle by rememberUpdatedState(diagnosticsShareTitle)
    val library by libraryViewModel.state.collectAsStateWithLifecycle()
    val details by libraryViewModel.details.collectAsStateWithLifecycle()
    val login by libraryViewModel.login.collectAsStateWithLifecycle()
    val playback by libraryViewModel.playback.collectAsStateWithLifecycle()
    var destination by rememberSaveable { mutableStateOf(TvDestination.Home) }
    var opened by remember { mutableStateOf<TvTitle?>(null) }
    var addingList by rememberSaveable { mutableStateOf(false) }
    var showExtensions by rememberSaveable { mutableStateOf(false) }
    var backdrop by remember { mutableStateOf<TvBackdropArt?>(null) }
    val guide by libraryViewModel.guide.collectAsStateWithLifecycle()
    val playbackError by libraryViewModel.playbackError.collectAsStateWithLifecycle()
    // Tabs keep the focus when they are what changed the screen; otherwise content takes it.
    var focusContent by remember { mutableStateOf(true) }
    // Further down the home, the menu makes room for the rows.
    var homeDeep by remember { mutableStateOf(false) }
    var loginStarted by remember { mutableStateOf(false) }
    val memory = remember { TvFocusMemory() }
    val tabs = remember { FocusRequester() }
    val screens = rememberSaveableStateHolder()
    val stage = remember { TvStage() }

    val open: (TvTitle, List<TvTitle>) -> Unit = { title, queue ->
        if (title.kind == TvKind.LIVE) libraryViewModel.play(title, queue = queue) else opened = title
    }
    val playOrOpen: (TvTitle, List<TvTitle>) -> Unit = { title, queue ->
        if (title.kind == TvKind.SERIES) opened = title else libraryViewModel.play(title, queue = queue)
    }
    val seriesCopy by libraryViewModel.seriesCopy.collectAsStateWithLifecycle()
    val lastChannel by libraryViewModel.lastChannel.collectAsStateWithLifecycle()
    val sleep by libraryViewModel.sleep.collectAsStateWithLifecycle()
    val speedTest by libraryViewModel.speedTest.collectAsStateWithLifecycle()
    val leaveApp by libraryViewModel.leaveApp.collectAsStateWithLifecycle()
    val openRequest by libraryViewModel.openRequest.collectAsStateWithLifecycle()
    LaunchedEffect(openRequest) {
        openRequest?.let {
            opened = it
            libraryViewModel.openRequestDone()
        }
    }
    LaunchedEffect(leaveApp) {
        if (!leaveApp) return@LaunchedEffect
        libraryViewModel.leftApp()
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>()
            .firstOrNull()
            ?.finish()
    }
    // Leaving the app frees the connection, which many lists allow only once.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { libraryViewModel.stop() }
    LaunchedEffect(library.hasPlaylists) {
        if (library.hasPlaylists == true && !addingList) destination = TvDestination.Home
    }
    LaunchedEffect(login) {
        if (login == TvLoginStatus.IMPORTING) loginStarted = true
        if (login == TvLoginStatus.IDLE && loginStarted) {
            loginStarted = false
            addingList = false
        }
    }

    BackHandler(enabled = opened != null || addingList || showExtensions || destination != TvDestination.Home) {
        focusContent = true
        when {
            opened != null -> opened = null
            addingList -> addingList = false
            showExtensions -> when (
                tvAppBackTarget(
                    playerVisible = false,
                    providerSubscriptionVisible = state.providerSubscriptionForm != null,
                    extensionSettingsVisible = state.extensionSettings != null,
                )
            ) {
                TvAppBackTarget.PROVIDER_SUBSCRIPTION -> viewModel.closeProviderSubscription()
                TvAppBackTarget.EXTENSION_SETTINGS -> viewModel.closeExtensionSettings()
                else -> showExtensions = false
            }
            else -> destination = TvDestination.Home
        }
    }

    LaunchedEffect(view) {
        viewModel.remoteDirections.collect { direction ->
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, direction.keyCode))
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, direction.keyCode))
        }
    }
    LaunchedEffect(viewModel, localeTag) {
        viewModel.updateLocale(localeTag)
    }
    LaunchedEffect(viewModel, context) {
        viewModel.extensionDiagnostics.collect { payload ->
            context.startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_TEXT, payload)
                    },
                    currentDiagnosticsShareTitle,
                )
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
    ) {
        val playing = playback
        val title = opened
        if (playing != null && !playing.preview) {
            Box(Modifier.fillMaxSize().background(Color.Black))
        }
        TvStagePicture(
            stage = stage,
            player = player,
            above = playing?.preview == true && playbackState != Player.STATE_IDLE,
            waiting = playbackState == Player.STATE_BUFFERING,
        )
        when {
            playing != null && !playing.preview -> TvPlayerScreen(
                stage = stage,
                error = playbackError,
                guide = guide?.takeIf { it.first == playing.title.key }?.second,
                art = TvBackdropArt(
                    artwork = playing.episode?.image?.let(::fullSizeStill)
                        ?: details[playing.title.key]?.backdrop,
                    poster = playing.title.cover,
                ),
                onRetry = libraryViewModel::retry,
                onEpisode = { episode ->
                    libraryViewModel.playEpisode(
                        playing.title, playing.version, playing.episodes, episode,
                    )
                },
                playback = playing.withPictures(details[playing.title.key]),
                lastChannel = lastChannel?.first,
                onLastChannel = libraryViewModel::playLastChannel,
                speedTest = speedTest,
                onSpeedTest = libraryViewModel::testSpeed,
                onSpeedClose = libraryViewModel::closeSpeedTest,
                sleep = sleep,
                onSleep = libraryViewModel::turnSleepTimer,
                onSeason = { season -> libraryViewModel.loadSeason(playing.title, season) },
                player = player,
                isPlaying = isPlaying,
                playbackState = playbackState,
                favorite = playing.title.versions.any { it.id in library.favoriteIds },
                onPlayPause = { viewModel.pauseOrContinue(!isPlaying) },
                onFavorite = { libraryViewModel.toggleFavorite(playing.title) },
                onZap = libraryViewModel::zap,
                listNames = library.listNames,
                onVersion = libraryViewModel::playVersion,
                onNextEpisode = libraryViewModel::nextEpisode,
                onClose = {
                    focusContent = true
                    libraryViewModel.close()
                },
            )

            library.hasPlaylists == null -> TvWaiting(library)

            showExtensions -> ExtensionsPane(state, viewModel, localeTag)

            library.hasPlaylists == false || addingList -> TvLoginScreen(
                status = login,
                sync = library.sync,
                onSubmit = libraryViewModel::submitLogin,
            )

            title != null -> {
                var shown by remember(title.key) { mutableStateOf(title) }
                var loaded by remember(title.key) { mutableStateOf(false) }
                LaunchedEffect(title.key) {
                    libraryViewModel.loadDetails(title)
                    loaded = true
                    shown = libraryViewModel.rankVersions(title)
                }
                var still by remember(title.key) { mutableStateOf<String?>(null) }
                TvImmersiveBackdrop(
                    TvBackdropArt(still ?: details[title.key]?.backdrop, title.cover)
                )
                TvDetailsScreen(
                    title = shown,
                    details = details[title.key],
                    detailsLoaded = loaded,
                    favorite = title.versions.any { it.id in library.favoriteIds },
                    lastEpisodeId = libraryViewModel.lastEpisodeId(
                        remember(title.key, seriesCopy) { libraryViewModel.copyInUse(title) }
                    ),
                    copy = remember(title.key, seriesCopy) { libraryViewModel.copyInUse(title) },
                    listNames = library.listNames,
                    onCopy = { item -> libraryViewModel.chooseCopy(title, item) },
                    onPlay = { version -> libraryViewModel.play(shown, version) },
                    onPlayEpisode = { episode ->
                        libraryViewModel.playEpisode(
                            title = title,
                            version = libraryViewModel.copyInUse(title),
                            episodes = details[title.key]?.episodes.orEmpty(),
                            episode = episode,
                        )
                    },
                    onFavorite = { libraryViewModel.toggleFavorite(title) },
                    onStill = { still = it },
                    onSeason = { season -> libraryViewModel.loadSeason(title, season) },
                )
            }

            else -> {
                TvImmersiveBackdrop(backdrop.takeIf { destination == TvDestination.Home })
                Column(Modifier.fillMaxSize()) {
                    AnimatedVisibility(destination != TvDestination.Home || !homeDeep) {
                        TvTopBar(
                            selected = destination,
                            weather = library.weather,
                            focusRequester = tabs,
                            onSelect = {
                                focusContent = false
                                homeDeep = false
                                destination = it
                            },
                            refreshing = library.refreshing,
                            onRefresh = libraryViewModel::refreshLists,
                        )
                    }
                    // Work behind the scenes never blocks the screen, it only reports here.
                    library.sync?.takeIf { library.homeReady }?.let { sync ->
                        TvSyncStatus(
                            sync = sync,
                            compact = true,
                            modifier = Modifier.padding(start = 56.dp, bottom = 6.dp),
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        screens.SaveableStateProvider(destination.name) {
                            BrowseDestination(
                                destination = destination,
                                library = library,
                                details = details,
                                memory = memory,
                                tabs = tabs,
                                takeFocus = focusContent,
                                onBackdrop = { backdrop = it },
                                onDeep = { homeDeep = it },
                                onForget = libraryViewModel::forget,
                                onResume = { title ->
                                    if (!libraryViewModel.resume(title)) {
                                        playOrOpen(title, emptyList())
                                    }
                                },
                                onCheckApp = { libraryViewModel.checkApp(asked = true) },
                                onNeedDetails = libraryViewModel::loadDetails,
                                onPlayOrOpen = playOrOpen,
                                onOpen = open,
                                onFavorite = libraryViewModel::toggleFavorite,
                                onRefresh = libraryViewModel::refreshLists,
                                onToggleWeather = libraryViewModel::toggleWeatherPlace,
                                onAddList = { addingList = true },
                                onRemoveLists = libraryViewModel::removeLists,
                                onExtensions = { showExtensions = true },
                                onTmdbKey = libraryViewModel::saveTmdbKey,
                                onToggleUpdate = libraryViewModel::toggleUpdateOnOpen,
                                live = {
                                    TvLiveScreen(
                                        stage = stage,
                                        state = library,
                                        playback = playback,
                                        playbackState = playbackState,
                                        guide = guide,
                                        memory = memory,
                                        tabs = tabs,
                                        takeFocus = focusContent,
                                        onPreview = libraryViewModel::preview,
                                        onLeave = libraryViewModel::leavePreview,
                                        onOpen = open,
                                        onFavorite = libraryViewModel::toggleFavorite,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        library.update?.takeIf { playback == null && library.hasPlaylists == true && !addingList }
            ?.let { update ->
                TvUpdatePanel(
                    update = update,
                    onInstall = libraryViewModel::installUpdate,
                    onLater = libraryViewModel::postponeUpdate,
                )
            }

        // The phone pairing code belongs to the extensions screen and nowhere else.
        val settingUp = playback == null && showExtensions
        remoteControlCode?.takeIf { settingUp }?.let { code ->
            val displayCode = code.toString().padStart(6, '0')
            val spokenCode = displayCode.toCharArray().joinToString(separator = " ")
            val pairingCodeDescription =
                stringResource(string.ui_remote_control_pairing_code, spokenCode)
            Text(
                text = displayCode,
                color = TvColors.TextPrimary,
                fontFamily = TvFonts.Body,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(24.dp)
                    .background(TvColors.Surface.copy(alpha = 0.86f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
                    .clearAndSetSemantics {
                        contentDescription = pairingCodeDescription
                        liveRegion = LiveRegionMode.Polite
                    }
            )
        }
    }
}

/** Pictures and names found after the film opened reach the row of episodes as well. */
private fun TvPlayback.withPictures(details: ContentDetails?): TvPlayback {
    if (episodes.isEmpty() || details == null) return this
    val known = details.episodes.associateBy { it.id }
    return copy(episodes = episodes.map { known[it.id] ?: it })
}

@Composable
private fun BrowseDestination(
    destination: TvDestination,
    library: TvLibraryState,
    details: Map<String, ContentDetails>,
    memory: TvFocusMemory,
    tabs: FocusRequester,
    takeFocus: Boolean,
    onBackdrop: (TvBackdropArt?) -> Unit,
    onDeep: (Boolean) -> Unit,
    onForget: (TvTitle) -> Unit,
    onResume: (TvTitle) -> Unit,
    onCheckApp: () -> Unit,
    onNeedDetails: suspend (TvTitle) -> Unit,
    onPlayOrOpen: (TvTitle, List<TvTitle>) -> Unit,
    onOpen: (TvTitle, List<TvTitle>) -> Unit,
    onFavorite: (TvTitle) -> Unit,
    onRefresh: () -> Unit,
    onToggleWeather: () -> Unit,
    onAddList: () -> Unit,
    onRemoveLists: () -> Unit,
    onExtensions: () -> Unit,
    onTmdbKey: (String) -> Unit,
    onToggleUpdate: () -> Unit,
    live: @Composable () -> Unit,
) {
    when (destination) {
        TvDestination.Home -> TvHomeScreen(
            state = library,
            details = details,
            memory = memory,
            tabs = tabs,
            takeFocus = takeFocus,
            onBackdrop = onBackdrop,
            onDeep = onDeep,
            onForget = onForget,
            onResume = onResume,
            onNeedDetails = onNeedDetails,
            onPlay = onPlayOrOpen,
            onFavorite = onFavorite,
        )

        TvDestination.Live -> live()

        TvDestination.Movies, TvDestination.Series -> TvCatalogScreen(
            screen = destination.name,
            kind = if (destination == TvDestination.Movies) TvKind.MOVIE else TvKind.SERIES,
            all = if (destination == TvDestination.Movies) library.movies else library.series,
            latest = if (destination == TvDestination.Movies) {
                library.latestMovies
            } else {
                library.latestSeries
            },
            state = library,
            memory = memory,
            tabs = tabs,
            takeFocus = takeFocus,
            onOpen = onOpen,
            onFavorite = onFavorite,
        )

        TvDestination.Favorites -> TvFavoritesScreen(
            state = library,
            memory = memory,
            tabs = tabs,
            takeFocus = takeFocus,
            onOpen = onOpen,
            onFavorite = onFavorite,
        )

        TvDestination.Search -> TvSearchScreen(
            state = library,
            takeFocus = takeFocus,
            onOpen = onOpen,
            onFavorite = onFavorite,
        )

        TvDestination.Settings -> TvSettingsScreen(
            state = library,
            takeFocus = takeFocus,
            onRefresh = onRefresh,
            onToggleWeather = onToggleWeather,
            onAddList = onAddList,
            onRemoveLists = onRemoveLists,
            onExtensions = onExtensions,
            onTmdbKey = onTmdbKey,
            onToggleUpdate = onToggleUpdate,
            onCheckApp = onCheckApp,
        )
    }
}

@Composable
private fun ExtensionsPane(
    state: TvUiState,
    viewModel: TvHomeViewModel,
    localeTag: String,
) {
    StatusScreen(
        state = state,
        onExternalExtensionsEnabled = viewModel::setExternalExtensionsEnabled,
        onEnableExtension = viewModel::enableExtensionPlugin,
        onReauthorizeExtension = viewModel::reauthorizeExtensionPlugin,
        onDisableExtension = viewModel::disableExtensionPlugin,
        onRevokeExtension = viewModel::revokeExtensionPlugin,
        onClearExtensionData = viewModel::clearExtensionData,
        onExportExtensionDiagnostics = viewModel::exportExtensionDiagnostics,
        onOpenExtensionSettings = { viewModel.openExtensionSettings(it, localeTag) },
        onCloseExtensionSettings = viewModel::closeExtensionSettings,
        onUpdateExtensionSetting = { sectionId, fieldKey, editToken, value ->
            viewModel.updateExtensionSetting(sectionId, fieldKey, editToken, value, localeTag)
        },
        onRefreshProviders = viewModel::refreshSubscriptionProviders,
        onOpenProviderSubscription = viewModel::openProviderSubscription,
        onReauthenticateProvider = viewModel::reauthenticateProviderAccount,
        onCloseProviderSubscription = viewModel::closeProviderSubscription,
        onUpdateProviderTitle = viewModel::updateProviderSubscriptionTitle,
        onSelectProviderKind = viewModel::selectProviderKind,
        onUpdateProviderSetting = viewModel::updateProviderSetting,
        onSubmitProviderSubscription = viewModel::submitProviderSubscription,
    )
}
