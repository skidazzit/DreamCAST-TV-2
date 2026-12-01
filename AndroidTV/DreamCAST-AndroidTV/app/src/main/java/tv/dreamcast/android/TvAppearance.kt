package tv.dreamcast.android

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.appearanceDataStore by preferencesDataStore("appearance")
private fun stops(first: Long, middle: Long, last: Long) = listOf(Color(first), Color(middle), Color(last))

internal enum class TvAccent(val label: Int, val color: Color, val dark: List<Color>, val light: List<Color>) {
    Dreamcast(R.string.appearance_dreamcast, Color(.12f, .53f, 1f),
        stops(0xFF0D1A36, 0xFF12335C, 0xFF050F29), stops(0xFFEDF7FF, 0xFFC9E0FA, 0xFFB3CFF0)),
    LightBlue(R.string.appearance_light_blue, Color(.30f, .72f, .98f),
        stops(0xFF143047, 0xFF1F577D, 0xFF0D1F33), stops(0xFFEBFAFF, 0xFFB8E8FF, 0xFFA6D6F5)),
    Ocean(R.string.appearance_ocean, Color(0f, .76f, .86f),
        stops(0xFF08262E, 0xFF054D57, 0xFF031C24), stops(0xFFE3FCFA, 0xFFADE6E8, 0xFF96D4DE)),
    Violet(R.string.appearance_violet, Color(.66f, .43f, 1f),
        stops(0xFF26143D, 0xFF3D1F61, 0xFF1A0A2E), stops(0xFFF7F0FF, 0xFFDBC9FA, 0xFFC7BAED)),
    Emerald(R.string.appearance_emerald, Color(.13f, .79f, .53f),
        stops(0xFF0A291C, 0xFF0F4A30, 0xFF081C14), stops(0xFFE8FCF5, 0xFFB8EBD4, 0xFFA6D9C2)),
    Sunset(R.string.appearance_sunset, Color(1f, .58f, .25f),
        stops(0xFF3D1F12, 0xFF662E1A, 0xFF2E140D), stops(0xFFFFF5E6, 0xFFFFD9BF, 0xFFF5C7AD)),
    Ruby(R.string.appearance_ruby, Color(.99f, .34f, .44f),
        stops(0xFF380F1A, 0xFF5C1426, 0xFF290A14), stops(0xFFFFF0F2, 0xFFF7CCD6, 0xFFEDBAC9)),
    Grey(R.string.appearance_grey, Color(.68f, .71f, .76f),
        stops(0xFF292E38, 0xFF3D424F, 0xFF1C1F29), stops(0xFFF5F7FA, 0xFFD9DEE3, 0xFFBFC7D1)),
    Charcoal(R.string.appearance_charcoal, Color(.43f, .46f, .51f),
        stops(0xFF0D0F14, 0xFF1A1C24, 0xFF080A0D), stops(0xFFEBEDF0, 0xFFC4C9D1, 0xFFA6ADB8)),
    White(R.string.appearance_white, Color(.86f, .89f, .94f),
        stops(0xFF29303D, 0xFF424D5C, 0xFF1A212B), stops(0xFFF0F5FC, 0xFFDBE6F2, 0xFFC7D6E8));

    val selectionColor: Color
        get() = if (this == White) Color(.24f, .33f, .45f) else color
}

internal enum class TvDisplayMode(val label: Int) {
    System(R.string.appearance_system),
    Dark(R.string.appearance_dark),
    Light(R.string.appearance_light)
}

internal data class TvAppearance(
    val accent: TvAccent = TvAccent.Dreamcast,
    val displayMode: TvDisplayMode = TvDisplayMode.System,
    val glass: Boolean = true,
    val transparency: Float = 0.35f
)

internal class AppearancePreferences(private val context: Context) {
    private val accentKey = stringPreferencesKey("accent")
    private val displayModeKey = stringPreferencesKey("display_mode")
    private val glassKey = booleanPreferencesKey("glass")
    private val transparencyKey = floatPreferencesKey("transparency")

    val appearance = context.appearanceDataStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }.map { preferences ->
        TvAppearance(
            accent = TvAccent.entries.firstOrNull { it.name == preferences[accentKey] } ?: TvAccent.Dreamcast,
            displayMode = TvDisplayMode.entries.firstOrNull { it.name == preferences[displayModeKey] } ?: TvDisplayMode.System,
            glass = preferences[glassKey] ?: true,
            transparency = preferences[transparencyKey]?.takeIf(Float::isFinite)?.coerceIn(0f, .85f) ?: .35f
        )
    }

    suspend fun setAccent(accent: TvAccent) {
        context.appearanceDataStore.edit { it[accentKey] = accent.name }
    }

    suspend fun setDisplayMode(mode: TvDisplayMode) {
        context.appearanceDataStore.edit { it[displayModeKey] = mode.name }
    }

    suspend fun setGlass(enabled: Boolean) {
        context.appearanceDataStore.edit { it[glassKey] = enabled }
    }

    suspend fun setTransparency(value: Float) {
        context.appearanceDataStore.edit { it[transparencyKey] = value.coerceIn(0f, .85f) }
    }
}

internal class TvPalette(val appearance: TvAppearance, val lightWallpaper: Boolean) {
    private val dark = appearance.accent.dark
    val accent = appearance.accent.selectionColor
    val midnight = dark[2]
    val panel = dark[1].copy(alpha = (1f - appearance.transparency * .30f).coerceAtLeast(.72f))
    val raised = dark[0].copy(alpha = .94f)
    val outline = accent.copy(alpha = .34f)
    val selectedFill = lerp(dark[1], accent, .22f)
    val focusedFill = lerp(dark[0], accent, .18f)
    val selectedOutline = accent.copy(alpha = .55f)
    val focusedOutline = lerp(accent, Color.White, .25f)
    val selection = Brush.linearGradient(listOf(dark[1], dark[0]))
    private val glassOpacity = (.96f - appearance.transparency * .75f)
        .coerceAtLeast(if (lightWallpaper) .79f else .28f)
    val surface = Brush.linearGradient(listOf(dark[1].copy(alpha = glassOpacity), dark[0].copy(alpha = glassOpacity)))
}

internal val LocalTvPalette = staticCompositionLocalOf { TvPalette(TvAppearance(), false) }
internal val TextWhite = Color.White
internal val TextGrey = Color.White.copy(alpha = .76f)

@Composable
internal fun DreamcastTvTheme(appearance: TvAppearance, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val light = appearance.displayMode == TvDisplayMode.Light ||
        (appearance.displayMode == TvDisplayMode.System && !systemDark)
    val palette = remember(appearance, light) { TvPalette(appearance, light) }
    val colors = remember(palette) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            surface = palette.midnight,
            surfaceContainer = appearance.accent.dark[0],
            onSurface = TextWhite,
            onSurfaceVariant = TextGrey,
            outline = palette.outline
        )
    }
    CompositionLocalProvider(LocalTvPalette provides palette) {
        MaterialTheme(colorScheme = colors) {
            CompositionLocalProvider(LocalContentColor provides TextWhite, content = content)
        }
    }
}

internal fun Modifier.tvSurface(palette: TvPalette, shape: Shape): Modifier {
    val opacity = if (palette.appearance.glass) .16f else 0f
    val gloss = Brush.verticalGradient(listOf(Color.White.copy(alpha = opacity), Color.Transparent))
    return background(palette.surface, shape).background(gloss, shape)
        .border(BorderStroke(1.dp, palette.outline), shape)
}

internal fun Modifier.tvWallpaper(palette: TvPalette, ambient: Boolean = true) = drawWithCache {
    val accent = palette.appearance.accent.color
    val light = palette.lightWallpaper
    val diagonal = Brush.linearGradient(
        if (light) palette.appearance.accent.light else palette.appearance.accent.dark,
        start = Offset.Zero,
        end = Offset(size.width, size.height)
    )
    val topGlow = Brush.radialGradient(
        .05f to accent.copy(alpha = if (light) .10f else .22f), 1f to Color.Transparent,
        center = Offset(size.width, 0f), radius = (size.width * .3125f).coerceAtLeast(1f)
    )
    val bottomGlow = Brush.radialGradient(
        .07f to accent.copy(alpha = if (light) .05f else .09f), 1f to Color.Transparent,
        center = Offset(0f, size.height), radius = (size.width * .2344f).coerceAtLeast(1f)
    )
    val glowCenter = Offset(size.width * .765625f, size.width * .11979f)
    val roomGlow = Brush.radialGradient(
        0f to accent.copy(alpha = .50f),
        .25f to accent.copy(alpha = .485f),
        .45f to accent.copy(alpha = .40f),
        .62f to accent.copy(alpha = .25f),
        .80f to accent.copy(alpha = .10f),
        .92f to accent.copy(alpha = .025f),
        1f to Color.Transparent,
        center = glowCenter, radius = (size.width * .515625f).coerceAtLeast(1f)
    )
    val headerGlow = Brush.verticalGradient(
        0f to palette.accent.copy(alpha = .24f),
        .30f to palette.accent.copy(alpha = .10f),
        .62f to Color.Transparent,
        endY = size.height
    )
    val shade = Brush.verticalGradient(
        0f to palette.midnight.copy(alpha = .15f),
        .52f to palette.midnight.copy(alpha = .70f),
        .78f to palette.midnight,
        1f to palette.midnight,
        endY = size.height
    )
    val w = size.width
    val h = size.height
    val topStreak = Path().apply {
        moveTo(w * .84f, 0f)
        lineTo(w * .98f, 0f)
        lineTo(w * .89f, h * .17f)
    }
    val bottomStreaks = Path().apply {
        moveTo(0f, h * .83f)
        cubicTo(w * .16f, h * .69f, w * .24f, h * .86f, w * .43f, h)
        moveTo(w * .69f, h)
        cubicTo(w * .78f, h * .88f, w * .91f, h * .97f, w, h * .84f)
    }
    val topStroke = Brush.linearGradient(
        listOf(Color.Transparent, palette.accent.copy(alpha = .80f), Color.Transparent),
        start = Offset(w * .84f, 0f), end = Offset(w * .98f, h * .17f)
    )
    val bottomStroke = Brush.horizontalGradient(listOf(
        palette.accent.copy(alpha = .12f),
        palette.accent.copy(alpha = .75f),
        palette.accent.copy(alpha = .35f)
    ))
    onDrawBehind {
        drawRect(diagonal)
        drawRect(topGlow)
        drawRect(bottomGlow)
        if (ambient) {
            scale(1f, .8384f, glowCenter) {
                drawRect(roomGlow, topLeft = Offset(0f, -size.height), size = Size(size.width, size.height * 3))
            }
            drawRect(headerGlow)
            if (!light) drawRect(shade)
            drawPath(topStreak, topStroke, style = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round))
            drawPath(bottomStreaks, bottomStroke, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
internal fun TvActionButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp),
    label: @Composable () -> Unit
) {
    TvNavigationItem(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 40.dp),
        restingFill = LocalTvPalette.current.raised,
        padding = contentPadding,
        arrangement = Arrangement.Center
    ) { label() }
}

@Composable
internal fun AppearanceSettings(
    appearance: TvAppearance,
    onAccent: (TvAccent) -> Unit,
    onDisplayMode: (TvDisplayMode) -> Unit,
    onGlass: (Boolean) -> Unit,
    onTransparency: (Float) -> Unit
) {
    Text(stringResource(R.string.appearance_display_mode), color = TextWhite)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (mode in TvDisplayMode.entries) {
            TvFilterChip(
                selected = appearance.displayMode == mode,
                onClick = { onDisplayMode(mode) },
                label = { Text(stringResource(mode.label), maxLines = 1) },
                modifier = Modifier.weight(1f)
            )
        }
    }
    var accentMenuOpen by remember { mutableStateOf(false) }
    var accentMenuWidth by remember { mutableStateOf(0) }
    val accentFocus = remember { FocusRequester() }
    Box {
        TvActionButton(
            onClick = { accentMenuOpen = true },
            modifier = Modifier.fillMaxWidth().onSizeChanged { accentMenuWidth = it.width },
            contentPadding = PaddingValues(horizontal = 12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.appearance_accent), Modifier.weight(1f))
                Box(Modifier.size(12.dp).background(appearance.accent.color, CircleShape))
                Text(stringResource(appearance.accent.label), maxLines = 1)
                Icon(Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
        DropdownMenu(
            expanded = accentMenuOpen,
            onDismissRequest = { accentMenuOpen = false },
            modifier = Modifier.width(with(LocalDensity.current) { accentMenuWidth.toDp() })
        ) {
            for (choice in TvAccent.entries) {
                val selected = choice == appearance.accent
                DropdownMenuItem(
                    text = { Text(stringResource(choice.label)) },
                    leadingIcon = { Box(Modifier.size(14.dp).background(choice.color, CircleShape)) },
                    trailingIcon = { if (selected) Icon(Icons.Default.Check, contentDescription = null) },
                    modifier = (if (selected) Modifier.focusRequester(accentFocus) else Modifier).tvControlFocus(),
                    onClick = {
                        accentMenuOpen = false
                        onAccent(choice)
                    }
                )
                if (selected) LaunchedEffect(Unit) { accentFocus.requestFocus() }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.appearance_glass), Modifier.weight(1f), color = TextWhite)
        Switch(checked = appearance.glass, onCheckedChange = onGlass, modifier = Modifier.tvControlFocus())
    }
    var transparency by remember(appearance.transparency) { mutableFloatStateOf(appearance.transparency) }
    Row(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.appearance_transparency), Modifier.weight(1f), color = TextWhite)
        Text(
            stringResource(R.string.appearance_transparency_percent, (transparency * 100).roundToInt()),
            color = TextGrey, maxLines = 1
        )
    }
    Slider(
        modifier = Modifier.tvControlFocus(),
        value = transparency,
        onValueChange = { transparency = it },
        onValueChangeFinished = { onTransparency(transparency) },
        valueRange = 0f..0.85f,
        steps = 16
    )
}
