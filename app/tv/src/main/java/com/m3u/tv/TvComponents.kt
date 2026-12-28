package com.m3u.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Tv
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.onClick as semanticsOnClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.m3u.core.foundation.util.basic.title
import com.m3u.data.database.model.Channel
import com.m3u.data.database.model.Playlist
import com.m3u.data.database.model.isSeries
import com.m3u.data.database.model.isVod
import com.m3u.i18n.R.plurals
import com.m3u.i18n.R.string
import java.util.Locale

@Composable
fun FocusFrame(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    selectionState: Boolean? = null,
    enabled: Boolean = true,
    focusableWhenDisabled: Boolean = false,
    shape: RoundedCornerShape = RoundedCornerShape(8.dp),
    focusRequester: FocusRequester? = null,
    focusedScale: Float = 1.08f,
    focusedBorderWidth: Dp = 4.dp,
    focusedBorderColor: Color = Color.White,
    semanticRole: Role? = Role.Button,
    semanticsLabel: String? = null,
    semanticsError: String? = null,
    toggleState: ToggleableState? = null,
    onFocus: () -> Unit = {},
    onKey: (KeyEvent) -> Boolean = { false },
    content: @Composable BoxScope.(focused: Boolean) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    // Read only while drawing, so growing never composes the content again.
    val scale = animateFloatAsState(
        targetValue = if (focused && enabled) focusedScale else 1f,
        animationSpec = FocusSpring,
        label = "tv-focus-scale"
    )
    Box(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .tvFocusShadow(focused && enabled, shape)
            .clip(shape)
            .background(
                when {
                    focused && enabled -> TvColors.Focus
                    selected && enabled -> TvColors.Focus.copy(alpha = 0.72f)
                    else -> TvColors.Surface.copy(alpha = 0.86f)
                }
            )
            .border(
                BorderStroke(
                    width = if (focused) focusedBorderWidth else 1.dp,
                    color = when {
                        focused -> focusedBorderColor
                        selected -> TvColors.Focus
                        else -> Color.White.copy(alpha = 0.08f)
                    }
                ),
                shape = shape
            )
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus() else pressed = false
            }
            .then(
                if (enabled) {
                    Modifier
                        .onPreviewKeyEvent { event ->
                            when {
                                onKey(event) -> true
                                // The release that opened this screen must not click it as well.
                                event.key.isDpadConfirmKey() -> {
                                    if (event.type == KeyEventType.KeyDown) {
                                        if (event.nativeKeyEvent.repeatCount == 0) pressed = true
                                    } else if (event.type == KeyEventType.KeyUp && pressed) {
                                        pressed = false
                                        onClick()
                                    }
                                    true
                                }
                                else -> false
                            }
                        }
                        .clickable(
                            role = null,
                            onClick = onClick,
                        )
                        .focusable()
                } else if (focusableWhenDisabled) {
                    Modifier.focusable()
                } else {
                    Modifier
                }
            )
            .then(
                if (semanticRole != null && semanticsLabel != null) {
                    Modifier.clearAndSetSemantics {
                        contentDescription = semanticsLabel
                        selectionState?.let { isSelected ->
                            this.selected = isSelected
                        }
                        toggleState?.let { state ->
                            toggleableState = state
                        }
                        semanticsError?.let { message ->
                            error(message)
                        }
                        role = semanticRole
                        if (enabled) {
                            semanticsOnClick {
                                onClick()
                                true
                            }
                        } else {
                            disabled()
                        }
                    }
                } else if (semanticRole != null) {
                    Modifier.semantics(mergeDescendants = true) {
                        selectionState?.let { isSelected ->
                            this.selected = isSelected
                        }
                        toggleState?.let { state ->
                            toggleableState = state
                        }
                        semanticsError?.let { message ->
                            error(message)
                        }
                        role = semanticRole
                        if (!enabled) {
                            disabled()
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        content(focused)
    }
}

@Composable
fun TvIconActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null
) {
    FocusFrame(
        onClick = onClick,
        shape = RoundedCornerShape(28.dp),
        focusRequester = focusRequester,
        semanticsLabel = contentDescription,
        modifier = modifier.size(56.dp)
    ) { focused ->
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (focused) TvColors.OnFocus else TvColors.TextPrimary,
            modifier = Modifier
                .align(Alignment.Center)
                .size(28.dp)
        )
    }
}

@Composable
fun TvActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    focusableWhenDisabled: Boolean = false,
    focusRequester: FocusRequester? = null,
    showTextWhenUnfocused: Boolean = true,
    selected: Boolean? = null,
    checked: Boolean? = null,
    semanticRole: Role = Role.Button,
    semanticsLabel: String? = null,
    semanticsError: String? = null,
    supportingText: String? = null,
) {
    FocusFrame(
        onClick = onClick,
        selected = selected == true || checked == true,
        selectionState = selected.takeIf { checked == null },
        enabled = enabled,
        focusableWhenDisabled = focusableWhenDisabled,
        shape = RoundedCornerShape(24.dp),
        focusRequester = focusRequester,
        focusedScale = 1.04f,
        semanticRole = semanticRole,
        semanticsLabel = semanticsLabel ?: listOfNotNull(text, supportingText)
            .joinToString(separator = ". "),
        semanticsError = semanticsError,
        toggleState = checked?.let { isChecked ->
            if (isChecked) ToggleableState.On else ToggleableState.Off
        },
        modifier = modifier.heightIn(min = 48.dp),
    ) { focused ->
        val showText = focused || showTextWhenUnfocused
        val active = focused || selected == true || checked == true
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(
                    horizontal = if (showText) 16.dp else 12.dp,
                    vertical = 8.dp,
                )
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    !enabled -> TvColors.TextMuted
                    active -> TvColors.OnFocus
                    else -> TvColors.TextPrimary
                },
                modifier = Modifier.size(24.dp)
            )
            if (showText) {
                val primaryColor = when {
                    !enabled -> TvColors.TextMuted
                    active -> TvColors.OnFocus
                    else -> TvColors.TextPrimary
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = text,
                        color = primaryColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = TvFonts.Body,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                    supportingText?.let { supportingLabel ->
                        Text(
                            text = supportingLabel,
                            color = when {
                                !enabled -> TvColors.TextMuted
                                active -> TvColors.OnFocus.copy(alpha = 0.78f)
                                else -> TvColors.TextSecondary
                            },
                            fontSize = 12.sp,
                            fontFamily = TvFonts.Body,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SectionTitle(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
    ) {
        Text(
            text = title,
            color = TvColors.TextPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = TvFonts.Body,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            color = TvColors.TextSecondary,
            fontSize = 14.sp,
            fontFamily = TvFonts.Body,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MetricTile(
    title: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    FocusFrame(
        onClick = {},
        enabled = false,
        semanticRole = null,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TvColors.Focus,
                modifier = Modifier.size(32.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = value,
                    color = TvColors.TextPrimary,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = TvFonts.Accent,
                    maxLines = 1
                )
                Text(
                    text = title,
                    color = TvColors.TextSecondary,
                    fontSize = 13.sp,
                    fontFamily = TvFonts.Body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun PosterArt(
    model: String?,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.background(TvColors.SurfaceRaised)
    ) {
        AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        if (model.isNullOrBlank()) {
            Icon(
                imageVector = Icons.Rounded.Tv,
                contentDescription = null,
                tint = TvColors.TextMuted,
                modifier = Modifier.size(40.dp)
            )
        }
    }
}

@Composable
fun InfoPill(
    text: String,
    modifier: Modifier = Modifier,
    minHeight: Dp = 40.dp
) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            color = TvColors.TextSecondary,
            fontSize = 13.sp,
            fontFamily = TvFonts.Body,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun Key.isDpadConfirmKey(): Boolean = this == Key.DirectionCenter ||
    this == Key.Enter ||
    this == Key.NumPadEnter
