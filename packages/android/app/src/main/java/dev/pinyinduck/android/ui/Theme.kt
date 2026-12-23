package dev.pinyinduck.android.ui

import android.content.Context
import android.os.Build
import android.view.View
import android.view.Window
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import dev.pinyinduck.android.ime.KeyboardPreferences
import dev.pinyinduck.android.ime.ThemeMode

/*
 * The keyboard's two fixed Material 3 schemes, made from the duck yellow (#FFC107).
 *
 * Which role goes where:
 *  - surfaceContainer: the composition bar and the key area's background
 *  - surfaceContainerHigh: the candidate strip and the Expanded candidate list
 *  - surfaceContainerHighest: the Candidate detail bubble and the letter preview
 *  - surfaceBright: letter keys, tone keys and candidate cards
 *  - secondaryContainer: special keys and the selected candidate
 *
 * Text on a surface* role is onSurface, onSurfaceVariant or primary; text on any other role is
 * that role's own on- colour. Those are the pairs a wallpaper scheme keeps readable too.
 *  - primary: Enter, a lit Shift and the buttons that commit
 *
 * The light surfaces are a little further apart than Material's defaults, so keys stand out.
 */
internal val DuckLightColors =
    lightColorScheme(
        primary = Color(0xFF785900),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFFFDF9E),
        onPrimaryContainer = Color(0xFF261A00),
        inversePrimary = Color(0xFFFABD00),
        secondary = Color(0xFF6B5D3F),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFF8E0A8),
        onSecondaryContainer = Color(0xFF241A04),
        tertiary = Color(0xFF4A6547),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFCCEBC4),
        onTertiaryContainer = Color(0xFF072109),
        background = Color(0xFFFFF8F2),
        onBackground = Color(0xFF1F1B13),
        surface = Color(0xFFFFF8F2),
        onSurface = Color(0xFF1F1B13),
        surfaceVariant = Color(0xFFEDE1CF),
        onSurfaceVariant = Color(0xFF4D4639),
        surfaceTint = Color(0xFF785900),
        inverseSurface = Color(0xFF353027),
        inverseOnSurface = Color(0xFFF9EFE2),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF7F7667),
        outlineVariant = Color(0xFFD0C5B4),
        surfaceBright = Color(0xFFFFFFFF),
        surfaceDim = Color(0xFFE2D9CC),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF8EFE2),
        surfaceContainer = Color(0xFFEEE6D9),
        surfaceContainerHigh = Color(0xFFE8DFD2),
        surfaceContainerHighest = Color(0xFFE2D9CC),
    )

internal val DuckDarkColors =
    darkColorScheme(
        primary = Color(0xFFFABD00),
        onPrimary = Color(0xFF3F2E00),
        primaryContainer = Color(0xFF5B4300),
        onPrimaryContainer = Color(0xFFFFDF9E),
        inversePrimary = Color(0xFF785900),
        secondary = Color(0xFFD8C4A0),
        onSecondary = Color(0xFF3B2F15),
        secondaryContainer = Color(0xFF52452A),
        onSecondaryContainer = Color(0xFFF8E0BB),
        tertiary = Color(0xFFB1CFA9),
        onTertiary = Color(0xFF1D361C),
        tertiaryContainer = Color(0xFF334D31),
        onTertiaryContainer = Color(0xFFCCEBC4),
        background = Color(0xFF17130B),
        onBackground = Color(0xFFEBE1D4),
        surface = Color(0xFF17130B),
        onSurface = Color(0xFFEBE1D4),
        surfaceVariant = Color(0xFF4D4639),
        onSurfaceVariant = Color(0xFFD0C5B4),
        surfaceTint = Color(0xFFFABD00),
        inverseSurface = Color(0xFFEBE1D4),
        inverseOnSurface = Color(0xFF353027),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF998F80),
        outlineVariant = Color(0xFF4D4639),
        surfaceBright = Color(0xFF46413A),
        surfaceDim = Color(0xFF17130B),
        surfaceContainerLowest = Color(0xFF110E07),
        surfaceContainerLow = Color(0xFF1A160E),
        surfaceContainer = Color(0xFF1C1811),
        surfaceContainerHigh = Color(0xFF2A251D),
        surfaceContainerHighest = Color(0xFF353027),
    )

/** How strong the tint over a key is while a finger is on it: Material's pressed state layer. */
private const val PRESSED_STATE_ALPHA = 0.12f

/** How faded a control that does nothing right now is drawn: Material's disabled content. */
internal const val DISABLED_ALPHA = 0.38f

/** [container] as it looks while pressed, with [content] laid over it. */
internal fun pressedContainer(
    container: Color,
    content: Color,
): Color = content.copy(alpha = PRESSED_STATE_ALPHA).compositeOver(container)

/** Whether [mode] means the dark scheme here and now. */
@Composable
fun isDarkTheme(mode: ThemeMode): Boolean =
    when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

/** The scheme to draw with: the wallpaper's when asked for and the device has one, else the duck's. */
internal fun colorScheme(
    context: Context,
    dark: Boolean,
    wallpaperColors: Boolean,
): ColorScheme =
    if (wallpaperColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) {
        DuckDarkColors
    } else {
        DuckLightColors
    }

/** The preferences in force, for the parts of the keyboard that behave by them. */
internal val LocalKeyboardPreferences = compositionLocalOf { KeyboardPreferences() }

/** Wraps the keyboard and the settings screen in the Material theme the preferences ask for. */
@Composable
fun PinyinDuckTheme(
    preferences: KeyboardPreferences = KeyboardPreferences(),
    content: @Composable () -> Unit,
) {
    val scheme = colorScheme(LocalContext.current, isDarkTheme(preferences.theme), preferences.wallpaperColors)
    CompositionLocalProvider(LocalKeyboardPreferences provides preferences) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/**
 * Makes the system bar icons readable over [window], which draws under them: dark icons on a
 * light theme. The window's own theme only knows the system's light or dark, not the setting.
 */
@Composable
fun SystemBarIcons(
    window: Window,
    dark: Boolean,
) {
    val view: View = LocalView.current
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}
