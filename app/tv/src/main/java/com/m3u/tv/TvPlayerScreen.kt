package com.m3u.tv

import androidx.activity.compose.BackHandler
import android.content.Context
import android.app.ActivityManager
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.m3u.data.service.PlaybackMeter
import com.m3u.data.service.PlaybackSync
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import androidx.media3.common.PlaybackException
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.HttpDataSource
import androidx.media3.ui.SubtitleView
import com.m3u.data.repository.discover.ContentEpisode
import com.m3u.data.repository.discover.GuideEntry
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.width
import androidx.compose.ui.layout.ContentScale
import androidx.tv.material3.Icon
import coil.compose.AsyncImage
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.tv.material3.Text
import com.m3u.i18n.R.string
import java.util.Locale
import kotlinx.coroutines.delay

private const val CONTROLS_TIMEOUT = 5_000L
private const val SEEK_STEP = 10_000L
/** The offers that show up by themselves in the corner, at their moment. */
private enum class TvPlayerChip { INTRO, NEXT }

private const val NEXT_WINDOW = 45_000L
private const val INTRO_LENGTH = 60_000L
private const val INTRO_WINDOW = 8 * 60_000L
private const val INTRO_SETTLE = 20
private val INTRO_RANGE = 5_000L..240_000L
private const val SCRUB_COMMIT = 220L
private const val SCRUB_HELD = 1_500L

/** Shorter waits, such as the ones after a jump, pass without a message. */
private const val STALL_PATIENCE = 800L
private const val SCRUB_LINGER = 1_400L
private const val FIRST_FRAME_PATIENCE = 400L

/** Holding the arrow repeats about twenty times a second; one jump in four keeps it readable. */
private const val SCRUB_EVERY = 4
private const val STARTUP_BUFFER = 2_500L

/** Automatic keeps the film's own proportions, whatever the size of the TV. */
enum class TvVideoSize { AUTO, FILL, ZOOM, WIDE, CLASSIC }

@Composable
fun TvPlayerScreen(
    playback: TvPlayback,
    error: PlaybackException?,
    guide: List<GuideEntry>?,
    art: TvBackdropArt,
    player: Player?,
    isPlaying: Boolean,
    playbackState: Int,
    favorite: Boolean,
    onPlayPause: () -> Unit,
    onFavorite: () -> Unit,
    onZap: (Int) -> Unit,
    listNames: Map<String, String>,
    onVersion: (TvItem) -> Unit,
    onNextEpisode: () -> Unit,
    onRetry: () -> Unit,
    onEpisode: (ContentEpisode) -> Unit,
    onClose: () -> Unit,
    lastChannel: TvTitle?,
    onLastChannel: () -> Unit,
    sleep: Int?,
    onSleep: () -> Unit,
    speedTest: TvSpeedTest?,
    onSpeedTest: () -> Unit,
    onSpeedClose: () -> Unit,
    onSeason: suspend (Int) -> Unit,
) {
    val live = playback.title.kind == TvKind.LIVE
    val sourceKey = playback.version.id to playback.episode?.id
    var controls by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var pending by remember(sourceKey) { mutableStateOf<Long?>(null) }
    var scrubbing by remember(sourceKey) { mutableStateOf(false) }
    var introStart by remember(sourceKey) { mutableStateOf<Long?>(null) }
    var introAdjusted by remember(sourceKey) { mutableStateOf(false) }
    var applied by remember { mutableStateOf<Player?>(null) }
    var browsedSeason by remember { mutableStateOf<Int?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var onZapButton by remember { mutableStateOf(false) }
    var videoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    var cues by remember { mutableStateOf<List<Cue>>(emptyList()) }
    var loaded by remember(sourceKey) { mutableIntStateOf(0) }
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("tv-player", Context.MODE_PRIVATE) }
    var size by remember {
        mutableStateOf(
            TvVideoSize.entries.getOrElse(preferences.getInt("size", 0)) { TvVideoSize.AUTO }
        )
    }
    // Only some titles come out of step, so each one keeps its own and the others stay as they are.
    val pictureDelayKey = "picture-delay:${playback.title.key}"
    var pictureDelay by remember(pictureDelayKey) {
        val kept = preferences.getInt(pictureDelayKey, 0)
        PlaybackSync.pictureDelay = kept
        mutableIntStateOf(kept)
    }
    var showSync by remember { mutableStateOf(false) }
    var dropped by remember(sourceKey) { mutableIntStateOf(0) }
    fun delayPicture(millis: Int) {
        PlaybackSync.pictureDelay = millis
        pictureDelay = PlaybackSync.pictureDelay
        preferences.edit {
            if (pictureDelay == 0) remove(pictureDelayKey) else putInt(pictureDelayKey, pictureDelay)
        }
    }
    val failed = error != null && playbackState == Player.STATE_IDLE
    val opening = !failed &&
        (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_BUFFERING)
    val screenRequester = remember { FocusRequester() }
    val playRequester = remember { FocusRequester() }
    val timelineRequester = remember { FocusRequester() }
    val chipRequester = remember { FocusRequester() }
    var showEpisodes by remember { mutableStateOf(false) }
    val introPlaceKey = "intro-at:${playback.title.key}"
    val introPlace = remember(sourceKey) { preferences.getLong(introPlaceKey, -1L) }
    val hasNext = playback.episode != null &&
        playback.episodes.lastOrNull()?.id != playback.episode.id
    val chip = when {
        failed || playback.episode == null -> null
        hasNext && duration > INTRO_WINDOW && duration - position < NEXT_WINDOW -> TvPlayerChip.NEXT
        // Used once, the button knows where the opening of this series starts.
        introPlace >= 0 && position in (introPlace - 6_000)..(introPlace + 25_000) -> TvPlayerChip.INTRO
        controls && introPlace < 0 && position < INTRO_WINDOW -> TvPlayerChip.INTRO
        else -> null
    }
    val view = LocalView.current

    var speed by remember { mutableFloatStateOf(0f) }
    var ahead by remember { mutableLongStateOf(0L) }
    var freeMemory by remember { mutableIntStateOf(0) }
    var decoder by remember { mutableStateOf<String?>(null) }
    var started by remember(sourceKey) { mutableStateOf(false) }
    LaunchedEffect(isPlaying) { if (isPlaying) started = true }
    var held by remember { mutableStateOf(false) }
    var jumpedAt by remember(sourceKey) { mutableLongStateOf(0L) }
    var waiting by remember(sourceKey) { mutableStateOf(true) }
    LaunchedEffect(opening, sourceKey) {
        if (opening && started) delay(STALL_PATIENCE)
        waiting = opening
    }
    val stalled = opening && waiting && started
    // The artwork stays until there is a picture to fade into, so no black screen in between.
    val unseen = opening && (position <= 0L || player == null)
    var rendered by remember(sourceKey) { mutableStateOf(false) }
    var covered by remember(sourceKey) { mutableStateOf(unseen) }
    DisposableEffect(player, sourceKey) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                rendered = true
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    LaunchedEffect(sourceKey, unseen, rendered, failed, playbackState) {
        when {
            rendered || failed -> covered = false
            unseen -> covered = true
            playbackState == Player.STATE_READY -> {
                // Radio has no picture at all.
                delay(FIRST_FRAME_PATIENCE)
                covered = false
            }
        }
    }
    // Kept for the controls, where there is time to read it or take a photo.
    var stallsAlone by remember(playback.title.key) { mutableIntStateOf(0) }
    var stallsJump by remember(playback.title.key) { mutableIntStateOf(0) }
    var lastStall by remember(playback.title.key) { mutableStateOf<String?>(null) }
    val measures = stringResource(string.tv_player_stall, speed, ahead / 1000f, freeMemory)
    val latestMeasures by rememberUpdatedState(measures)
    val latestDropped by rememberUpdatedState<(Int) -> Unit> { dropped += it }
    DisposableEffect(player) {
        val source = player as? ExoPlayer
        val listener = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                decoder = decoderName
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long,
            ) {
                latestDropped(droppedFrames)
            }
        }
        decoder = null
        source?.addAnalyticsListener(listener)
        onDispose { source?.removeAnalyticsListener(listener) }
    }
    LaunchedEffect(stalled) {
        if (!stalled) return@LaunchedEffect
        if (System.currentTimeMillis() - jumpedAt < 4_000) stallsJump++ else stallsAlone++
        val memory = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val since = System.nanoTime()
        val before = PlaybackMeter.bytes.get()
        while (true) {
            delay(500)
            val seconds = (System.nanoTime() - since) / 1e9f
            speed = (PlaybackMeter.bytes.get() - before) * 8 / 1e6f / seconds
            ahead = player?.totalBufferedDuration ?: 0L
            freeMemory = ActivityManager.MemoryInfo().also(memory::getMemoryInfo)
                .availMem.let { (it / (1024 * 1024)).toInt() }
            withFrameNanos { }
            lastStall = "$latestMeasures · ${seconds.toInt()} s"
        }
    }
    // What was chosen for this series or film is what it opens with the next time.
    val audioKey = "audio:${playback.title.key}"
    val textKey = "text:${playback.title.key}"
    LaunchedEffect(player, tracks) {
        val current = player ?: return@LaunchedEffect
        if (live || applied === current || current.currentTracks.isEmpty) return@LaunchedEffect
        applied = current
        val all = current.currentTracks
        preferences.getString(audioKey, null)?.let { wanted ->
            all.options(C.TRACK_TYPE_AUDIO).withKeys().firstOrNull { it.first == wanted }
                ?.let { current.select(C.TRACK_TYPE_AUDIO, it.second) }
        }
        preferences.getString(textKey, null)?.let { wanted ->
            val option = all.options(C.TRACK_TYPE_TEXT).withKeys().firstOrNull { it.first == wanted }
            if (wanted == TRACK_OFF || option != null) {
                current.select(C.TRACK_TYPE_TEXT, option?.second)
            }
        }
    }
    LaunchedEffect(browsedSeason) { browsedSeason?.let { onSeason(it) } }
    LaunchedEffect(playback.title.key, playback.episode?.season) {
        playback.episode?.season?.let { onSeason(it) }
    }

    fun touch() {
        controls = true
        interaction++
    }

    /** Only moves the marker. The film jumps once, when the person stops pressing. */
    fun seek(step: Long) {
        val current = player ?: return
        if (live || !current.isCurrentMediaItemSeekable) return
        val total = current.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        duration = total ?: 0L
        val target = ((pending ?: current.currentPosition) + step).coerceAtLeast(0L)
        pending = if (total != null) target.coerceAtMost((total - 1_000).coerceAtLeast(0L)) else target
        scrubbing = true
        interaction++
    }

    /** No list says where the opening is: it skips the usual length, then what was learned. */
    val introKey = "intro:${playback.title.key}"
    fun skipIntro() {
        val from = pending ?: player?.currentPosition ?: return
        introStart = from
        preferences.edit { putLong(introPlaceKey, from) }
        introAdjusted = false
        seek(preferences.getLong(introKey, INTRO_LENGTH))
    }

    fun useChip() {
        when (chip) {
            TvPlayerChip.INTRO -> skipIntro()
            TvPlayerChip.NEXT -> onNextEpisode()
            null -> Unit
        }
    }

    fun scrub(direction: Int, repeats: Int) {
        introAdjusted = true
        if (repeats % SCRUB_EVERY == 0) seek(direction * scrubStep(repeats))
    }

    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(changed: Tracks) {
                tracks = changed
            }

            override fun onVideoSizeChanged(changed: VideoSize) {
                videoSize = changed
            }

            override fun onCues(group: CueGroup) {
                cues = group.cues
            }
        }
        tracks = player?.currentTracks ?: Tracks.EMPTY
        videoSize = player?.videoSize ?: VideoSize.UNKNOWN
        cues = emptyList()
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    // Hidden controls hand the focus back to the picture, which keeps every remote key useful.
    LaunchedEffect(controls, failed) {
        // Changing channel from its own button keeps the focus there for the next press.
        if (controls && onZapButton) return@LaunchedEffect
        repeat(8) {
            withFrameNanos { }
            val target = when {
                !controls -> screenRequester
                live || failed -> playRequester
                else -> timelineRequester
            }
            if (runCatching { target.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    LaunchedEffect(interaction, controls, isPlaying, choosing) {
        if (controls && isPlaying && !choosing) {
            delay(CONTROLS_TIMEOUT)
            controls = false
        }
    }
    LaunchedEffect(pending, held) {
        val target = pending ?: return@LaunchedEffect
        // The release of the arrow decides; the long wait only covers a release that got lost.
        delay(if (held) SCRUB_HELD else SCRUB_COMMIT)
        jumpedAt = System.currentTimeMillis()
        player?.seekTo(target)
        position = target
        pending = null
    }
    LaunchedEffect(introStart) {
        val start = introStart ?: return@LaunchedEffect
        val current = player ?: return@LaunchedEffect
        // When the arrows corrected the jump, the next episodes of this series jump just as far.
        var played = 0
        while (played < INTRO_SETTLE) {
            delay(1_000)
            if (current.isPlaying) played++
        }
        val length = current.currentPosition - played * 1_000L - start
        if (introAdjusted && length in INTRO_RANGE) preferences.edit { putLong(introKey, length) }
        introStart = null
    }
    LaunchedEffect(scrubbing, pending) {
        if (scrubbing && pending == null) {
            delay(SCRUB_LINGER)
            scrubbing = false
        }
    }
    val follows = controls || scrubbing || playback.episode != null
    LaunchedEffect(player, follows) {
        while (follows && player != null) {
            position = player.currentPosition
            duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            delay(500)
        }
    }
    LaunchedEffect(player, opening, sourceKey) {
        // Real progress: how much of the opening buffer has arrived.
        while (opening) {
            val buffered = player?.totalBufferedDuration ?: 0L
            val percent = (buffered * 95 / STARTUP_BUFFER).toInt().coerceIn(0, 95)
            loaded = maxOf(loaded, if (player == null) 1 else 5 + percent * 94 / 100)
            delay(200)
        }
        loaded = 0
    }
    LaunchedEffect(failed) { if (failed) controls = true }
    LaunchedEffect(sourceKey) { touch() }

    BackHandler {
        if (controls && isPlaying) controls = false else onClose()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) {
                    held = false
                    return@onPreviewKeyEvent false
                }
                held = event.key == Key.DirectionLeft || event.key == Key.DirectionRight ||
                    event.key == Key.MediaRewind || event.key == Key.MediaFastForward
                val repeats = event.nativeKeyEvent.repeatCount
                when (event.key) {
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                        onPlayPause(); touch(); return@onPreviewKeyEvent true
                    }
                    Key.MediaFastForward -> { scrub(1, repeats); return@onPreviewKeyEvent true }
                    Key.MediaRewind -> { scrub(-1, repeats); return@onPreviewKeyEvent true }
                    Key.ChannelUp -> { onZap(1); return@onPreviewKeyEvent true }
                    Key.ChannelDown -> { onZap(-1); return@onPreviewKeyEvent true }
                    else -> Unit
                }
                if (controls) {
                    interaction++
                    return@onPreviewKeyEvent false
                }
                when (event.key) {
                    Key.DirectionUp -> { if (live) onZap(1) else touch(); true }
                    Key.DirectionDown -> { if (live) onZap(-1) else touch(); true }
                    Key.DirectionLeft -> { if (live) touch() else scrub(-1, repeats); true }
                    Key.DirectionRight -> { if (live) touch() else scrub(1, repeats); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (chip != null && repeats == 0) useChip() else touch()
                        true
                    }
                    else -> false
                }
            }
            .focusRequester(screenRequester)
            .focusable()
    ) {
        if (player != null) {
            TvVideo(player, videoSize, size)
            AndroidView(
                factory = { SubtitleView(it).apply { setUserDefaultStyle() } },
                update = { it.setCues(cues) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = if (controls) 150.dp else 0.dp),
            )
        }
        // The picture steps back while the buttons are up.
        AnimatedVisibility(
            visible = controls && !(opening && waiting),
            enter = fadeIn(tween(320)),
            exit = fadeOut(tween(320)),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f)))
        }
        AnimatedVisibility(
            visible = covered,
            enter = EnterTransition.None,
            // Short, because the voices are already heard by now.
            exit = fadeOut(tween(120)),
        ) {
            TvImmersiveBackdrop(art)
        }
        if (opening && waiting) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (controls) 6.dp else 14.dp),
                modifier = Modifier
                    .align(if (controls) Alignment.TopCenter else Alignment.Center)
                    .padding(top = if (controls) 20.dp else 0.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(TvColors.Background.copy(alpha = 0.82f))
                    .padding(horizontal = 32.dp, vertical = if (controls) 12.dp else 22.dp)
                    .widthIn(max = 320.dp)
            ) {
                Text(
                    text = stringResource(string.tv_percent, loaded),
                    color = TvColors.TextPrimary,
                    fontSize = if (controls) 26.sp else 38.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = TvFonts.Body,
                )
                TvBar(loaded)
                Text(
                    text = stringResource(string.tv_player_opening),
                    color = TvColors.TextSecondary,
                    fontSize = 15.sp,
                    fontFamily = TvFonts.Body,
                )
                if (stalled) {
                    // Enough to tell a slow source from a busy TV, in a photo.
                    Text(
                        text = measures + listOfNotNull(
                            "${videoSize.width}×${videoSize.height}".takeIf { videoSize.width > 0 },
                            decoder,
                        ).joinToString(" · ", prefix = "\n"),
                        color = TvColors.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontFamily = TvFonts.Body,
                    )
                }
            }
        }
        if (failed && error != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 20.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(TvColors.Background.copy(alpha = 0.92f))
                    .padding(horizontal = 28.dp, vertical = 14.dp)
                    .widthIn(max = 560.dp)
            ) {
                Text(
                    text = failureText(error),
                    color = TvColors.TextPrimary,
                    fontSize = 19.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = TvFonts.Body,
                )
            }
        }
        AnimatedVisibility(
            visible = chip != null && !controls && !scrubbing,
            enter = fadeIn(tween(260)) + slideInVertically(tween(320)) { it / 2 },
            exit = fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 56.dp),
        ) {
            // Nothing else is on screen, so OK belongs to it without moving the focus.
            TvPlayerChipButton(chip ?: TvPlayerChip.INTRO, standing = true, onClick = ::useChip)
        }
        if (speedTest != null) TvSpeedPanel(speedTest, onSpeedClose)
        if (choosing) {
            TvVersionPanel(
                playback = playback,
                videoSize = videoSize,
                listNames = listNames,
                onVersion = onVersion,
                onDismiss = { choosing = false },
            )
        }
        // Skipping never opens the buttons, so the arrows go on skipping.
        if (scrubbing && !controls && !live) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.86f),
                        )
                    )
                    .padding(start = 48.dp, end = 48.dp, top = 56.dp, bottom = 36.dp)
            ) {
                TvProgress(pending ?: position, duration, active = true)
            }
        }
        AnimatedVisibility(
            visible = controls,
            enter = slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(260)),
            exit = slideOutVertically(tween(300, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(260)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.35f to Color.Black.copy(alpha = 0.72f),
                            1f to Color.Black.copy(alpha = 0.92f),
                        )
                    )
                    .padding(start = 48.dp, end = 48.dp, top = 48.dp, bottom = 24.dp)
            ) {
                Text(
                    text = playback.episode?.title?.takeIf { it.isNotBlank() }
                        ?.let { "${playback.title.name}  ·  $it" }
                        ?: playback.title.name,
                    color = TvColors.TextPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = TvFonts.Body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 760.dp),
                )
                val subtitle = playback.episode?.let {
                    stringResource(string.tv_season, it.season) + " · " +
                        stringResource(string.tv_episode, it.number)
                } ?: playback.version.category
                Text(
                    text = subtitle,
                    color = TvColors.TextSecondary,
                    fontSize = 14.sp,
                    fontFamily = TvFonts.Body,
                    maxLines = 1,
                )
                lastStall?.let { last ->
                    Text(
                        text = stringResource(
                            string.tv_player_stall_last, stallsAlone, stallsJump, last,
                        ) + decoder?.let { " · $it" }.orEmpty(),
                        color = TvColors.TextMuted,
                        fontSize = 12.sp,
                        fontFamily = TvFonts.Body,
                        maxLines = 1,
                    )
                }
                if (live && guide != null) TvGuide(guide.take(2))
                if (chip != null) {
                    TvPlayerChipButton(
                        chip = chip,
                        standing = false,
                        focusRequester = chipRequester,
                        below = timelineRequester,
                        onClick = ::useChip,
                        modifier = Modifier.align(Alignment.End),
                    )
                }
                if (!live) {
                    TvTimeline(
                        position = pending ?: position,
                        duration = duration,
                        focusRequester = timelineRequester,
                        below = playRequester,
                        above = chipRequester.takeIf { chip != null },
                        onScrub = ::scrub,
                        onClick = onPlayPause,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().focusGroup()
                ) {
                    val place = playback.queue.indexOfFirst { it.key == playback.title.key }
                    val neighbours = live && place >= 0 && playback.queue.size > 1
                    fun neighbour(step: Int) =
                        playback.queue[(place + step).mod(playback.queue.size)].name
                    val zapFocus = Modifier.onFocusChanged { onZapButton = it.hasFocus }
                    if (neighbours) {
                        TvPlayerButton(
                            icon = Icons.Rounded.SkipPrevious,
                            label = neighbour(-1),
                            onClick = { onZap(-1) },
                            modifier = zapFocus,
                        )
                    }
                    if (!live) {
                        TvPlayerButton(
                            icon = Icons.Rounded.Replay10,
                            label = stringResource(string.tv_player_back),
                            onClick = { seek(-SEEK_STEP) },
                        )
                    }
                    TvPlayerButton(
                        icon = when {
                            failed -> Icons.Rounded.Refresh
                            isPlaying -> Icons.Rounded.Pause
                            else -> Icons.Rounded.PlayArrow
                        },
                        label = stringResource(
                            when {
                                failed -> string.tv_player_try_again
                                isPlaying -> string.tv_action_pause
                                else -> string.tv_action_play
                            }
                        ),
                        onClick = if (failed) onRetry else onPlayPause,
                        focusRequester = playRequester,
                    )
                    if (!live) {
                        TvPlayerButton(
                            icon = Icons.Rounded.Forward10,
                            label = stringResource(string.tv_player_forward),
                            onClick = { seek(SEEK_STEP) },
                        )
                    }
                    if (neighbours) {
                        TvPlayerButton(
                            icon = Icons.Rounded.SkipNext,
                            label = neighbour(1),
                            onClick = { onZap(1) },
                            modifier = zapFocus,
                        )
                    }
                    if (hasNext) {
                        TvPlayerButton(
                            icon = Icons.Rounded.SkipNext,
                            label = stringResource(string.tv_player_next),
                            onClick = onNextEpisode,
                        )
                    }
                    if (live && lastChannel != null && lastChannel.key != playback.title.key) {
                        TvPlayerButton(
                            icon = Icons.Rounded.History,
                            label = lastChannel.name,
                            onClick = onLastChannel,
                            modifier = zapFocus,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (playback.episodes.size > 1) {
                        TvPlayerButton(
                            icon = Icons.Rounded.VideoLibrary,
                            label = stringResource(string.tv_player_episodes),
                            active = showEpisodes,
                            onClick = {
                                showEpisodes = !showEpisodes
                                showSync = false
                            },
                        )
                    }
                    val audio = tracks.options(C.TRACK_TYPE_AUDIO)
                    if (audio.size > 1) {
                        TvPlayerButton(
                            icon = Icons.Rounded.Audiotrack,
                            label = stringResource(
                                string.tv_player_audio,
                                audio.firstOrNull { it.selected }.label(audio),
                            ),
                            onClick = {
                                player?.selectNext(C.TRACK_TYPE_AUDIO, audio, false)
                                    ?.let { preferences.edit { putString(audioKey, it) } }
                            },
                        )
                    }
                    val text = tracks.options(C.TRACK_TYPE_TEXT)
                    if (text.isNotEmpty()) {
                        TvPlayerButton(
                            icon = Icons.Rounded.Subtitles,
                            label = stringResource(
                                string.tv_player_subtitle,
                                text.firstOrNull { it.selected }?.label(text)
                                    ?: stringResource(string.tv_player_subtitle_off),
                            ),
                            active = text.any { it.selected },
                            onClick = {
                                player?.selectNext(C.TRACK_TYPE_TEXT, text, true)
                                    ?.let { preferences.edit { putString(textKey, it) } }
                            },
                        )
                    }
                    if (playback.title.versions.size > 1) {
                        TvPlayerButton(
                            icon = Icons.Rounded.SwapHoriz,
                            label = stringResource(string.tv_player_version) + " · " +
                                playback.version.copyLabel(),
                            onClick = { choosing = true },
                        )
                    }
                    TvPlayerButton(
                        icon = Icons.Rounded.AspectRatio,
                        label = stringResource(string.tv_player_size, size.label()),
                        onClick = {
                            size = TvVideoSize.entries[(size.ordinal + 1) % TvVideoSize.entries.size]
                            preferences.edit { putInt("size", size.ordinal) }
                        },
                    )
                    TvPlayerButton(
                        icon = Icons.Rounded.Sync,
                        label = stringResource(string.tv_voice_title),
                        active = showSync || pictureDelay != 0,
                        onClick = {
                            showSync = !showSync
                            showEpisodes = false
                        },
                    )
                    TvPlayerButton(
                        icon = Icons.Rounded.Bedtime,
                        label = if (sleep == null) {
                            stringResource(string.tv_player_sleep_off)
                        } else {
                            stringResource(string.tv_player_sleep, sleep)
                        },
                        active = sleep != null,
                        onClick = onSleep,
                    )
                    if (!live) {
                        TvPlayerButton(
                            icon = Icons.Rounded.Speed,
                            label = stringResource(string.tv_speed_title),
                            onClick = onSpeedTest,
                        )
                    }
                    TvPlayerButton(
                        icon = if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        label = stringResource(
                            if (favorite) string.tv_favorite_remove else string.tv_favorite_add
                        ),
                        active = favorite,
                        onClick = onFavorite,
                    )
                }
                if (showSync) {
                    val sound = tracks.groups
                        .firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                        ?.let { group ->
                            (0 until group.length).firstOrNull(group::isTrackSelected)
                                ?.let(group::getTrackFormat)
                        }
                    TvSyncRow(
                        pictureDelay = pictureDelay,
                        facts = listOfNotNull(
                            decoder,
                            sound?.sampleMimeType?.removePrefix("audio/"),
                            sound?.channelCount?.takeIf { it > 0 }?.let { "$it ch" },
                            stringResource(string.tv_voice_dropped, dropped),
                        ).joinToString(" · "),
                        onChange = ::delayPicture,
                    )
                }
                if (playback.episodes.size > 1 && showEpisodes) {
                    val index = playback.episodes.indexOfFirst { it.id == playback.episode?.id }
                    LazyRow(
                        state = rememberLazyListState(index.coerceAtLeast(0)),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        modifier = Modifier.focusGroup(),
                    ) {
                        items(playback.episodes, key = { it.id }) { episode ->
                            TvEpisodeCard(
                                episode = episode,
                                playing = episode.id == playback.episode?.id,
                                onFocus = { browsedSeason = episode.season },
                                onClick = { onEpisode(episode) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Said the way it is noticed: is the voice before or after the mouth? */
@Composable
private fun TvSyncRow(pictureDelay: Int, facts: String, onChange: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = when {
                pictureDelay > 0 -> stringResource(string.tv_voice_waits, pictureDelay)
                pictureDelay < 0 -> stringResource(string.tv_voice_ahead, -pictureDelay)
                else -> stringResource(string.tv_voice_none)
            } + "  ·  " + facts,
            color = TvColors.TextSecondary,
            fontSize = 13.sp,
            fontFamily = TvFonts.Body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.focusGroup(),
        ) {
            TvSyncChoice(stringResource(string.tv_voice_late)) {
                onChange(pictureDelay + PlaybackSync.STEP)
            }
            TvSyncChoice(stringResource(string.tv_voice_early)) {
                onChange(pictureDelay - PlaybackSync.STEP)
            }
            TvSyncChoice(stringResource(string.tv_voice_reset)) { onChange(0) }
        }
    }
}

@Composable
private fun TvSyncChoice(text: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    TvPlainFocus(
        onClick = onClick,
        label = text,
        onFocusChange = { focused = it },
        shape = RoundedCornerShape(20.dp),
        background = if (focused) Color.White else Color.White.copy(alpha = 0.14f),
    ) {
        Text(
            text = text,
            color = if (focused) Color.Black else Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = TvFonts.Body,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
        )
    }
}

/** Just an icon until the focus comes; then it turns white and says what it does. */
@Composable
private fun TvPlayerButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    active: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    TvFocusTarget(
        onClick = onClick,
        onLongClick = null,
        label = label,
        selected = active,
        focusRequester = focusRequester,
        onFocusChange = { focused = it },
        modifier = modifier
            .height(40.dp)
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.Transparent),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxHeight()
                .animateContentSize(tween(180, easing = FastOutSlowInEasing))
                .padding(horizontal = if (focused) 14.dp else 9.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    focused -> Color.Black
                    active -> TvColors.Focus
                    else -> Color.White.copy(alpha = 0.88f)
                },
                modifier = Modifier.size(22.dp),
            )
            if (focused) {
                Text(
                    text = label,
                    color = Color.Black,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = TvFonts.Body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 230.dp),
                )
            }
        }
    }
}

/** [standing] alone over the picture, or above the bar together with the other controls. */
@Composable
private fun TvPlayerChipButton(
    chip: TvPlayerChip,
    standing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    below: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val lit = focused || standing
    val label = stringResource(
        if (chip == TvPlayerChip.INTRO) string.tv_player_skip_intro else string.tv_player_next
    )
    val shape = RoundedCornerShape(8.dp)
    val look = modifier
        .clip(shape)
        .background(if (lit) Color.White else Color.Black.copy(alpha = 0.45f))
        .border(1.dp, Color.White.copy(alpha = if (lit) 1f else 0.55f), shape)
    val content = @Composable {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
        ) {
            Text(
                text = label,
                color = if (lit) Color.Black else Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = TvFonts.Body,
                maxLines = 1,
            )
            Icon(
                Icons.Rounded.SkipNext,
                null,
                tint = if (lit) Color.Black else Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
    if (standing) {
        Box(look) { content() }
    } else {
        TvFocusTarget(
            onClick = onClick,
            onLongClick = null,
            label = label,
            focusRequester = focusRequester,
            onFocusChange = { focused = it },
            modifier = look.focusProperties { if (below != null) down = below },
            content = content,
        )
    }
}

@Composable
private fun TvEpisodeCard(
    episode: ContentEpisode,
    playing: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val name = "${episode.season}x${episode.number}  ${episode.title}".trim()
    val shape = RoundedCornerShape(12.dp)
    TvFocusTarget(
        onClick = onClick,
        onLongClick = null,
        label = name,
        selected = playing,
        onFocusChange = {
            focused = it
            if (it) onFocus()
        },
        modifier = Modifier
            .width(168.dp)
            .clip(shape)
            .background(if (focused) TvColors.Focus else TvColors.Surface.copy(alpha = 0.86f))
            .border(
                width = if (playing || focused) 2.dp else 1.dp,
                color = if (playing || focused) TvColors.Focus else Color.White.copy(alpha = 0.08f),
                shape = shape,
            ),
    ) {
        Column {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(88.dp)
                    .background(TvColors.SurfaceRaised)
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = TvColors.TextMuted)
                AsyncImage(
                    model = episode.image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Text(
                text = name,
                color = if (focused) TvColors.OnFocus else TvColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = TvFonts.Body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            )
        }
    }
}

/** Quality and audio of one copy, as far as the list tells. */
@Composable
private fun TvItem.copyLabel(): String = if (kind == TvKind.LIVE) {
    quality.label ?: stringResource(string.tv_version_unknown)
} else {
    versionLabel(
        item = this,
        dubbed = stringResource(string.tv_version_dubbed),
        subtitled = stringResource(string.tv_version_subtitled),
        cinema = stringResource(string.tv_version_cinema),
    )
}

/** Every copy of the title with where it comes from; the one playing shows its real size. */
@Composable
private fun TvVersionPanel(
    playback: TvPlayback,
    videoSize: VideoSize,
    listNames: Map<String, String>,
    onVersion: (TvItem) -> Unit,
    onDismiss: () -> Unit,
) {
    TvPanel(title = stringResource(string.tv_versions), onDismiss = onDismiss) {
        val requester = remember { FocusRequester() }
        RequestInitialFocus(true, requester)
        val current = playback.title.versions.indexOfFirst { it.id == playback.version.id }
        LazyColumn(
            state = rememberLazyListState(current.coerceAtLeast(0)),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(max = 340.dp).focusGroup(),
        ) {
            itemsIndexed(playback.title.versions, key = { _, item -> item.id }) { index, item ->
                val playing = index == current
                val measured = "${videoSize.width} × ${videoSize.height}"
                    .takeIf { playing && videoSize.width > 0 }
                TvCopyRow(
                    cover = item.cover,
                    text = listOfNotNull(
                        stringResource(string.tv_version_playing).takeIf { playing },
                        item.copyLabel(),
                        measured,
                    ).joinToString(" · "),
                    source = copySource(item, listNames),
                    playing = playing,
                    focusRequester = requester.takeIf { index == current.coerceAtLeast(0) },
                    onClick = {
                        onDismiss()
                        if (!playing) onVersion(item)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** The surface itself stretches to whatever box it gets, so the box carries the proportions. */
@Composable
private fun TvVideo(player: Player, videoSize: VideoSize, size: TvVideoSize) {
    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize().clipToBounds(),
    ) {
        val screen = maxWidth / maxHeight
        val natural = if (videoSize.width > 0 && videoSize.height > 0) {
            videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
        } else {
            screen
        }
        val ratio = when (size) {
            TvVideoSize.FILL -> screen
            TvVideoSize.WIDE -> 16f / 9f
            TvVideoSize.CLASSIC -> 4f / 3f
            TvVideoSize.AUTO, TvVideoSize.ZOOM -> natural
        }
        val byWidth = (ratio >= screen) != (size == TvVideoSize.ZOOM)
        val width = if (byWidth) maxWidth else maxHeight * ratio
        val height = if (byWidth) maxWidth / ratio else maxHeight
        PlayerSurface(
            player = player,
            surfaceType = SURFACE_TYPE_SURFACE_VIEW,
            modifier = Modifier.requiredSize(width, height),
        )
    }
}

@Composable
private fun TvVideoSize.label(): String = stringResource(
    when (this) {
        TvVideoSize.AUTO -> string.tv_size_auto
        TvVideoSize.FILL -> string.tv_size_fill
        TvVideoSize.ZOOM -> string.tv_size_zoom
        TvVideoSize.WIDE -> string.tv_size_wide
        TvVideoSize.CLASSIC -> string.tv_size_classic
    }
)

/** Says what went wrong in plain words, with the code that helps to track it down. */
@Composable
private fun failureText(error: PlaybackException): String {
    val status = generateSequence<Throwable>(error) { it.cause }
        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
        .firstOrNull()
        ?.responseCode
    val name = error.errorCodeName.removePrefix("ERROR_CODE_")
    return when {
        // The shared HTTP client reports a broken connection as status 999.
        status == 999 -> stringResource(string.tv_error_network)
        status == 404 || status == 410 -> stringResource(string.tv_error_missing, status)
        status != null && status >= 500 -> stringResource(string.tv_error_server, status)
        status != null -> stringResource(string.tv_error_refused, status)
        name.startsWith("IO_NETWORK") -> stringResource(string.tv_error_network)
        name.startsWith("PARSING") || name.startsWith("DECOD") || name.startsWith("AUDIO") ->
            stringResource(string.tv_error_format, name)
        else -> stringResource(string.tv_error_other, name)
    }
}

/** One press is ten seconds; holding goes from half a minute up to two minutes a jump. */
internal fun scrubStep(repeats: Int): Long = when {
    repeats == 0 -> SEEK_STEP
    repeats < 24 -> 30_000L
    repeats < 56 -> 60_000L
    else -> 120_000L
}

/** The film's own bar, which takes the focus: sideways moves through it, OK pauses. */
@Composable
private fun TvTimeline(
    position: Long,
    duration: Long,
    focusRequester: FocusRequester,
    below: FocusRequester,
    above: FocusRequester?,
    onScrub: (Int, Int) -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    TvFocusTarget(
        onClick = onClick,
        onLongClick = null,
        label = stringResource(string.tv_player_timeline),
        focusRequester = focusRequester,
        onFocusChange = { focused = it },
        modifier = Modifier
            .fillMaxWidth()
            .focusProperties {
                down = below
                if (above != null) up = above
            }
            .onPreviewKeyEvent { event ->
                val direction = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) {
                    onScrub(direction, event.nativeKeyEvent.repeatCount)
                }
                true
            },
    ) {
        TvProgress(position, duration, active = focused)
    }
}

@Composable
private fun TvProgress(position: Long, duration: Long, active: Boolean) {
    val played = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvTime(position)
        Box(
            Modifier
                .weight(1f)
                .height(24.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (active) 6.dp else 4.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.White.copy(alpha = 0.26f))
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(played)
                        .background(TvColors.Focus)
                )
            }
            if (active) {
                Box(
                    Modifier
                        .align(BiasAlignment(played * 2 - 1, 0f))
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
        }
        TvTime(duration)
    }
}

@Composable
private fun TvTime(value: Long) {
    val seconds = value.coerceAtLeast(0L) / 1000
    Text(
        text = if (seconds >= 3600) {
            "%d:%02d:%02d".format(Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)
        } else {
            "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
        },
        color = TvColors.TextPrimary,
        fontSize = 14.sp,
        fontFamily = TvFonts.Body,
    )
}

private data class TrackOption(
    val group: Tracks.Group,
    val index: Int,
    val language: String?,
    val name: String?,
    val selected: Boolean,
)

private fun Tracks.options(type: Int): List<TrackOption> = groups
    .filter { it.type == type }
    .flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
            val format = group.getTrackFormat(index)
            TrackOption(group, index, format.language, format.label, group.isTrackSelected(index))
        }
    }

@Composable
private fun TrackOption?.label(all: List<TrackOption>): String {
    val language = this?.language?.takeUnless { it == "und" }
        ?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.getDefault()) }
        ?.takeIf { it.isNotBlank() }
    return language
        ?: this?.name
        ?: stringResource(string.tv_player_track, all.indexOf(this).coerceAtLeast(0) + 1)
}

/** The language names a track best; without one, its label or its place in the file does. */
private fun List<TrackOption>.withKeys(): List<Pair<String, TrackOption>> =
    mapIndexed { index, option ->
        val base = option.language?.takeUnless { it == "und" } ?: option.name ?: "track"
        val twin = take(index).count { it.language == option.language && it.name == option.name }
        "$base|${option.name.orEmpty()}|$twin" to option
    }

/** Moves to the next track and returns the key it can be found by again. */
private fun Player.selectNext(type: Int, options: List<TrackOption>, canDisable: Boolean): String {
    val next = options.indexOfFirst { it.selected } + 1
    if (next >= options.size && canDisable) {
        select(type, null)
        return TRACK_OFF
    }
    val (key, option) = options.withKeys()[next % options.size]
    select(type, option)
    return key
}

private fun Player.select(type: Int, option: TrackOption?) {
    val builder = trackSelectionParameters.buildUpon()
        .clearOverridesOfType(type)
        .setTrackTypeDisabled(type, option == null)
    if (option != null) {
        builder.setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.index))
    }
    trackSelectionParameters = builder.build()
}

private const val TRACK_OFF = "off"
