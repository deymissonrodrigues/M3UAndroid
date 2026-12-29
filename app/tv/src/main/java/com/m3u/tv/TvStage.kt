package com.m3u.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import kotlin.math.roundToInt

/** Where the picture has to be. Whichever screen is showing keeps the place for it. */
internal class TvStage {
    var bounds by mutableStateOf<Rect?>(null)
}

/** Keeps the place where the picture goes, without drawing anything. */
internal fun Modifier.tvStage(stage: TvStage): Modifier = onGloballyPositioned {
    stage.bounds = Rect(it.positionInRoot(), it.size.toSize())
}

/**
 * The only video surface of the app. Going from the small picture to the whole screen just moves
 * it: with a surface for each screen the decoder had to start over in the middle of the channel,
 * which on a Fire TV leaves the screen black.
 *
 * Beside the list it goes [above] the screen, which is opaque. On the whole screen it stays below
 * the controls. It also waits below while a stopped player winds down, because taking the surface
 * away from it would hold up the remote.
 */
@Composable
internal fun TvStagePicture(stage: TvStage, player: Player?, above: Boolean, waiting: Boolean) {
    if (player == null) return
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .zIndex(if (above) 1f else 0f)
            .layout { measurable, constraints ->
                val place = stage.bounds
                    ?: Rect(0f, 0f, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                val picture = measurable.measure(
                    Constraints.fixed(
                        place.width.roundToInt().coerceAtLeast(1),
                        place.height.roundToInt().coerceAtLeast(1),
                    )
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    picture.place(place.left.roundToInt(), place.top.roundToInt())
                }
            },
    ) {
        key(player) {
            PlayerSurface(
                player = player,
                surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (above && waiting) TvBar(null, Modifier.width(120.dp), height = 4.dp)
    }
}
