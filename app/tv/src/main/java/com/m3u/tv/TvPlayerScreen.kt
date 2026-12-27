package com.m3u.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Subtitles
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
private const val FAILURE_GRACE = 12_000L

@Composable
fun TvPlayerScreen(
    playback: TvPlayback,
    player: Player?,
    isPlaying: Boolean,
    playbackState: Int,
    favorite: Boolean,
    onPlayPause: () -> Unit,
    onFavorite: () -> Unit,
    onZap: (Int) -> Unit,
    onNextVersion: () -> Unit,
    onNextEpisode: () -> Unit,
    onClose: () -> Unit,
) {
    val live = playback.title.kind == TvKind.LIVE
    val sourceKey = playback.version.id to playback.episode?.id
    var controls by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var failed by remember(sourceKey) { mutableStateOf(false) }
    val screenRequester = remember { FocusRequester() }
    val playRequester = remember { FocusRequester() }
    val view = LocalView.current

    fun touch() {
        controls = true
        interaction++
    }

    fun seek(step: Long) {
        val current = player ?: return
        if (!current.isCurrentMediaItemSeekable) return
        val target = (current.currentPosition + step).coerceAtLeast(0L)
        current.seekTo(if (current.duration > 0) target.coerceAtMost(current.duration - 1_000) else target)
        position = current.currentPosition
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
        }
        tracks = player?.currentTracks ?: Tracks.EMPTY
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    // Hidden controls hand the focus back to the picture, which keeps every remote key useful.
    LaunchedEffect(controls) {
        repeat(8) {
            withFrameNanos { }
            val target = if (controls) playRequester else screenRequester
            if (runCatching { target.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    LaunchedEffect(interaction, controls, isPlaying) {
        if (controls && isPlaying) {
            delay(CONTROLS_TIMEOUT)
            controls = false
        }
    }
    LaunchedEffect(player, controls) {
        while (controls && player != null) {
            position = player.currentPosition
            duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            delay(500)
        }
    }
    LaunchedEffect(sourceKey, playbackState) {
        failed = false
        if (playbackState == Player.STATE_IDLE) {
            // The engine silently tries other formats first, so a short idle is not a failure.
            delay(FAILURE_GRACE)
            failed = true
            controls = true
        }
    }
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
                    return@onPreviewKeyEvent false
                }
                when (event.key) {
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                        onPlayPause(); touch(); return@onPreviewKeyEvent true
                    }
                    Key.MediaFastForward -> { seek(SEEK_STEP); touch(); return@onPreviewKeyEvent true }
                    Key.MediaRewind -> { seek(-SEEK_STEP); touch(); return@onPreviewKeyEvent true }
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
                    Key.DirectionLeft -> { if (!live) seek(-SEEK_STEP); touch(); true }
                    Key.DirectionRight -> { if (!live) seek(SEEK_STEP); touch(); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { touch(); true }
                    else -> false
                }
            }
            .focusRequester(screenRequester)
            .focusable()
    ) {
        if (player != null) {
            PlayerSurface(
                player = player,
                surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                modifier = Modifier.fillMaxSize()
            )
        }
        val status = when {
            failed -> stringResource(string.tv_player_failed)
            playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE ->
                stringResource(string.tv_player_loading)
            else -> null
        }
        status?.let {
            Text(
                text = it,
                color = TvColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = TvFonts.Body,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(14.dp))
                    .background(TvColors.Background.copy(alpha = 0.84f))
                    .padding(horizontal = 22.dp, vertical = 14.dp)
            )
        }
        AnimatedVisibility(
            visible = controls,
            enter = fadeIn(),
            exit = fadeOut(),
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
                    .padding(start = 48.dp, end = 48.dp, top = 64.dp, bottom = 32.dp)
            ) {
                Text(
                    text = playback.title.name,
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
                if (!live && duration > 0) TvProgress(position, duration)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.focusGroup()
                ) {
                    if (!live) {
                        TvIconActionButton(
                            icon = Icons.Rounded.Replay10,
                            contentDescription = stringResource(string.tv_player_back),
                            onClick = { seek(-SEEK_STEP) },
                        )
                    }
                    TvIconActionButton(
                        icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (isPlaying) string.tv_action_pause else string.tv_action_play
                        ),
                        onClick = onPlayPause,
                        focusRequester = playRequester,
                    )
                    if (!live) {
                        TvIconActionButton(
                            icon = Icons.Rounded.Forward10,
                            contentDescription = stringResource(string.tv_player_forward),
                            onClick = { seek(SEEK_STEP) },
                        )
                    }
                    TvIconActionButton(
                        icon = if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = stringResource(
                            if (favorite) string.tv_favorite_remove else string.tv_favorite_add
                        ),
                        onClick = onFavorite,
                    )
                    if (playback.episode != null &&
                        playback.episodes.lastOrNull()?.id != playback.episode.id
                    ) {
                        TvActionButton(
                            text = stringResource(string.tv_player_next),
                            icon = Icons.Rounded.SkipNext,
                            onClick = onNextEpisode,
                        )
                    }
                    val audio = tracks.options(C.TRACK_TYPE_AUDIO)
                    if (audio.size > 1) {
                        TvActionButton(
                            text = stringResource(
                                string.tv_player_audio,
                                audio.firstOrNull { it.selected }.label(audio),
                            ),
                            icon = Icons.Rounded.Audiotrack,
                            onClick = { player?.selectNext(C.TRACK_TYPE_AUDIO, audio, false) },
                        )
                    }
                    val text = tracks.options(C.TRACK_TYPE_TEXT)
                    if (text.isNotEmpty()) {
                        TvActionButton(
                            text = stringResource(
                                string.tv_player_subtitle,
                                text.firstOrNull { it.selected }?.label(text)
                                    ?: stringResource(string.tv_player_subtitle_off),
                            ),
                            icon = Icons.Rounded.Subtitles,
                            onClick = { player?.selectNext(C.TRACK_TYPE_TEXT, text, true) },
                        )
                    }
                    if (playback.title.versions.size > 1 && playback.episode == null) {
                        TvActionButton(
                            text = stringResource(string.tv_player_version),
                            icon = Icons.Rounded.SwapHoriz,
                            onClick = onNextVersion,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvProgress(position: Long, duration: Long) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvTime(position)
        Box(
            Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.26f))
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth((position.toFloat() / duration).coerceIn(0f, 1f))
                    .background(TvColors.Focus)
            )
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

private fun Player.selectNext(type: Int, options: List<TrackOption>, canDisable: Boolean) {
    val next = options.indexOfFirst { it.selected } + 1
    val builder = trackSelectionParameters.buildUpon().clearOverridesOfType(type)
    if (next >= options.size && canDisable) {
        builder.setTrackTypeDisabled(type, true)
    } else {
        val option = options[next % options.size]
        builder
            .setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.index))
    }
    trackSelectionParameters = builder.build()
}
