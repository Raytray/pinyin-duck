package dev.pinyinduck.android.ime

import android.content.Intent
import android.database.ContentObserver
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pinyinduck.android.R
import dev.pinyinduck.android.data.DictionaryLoader
import dev.pinyinduck.android.engine.ScriptType
import dev.pinyinduck.android.ui.PinyinDuckTheme
import dev.pinyinduck.android.ui.SymbolIcon
import dev.pinyinduck.android.ui.SystemBarIcons
import dev.pinyinduck.android.ui.isDarkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val LOG_TAG = "PinyinDuckSettings"

/**
 * A small settings screen, reachable from the launcher and from the "Keyboard settings"
 * button in the system IME picker.
 */
class SettingsActivity : ComponentActivity() {
    private var setup by mutableStateOf(SetupState())

    /** A keyboard's own switch key changes the keyboard with no dialog and no resume. */
    private val keyboardSwitched =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                setup = setupState(this@SettingsActivity)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 15 draws every app edge to edge; this does the same on the versions before.
        enableEdgeToEdge()
        val settings = KeyboardSettings(this)
        setContent {
            val preferences by settings.observe()
            val dark = isDarkTheme(preferences.theme)
            SystemBarIcons(window, dark)
            PinyinDuckTheme(preferences) {
                SettingsApp(
                    settings = settings,
                    preferences = preferences,
                    setup = setup,
                    onTurnOn = { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
                    onSwitch = { getSystemService(InputMethodManager::class.java).showInputMethodPicker() },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val keyboard = Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD)
        contentResolver.registerContentObserver(keyboard, false, keyboardSwitched)
    }

    override fun onStop() {
        contentResolver.unregisterContentObserver(keyboardSwitched)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        setup = setupState(this)
    }

    /** The input method picker is a dialog: closing it gives back the focus, not a resume. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) setup = setupState(this)
    }
}

/** The settings and, over them, the credits. */
@Composable
private fun SettingsApp(
    settings: KeyboardSettings,
    preferences: KeyboardPreferences,
    setup: SetupState,
    onTurnOn: () -> Unit,
    onSwitch: () -> Unit,
) {
    var credits by rememberSaveable { mutableStateOf(false) }
    // Held here, so that coming back from the credits finds the settings where they were left.
    val scroll = rememberScrollState()
    val dictionaryStatus = dictionaryStatus()
    BackHandler(enabled = credits) { credits = false }
    if (credits) {
        ScreenScaffold(stringResource(R.string.settings_about), rememberScrollState(), onBack = { credits = false }) {
            CreditsContent()
        }
    } else {
        ScreenScaffold(stringResource(R.string.app_name), scroll) {
            SetupChecklist(setup, onTurnOn, onSwitch)
            SettingsContent(settings, preferences, dictionaryStatus, onOpenCredits = { credits = true })
        }
    }
}

@Composable
private fun dictionaryStatus(): DictionaryStatus {
    val context = LocalContext.current
    var dictionaryStatus by remember { mutableStateOf<DictionaryStatus>(DictionaryStatus.Loading) }

    // The dictionary ships in the APK, so this reads it the same way the keyboard does:
    // by mapping the asset. It doubles as a check that the asset is present and mmap-able.
    LaunchedEffect(Unit) {
        dictionaryStatus =
            withContext(Dispatchers.IO) {
                runCatching { DictionaryLoader.openFromAssets(context.assets) }
                    .fold(
                        onSuccess = { opened ->
                            val entries = opened.entryCount
                            opened.close()
                            DictionaryStatus.Ready(entries)
                        },
                        onFailure = {
                            Log.e(LOG_TAG, "could not load the dictionary", it)
                            val missing = context.getString(R.string.settings_dictionary_missing)
                            DictionaryStatus.Failed(DictionaryErrors.describe(it, missing))
                        },
                    )
            }
    }

    return dictionaryStatus
}

@Composable
private fun SettingsContent(
    settings: KeyboardSettings,
    preferences: KeyboardPreferences,
    dictionaryStatus: DictionaryStatus,
    onOpenCredits: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var script by remember { mutableStateOf(settings.defaultScript) }
    SectionTitle(stringResource(R.string.settings_script_heading))
    Text(
        text = stringResource(R.string.settings_script_summary),
        color = colors.onSurfaceVariant,
        fontSize = 11.sp,
        modifier = Modifier.padding(bottom = 8.dp),
    )

    Column(modifier = Modifier.selectableGroup()) {
        ScriptOption(
            label = stringResource(R.string.settings_script_simplified),
            selected = script == ScriptType.SIMPLIFIED,
            onSelect = {
                script = ScriptType.SIMPLIFIED
                settings.defaultScript = ScriptType.SIMPLIFIED
            },
        )
        ScriptOption(
            label = stringResource(R.string.settings_script_traditional),
            selected = script == ScriptType.TRADITIONAL,
            onSelect = {
                script = ScriptType.TRADITIONAL
                settings.defaultScript = ScriptType.TRADITIONAL
            },
        )
    }

    SectionTitle(stringResource(R.string.settings_theme_heading))
    SegmentedChoice(ThemeMode.entries, preferences.theme, ::themeLabel) { settings.theme = it }
    // Dynamic colour arrived in Android 12; before that there is nothing to offer.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        SwitchOption(
            label = stringResource(R.string.settings_wallpaper_colors),
            checked = preferences.wallpaperColors,
            onChange = { settings.wallpaperColors = it },
        )
    }

    SectionTitle(stringResource(R.string.settings_height_heading))
    SegmentedChoice(KeyboardHeight.entries, preferences.height, ::heightLabel) { settings.height = it }

    SectionTitle(stringResource(R.string.settings_keys_heading))
    SwitchOption(
        label = stringResource(R.string.settings_number_row),
        checked = preferences.numberRow,
        onChange = { settings.numberRow = it },
    )
    SwitchOption(
        label = stringResource(R.string.settings_key_vibration),
        checked = preferences.vibration,
        onChange = { settings.vibration = it },
    )
    SwitchOption(
        label = stringResource(R.string.settings_key_sound),
        checked = preferences.sound,
        onChange = { settings.sound = it },
    )

    SectionTitle(stringResource(R.string.settings_dictionary_heading))
    Text(
        text =
            when (val status = dictionaryStatus) {
                DictionaryStatus.Loading -> stringResource(R.string.settings_dictionary_loading)
                is DictionaryStatus.Ready ->
                    pluralStringResource(R.plurals.settings_dictionary_entries, status.entries, status.entries)
                is DictionaryStatus.Failed -> status.reason
            },
        color = if (dictionaryStatus is DictionaryStatus.Failed) colors.error else colors.onSurface,
        fontSize = 13.sp,
    )

    Text(
        text = stringResource(R.string.settings_about),
        color = colors.onSurface,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        modifier =
            Modifier
                .padding(top = 14.dp)
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onOpenCredits)
                .padding(vertical = 14.dp),
    )
}

private sealed interface DictionaryStatus {
    data object Loading : DictionaryStatus

    data class Ready(
        val entries: Int,
    ) : DictionaryStatus

    data class Failed(
        val reason: String,
    ) : DictionaryStatus
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 22.dp, bottom = 8.dp),
    )
}

@Composable
private fun ScriptOption(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) colors.secondaryContainer else colors.surfaceContainerHigh)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val text = if (selected) colors.onSecondaryContainer else colors.onSurface
        Text(label, color = text, fontSize = 14.sp)
        if (selected) {
            SymbolIcon(R.drawable.ic_check, tint = text, size = 18.sp)
        }
    }
}

/** One of a few values side by side, each named by [label]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> SegmentedChoice(
    options: List<T>,
    selected: T,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) {
                Text(stringResource(label(option)))
            }
        }
    }
}

private fun themeLabel(mode: ThemeMode) =
    when (mode) {
        ThemeMode.SYSTEM -> R.string.settings_theme_system
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.DARK -> R.string.settings_theme_dark
    }

private fun heightLabel(height: KeyboardHeight) =
    when (height) {
        KeyboardHeight.SHORT -> R.string.settings_height_short
        KeyboardHeight.NORMAL -> R.string.settings_height_normal
        KeyboardHeight.TALL -> R.string.settings_height_tall
    }

@Composable
private fun SwitchOption(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
        )
        // The row is the control; the switch only shows where it stands.
        Switch(checked = checked, onCheckedChange = null)
    }
}
