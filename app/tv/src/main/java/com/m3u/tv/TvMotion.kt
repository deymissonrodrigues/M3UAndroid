package com.m3u.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp

// Everything here only scales, moves or fades a layer that is already drawn. Nothing may lay out,
// compose or blur again on every frame: a modest TV has to keep up with it.

internal const val FOCUS_SCALE = 1.08f

/** Settles in about 150 ms with barely any bounce. */
internal val FocusSpring = spring(
    dampingRatio = 0.8f,
    stiffness = 1_400f,
    visibilityThreshold = 0.001f,
)

private const val SHADOW_RINGS = 5

/** A soft shadow made of a few plain shapes, drawn once when the focus arrives. */
internal fun Modifier.tvFocusShadow(visible: Boolean, shape: RoundedCornerShape): Modifier =
    drawBehind {
        if (!visible) return@drawBehind
        val corner = shape.topStart.toPx(size, this)
        val step = 2.dp.toPx()
        repeat(SHADOW_RINGS) { ring ->
            val spread = (ring + 1) * step
            drawRoundRect(
                color = Color.Black,
                alpha = 0.12f,
                topLeft = Offset(-spread, step - spread),
                size = Size(size.width + 2 * spread, size.height + 2 * spread),
                cornerRadius = CornerRadius(corner + spread),
            )
        }
    }

/** Where the poster that was just opened stood, so the next screen can bring it from there. */
internal object TvPosterFlight {
    private var key: String? = null
    private var from: Rect? = null

    fun leave(key: String, from: Rect) {
        this.key = key
        this.from = from
    }

    /** Only the title that left can land, and only once. */
    fun land(key: String): Rect? {
        val found = from.takeIf { this.key == key }
        this.key = null
        from = null
        return found
    }
}

/** Shows the content at [from] while [progress] is 0 and in its own place when it gets to 1. */
internal fun Modifier.tvFlyFrom(from: Rect?, progress: () -> Float): Modifier {
    if (from == null) return this
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            val home = coordinates?.positionInRoot() ?: Offset.Zero
            placeable.placeWithLayer(0, 0) {
                val left = 1f - progress()
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = 1f + (from.width / placeable.width - 1f) * left
                scaleY = 1f + (from.height / placeable.height - 1f) * left
                translationX = (from.left - home.x) * left
                translationY = (from.top - home.y) * left
            }
        }
    }
}

/** For something that took a while to arrive. */
@Composable
internal fun Modifier.tvFadeIn(): Modifier {
    val presence = remember { Animatable(0f) }
    LaunchedEffect(presence) { presence.animateTo(1f, tween(220)) }
    return graphicsLayer { alpha = presence.value }
}

/** One slow pulse, shared by every ghost of a screen. */
@Composable
internal fun rememberTvPulse(): State<Float> =
    rememberInfiniteTransition(label = "tv-pulse").animateFloat(
        initialValue = 0.4f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "tv-pulse",
    )

/** Holds the place of something that is still loading. Without a [pulse] it stands still. */
@Composable
internal fun TvGhost(
    modifier: Modifier = Modifier,
    pulse: State<Float>? = null,
    shape: RoundedCornerShape = RoundedCornerShape(12.dp),
) {
    Box(
        modifier
            .graphicsLayer {
                alpha = pulse?.value ?: 0.5f
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .background(TvColors.SurfaceRaised, shape)
    )
}
