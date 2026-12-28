package com.m3u.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.launch
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Text
import com.m3u.data.repository.discover.GuideEntry
import coil.compose.AsyncImage
import androidx.tv.material3.Icon
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.PlayerSurface
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.aspectRatio
import com.m3u.data.repository.discover.ContentDetails
import com.m3u.data.repository.discover.ContentEpisode
import com.m3u.data.repository.discover.DiscoverRepository
import com.m3u.i18n.R.string
import kotlinx.coroutines.delay

@Composable
fun TvHomeScreen(
    state: TvLibraryState,
    details: Map<String, ContentDetails>,
    memory: TvFocusMemory,
    tabs: FocusRequester,
    takeFocus: Boolean,
    onBackdrop: (TvBackdropArt?) -> Unit,
    onNeedDetails: suspend (TvTitle) -> Unit,
    onPlay: (TvTitle, List<TvTitle>) -> Unit,
    onFavorite: (TvTitle) -> Unit,
    onDeep: (Boolean) -> Unit,
    onForget: (TvTitle) -> Unit,
    onResume: (TvTitle) -> Unit,
) {
    val context = LocalContext.current
    val favorites = remember(state.live, state.movies, state.series, state.favoriteIds) {
        state.favorites
    }
    val chartNames = state.charts.map { chart ->
        stringResource(
            if (chart.series) string.tv_row_chart_series else string.tv_row_chart_movies,
            chart.service,
        )
    }
    val names = listOf(
        stringResource(string.tv_row_latest_movies),
        stringResource(string.tv_row_recent),
        stringResource(string.tv_row_latest_series),
        stringResource(string.tv_row_trending),
        stringResource(string.tv_row_local),
        stringResource(string.tv_row_favorites),
        stringResource(string.tv_nav_movies),
        stringResource(string.tv_nav_live),
    )
    // Moving the focus composes this screen again; the rows only change with the library.
    val rows = remember(
        state.latestMovies, state.recent, state.latestSeries, state.charts, state.trending,
        state.local, favorites, state.movies, state.live, chartNames, names,
    ) {
        val charts = state.charts.mapIndexed { index, chart ->
            Triple("$CHART${chart.service}-${chart.series}", chartNames[index], chart.titles)
        }
        (listOf(
            Triple("latest-movies", names[0], state.latestMovies),
            Triple(RECENT, names[1], state.recent),
            Triple("latest-series", names[2], state.latestSeries),
        ) + charts + listOf(
            Triple("trending", names[3], state.trending),
            Triple("local", names[4], state.local),
            Triple("favorites", names[5], favorites),
            // A list without dates still deserves a home.
            Triple(
                "movies",
                names[6],
                if (state.latestMovies.isEmpty()) state.movies.take(40) else emptyList(),
            ),
            Triple("live", names[7], state.live.take(40)),
        )).filter { it.third.isNotEmpty() }
    }

    if (!state.homeReady || rows.isEmpty()) {
        TvWaiting(state)
        RequestInitialFocus(takeFocus, tabs)
        return
    }

    val slides = state.slides
    val first = rows.first().let { it.first to it.third.first() }
    // Null while the highlight is what the top of the screen shows.
    var focusedTitle by remember { mutableStateOf<TvTitle?>(null) }
    var slideKey by remember { mutableStateOf(memory.get(SLIDE)) }
    val slideIndex = slides.indexOfFirst { it.key == slideKey }
        .takeIf { it >= 0 }
        ?: if (slides.isEmpty()) 0 else state.opening.mod(slides.size)
    val slide = slides.getOrNull(slideIndex)
    fun turn(step: Int) {
        if (slides.isEmpty()) return
        val next = slides[(slideIndex + step).mod(slides.size)].key
        slideKey = next
        memory.save(SLIDE, next)
    }
    val onSlide = slide != null && focusedTitle == null
    val shown = focusedTitle ?: if (slide != null) slide.title else first.second

    var depth by remember { mutableStateOf(0) }
    var menu by remember { mutableStateOf<TvTitle?>(null) }
    var about by remember { mutableStateOf<TvSlide?>(null) }
    var refocus by remember { mutableStateOf(0) }
    val saved = remember { memory.get(HOME) }
    val stillThere = remember {
        rows.any { row -> row.third.any { "${row.first}|${it.key}" == saved } }
    }
    var restoreKey by remember {
        mutableStateOf(if (stillThere) saved else "${first.first}|${first.second.key}")
    }
    val restoreRequester = remember { FocusRequester() }
    val slideRequester = remember { FocusRequester() }
    val startsOnSlide = remember { slide != null && !stillThere }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    RequestInitialFocus(
        ready = takeFocus,
        target = if (startsOnSlide) slideRequester else restoreRequester,
        fallback = tabs,
    )
    // The very first films may arrive after the rows: untouched, the screen moves up to them.
    LaunchedEffect(slide != null) {
        val untouched = focusedTitle?.key == first.second.key && depth == 0 && !stillThere
        if (slide != null && !startsOnSlide && untouched) {
            withFrameNanos { }
            runCatching { slideRequester.requestFocus() }
        }
    }
    LaunchedEffect(refocus) {
        if (refocus == 0) return@LaunchedEffect
        repeat(12) {
            withFrameNanos { }
            if (runCatching { restoreRequester.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    fun moveTo(index: Int) {
        depth = index
        onDeep(index > 0)
    }
    // From far down, Back climbs to the top at once instead of leaving the app.
    BackHandler(enabled = depth > 0) {
        moveTo(0)
        scope.launch {
            listState.scrollToItem(0)
            withFrameNanos { }
            runCatching { (if (slide != null) slideRequester else tabs).requestFocus() }
        }
    }

    val information = shown?.let { details[it.key] }
    LaunchedEffect(shown?.key) {
        val wanted = shown ?: return@LaunchedEffect
        delay(350)
        onNeedDetails(wanted)
    }
    val art = if (onSlide && slide != null) {
        TvBackdropArt(slide.backdrop ?: information?.backdrop, slide.poster)
    } else {
        TvBackdropArt(information?.backdrop, shown?.cover)
    }
    LaunchedEffect(art) { onBackdrop(art) }
    LaunchedEffect(slideIndex, onSlide, about == null) {
        if (!onSlide || about != null || slides.size < 2) return@LaunchedEffect
        // The next picture is fetched ahead, so it is there when its turn comes.
        slides[(slideIndex + 1).mod(slides.size)].backdrop?.let { next ->
            context.imageLoader.enqueue(
                // Only the file is wanted here; a full-size copy in memory would crowd out films.
                ImageRequest.Builder(context)
                    .data(next)
                    .size(32)
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .build()
            )
        }
        delay(SLIDE_TIME)
        turn(1)
    }

    val topHeight by animateDpAsState(if (onSlide) 272.dp else 206.dp, tween(260), label = "tv-top")
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(topHeight)
        ) {
            var slideFocused by remember { mutableStateOf(false) }
            if (onSlide && slide != null) {
                AnimatedContent(
                    targetState = slide,
                    transitionSpec = {
                        (fadeIn(tween(520, delayMillis = 120)) +
                            slideInHorizontally(tween(620)) { it / 6 }) togetherWith fadeOut(tween(220))
                    },
                    label = "tv-slide",
                ) { current ->
                    TvSlideSummary(
                        slide = current,
                        details = current.title?.let { details[it.key] },
                        focused = slideFocused,
                        position = slides.indexOfFirst { it.key == current.key },
                        count = slides.size,
                        modifier = Modifier.padding(start = 48.dp, top = 4.dp),
                    )
                }
            } else if (shown != null) {
                TvTitleSummary(
                    title = shown,
                    details = information,
                    note = state.resume[shown.key]
                        ?.takeIf { restingOnRecent(memory) }
                        ?.let { resumeText(it) },
                    hint = stringResource(
                        when {
                            restingOnRecent(memory) -> string.tv_home_hint_recent
                            shown.kind == TvKind.SERIES -> string.tv_home_hint_series
                            else -> string.tv_home_hint
                        }
                    ),
                    modifier = Modifier.padding(start = 48.dp, top = 8.dp),
                )
            }
            if (slide != null) {
                // Kept to the left, so going down lands on the first card and not on a middle one.
                TvFocusTarget(
                    onClick = {
                        val title = slide.title
                        if (title != null) onPlay(title, emptyList()) else about = slide
                    },
                    onLongClick = slide.title?.let { title -> { onFavorite(title) } },
                    label = slide.name,
                    focusRequester = slideRequester,
                    onFocusChange = {
                        slideFocused = it
                        if (it) {
                            focusedTitle = null
                            moveTo(0)
                            memory.save(HOME, SLIDE)
                        }
                    },
                    modifier = Modifier
                        .padding(start = 48.dp)
                        .width(150.dp)
                        .fillMaxHeight()
                        .onPreviewKeyEvent { event ->
                            val step = when (event.key) {
                                Key.DirectionLeft -> -1
                                Key.DirectionRight -> 1
                                else -> return@onPreviewKeyEvent false
                            }
                            if (event.type == KeyEventType.KeyDown) turn(step)
                            true
                        },
                ) {}
            }
        }
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier
                .weight(1f)
                .focusGroup()
        ) {
            itemsIndexed(rows, key = { _, row -> row.first }) { index, (id, heading, titles) ->
                TvTitleRow(
                    id = id,
                    heading = heading,
                    titles = titles,
                    ranked = id.startsWith(CHART),
                    progress = if (id == RECENT) state.resume else emptyMap(),
                    favoriteIds = state.favoriteIds,
                    restoreKey = restoreKey,
                    restoreRequester = restoreRequester,
                    onFocus = { key, title ->
                        focusedTitle = title
                        memory.save(HOME, key)
                        moveTo(index)
                    },
                    onClick = { title ->
                        if (id == RECENT) {
                            onResume(title)
                        } else {
                            onPlay(title, titles.filter { it.kind == TvKind.LIVE })
                        }
                    },
                    onLongClick = { title -> if (id == RECENT) menu = title else onFavorite(title) },
                )
            }
        }
    }

    menu?.let { title ->
        TvPanel(title = title.name, onDismiss = { menu = null }) {
            val requester = remember { FocusRequester() }
            RequestInitialFocus(true, requester)
            val favorite = title.versions.any { it.id in state.favoriteIds }
            TvActionButton(
                text = stringResource(string.tv_recent_remove),
                icon = Icons.Rounded.Delete,
                focusRequester = requester,
                onClick = {
                    val place = state.recent.indexOfFirst { it.key == title.key }
                    val neighbour = state.recent.getOrNull(place + 1) ?: state.recent.getOrNull(place - 1)
                    restoreKey = neighbour?.let { "$RECENT|${it.key}" }
                        ?: "${first.first}|${first.second.key}"
                    menu = null
                    onForget(title)
                    refocus++
                },
            )
            TvActionButton(
                text = stringResource(
                    if (favorite) string.tv_favorite_remove else string.tv_favorite_add
                ),
                icon = if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                onClick = {
                    menu = null
                    onFavorite(title)
                },
            )
        }
    }
    about?.let { film ->
        TvPanel(title = film.name, onDismiss = { about = null }) {
            val requester = remember { FocusRequester() }
            RequestInitialFocus(true, requester)
            TvMeta(slideLabel(film), TvColors.Focus)
            film.plot?.let {
                Text(
                    text = it,
                    color = TvColors.TextPrimary,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    fontFamily = TvFonts.Body,
                    maxLines = 9,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TvMeta(stringResource(string.tv_slide_missing), TvColors.TextSecondary)
            TvActionButton(
                text = stringResource(string.tv_player_close),
                icon = Icons.Rounded.Close,
                focusRequester = requester,
                onClick = { about = null },
            )
        }
    }
}

private fun restingOnRecent(memory: TvFocusMemory): Boolean =
    memory.get(HOME)?.startsWith("$RECENT|") == true

/** "Parou em 1h12 · faltam 38 min", or the episode and its minute. */
@Composable
private fun resumeText(mark: TvResume): String {
    val stopped = when {
        mark.position <= 0 -> stringResource(string.tv_resume_next)
        mark.duration > mark.position -> stringResource(
            string.tv_resume_left,
            shortTime(mark.position),
            shortTime(mark.duration - mark.position),
        )
        else -> stringResource(string.tv_resume_stopped, shortTime(mark.position))
    }
    if (mark.season == null || mark.number == null) return stopped
    return listOfNotNull(
        stringResource(string.tv_resume_episode, mark.season, mark.number),
        mark.episodeTitle?.ifBlank { null },
        stopped,
    ).joinToString(" · ")
}

/** "Em breve · estreia 14/01/2027" */
@Composable
private fun slideLabel(slide: TvSlide): String {
    val day = slide.date?.split('-')?.takeIf { it.size == 3 }
        ?.let { (year, month, day) -> "$day/$month/$year" }
    return when (slide.kind) {
        TvSlideKind.ARRIVED -> stringResource(string.tv_slide_arrived)
        TvSlideKind.CINEMA -> stringResource(string.tv_slide_cinema)
        TvSlideKind.SOON -> if (day != null) {
            stringResource(string.tv_slide_soon_date, day)
        } else {
            stringResource(string.tv_slide_soon)
        }
    }
}

@Composable
private fun TvSlideSummary(
    slide: TvSlide,
    details: ContentDetails?,
    focused: Boolean,
    position: Int,
    count: Int,
    modifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier) {
        TvMeta(slideLabel(slide), TvColors.Focus)
        Text(
            text = slide.name,
            color = TvColors.TextPrimary,
            fontSize = 38.sp,
            lineHeight = 42.sp,
            letterSpacing = (-0.5).sp,
            fontWeight = FontWeight.Bold,
            fontFamily = TvFonts.Body,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 560.dp),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            slide.title?.best?.quality?.label?.let { TvBadge(it) }
            (slide.rating ?: details?.rating)?.let {
                TvMeta(stringResource(string.tv_score, it), TvColors.Focus)
            }
            listOfNotNull(
                slide.year ?: details?.year,
                details?.duration,
                details?.genre?.split(',', '/')?.take(2)?.joinToString { it.trim() },
            ).filter { it.isNotBlank() }.forEach { TvMeta(it, TvColors.TextSecondary) }
        }
        (slide.plot ?: details?.plot)?.let { plot ->
            Text(
                text = plot,
                color = TvColors.TextPrimary.copy(alpha = 0.9f),
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontFamily = TvFonts.Body,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 520.dp),
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 2.dp),
        ) {
            val ready = slide.title != null
            Text(
                text = stringResource(if (ready) string.tv_watch else string.tv_slide_more),
                color = if (focused) TvColors.OnFocus else TvColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = TvFonts.Body,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (focused) TvColors.Focus else Color.White.copy(alpha = 0.16f))
                    .padding(horizontal = 22.dp, vertical = 9.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(count) { index ->
                    val current = index == position
                    Box(
                        Modifier
                            .width(if (current) 20.dp else 7.dp)
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                if (current) TvColors.Focus else Color.White.copy(alpha = 0.34f)
                            )
                    )
                }
            }
        }
    }
}

private const val SLIDE = "slide"
private const val RECENT = "recent"

/** About the pace of the big streaming catalogues. */
private const val SLIDE_TIME = 5_000L
private const val HOME = "home"
private const val CHART = "chart-"

@Composable
fun TvTitleSummary(
    title: TvTitle,
    details: ContentDetails?,
    hint: String?,
    modifier: Modifier = Modifier,
    note: String? = null,
    /** The text is on its way, so its place is kept. */
    loading: Boolean = false,
) {
    val waited = remember(title.key) { loading }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier) {
        Text(
            text = title.name,
            color = TvColors.TextPrimary,
            fontSize = 34.sp,
            lineHeight = 38.sp,
            letterSpacing = (-0.5).sp,
            fontWeight = FontWeight.Bold,
            fontFamily = TvFonts.Body,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 520.dp),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            title.best.quality.label?.let { TvBadge(it) }
            details?.rating?.let {
                TvMeta(stringResource(string.tv_score, it), TvColors.Focus)
            }
            listOfNotNull(
                details?.year ?: title.year,
                details?.duration,
                details?.genre?.split(',', '/')?.take(2)?.joinToString { it.trim() },
            ).ifEmpty { listOf(title.category) }
                .filter { it.isNotBlank() }
                .forEach { TvMeta(it, TvColors.TextSecondary) }
        }
        note?.let { TvMeta(it, TvColors.Focus) }
        details?.plot?.let { plot ->
            Text(
                text = plot,
                color = TvColors.TextPrimary.copy(alpha = 0.9f),
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontFamily = TvFonts.Body,
                maxLines = if (note == null) 3 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .widthIn(max = 500.dp)
                    .then(if (waited) Modifier.tvFadeIn() else Modifier),
            )
        }
        if (loading && details?.plot == null) {
            val pulse = rememberTvPulse()
            listOf(480.dp, 450.dp, 300.dp).forEach { width ->
                TvGhost(Modifier.width(width).height(13.dp), pulse, RoundedCornerShape(6.dp))
            }
        }
        hint?.let { TvMeta(it, TvColors.TextSecondary) }
    }
}

@Composable
private fun TvMeta(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        fontFamily = TvFonts.Body,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private const val WAITING_COVERS = 7

/** Always says what is going on and how much is left, never just a sentence. */
@Composable
fun TvWaiting(state: TvLibraryState) {
    val sync = state.sync
    if (sync != null || !state.organized) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                TvSyncStatus(sync ?: TvSync(TvSyncStage.ORGANIZING, 0), compact = false)
            }
            // Where the covers will be. They stand still: the bar above already tells it is alive.
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(start = 48.dp, bottom = 32.dp),
            ) {
                repeat(WAITING_COVERS) { TvGhost(Modifier.weight(1f).height(162.dp)) }
            }
        }
    } else {
        TvCenteredMessage(stringResource(string.tv_empty_section))
    }
}

@Composable
fun TvCenteredMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(48.dp), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            color = TvColors.TextSecondary,
            fontSize = 18.sp,
            fontFamily = TvFonts.Body,
        )
    }
}

/** Each section keeps its own favourites, and the folder is there even before the first one. */
private const val FAVORITE_FOLDER = "#favorites"

private data class TvFolder(val id: String, val name: String, val titles: List<TvTitle>)

private fun tvFolders(
    all: List<TvTitle>,
    latest: List<TvTitle>,
    favoriteIds: Set<Int>,
    latestName: String,
    favoriteName: String,
    uhdName: String,
    allName: String,
    adults: List<TvTitle>,
): List<TvFolder> {
    fun byCategory(titles: List<TvTitle>): List<TvFolder> {
        val groups = LinkedHashMap<String, MutableList<TvTitle>>()
        titles.forEach { title ->
            title.versions.mapTo(LinkedHashSet()) { it.category }.forEach { category ->
                if (category.isNotBlank()) groups.getOrPut(category) { mutableListOf() } += title
            }
        }
        return groups.map { (name, members) -> TvFolder(name, name.trim(), members) }
    }
    val ordinary = byCategory(all)
    // Adult folders close the list, and nothing in them shows up anywhere else.
    val taken = ordinary.mapTo(HashSet()) { it.id }
    val adultFolders = byCategory(adults).map { folder ->
        if (folder.id in taken) folder.copy(id = "adult:" + folder.id) else folder
    }
    return listOf(
        TvFolder("#latest", latestName, latest),
        TvFolder(FAVORITE_FOLDER, favoriteName, all.filter { title ->
            title.versions.any { it.id in favoriteIds }
        }),
        TvFolder("#4k", uhdName, all.filter { title ->
            title.versions.any { it.quality == TvQuality.UHD }
        }),
        TvFolder("#all", allName, all),
    ).filter { it.titles.isNotEmpty() || it.id == FAVORITE_FOLDER && all.isNotEmpty() } +
        ordinary + adultFolders
}

/** Folders, channels and, on the right, the channel under focus already playing. */
@Composable
fun TvLiveScreen(
    state: TvLibraryState,
    playback: TvPlayback?,
    player: androidx.media3.common.Player?,
    playbackState: Int,
    guide: Pair<String, List<GuideEntry>>?,
    memory: TvFocusMemory,
    tabs: FocusRequester,
    takeFocus: Boolean,
    onPreview: (TvTitle, List<TvTitle>) -> Unit,
    onLeave: () -> Unit,
    onOpen: (TvTitle, List<TvTitle>) -> Unit,
    onFavorite: (TvTitle) -> Unit,
) {
    val localName = stringResource(string.tv_category_local)
    val uhdName = stringResource(string.tv_category_4k)
    val favoriteName = stringResource(string.tv_category_favorites)
    val allName = stringResource(string.tv_category_all)
    val folders = remember(state.live, state.local, state.adults, state.favoriteIds, localName) {
        tvFolders(
            all = state.live,
            latest = state.local,
            favoriteIds = state.favoriteIds,
            latestName = localName,
            favoriteName = favoriteName,
            uhdName = uhdName,
            allName = allName,
            adults = state.adults.filter { it.kind == TvKind.LIVE },
        )
    }
    val leave by rememberUpdatedState(onLeave)
    DisposableEffect(Unit) { onDispose { leave() } }
    if (folders.isEmpty()) {
        TvWaiting(state)
        RequestInitialFocus(takeFocus, tabs)
        return
    }
    var folderId by rememberSaveable { mutableStateOf(folders.first { it.titles.isNotEmpty() }.id) }
    val folder = folders.firstOrNull { it.id == folderId } ?: folders.first()
    val restoreKey = remember { memory.get(LIVE) }
    val restoring = remember { folder.titles.any { it.key == restoreKey } }
    val channelRequester = remember { FocusRequester() }
    val folderRequester = remember { FocusRequester() }
    var current by remember { mutableStateOf(folder.titles.firstOrNull { it.key == restoreKey }) }
    val listState = rememberLazyListState(
        folder.titles.indexOfFirst { it.key == restoreKey }.coerceAtLeast(0)
    )
    RequestInitialFocus(
        ready = takeFocus,
        target = if (restoring) channelRequester else folderRequester,
        fallback = tabs,
    )
    Row(Modifier.fillMaxSize()) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(start = 40.dp, top = 8.dp, end = 8.dp, bottom = 32.dp),
            modifier = Modifier
                .width(240.dp)
                .focusRestorer(folderRequester)
                .focusGroup()
        ) {
            items(folders, key = { it.id }) { entry ->
                TvFolderRow(
                    folder = entry,
                    selected = entry.id == folder.id,
                    focusRequester = folderRequester.takeIf { entry.id == folder.id },
                    onClick = { folderId = entry.id },
                )
            }
        }
        if (folder.titles.isEmpty()) {
            Box(Modifier.weight(1f)) {
                TvCenteredMessage(stringResource(string.tv_empty_favorites))
            }
        } else LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 12.dp, bottom = 32.dp),
            modifier = Modifier
                .weight(1f)
                .focusGroup()
        ) {
            items(folder.titles, key = { it.key }) { title ->
                TvChannelRow(
                    title = title,
                    favorite = title.best.id in state.favoriteIds,
                    playing = playback?.title?.key == title.key,
                    focusRequester = channelRequester.takeIf { title.key == restoreKey },
                    onFocus = {
                        current = title
                        memory.save(LIVE, title.key)
                        onPreview(title, folder.titles)
                    },
                    onClick = { onOpen(title, folder.titles) },
                    onLongClick = { onFavorite(title) },
                )
            }
        }
        TvPreviewPane(
            title = current,
            playing = playback?.takeIf { it.preview && it.title.key == current?.key },
            player = player,
            playbackState = playbackState,
            guide = guide?.takeIf { it.first == current?.key }?.second,
            modifier = Modifier
                .width(344.dp)
                .padding(end = 40.dp, top = 8.dp),
        )
    }
}

private const val LIVE = "live"

@Composable
private fun TvChannelRow(
    title: TvTitle,
    favorite: Boolean,
    playing: Boolean,
    focusRequester: FocusRequester?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    TvFocusTarget(
        onClick = onClick,
        onLongClick = onLongClick,
        label = title.name,
        selected = playing,
        focusRequester = focusRequester,
        onFocusChange = {
            focused = it
            if (it) onFocus()
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    focused -> TvColors.Focus
                    playing -> TvColors.SurfaceRaised
                    else -> TvColors.Surface.copy(alpha = 0.5f)
                }
            ),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            AsyncImage(
                model = title.cover,
                contentDescription = null,
                modifier = Modifier.width(46.dp).height(30.dp),
            )
            Text(
                text = title.name,
                color = if (focused) TvColors.OnFocus else TvColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = TvFonts.Body,
                maxLines = if (focused) 3 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (favorite) {
                Icon(
                    Icons.Rounded.Favorite,
                    null,
                    tint = if (focused) TvColors.OnFocus else TvColors.Focus,
                    modifier = Modifier.width(16.dp),
                )
            }
        }
    }
}

@Composable
private fun TvPreviewPane(
    title: TvTitle?,
    playing: TvPlayback?,
    player: androidx.media3.common.Player?,
    playbackState: Int,
    guide: List<GuideEntry>?,
    modifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black)
        ) {
            if (playing != null && player != null) {
                PlayerSurface(
                    player = player,
                    surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            when {
                title == null -> TvMeta(stringResource(string.tv_preview_hint), TvColors.TextSecondary)
                // Until the picture comes, the channel's own logo says where one is.
                playing == null -> AsyncImage(
                    model = title.cover,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().padding(48.dp),
                )
                playbackState != androidx.media3.common.Player.STATE_READY ->
                    TvBar(null, Modifier.width(120.dp), height = 4.dp)
            }
        }
        if (title == null) return@Column
        Text(
            text = title.name,
            color = TvColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = TvFonts.Body,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        TvGuide(guide)
        TvMeta(stringResource(string.tv_preview_full), TvColors.TextMuted)
    }
}

@Composable
fun TvGuide(guide: List<GuideEntry>?) {
    if (guide == null) return
    if (guide.isEmpty()) {
        TvMeta(stringResource(string.tv_guide_empty), TvColors.TextMuted)
        return
    }
    val clock = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()) }
    val now = System.currentTimeMillis()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        guide.take(3).forEachIndexed { index, entry ->
            val onNow = entry.start <= now
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TvMeta(
                    text = clock.format(java.util.Date(entry.start)) + "  " + when {
                        onNow -> stringResource(string.tv_guide_now)
                        index <= 1 -> stringResource(string.tv_guide_next)
                        else -> ""
                    },
                    color = if (onNow) TvColors.Focus else TvColors.TextSecondary,
                )
                Text(
                    text = entry.title,
                    color = TvColors.TextPrimary,
                    fontSize = 14.sp,
                    fontFamily = TvFonts.Body,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onNow && entry.end > entry.start) {
                    TvBar(
                        percent = (100 * (now - entry.start) / (entry.end - entry.start)).toInt(),
                        height = 3.dp,
                    )
                }
            }
        }
    }
}

@Composable
fun TvCatalogScreen(
    screen: String,
    kind: TvKind,
    all: List<TvTitle>,
    latest: List<TvTitle>,
    state: TvLibraryState,
    memory: TvFocusMemory,
    tabs: FocusRequester,
    takeFocus: Boolean,
    onOpen: (TvTitle, List<TvTitle>) -> Unit,
    onFavorite: (TvTitle) -> Unit,
) {
    val latestName = stringResource(string.tv_category_latest)
    val favoriteName = stringResource(string.tv_category_favorites)
    val uhdName = stringResource(string.tv_category_4k)
    val allName = stringResource(string.tv_category_all)
    val folders = remember(all, latest, state.adults, state.favoriteIds, latestName) {
        tvFolders(
            all = all,
            latest = latest,
            favoriteIds = state.favoriteIds,
            latestName = latestName,
            favoriteName = favoriteName,
            uhdName = uhdName,
            allName = allName,
            adults = state.adults.filter { it.kind == kind },
        )
    }
    if (folders.isEmpty()) {
        TvWaiting(state)
        RequestInitialFocus(takeFocus, tabs)
        return
    }
    var folderId by rememberSaveable(screen) { mutableStateOf(folders.first { it.titles.isNotEmpty() }.id) }
    val folder = folders.firstOrNull { it.id == folderId } ?: folders.first()
    val restoreTitle = remember { memory.get(screen) }
    val titleRequester = remember { FocusRequester() }
    val folderRequester = remember { FocusRequester() }
    val restoring = remember { folder.titles.any { it.key == restoreTitle } }
    RequestInitialFocus(
        ready = takeFocus,
        target = if (restoring) titleRequester else folderRequester,
        fallback = tabs,
    )

    Row(Modifier.fillMaxSize()) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(start = 40.dp, top = 8.dp, end = 8.dp, bottom = 32.dp),
            modifier = Modifier
                .width(272.dp)
                .focusRestorer(folderRequester)
                .focusGroup()
        ) {
            items(folders, key = { it.id }) { entry ->
                TvFolderRow(
                    folder = entry,
                    selected = entry.id == folder.id,
                    focusRequester = folderRequester.takeIf { entry.id == folder.id },
                    onClick = { folderId = entry.id },
                )
            }
        }
        if (folder.titles.isEmpty()) {
            Box(Modifier.weight(1f)) {
                TvCenteredMessage(stringResource(string.tv_empty_favorites))
            }
        } else TvTitleGrid(
            titles = folder.titles,
            favoriteIds = state.favoriteIds,
            restoreKey = restoreTitle,
            restoreRequester = titleRequester,
            onFocus = { memory.save(screen, it.key) },
            onOpen = { onOpen(it, folder.titles) },
            onFavorite = onFavorite,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TvFolderRow(
    folder: TvFolder,
    selected: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    TvPlainFocus(
        onClick = onClick,
        label = folder.name,
        selected = selected,
        focusRequester = focusRequester,
        onFocusChange = { focused = it },
        shape = RoundedCornerShape(10.dp),
        background = when {
            focused -> TvColors.Focus
            selected -> TvColors.SurfaceRaised
            else -> Color.Transparent
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            Text(
                text = folder.name,
                color = when {
                    focused -> TvColors.OnFocus
                    selected -> TvColors.TextPrimary
                    else -> TvColors.TextSecondary
                },
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontFamily = TvFonts.Body,
                maxLines = if (focused) 3 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = folder.titles.size.toString(),
                color = if (focused) TvColors.OnFocus else TvColors.TextMuted,
                fontSize = 12.sp,
                fontFamily = TvFonts.Body,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun TvTitleGrid(
    titles: List<TvTitle>,
    favoriteIds: Set<Int>,
    onOpen: (TvTitle) -> Unit,
    onFavorite: (TvTitle) -> Unit,
    modifier: Modifier = Modifier,
    restoreKey: String? = null,
    restoreRequester: FocusRequester? = null,
    onFocus: (TvTitle) -> Unit = {},
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(112.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 48.dp, bottom = 40.dp),
        modifier = modifier
            .fillMaxSize()
            .focusGroup()
    ) {
        items(titles, key = { it.key }) { title ->
            TvTitleCard(
                title = title,
                favorite = title.versions.any { it.id in favoriteIds },
                focusRequester = restoreRequester.takeIf { title.key == restoreKey },
                onFocus = { onFocus(title) },
                onClick = { onOpen(title) },
                onLongClick = { onFavorite(title) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (title.kind == TvKind.LIVE) 92.dp else 172.dp),
            )
        }
    }
}

@Composable
fun TvFavoritesScreen(
    state: TvLibraryState,
    memory: TvFocusMemory,
    tabs: FocusRequester,
    takeFocus: Boolean,
    onOpen: (TvTitle, List<TvTitle>) -> Unit,
    onFavorite: (TvTitle) -> Unit,
) {
    val favorites = remember(state.live, state.movies, state.series, state.favoriteIds) {
        state.favorites
    }
    if (favorites.isEmpty()) {
        TvCenteredMessage(stringResource(string.tv_empty_favorites))
        RequestInitialFocus(takeFocus, tabs)
        return
    }
    val requester = remember { FocusRequester() }
    val restoreKey = remember {
        memory.get(FAVORITES).takeIf { saved -> favorites.any { it.key == saved } }
            ?: favorites.first().key
    }
    RequestInitialFocus(takeFocus, requester, tabs)
    TvTitleGrid(
        titles = favorites,
        favoriteIds = state.favoriteIds,
        restoreKey = restoreKey,
        restoreRequester = requester,
        onFocus = { memory.save(FAVORITES, it.key) },
        onOpen = { title -> onOpen(title, favorites.filter { it.kind == TvKind.LIVE }) },
        onFavorite = onFavorite,
        modifier = Modifier.padding(start = 32.dp),
    )
}

private const val FAVORITES = "favorites"

@Composable
fun TvSearchScreen(
    state: TvLibraryState,
    takeFocus: Boolean,
    onOpen: (TvTitle, List<TvTitle>) -> Unit,
    onFavorite: (TvTitle) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<TvTitle>>(emptyList()) }
    val requester = remember { FocusRequester() }
    RequestInitialFocus(takeFocus, requester)
    LaunchedEffect(query, state.movies, state.series, state.live) {
        delay(250)
        val wanted = query.searchKey()
        results = if (wanted.length < 2) {
            emptyList()
        } else {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                (state.movies + state.series + state.live)
                    .mapNotNull { title ->
                        val name = title.name.searchKey()
                        when {
                            name.startsWith(wanted) -> 0 to title
                            " $wanted" in name -> 1 to title
                            wanted in name -> 2 to title
                            else -> null
                        }
                    }
                    .sortedBy { it.first }
                    .take(120)
                    .map { it.second }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        TvInput(
            value = query,
            onValueChange = { query = it },
            label = stringResource(string.tv_search_hint),
            focusRequester = requester,
            imeAction = ImeAction.Search,
            modifier = Modifier
                .padding(start = 48.dp, end = 48.dp, bottom = 8.dp)
                .widthIn(max = 620.dp),
        )
        if (results.isEmpty() && query.searchKey().length >= 2) {
            TvCenteredMessage(stringResource(string.tv_search_empty, query))
        } else {
            TvTitleGrid(
                titles = results,
                favoriteIds = state.favoriteIds,
                onOpen = { title -> onOpen(title, results.filter { it.kind == TvKind.LIVE }) },
                onFavorite = onFavorite,
                modifier = Modifier.padding(start = 32.dp),
            )
        }
    }
}

@Composable
fun TvInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    secret: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
                Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
                else -> false
            }
        }
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            cursorBrush = SolidColor(TvColors.Focus),
            textStyle = TextStyle(
                color = TvColors.TextPrimary,
                fontSize = 17.sp,
                fontFamily = TvFonts.Body,
            ),
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
                imeAction = imeAction,
            ),
            keyboardActions = KeyboardActions(
                onNext = { focusManager.moveFocus(FocusDirection.Down) },
                onSearch = {
                    defaultKeyboardAction(ImeAction.Done)
                    focusManager.moveFocus(FocusDirection.Down)
                },
                onDone = {
                    defaultKeyboardAction(ImeAction.Done)
                    onDone()
                },
            ),
            visualTransformation = if (secret) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            modifier = Modifier
                .fillMaxWidth()
                .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label },
            decorationBox = { field ->
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .background(TvColors.Surface, RoundedCornerShape(12.dp))
                        .border(
                            width = if (focused) 3.dp else 1.dp,
                            color = if (focused) TvColors.Focus else TvColors.TextMuted,
                            shape = RoundedCornerShape(12.dp),
                        )
                        .padding(horizontal = 16.dp)
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = label,
                            color = TvColors.TextSecondary,
                            fontSize = 15.sp,
                            fontFamily = TvFonts.Body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvDetailsScreen(
    title: TvTitle,
    details: ContentDetails?,
    detailsLoaded: Boolean,
    favorite: Boolean,
    lastEpisodeId: String?,
    onPlay: (TvItem?) -> Unit,
    onPlayEpisode: (ContentEpisode) -> Unit,
    onFavorite: () -> Unit,
    onSeason: suspend (Int) -> Unit,
    onStill: (String?) -> Unit,
    copy: TvItem,
    listNames: Map<String, String>,
    onCopy: (TvItem) -> Unit,
) {
    var focusedEpisode by remember(title.key) { mutableStateOf<ContentEpisode?>(null) }
    val still = focusedEpisode?.let { wanted ->
        details?.episodes?.firstOrNull { it.id == wanted.id }?.image
    }
    LaunchedEffect(still) {
        // Running through the list must not load every picture on the way.
        delay(250)
        onStill(still?.let(::fullSizeStill))
    }
    val series = title.kind == TvKind.SERIES
    val episodes = details?.episodes.orEmpty()
    val resume = episodes.firstOrNull { it.id == lastEpisodeId } ?: episodes.firstOrNull()
    val seasons = remember(episodes) { episodes.map { it.season }.distinct() }
    var chosenSeason by rememberSaveable(title.key) { mutableStateOf<Int?>(null) }
    val season = chosenSeason ?: resume?.season
    val primary = remember { FocusRequester() }
    val secondary = remember { FocusRequester() }
    RequestInitialFocus(
        ready = !series || episodes.isNotEmpty() || detailsLoaded,
        target = if (series && episodes.isEmpty()) secondary else primary,
    )
    LaunchedEffect(title.key, season, detailsLoaded, copy.streamId) {
        if (detailsLoaded && season != null) onSeason(season)
    }

    // The poster comes from the card that was opened, and the rest shows up as it lands.
    val from = remember(title.key) { TvPosterFlight.land(title.key) }
    val arrival = remember(title.key) { Animatable(if (from == null) 1f else 0f) }
    LaunchedEffect(arrival) { arrival.animateTo(1f, tween(320, easing = FastOutSlowInEasing)) }
    val follows = Modifier.graphicsLayer { alpha = ((arrival.value - 0.4f) / 0.6f).coerceIn(0f, 1f) }

    val page = rememberLazyListState()
    val scrolling = LocalBringIntoViewSpec.current
    val onActions = remember { mutableStateOf(false) }
    // The buttons belong to the top of the page: focusing them must not push the title away.
    val keepTop = remember(page, scrolling) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                if (onActions.value && page.firstVisibleItemIndex == 0) {
                    -page.firstVisibleItemScrollOffset.toFloat()
                } else {
                    scrolling.calculateScrollDistance(offset, size, containerSize)
                }
        }
    }
    // One long page: going down to the episodes leaves the whole screen to them.
    CompositionLocalProvider(LocalBringIntoViewSpec provides keepTop) { LazyColumn(
        state = page,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 56.dp, bottom = 40.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "summary") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                modifier = Modifier.padding(start = 48.dp),
            ) {
                // The copies may change places while this is open; the poster stays the same.
                val cover = remember(title.key) { title.cover }
                if (!cover.isNullOrBlank()) {
                    TvDetailsPoster(
                        cover = cover,
                        modifier = Modifier
                            .zIndex(1f)
                            .size(width = 120.dp, height = 180.dp)
                            .tvFlyFrom(from) { arrival.value },
                    )
                }
                TvTitleSummary(
                    title = title,
                    details = details,
                    hint = details?.cast?.takeIf { !series },
                    loading = details == null && !detailsLoaded,
                    modifier = Modifier.widthIn(max = 620.dp).then(follows),
                )
            }
        }
        item(key = "actions") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .padding(start = 48.dp)
                    .then(follows)
                    .onFocusChanged { onActions.value = it.hasFocus }
                    .focusGroup()
            ) {
                if (!series) {
                    TvActionButton(
                        text = stringResource(string.tv_watch),
                        icon = Icons.Rounded.PlayArrow,
                        focusRequester = primary,
                        onClick = { onPlay(null) },
                    )
                } else if (resume != null) {
                    TvActionButton(
                        text = stringResource(string.tv_watch_episode, resume.season, resume.number),
                        icon = Icons.Rounded.PlayArrow,
                        focusRequester = primary,
                        onClick = { onPlayEpisode(resume) },
                    )
                }
                TvActionButton(
                    text = stringResource(
                        if (favorite) string.tv_favorite_remove else string.tv_favorite_add
                    ),
                    icon = if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    focusRequester = secondary,
                    onClick = onFavorite,
                )
            }
        }
        if (title.versions.size > 1) {
            item(key = "versions") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = follows,
                ) {
                    TvRowTitle(stringResource(string.tv_versions), Modifier.padding(start = 48.dp, top = 6.dp))
                    val dubbed = stringResource(string.tv_version_dubbed)
                    val subtitled = stringResource(string.tv_version_subtitled)
                    val cinema = stringResource(string.tv_version_cinema)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 6.dp),
                        modifier = Modifier.focusGroup()
                    ) {
                        items(title.versions, key = { it.id }) { version ->
                            val current = series && version.streamId == copy.streamId
                            TvCopyRow(
                                cover = version.cover,
                                text = listOfNotNull(
                                    stringResource(string.tv_copy_current).takeIf { current },
                                    versionLabel(version, dubbed, subtitled, cinema),
                                ).joinToString(" · "),
                                source = copySource(version, listNames),
                                playing = current,
                                onClick = { if (series) onCopy(version) else onPlay(version) },
                                modifier = Modifier.width(320.dp),
                            )
                        }
                    }
                }
            }
        }
        if (series && episodes.isEmpty()) {
            item(key = "waiting") {
                Text(
                    text = stringResource(
                        if (detailsLoaded) string.tv_episodes_empty else string.tv_episodes_loading
                    ),
                    color = TvColors.TextSecondary,
                    fontSize = 16.sp,
                    fontFamily = TvFonts.Body,
                    modifier = Modifier.padding(start = 48.dp).then(follows),
                )
            }
            if (!detailsLoaded) {
                item(key = "ghosts") {
                    val pulse = rememberTvPulse()
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(start = 48.dp).then(follows),
                    ) {
                        repeat(2) {
                            TvGhost(Modifier.fillMaxWidth(0.72f).height(106.dp), pulse)
                        }
                    }
                }
            }
        }
        if (series && episodes.isNotEmpty()) {
            item(key = "seasons") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(horizontal = 48.dp, vertical = 4.dp),
                    modifier = Modifier.focusGroup()
                ) {
                    items(seasons, key = { it }) { number ->
                        TvActionButton(
                            text = stringResource(string.tv_season, number),
                            icon = Icons.Rounded.PlayArrow,
                            selected = number == season,
                            onClick = { chosenSeason = number },
                        )
                    }
                }
            }
            val shown = episodes.filter { it.season == season }
            val illustrated = shown.any { it.image != null }
            items(shown, key = { "episode-${it.id}" }) { episode ->
                TvEpisodeRow(
                    episode = episode,
                    illustrated = illustrated,
                    onClick = { onPlayEpisode(episode) },
                    onFocusChange = { focused ->
                        if (focused) {
                            focusedEpisode = episode
                        } else if (focusedEpisode?.id == episode.id) {
                            focusedEpisode = null
                        }
                    },
                    modifier = Modifier.padding(start = 48.dp),
                )
            }
        }
    } }
}

@Composable
private fun TvDetailsPoster(cover: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(TvColors.Surface),
    ) {
        Icon(Icons.Rounded.Movie, null, tint = TvColors.TextMuted)
        AsyncImage(
            model = remember(cover) {
                ImageRequest.Builder(context)
                    .data(cover)
                    // The card's own picture is there from the first frame of the way.
                    .placeholderMemoryCacheKey(cover)
                    .crossfade(false)
                    .build()
            },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

internal fun copySource(item: TvItem, listNames: Map<String, String>): String = listOfNotNull(
    listNames[item.playlistUrl],
    item.category.trim().ifBlank { null },
    item.rawTitle.trim(),
).joinToString(" · ")

@Composable
private fun TvEpisodeRow(
    episode: ContentEpisode,
    illustrated: Boolean,
    onClick: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val number = stringResource(string.tv_episode, episode.number)
    val duration = episode.minutes?.let { stringResource(string.tv_minutes, it) }
    TvPlainFocus(
        onClick = onClick,
        label = listOfNotNull(number, episode.title.ifBlank { null }, duration, episode.plot)
            .joinToString(". "),
        onFocusChange = {
            focused = it
            onFocusChange(it)
        },
        shape = RoundedCornerShape(12.dp),
        background = if (focused) TvColors.Focus else TvColors.Surface.copy(alpha = 0.42f),
        modifier = modifier.fillMaxWidth(0.72f),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(if (illustrated) 8.dp else 14.dp),
        ) {
            if (illustrated) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(160.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(8.dp))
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
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (episode.title.isBlank()) number else "${episode.number}. ${episode.title}",
                        color = if (focused) TvColors.OnFocus else TvColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = TvFonts.Body,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    duration?.let {
                        TvMeta(it, if (focused) TvColors.OnFocus else TvColors.TextSecondary)
                    }
                }
                episode.plot?.let {
                    Text(
                        text = it,
                        color = if (focused) TvColors.OnFocus else TvColors.TextSecondary,
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        fontFamily = TvFonts.Body,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun TvLoginScreen(
    status: TvLoginStatus,
    sync: TvSync?,
    onSubmit: (String, String, String) -> Unit,
) {
    var server by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    // Not saveable on purpose: a password must not be written to the saved instance state.
    var password by remember { mutableStateOf("") }
    val requester = remember { FocusRequester() }
    val busy = status == TvLoginStatus.CHECKING || status == TvLoginStatus.IMPORTING
    RequestInitialFocus(ready = true, target = requester)
    Row(
        horizontalArrangement = Arrangement.spacedBy(56.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 64.dp, vertical = 32.dp)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(0.85f)
        ) {
            Text(
                text = stringResource(string.tv_login_title),
                color = TvColors.TextPrimary,
                fontSize = 40.sp,
                lineHeight = 44.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = TvFonts.Body,
            )
            Text(
                text = stringResource(string.tv_login_subtitle),
                color = TvColors.TextSecondary,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                fontFamily = TvFonts.Body,
            )
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .weight(1f)
                .focusGroup()
        ) {
            TvInput(
                value = server,
                onValueChange = {
                    server = it
                    // A pasted link fills in the rest by itself.
                    credentialIn(it, "username")?.let { found -> username = found }
                    credentialIn(it, "password")?.let { found -> password = found }
                },
                label = stringResource(string.tv_login_server),
                focusRequester = requester,
            )
            TvInput(
                value = username,
                onValueChange = { username = it },
                label = stringResource(string.tv_login_username),
            )
            TvInput(
                value = password,
                onValueChange = { password = it },
                label = stringResource(string.tv_login_password),
                secret = true,
                imeAction = ImeAction.Done,
                onDone = { onSubmit(server, username, password) },
            )
            TvActionButton(
                text = stringResource(string.tv_login_submit),
                icon = Icons.AutoMirrored.Rounded.Login,
                enabled = !busy,
                focusableWhenDisabled = true,
                onClick = { onSubmit(server, username, password) },
            )
            val message = when (status) {
                TvLoginStatus.IDLE -> null
                TvLoginStatus.CHECKING -> string.tv_login_checking
                TvLoginStatus.IMPORTING -> string.tv_login_importing
                TvLoginStatus.INCOMPLETE -> string.tv_login_incomplete
                TvLoginStatus.REJECTED -> string.tv_login_rejected
                TvLoginStatus.UNREACHABLE -> string.tv_login_unreachable
                TvLoginStatus.FAILED -> string.tv_login_failed
            }
            if (busy) {
                TvSyncStatus(sync ?: TvSync(TvSyncStage.CONNECTING, null), compact = true)
            }
            Box(Modifier.heightIn(min = 44.dp)) {
                message?.let {
                    Text(
                        text = stringResource(it),
                        color = if (busy) TvColors.Accent else TvColors.Danger,
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                        fontFamily = TvFonts.Body,
                    )
                }
            }
        }
    }
}

@Composable
fun TvSettingsScreen(
    state: TvLibraryState,
    takeFocus: Boolean,
    onRefresh: () -> Unit,
    onToggleWeather: () -> Unit,
    onAddList: () -> Unit,
    onRemoveLists: () -> Unit,
    onExtensions: () -> Unit,
    onTmdbKey: (String) -> Unit,
    onToggleUpdate: () -> Unit,
    onCheckApp: () -> Unit,
) {
    var tmdbKey by remember { mutableStateOf("") }
    val requester = remember { FocusRequester() }
    var confirming by remember { mutableStateOf(false) }
    RequestInitialFocus(takeFocus, requester)
    LaunchedEffect(confirming) {
        if (confirming) {
            delay(5_000)
            confirming = false
        }
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 48.dp, vertical = 12.dp)
            .focusGroup()
    ) {
        TvActionButton(
            text = stringResource(
                if (state.refreshing) string.tv_settings_refreshing else string.tv_settings_refresh
            ),
            icon = Icons.Rounded.Refresh,
            focusRequester = requester,
            onClick = onRefresh,
        )
        // Once there is a home, the same progress is already under the menu.
        state.sync?.takeIf { !state.homeReady }?.let { TvSyncStatus(it, compact = true) }
        TvActionButton(
            text = stringResource(
                if (state.updateOnOpen) string.tv_settings_update_on else string.tv_settings_update_off
            ),
            icon = Icons.Rounded.Refresh,
            onClick = onToggleUpdate,
        )
        TvActionButton(
            text = if (state.weatherFixed) {
                stringResource(string.tv_settings_weather_fixed, DiscoverRepository.FALLBACK_CITY)
            } else {
                stringResource(string.tv_settings_weather_auto)
            },
            icon = Icons.Rounded.LocationOn,
            onClick = onToggleWeather,
        )
        TvActionButton(
            text = stringResource(string.tv_settings_app, BuildConfig.VERSION_NAME),
            icon = Icons.Rounded.Refresh,
            onClick = onCheckApp,
        )
        TvActionButton(
            text = stringResource(string.tv_settings_add),
            icon = Icons.Rounded.Add,
            onClick = onAddList,
        )
        TvActionButton(
            text = stringResource(
                if (confirming) string.tv_settings_remove_confirm else string.tv_settings_remove
            ),
            icon = Icons.Rounded.Delete,
            onClick = {
                if (confirming) onRemoveLists()
                confirming = !confirming
            },
        )
        TvActionButton(
            text = stringResource(string.tv_settings_extensions),
            icon = Icons.Rounded.Extension,
            onClick = onExtensions,
        )
        TvInput(
            value = tmdbKey,
            onValueChange = { tmdbKey = it },
            label = stringResource(
                if (state.tmdbEnabled) string.tv_settings_tmdb_saved else string.tv_settings_tmdb
            ),
            secret = true,
            imeAction = ImeAction.Done,
            onDone = {
                if (tmdbKey.isNotBlank()) onTmdbKey(tmdbKey)
                tmdbKey = ""
            },
            modifier = Modifier.widthIn(max = 560.dp),
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(top = 12.dp),
        ) {
            TvMeta(stringResource(string.tv_settings_credits), TvColors.TextMuted)
            if (state.tmdbEnabled) {
                TvMeta(stringResource(string.tv_settings_credits_tmdb), TvColors.TextMuted)
            }
            TvMeta("TV de Deymisson ${BuildConfig.VERSION_NAME} · oxyroid/M3UAndroid (GPL-3.0)", TvColors.TextMuted)
        }
    }
}
