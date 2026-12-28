package com.m3u.tv

import androidx.compose.animation.Crossfade
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.runtime.Immutable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.draw.rotate
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.m3u.data.repository.discover.WeatherReport
import com.m3u.i18n.R.plurals
import com.m3u.i18n.R.string
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** Remembers which card had focus on each screen, so returning lands on the same place. */
@Stable
class TvFocusMemory {
    private val keys = mutableMapOf<String, String>()
    fun save(screen: String, key: String) { keys[screen] = key }
    fun get(screen: String): String? = keys[screen]
}

@Composable
fun RequestInitialFocus(ready: Boolean, target: FocusRequester, fallback: FocusRequester? = null) {
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        repeat(12) {
            withFrameNanos { }
            if (runCatching { target.requestFocus() }.isSuccess) return@LaunchedEffect
        }
        fallback?.let { runCatching { it.requestFocus() } }
    }
}

@Composable
fun TvTopBar(
    selected: TvDestination,
    weather: WeatherReport?,
    focusRequester: FocusRequester,
    onSelect: (TvDestination) -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(72.dp)
            .padding(start = 40.dp, end = 48.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .focusRestorer(focusRequester)
                .focusGroup()
        ) {
            TvDestination.entries.forEach { destination ->
                TvTab(
                    destination = destination,
                    selected = destination == selected,
                    focusRequester = focusRequester.takeIf { destination == selected },
                    onClick = { onSelect(destination) },
                )
            }
            TvRefreshButton(refreshing, onRefresh)
        }
        TvClock(weather)
    }
}

/** Round button beside the settings. It turns while the list is being updated. */
@Composable
private fun TvRefreshButton(refreshing: Boolean, onRefresh: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val angle = if (refreshing) {
        rememberInfiniteTransition(label = "tv-refresh").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1_100, easing = LinearEasing)),
            label = "tv-refresh-angle",
        ).value
    } else {
        0f
    }
    TvPlainFocus(
        onClick = onRefresh,
        onFocusChange = { focused = it },
        label = stringResource(
            if (refreshing) string.tv_settings_refreshing else string.tv_settings_refresh
        ),
        shape = RoundedCornerShape(20.dp),
        background = if (focused) TvColors.Focus else Color.Transparent,
        modifier = Modifier.size(40.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Icon(
                Icons.Rounded.Refresh,
                null,
                tint = if (focused) TvColors.OnFocus else TvColors.TextSecondary,
                modifier = Modifier.size(20.dp).rotate(angle),
            )
        }
    }
}

@Composable
private fun TvTab(
    destination: TvDestination,
    selected: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
) {
    val label = destination.label()
    val iconOnly = destination == TvDestination.Search || destination == TvDestination.Settings
    var focused by remember { mutableStateOf(false) }
    TvPlainFocus(
        onClick = onClick,
        focusRequester = focusRequester,
        onFocusChange = { focused = it },
        label = label,
        role = Role.Tab,
        selected = selected,
        shape = RoundedCornerShape(20.dp),
        background = when {
            focused -> TvColors.Focus
            selected -> Color.White.copy(alpha = 0.14f)
            else -> Color.Transparent
        },
        modifier = Modifier.height(40.dp),
    ) {
        val color = when {
            focused -> TvColors.OnFocus
            selected -> TvColors.TextPrimary
            else -> TvColors.TextSecondary
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = if (iconOnly) 10.dp else 15.dp)
        ) {
            if (iconOnly) {
                Icon(destination.icon, null, tint = color, modifier = Modifier.size(20.dp))
            } else {
                Text(
                    text = label,
                    color = color,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = TvFonts.Body,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun TvDestination.label(): String = stringResource(
    when (this) {
        TvDestination.Home -> string.tv_nav_home
        TvDestination.Live -> string.tv_nav_live
        TvDestination.Movies -> string.tv_nav_movies
        TvDestination.Series -> string.tv_nav_series
        TvDestination.Favorites -> string.tv_nav_favorites
        TvDestination.Search -> string.tv_nav_search
        TvDestination.Settings -> string.tv_nav_settings
    }
)

/** A focus target whose colours are decided by the caller, for tabs and list rows. */
@Composable
fun TvPlainFocus(
    onClick: () -> Unit,
    label: String,
    background: Color,
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    role: Role = Role.Button,
    selected: Boolean = false,
    onFocusChange: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    TvFocusTarget(
        onClick = onClick,
        onLongClick = null,
        label = label,
        role = role,
        selected = selected,
        focusRequester = focusRequester,
        onFocusChange = onFocusChange,
        modifier = modifier
            .clip(shape)
            .background(background),
        content = content,
    )
}

@Composable
private fun TvClock(weather: WeatherReport?) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    val locale = Locale.getDefault()
    val time = remember(now, locale) { SimpleDateFormat("HH:mm", locale).format(Date(now)) }
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (weather != null) {
            Icon(
                imageVector = weatherIcon(weather.code, weather.daylight),
                contentDescription = weatherLabel(weather.code),
                tint = weatherTint(weather.code, weather.daylight),
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = "${weather.temperature}°",
                color = TvColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = TvFonts.Body,
                maxLines = 1,
            )
            Text(
                text = weather.city,
                color = TvColors.TextSecondary,
                fontSize = 14.sp,
                fontFamily = TvFonts.Body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 130.dp),
            )
        }
        Text(
            text = time,
            color = TvColors.TextPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = TvFonts.Body,
            maxLines = 1,
        )
    }
}

internal fun weatherIcon(code: Int, daylight: Boolean): ImageVector = when (code) {
    0, 1 -> if (daylight) Icons.Rounded.WbSunny else Icons.Rounded.Bedtime
    2 -> Icons.Rounded.WbCloudy
    in 51..67, in 80..82 -> Icons.Rounded.WaterDrop
    in 95..99 -> Icons.Rounded.Thunderstorm
    else -> Icons.Rounded.Cloud
}

private fun weatherTint(code: Int, daylight: Boolean): Color = when (code) {
    0, 1 -> if (daylight) TvColors.Focus else TvColors.Accent
    in 51..67, in 80..99 -> TvColors.Accent
    else -> TvColors.TextPrimary
}

@Composable
internal fun weatherLabel(code: Int): String = stringResource(
    when (code) {
        0, 1 -> string.tv_weather_clear
        2 -> string.tv_weather_clouds
        3 -> string.tv_weather_overcast
        45, 48 -> string.tv_weather_fog
        in 71..77, 85, 86 -> string.tv_weather_snow
        in 95..99 -> string.tv_weather_storm
        in 51..82 -> string.tv_weather_rain
        else -> string.tv_weather_overcast
    }
)

/** What is behind the text: real artwork when there is some, else a soft wash of the poster. */
@Immutable
data class TvBackdropArt(val artwork: String?, val poster: String?)

@Composable
fun TvImmersiveBackdrop(art: TvBackdropArt?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Box(modifier.fillMaxSize().background(TvColors.Background)) {
        Crossfade(
            targetState = art,
            animationSpec = tween(600),
            label = "tv-backdrop",
            modifier = Modifier.fillMaxSize()
        ) { shown ->
            if (shown?.artwork != null) {
                Box(Modifier.fillMaxSize()) {
                    AsyncImage(
                        model = shown.artwork,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .fillMaxWidth(0.78f)
                            .fillMaxHeight(0.82f)
                    )
                }
            } else if (shown?.poster != null) {
                // Decoded tiny on purpose: enlarging it blurs away the lettering of the poster.
                AsyncImage(
                    model = remember(shown.poster) {
                        ImageRequest.Builder(context)
                            .data(shown.poster)
                            .size(24)
                            // Under a key of its own, or it takes the place of the card's cover.
                            .memoryCacheKey("wash:${shown.poster}")
                            .build()
                    },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    alpha = 0.42f,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.22f to TvColors.Background.copy(alpha = 0.96f),
                        0.50f to TvColors.Background.copy(alpha = 0.66f),
                        0.95f to Color.Transparent,
                    )
                )
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to TvColors.Background.copy(alpha = 0.90f),
                        0.16f to TvColors.Background.copy(alpha = 0.22f),
                        0.42f to Color.Transparent,
                        0.80f to TvColors.Background,
                    )
                )
        )
    }
}

@Composable
internal fun TvSyncStage.label(): String = stringResource(
    when (this) {
        TvSyncStage.CHECKING -> string.tv_sync_checking
        TvSyncStage.CONNECTING -> string.tv_sync_connecting
        TvSyncStage.CHANNELS -> string.tv_sync_channels
        TvSyncStage.MOVIES -> string.tv_sync_movies
        TvSyncStage.SERIES -> string.tv_sync_series
        TvSyncStage.SAVING -> string.tv_sync_saving
        TvSyncStage.ORGANIZING -> string.tv_sync_organizing
    }
)

@Composable
fun TvBar(percent: Int?, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val shape = RoundedCornerShape(height / 2)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.18f))
    ) {
        if (percent != null) {
            val width by animateFloatAsState(percent.coerceIn(0, 100) / 100f, label = "tv-bar")
            Box(Modifier.fillMaxHeight().fillMaxWidth(width).background(TvColors.Focus))
        } else {
            val travel by rememberInfiniteTransition(label = "tv-bar").animateFloat(
                initialValue = -0.3f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1400)),
                label = "tv-bar-travel",
            )
            Box(
                Modifier
                    .offset(x = maxWidth * travel)
                    .fillMaxHeight()
                    .fillMaxWidth(0.3f)
                    .background(TvColors.Focus)
            )
        }
    }
}

/** Large in the middle while there is nothing to show yet, small on top of a working screen. */
@Composable
fun TvSyncStatus(sync: TvSync, compact: Boolean, modifier: Modifier = Modifier) {
    val percent = sync.percent?.let { stringResource(string.tv_percent, it) }
    val count = sync.count.takeIf { it > 0 && sync.stage != TvSyncStage.ORGANIZING }
        ?.let { stringResource(string.tv_sync_count, it) }
    if (compact) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier,
        ) {
            TvBar(sync.percent, Modifier.width(150.dp), height = 4.dp)
            Text(
                text = listOfNotNull(sync.stage.label(), percent ?: count).joinToString("  "),
                color = TvColors.TextSecondary,
                fontSize = 12.sp,
                fontFamily = TvFonts.Body,
                maxLines = 1,
            )
        }
    } else {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = modifier.width(460.dp),
        ) {
            Text(
                text = percent ?: count.orEmpty(),
                color = TvColors.TextPrimary,
                fontSize = if (percent != null) 56.sp else 30.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = TvFonts.Body,
                maxLines = 1,
            )
            TvBar(sync.percent, height = 8.dp)
            Text(
                text = listOfNotNull(sync.stage.label(), count.takeIf { percent != null })
                    .joinToString(" · "),
                color = TvColors.TextSecondary,
                fontSize = 17.sp,
                fontFamily = TvFonts.Body,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun TvRowTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = TvColors.TextPrimary,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = TvFonts.Body,
        maxLines = 1,
        modifier = modifier,
    )
}

@Composable
fun TvTitleRow(
    id: String,
    heading: String,
    titles: List<TvTitle>,
    favoriteIds: Set<Int>,
    restoreKey: String?,
    restoreRequester: FocusRequester,
    onFocus: (String, TvTitle) -> Unit,
    onClick: (TvTitle) -> Unit,
    onLongClick: (TvTitle) -> Unit,
    ranked: Boolean = false,
    progress: Map<String, TvResume> = emptyMap(),
) {
    var rowFocused by remember { mutableStateOf(false) }
    Column {
        TvRowTitle(heading, Modifier.padding(start = 48.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 20.dp),
            modifier = Modifier
                .onFocusChanged { rowFocused = it.hasFocus }
                .focusRestorer()
                .focusGroup()
        ) {
            itemsIndexed(titles, key = { _, title -> title.key }) { index, title ->
                val focusKey = "$id|${title.key}"
                Row(verticalAlignment = Alignment.Bottom) {
                if (ranked) TvRank(index + 1)
                TvTitleCard(
                    title = title,
                    favorite = title.versions.any { it.id in favoriteIds },
                    focusRequester = restoreRequester.takeIf { focusKey == restoreKey },
                    onFocus = { onFocus(focusKey, title) },
                    onClick = { onClick(title) },
                    onLongClick = { onLongClick(title) },
                    progress = progress[title.key]?.fraction,
                    dimmed = rowFocused,
                    modifier = if (title.kind == TvKind.LIVE) {
                        Modifier.width(150.dp).height(84.dp)
                    } else {
                        Modifier.width(108.dp).height(162.dp)
                    },
                )
                }
            }
        }
    }
}

/** The big outlined-looking number that stands beside each title of a Top 10. */
@Composable
private fun TvRank(position: Int) {
    Text(
        text = position.toString(),
        color = TvColors.Focus,
        fontSize = 84.sp,
        lineHeight = 84.sp,
        letterSpacing = (-6).sp,
        fontWeight = FontWeight.Bold,
        fontFamily = TvFonts.Body,
        maxLines = 1,
        modifier = Modifier.padding(end = 6.dp),
    )
}

private val CARD_LIGHT =
    Brush.linearGradient(listOf(Color(0xFFFFF3D0), TvColors.Focus, Color(0xFFFF8F3C), Color(0xFFFFF3D0)))
private val CARD_EDGE = SolidColor(Color.White.copy(alpha = 0.08f))

/** Not a state on purpose: it is only looked at when the card is opened. */
private class TvCardPlace {
    var coordinates: LayoutCoordinates? = null

    fun bounds(): Rect? = coordinates?.takeIf { it.isAttached }
        ?.let { it.findRootCoordinates().localBoundingBoxOf(it, clipBounds = false) }
}

@Composable
fun TvTitleCard(
    title: TvTitle,
    favorite: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocus: () -> Unit = {},
    progress: Float? = null,
    /** Another card of the same row has the attention. */
    dimmed: Boolean = false,
) {
    val live = title.kind == TvKind.LIVE
    var focused by remember { mutableStateOf(false) }
    // Read only while drawing: a card that grows must not lay out or compose anything again.
    val scale = animateFloatAsState(
        targetValue = if (focused) FOCUS_SCALE else 1f,
        animationSpec = FocusSpring,
        label = "tv-card-scale",
    )
    val shade = animateFloatAsState(
        targetValue = if (dimmed && !focused) 0.45f else 0f,
        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "tv-card-shade",
    )
    val shape = RoundedCornerShape(12.dp)
    val place = remember { TvCardPlace() }
    TvFocusTarget(
        onClick = {
            if (!live) place.bounds()?.let { TvPosterFlight.leave(title.key, it) }
            onClick()
        },
        onLongClick = onLongClick,
        label = title.name,
        focusRequester = focusRequester,
        onFocusChange = {
            focused = it
            if (it) onFocus()
        },
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .onPlaced { place.coordinates = it }
            .tvFocusShadow(focused, shape)
            .clip(shape)
            .drawWithContent {
                drawContent()
                if (shade.value > 0f) drawRect(Color.Black, alpha = shade.value)
            }
            .border(
                width = if (focused) 4.dp else 1.dp,
                brush = if (focused) CARD_LIGHT else CARD_EDGE,
                shape = shape,
            ),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(TvColors.Surface)
        ) {
            // The name sits underneath, so a missing or broken cover still tells what it is.
            Text(
                text = title.name,
                color = TvColors.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = TvFonts.Body,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(10.dp)
                    .then(if (live) Modifier.align(Alignment.BottomCenter) else Modifier),
            )
            AsyncImage(
                model = title.cover,
                contentDescription = null,
                filterQuality = FilterQuality.High,
                contentScale = if (live) ContentScale.Fit else ContentScale.Crop,
                modifier = if (live) {
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.58f)
                        .padding(top = 8.dp, start = 12.dp, end = 12.dp)
                } else {
                    Modifier.fillMaxSize()
                }
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
            ) {
                if (favorite) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(TvColors.Background.copy(alpha = 0.84f))
                            .padding(3.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Favorite,
                            null,
                            tint = TvColors.Focus,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
                if (title.best.quality == TvQuality.UHD) TvBadge("4K")
            }
            if (progress != null) {
                TvBar(
                    percent = (progress * 100).toInt(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    height = 4.dp,
                )
            }
        }
    }
}

@Composable
fun TvBadge(text: String) {
    Text(
        text = text,
        color = TvColors.OnFocus,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = TvFonts.Body,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(TvColors.Focus)
            .padding(horizontal = 5.dp, vertical = 2.dp)
    )
}

/**
 * DPad target that owns the confirm key: a click needs press and release on the same item, so the
 * release that opened a screen never activates what gets focus next.
 */
@Composable
fun TvFocusTarget(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    label: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    role: Role = Role.Button,
    selected: Boolean = false,
    onFocusChange: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged {
                if (!it.isFocused) pressed = false
                onFocusChange(it.isFocused)
            }
            .onPreviewKeyEvent { event ->
                if (!event.isConfirm()) return@onPreviewKeyEvent false
                when (event.type) {
                    KeyEventType.KeyDown -> {
                        val repeats = event.nativeKeyEvent.repeatCount
                        if (repeats == 0) {
                            pressed = true
                        } else if (repeats > LONG_PRESS_REPEATS && pressed && onLongClick != null) {
                            pressed = false
                            onLongClick()
                        }
                    }
                    KeyEventType.KeyUp -> if (pressed) {
                        pressed = false
                        onClick()
                    }
                }
                true
            }
            .focusable()
            .clearAndSetSemantics {
                contentDescription = label
                this.role = role
                this.selected = selected
                onClick(action = {
                    onClick()
                    true
                })
            }
    ) {
        content()
    }
}

private const val LONG_PRESS_REPEATS = 6

private fun KeyEvent.isConfirm(): Boolean =
    key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter

/** A small panel over the screen. Back closes it. */
@Composable
fun TvPanel(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .width(560.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(TvColors.BackgroundSoft)
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(20.dp))
                .padding(28.dp)
        ) {
            Text(
                text = title,
                color = TvColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = TvFonts.Body,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            content()
        }
    }
}

/** One copy of a title, with its own cover, since that is how people tell the copies apart. */
@Composable
fun TvCopyRow(
    cover: String?,
    text: String,
    source: String,
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    TvPlainFocus(
        onClick = onClick,
        label = "$text. $source",
        selected = playing,
        focusRequester = focusRequester,
        onFocusChange = { focused = it },
        shape = RoundedCornerShape(12.dp),
        background = when {
            focused -> TvColors.Focus
            playing -> TvColors.SurfaceRaised
            else -> TvColors.Surface.copy(alpha = 0.72f)
        },
        modifier = modifier,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(8.dp),
        ) {
            AsyncImage(
                model = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 48.dp, height = 70.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(TvColors.SurfaceRaised),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = text,
                    color = if (focused) TvColors.OnFocus else TvColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = TvFonts.Body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = source,
                    color = if (focused) TvColors.OnFocus else TvColors.TextSecondary,
                    fontSize = 13.sp,
                    fontFamily = TvFonts.Body,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun TvUpdatePanel(update: TvAppUpdate, onInstall: () -> Unit, onLater: () -> Unit) {
    TvPanel(title = stringResource(string.tv_update_title, update.release.name), onDismiss = onLater) {
        val requester = remember { FocusRequester() }
        RequestInitialFocus(true, requester)
        val message = when {
            update.percent != null -> stringResource(string.tv_update_downloading, update.percent)
            update.failed -> stringResource(string.tv_update_failed)
            update.needsPermission -> stringResource(string.tv_update_permission)
            else -> update.release.notes ?: stringResource(string.tv_update_keeps)
        }
        Text(
            text = message,
            color = TvColors.TextSecondary,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            fontFamily = TvFonts.Body,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
        )
        update.percent?.let { TvBar(it) }
        TvActionButton(
            text = stringResource(string.tv_update_install),
            icon = Icons.Rounded.Refresh,
            focusRequester = requester,
            onClick = onInstall,
        )
        TvActionButton(
            text = stringResource(string.tv_update_later),
            icon = Icons.Rounded.Close,
            onClick = onLater,
        )
    }
}

@Composable
fun TvSpeedPanel(test: TvSpeedTest, onClose: () -> Unit) {
    TvPanel(title = stringResource(string.tv_speed_title), onDismiss = onClose) {
        val requester = remember { FocusRequester() }
        RequestInitialFocus(true, requester)
        val top = maxOf(test.needed ?: 0f, test.lines.maxOf { it.mbps ?: 0f }, 1f)
        val facts = listOfNotNull(
            test.internet?.let { stringResource(string.tv_speed_internet, it) },
            test.needed?.let { stringResource(string.tv_speed_needed, it) },
        )
        if (facts.isNotEmpty()) TvSpeedText(facts.joinToString(" · "), TvColors.TextPrimary)
        val next = test.lines.firstOrNull { !it.done }
        test.lines.forEach { line ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvSpeedText(
                    pluralStringResource(
                        plurals.tv_speed_connections,
                        line.connections,
                        line.connections,
                    ),
                    TvColors.TextSecondary,
                    Modifier.width(130.dp),
                )
                TvBar(
                    percent = when {
                        line.done -> ((line.mbps ?: 0f) / top * 100).toInt()
                        line == next && test.running -> null
                        else -> 0
                    },
                    modifier = Modifier.weight(1f),
                )
                TvSpeedText(
                    text = when {
                        !line.done -> ""
                        line.skipped -> stringResource(string.tv_speed_skipped)
                        line.mbps == null -> stringResource(string.tv_speed_refused)
                        line.delivering < line.connections -> stringResource(
                            string.tv_speed_partial,
                            line.mbps,
                            line.delivering,
                            line.connections,
                        )
                        else -> stringResource(string.tv_speed_value, line.mbps)
                    },
                    color = TvColors.TextPrimary,
                    modifier = Modifier.width(160.dp),
                )
            }
        }
        if (!test.running) {
            TvSpeedText(
                text = stringResource(
                    when (tvSpeedVerdict(test)) {
                        TvSpeedVerdict.NOTHING -> string.tv_speed_none
                        TvSpeedVerdict.REFUSED -> string.tv_speed_limited
                        TvSpeedVerdict.ENOUGH -> string.tv_speed_enough
                        TvSpeedVerdict.FASTER -> string.tv_speed_faster
                        TvSpeedVerdict.SAME -> string.tv_speed_same
                    }
                ),
                color = TvColors.Focus,
            )
        }
        TvActionButton(
            text = stringResource(string.tv_speed_back),
            icon = Icons.Rounded.PlayArrow,
            focusRequester = requester,
            onClick = onClose,
        )
    }
}

@Composable
private fun TvSpeedText(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = color,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Medium,
        fontFamily = TvFonts.Body,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
