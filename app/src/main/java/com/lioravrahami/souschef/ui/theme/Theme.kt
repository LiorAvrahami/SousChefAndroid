package com.lioravrahami.souschef.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/*
 * The look comes from the original SousChef web app: periwinkle on lavender, soft cards with big round
 * corners. Two accents have a fixed meaning everywhere: teal = experiment, amber = a timer is running.
 */

private val LightColors = lightColorScheme(
    primary = Color(0xFF4A47A3),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDDDCFF),
    onPrimaryContainer = Color(0xFF17144F),
    secondary = Color(0xFF5B5D80),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE3E3FA),
    onSecondaryContainer = Color(0xFF1B1C36),
    tertiary = Color(0xFF00695E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC5F1E7),
    onTertiaryContainer = Color(0xFF00201B),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD5),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF5F4FF),
    onBackground = Color(0xFF1A1A2B),
    surface = Color(0xFFF5F4FF),
    onSurface = Color(0xFF1A1A2B),
    surfaceVariant = Color(0xFFE6E5F8),
    onSurfaceVariant = Color(0xFF47475F),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFECEBFC),
    surfaceContainerHigh = Color(0xFFE6E5F8),
    surfaceContainerHighest = Color(0xFFDFDEF3),
    outline = Color(0xFF77768F),
    outlineVariant = Color(0xFFC7C6DC),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFC1BFFF),
    onPrimary = Color(0xFF232069),
    primaryContainer = Color(0xFF3A3783),
    onPrimaryContainer = Color(0xFFE2E0FF),
    secondary = Color(0xFFC5C5E8),
    onSecondary = Color(0xFF2D2E4C),
    secondaryContainer = Color(0xFF343554),
    onSecondaryContainer = Color(0xFFE3E3FA),
    tertiary = Color(0xFF7FD8C9),
    onTertiary = Color(0xFF00382F),
    tertiaryContainer = Color(0xFF0B4A41),
    onTertiaryContainer = Color(0xFFC5F1E7),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFFFDAD5),
    background = Color(0xFF12121D),
    onBackground = Color(0xFFE6E5F5),
    surface = Color(0xFF12121D),
    onSurface = Color(0xFFE6E5F5),
    surfaceVariant = Color(0xFF2C2C3F),
    onSurfaceVariant = Color(0xFFC9C8DE),
    surfaceContainerLowest = Color(0xFF0D0D16),
    surfaceContainerLow = Color(0xFF1C1C2A),
    surfaceContainer = Color(0xFF20202F),
    surfaceContainerHigh = Color(0xFF2A2A3B),
    surfaceContainerHighest = Color(0xFF353547),
    outline = Color(0xFF9190A8),
    outlineVariant = Color(0xFF45455A),
)

/** Colours with a meaning of their own, beyond Material's roles. */
@Immutable
data class Accents(
    /** Timers: running, and the big "time's up". */
    val timer: Color,
    val onTimer: Color,
    val timerContainer: Color,
    val onTimerContainer: Color,
    /** The whole page when time is up. Real amber, the same by day and by night. */
    val alarm: Color = Color(0xFFFFB300),
    val onAlarm: Color = Color(0xFF241700),
    /** Scores from bad to great. */
    val poor: Color,
    val fair: Color,
    val good: Color,
    /** Marks in charts: the app's indigo and teal, in steps that stay apart when they are small, also for colour-blind eyes. */
    val chartNormal: Color,
    val chartExperiment: Color,
) {
    /** The colour of a 0..10 score. */
    fun score(score: Double): Color = when {
        score >= 8.0 -> good
        score >= 5.5 -> fair
        else -> poor
    }
}

private val LightAccents = Accents(
    timer = Color(0xFFA84300),
    onTimer = Color(0xFFFFFFFF),
    timerContainer = Color(0xFFFFE3CC),
    onTimerContainer = Color(0xFF341100),
    poor = Color(0xFFB3261E),
    fair = Color(0xFF8A5A00),
    good = Color(0xFF1E7A34),
    chartNormal = Color(0xFF4A47A3),
    chartExperiment = Color(0xFF00897B),
)

private val DarkAccents = Accents(
    timer = Color(0xFFFFB787),
    onTimer = Color(0xFF4F2000),
    timerContainer = Color(0xFF6A3208),
    onTimerContainer = Color(0xFFFFE3CC),
    poor = Color(0xFFFFB4AB),
    fair = Color(0xFFF3C15A),
    good = Color(0xFF8BD99A),
    chartNormal = Color(0xFF8F8BEA),
    chartExperiment = Color(0xFF2FA797),
)

private val LocalAccents = staticCompositionLocalOf { LightAccents }

/** `SousTheme.accents.timer` next to `MaterialTheme.colorScheme.primary`. */
object SousTheme {
    val accents: Accents
        @Composable get() = LocalAccents.current
}

private val SousShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

/** The app speaks English, so it runs from left to right, even on a phone set to Hebrew: mirrored, "440 g" would read "g 440". */
@Composable
fun SousChefTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalAccents provides if (darkTheme) DarkAccents else LightAccents,
        LocalLayoutDirection provides LayoutDirection.Ltr,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = SousChefTypography,
            shapes = SousShapes,
            content = content,
        )
    }
}

/** Distances. Cooking pages use [xl] and up: everything there must breathe. */
object Space {
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}
