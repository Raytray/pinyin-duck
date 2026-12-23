package dev.pinyinduck.android.ui

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import dev.pinyinduck.android.ime.KeyboardPreferences
import dev.pinyinduck.android.ime.KeyboardSettings
import dev.pinyinduck.android.ime.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The colour schemes, and which of them is in force. */
@RunWith(RobolectricTestRunner::class)
class ThemeTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** Every colour of text the app draws, on every colour it draws it on. */
    private fun textPairs(scheme: ColorScheme): List<Triple<String, Color, Color>> =
        with(scheme) {
            val surfaces =
                mapOf(
                    "surface" to surface,
                    "surfaceContainer" to surfaceContainer,
                    "surfaceContainerHigh" to surfaceContainerHigh,
                    "surfaceContainerHighest" to surfaceContainerHighest,
                    "surfaceBright" to surfaceBright,
                )
            surfaces.flatMap { (name, background) ->
                listOf(
                    Triple("onSurface on $name", onSurface, background),
                    Triple("onSurfaceVariant on $name", onSurfaceVariant, background),
                )
            } +
                listOf(
                    Triple("onSurface on a pressed key", onSurface, pressedContainer(surfaceBright, onSurface)),
                    Triple("onSecondaryContainer on secondaryContainer", onSecondaryContainer, secondaryContainer),
                    Triple("onPrimary on primary", onPrimary, primary),
                    Triple("onPrimaryContainer on primaryContainer", onPrimaryContainer, primaryContainer),
                    Triple("primary on surfaceContainer", primary, surfaceContainer),
                    Triple("primary on surfaceContainerHighest", primary, surfaceContainerHighest),
                    Triple("primary on surfaceBright", primary, surfaceBright),
                    Triple("primary on surface", primary, surface),
                    Triple("error on surface", error, surface),
                )
        }

    /**
     * The small and secondary text, by where it is drawn, so a change to one of those places
     * has a line here to change with it.
     */
    private fun secondaryTextPairs(scheme: ColorScheme): List<Triple<String, Color, Color>> =
        with(scheme) {
            listOf(
                Triple("strip gloss", onSurfaceVariant, surfaceContainerHigh),
                Triple("selected strip gloss", onSecondaryContainer, secondaryContainer),
                Triple("card gloss", onSurfaceVariant, surfaceBright),
                Triple("selected card gloss", onSecondaryContainer, secondaryContainer),
                Triple("Sentence block gloss in the strip", onSurfaceVariant, surfaceContainerHigh),
                Triple("Sentence block gloss on its card", onSurfaceVariant, surfaceBright),
                Triple("selected Sentence block gloss", onSecondaryContainer, secondaryContainer),
                Triple("gloss of the block with its menu open", onPrimaryContainer, primaryContainer),
                Triple("Sentence slot's chips", onSurfaceVariant, surfaceContainerHighest),
                Triple("digit hint on a key", onSurfaceVariant, surfaceBright),
                Triple("digit hint on a pressed key", onSurface, pressedContainer(surfaceBright, onSurface)),
                Triple("hint and match count in the composition bar", onSurfaceVariant, surfaceContainer),
                Triple("\"No match\" in the strip", onSurfaceVariant, surfaceContainerHigh),
                Triple("counterpart and gloss in the detail bubble", onSurfaceVariant, surfaceContainerHighest),
                Triple("secondary text on the settings screen", onSurfaceVariant, surface),
                Triple("secondary text on a settings card", onSurfaceVariant, surfaceContainerHigh),
            )
        }

    private fun assertReadable(
        name: String,
        scheme: ColorScheme,
    ) {
        val failures =
            (textPairs(scheme) + secondaryTextPairs(scheme))
                .map { (pair, text, background) -> pair to ColorUtils.calculateContrast(text.toArgb(), background.toArgb()) }
                .filter { it.second < 4.5 }
        assertTrue("$name: below 4.5:1: $failures", failures.isEmpty())
    }

    @Test
    fun textIsReadableInBothDuckSchemes() {
        assertReadable("light", DuckLightColors)
        assertReadable("dark", DuckDarkColors)
    }

    @Test
    @Config(sdk = [31])
    fun textIsReadableInTheWallpaperSchemesOfAndroid12() = assertWallpaperSchemesReadable()

    @Test
    @Config(sdk = [35])
    fun textIsReadableInTheWallpaperSchemesOfAndroid15() = assertWallpaperSchemesReadable()

    /** A sample: the device's own default palette. The roles used keep their contrast in any. */
    private fun assertWallpaperSchemesReadable() {
        for (dark in listOf(false, true)) {
            val scheme = colorScheme(context, dark, wallpaperColors = true)
            assertNotEquals(colorScheme(context, dark, wallpaperColors = false).primary, scheme.primary)
            assertReadable("wallpaper, dark=$dark", scheme)
        }
    }

    @Test
    @Config(sdk = [30])
    fun beforeAndroid12TheWallpaperSettingKeepsTheDuckColours() {
        assertEquals(DuckLightColors, colorScheme(context, dark = false, wallpaperColors = true))
        assertEquals(DuckDarkColors, colorScheme(context, dark = true, wallpaperColors = true))
    }

    @Test
    @Config(qualifiers = "notnight")
    fun aLightSystemGivesTheLightScheme() = assertScheme(DuckLightColors, KeyboardPreferences())

    @Test
    @Config(qualifiers = "night")
    fun aDarkSystemGivesTheDarkScheme() = assertScheme(DuckDarkColors, KeyboardPreferences())

    @Test
    @Config(qualifiers = "night")
    fun theLightSettingOverridesADarkSystem() = assertScheme(DuckLightColors, KeyboardPreferences(theme = ThemeMode.LIGHT))

    @Test
    @Config(qualifiers = "notnight")
    fun theDarkSettingOverridesALightSystem() = assertScheme(DuckDarkColors, KeyboardPreferences(theme = ThemeMode.DARK))

    private fun assertScheme(
        expected: ColorScheme,
        preferences: KeyboardPreferences,
    ) {
        var background: Color? = null
        compose.setContent {
            PinyinDuckTheme(preferences) { background = MaterialTheme.colorScheme.surfaceContainer }
        }
        compose.waitForIdle()

        assertEquals(expected.surfaceContainer, background)
    }

    @Test
    @Config(qualifiers = "notnight")
    fun aSettingChangedWhileTheKeyboardIsUpAppliesAtOnce() {
        var background: Color? = null
        compose.setContent {
            val preferences by KeyboardSettings(context).observe()
            PinyinDuckTheme(preferences) { background = MaterialTheme.colorScheme.surfaceContainer }
        }
        compose.waitForIdle()
        assertEquals(DuckLightColors.surfaceContainer, background)

        // Written through another instance, as the settings screen does.
        KeyboardSettings(context).theme = ThemeMode.DARK
        compose.waitForIdle()

        assertEquals(DuckDarkColors.surfaceContainer, background)
    }
}
