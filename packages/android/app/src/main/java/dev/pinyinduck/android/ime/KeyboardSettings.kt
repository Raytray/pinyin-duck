package dev.pinyinduck.android.ime

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.pinyinduck.android.engine.ScriptType

/** How tall the key rows are; in landscape, how tall at most. */
enum class KeyboardHeight(
    val rowDp: Int,
) {
    SHORT(40),
    NORMAL(46),
    TALL(54),
}

/** Which colour scheme the keyboard and the settings screen use. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * The preferences that change how the keyboard looks and behaves while it is up. They are read
 * as one value, so an open keyboard picks up a change at once.
 */
data class KeyboardPreferences(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Whether the colours come from the wallpaper (dynamic colour, Android 12 and later). */
    val wallpaperColors: Boolean = false,
    /** Whether a key press vibrates, where the system allows it. */
    val vibration: Boolean = true,
    /** Whether a key press clicks. */
    val sound: Boolean = false,
    /** Whether the letters have a row of digits above them. */
    val numberRow: Boolean = false,
    val height: KeyboardHeight = KeyboardHeight.NORMAL,
)

/**
 * The keyboard's preferences.
 *
 * Small enough that `SharedPreferences` is the right size of tool; the dictionary itself is
 * not a setting, it ships in the APK.
 */
class KeyboardSettings(
    context: Context,
) {
    private val preferences: SharedPreferences =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** Which script candidates default to. The keyboard can still toggle it per session. */
    var defaultScript: ScriptType
        get() = ScriptType.valueOf(preferences.getString(KEY_SCRIPT, ScriptType.SIMPLIFIED.name)!!)
        set(value) = preferences.edit().putString(KEY_SCRIPT, value.name).apply()

    var theme: ThemeMode
        get() = ThemeMode.valueOf(preferences.getString(KEY_THEME, DEFAULTS.theme.name)!!)
        set(value) = preferences.edit().putString(KEY_THEME, value.name).apply()

    var wallpaperColors: Boolean
        get() = preferences.getBoolean(KEY_WALLPAPER_COLORS, DEFAULTS.wallpaperColors)
        set(value) = preferences.edit().putBoolean(KEY_WALLPAPER_COLORS, value).apply()

    var vibration: Boolean
        get() = preferences.getBoolean(KEY_VIBRATION, DEFAULTS.vibration)
        set(value) = preferences.edit().putBoolean(KEY_VIBRATION, value).apply()

    var sound: Boolean
        get() = preferences.getBoolean(KEY_SOUND, DEFAULTS.sound)
        set(value) = preferences.edit().putBoolean(KEY_SOUND, value).apply()

    var numberRow: Boolean
        get() = preferences.getBoolean(KEY_NUMBER_ROW, DEFAULTS.numberRow)
        set(value) = preferences.edit().putBoolean(KEY_NUMBER_ROW, value).apply()

    var height: KeyboardHeight
        get() = KeyboardHeight.valueOf(preferences.getString(KEY_HEIGHT, DEFAULTS.height.name)!!)
        set(value) = preferences.edit().putString(KEY_HEIGHT, value.name).apply()

    /**
     * Counts one showing of the keyboard, and says whether it is one of the first few, which
     * explain how to type.
     */
    fun countUse(): Boolean {
        val uses = preferences.getInt(KEY_USES, 0)
        if (uses >= HINTED_USES) return false
        preferences.edit().putInt(KEY_USES, uses + 1).apply()
        return true
    }

    /** The preferences as they are now. */
    fun current() =
        KeyboardPreferences(
            theme = theme,
            wallpaperColors = wallpaperColors,
            vibration = vibration,
            sound = sound,
            numberRow = numberRow,
            height = height,
        )

    /** [current], kept up to date while the caller is composed. */
    @Composable
    fun observe(): State<KeyboardPreferences> {
        val state = remember { mutableStateOf(current()) }
        DisposableEffect(Unit) {
            // SharedPreferences holds its listeners weakly; onDispose is what keeps this one alive.
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> state.value = current() }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            // Anything written between the first read and the registration.
            state.value = current()
            onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        return state
    }

    private companion object {
        /** What a new install has. */
        val DEFAULTS = KeyboardPreferences()

        const val NAME = "pinyinduck"
        const val KEY_SCRIPT = "default_script"
        const val KEY_THEME = "theme"
        const val KEY_WALLPAPER_COLORS = "wallpaper_colors"
        const val KEY_VIBRATION = "key_vibration"
        const val KEY_SOUND = "key_sound"
        const val KEY_NUMBER_ROW = "number_row"
        const val KEY_HEIGHT = "key_height"
        const val KEY_USES = "keyboard_uses"

        /** How many showings of the keyboard explain how to type. */
        const val HINTED_USES = 10
    }
}
