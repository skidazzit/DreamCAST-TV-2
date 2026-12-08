package tv.dreamcast.android

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal fun Modifier.tvHighlightOutline(palette: TvPalette, shape: Shape, focused: Boolean): Modifier =
    if (focused) {
        border(4.dp, palette.focusedOutline.copy(alpha = .13f), shape)
            .border(1.25.dp, palette.focusedOutline, shape)
    } else {
        border(1.dp, palette.selectedOutline, shape)
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvNavigationItem(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(9.dp),
    restingFill: Color = Color.Transparent,
    role: Role = Role.Button,
    padding: PaddingValues = PaddingValues(horizontal = 10.dp),
    arrangement: Arrangement.Horizontal = Arrangement.spacedBy(8.dp),
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    content: @Composable RowScope.(highlighted: Boolean) -> Unit
) {
    val palette = LocalTvPalette.current
    var focused by remember { mutableStateOf(false) }
    val highlighted = enabled && focused
    val fill = when {
        highlighted -> palette.focusedFill
        selected == true -> palette.selectedFill
        else -> restingFill
    }
    val interaction = if (onLongClick != null) {
        Modifier.semantics { selected?.let { this.selected = it } }
            .combinedClickable(
                enabled = enabled,
                role = role,
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = onLongClickLabel
            )
    } else if (selected == null) {
        Modifier.clickable(enabled = enabled, role = role, onClick = onClick)
    } else {
        Modifier.selectable(selected = selected, enabled = enabled, role = role, onClick = onClick)
    }
    val contentColor = if (enabled) TextWhite else TextWhite.copy(alpha = .40f)
    Row(
        modifier.clip(shape).background(fill)
            .then(if (highlighted || selected == true) Modifier.tvHighlightOutline(palette, shape, highlighted) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .then(interaction)
            .padding(padding),
        horizontalArrangement = arrangement,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content(highlighted || selected == true)
        }
    }
}

@Composable
internal fun TvFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    TvNavigationItem(
        onClick = onClick,
        modifier = modifier.heightIn(min = 36.dp),
        selected = selected,
        enabled = enabled,
        restingFill = LocalTvPalette.current.raised,
        role = Role.RadioButton
    ) { label() }
}

@Composable
internal fun Modifier.tvControlFocus(shape: Shape = RoundedCornerShape(8.dp)): Modifier {
    val palette = LocalTvPalette.current
    var focused by remember { mutableStateOf(false) }
    return onFocusChanged { focused = it.hasFocus }
        .then(if (focused) Modifier.tvHighlightOutline(palette, shape, focused = true) else Modifier)
}
