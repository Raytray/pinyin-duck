package dev.pinyinduck.android.ime

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pinyinduck.android.R

/** How far the user has got with turning the keyboard on. */
internal data class SetupState(
    /** PinyinDuck is turned on in the system's list of keyboards. */
    val enabled: Boolean = false,
    /** PinyinDuck is the keyboard in use. */
    val selected: Boolean = false,
) {
    val done get() = enabled && selected
}

/** Reads [SetupState] from the system. Nothing announces a change, so ask again on return. */
internal fun setupState(context: Context): SetupState {
    val enabled =
        context
            .getSystemService(InputMethodManager::class.java)
            .enabledInputMethodList
            .any { it.packageName == context.packageName }
    val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
    return SetupState(enabled, selected = current?.let(ComponentName::unflattenFromString)?.packageName == context.packageName)
}

/**
 * The top of the settings screen (#158): the two steps that turn the keyboard on, which give way
 * to one line once both are done, and a field to try it in, which stays.
 */
@Composable
internal fun SetupChecklist(
    setup: SetupState,
    onTurnOn: () -> Unit,
    onSwitch: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (setup.done) {
            Text(stringResource(R.string.setup_ready), color = colors.onSurface, fontSize = 14.sp)
        } else {
            // Android warns that a keyboard can collect what is typed, so this comes first.
            Text(stringResource(R.string.setup_offline), color = colors.onSurfaceVariant, fontSize = 13.sp)
            Step(1, stringResource(R.string.setup_turn_on), done = setup.enabled, available = true, onClick = onTurnOn)
            Step(2, stringResource(R.string.setup_switch), done = setup.selected, available = setup.enabled, onClick = onSwitch)
        }
        TryItField()
    }
}

/** One step: whether it is done, in words, over the button that does it. */
@Composable
private fun Step(
    number: Int,
    label: String,
    done: Boolean,
    available: Boolean,
    onClick: () -> Unit,
) {
    Column {
        Text(
            text = stringResource(if (done) R.string.setup_step_done else R.string.setup_step_not_done, number),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
        )
        // The filled button is the one to press next.
        if (done) {
            OutlinedButton(onClick = onClick) { Text(label) }
        } else {
            Button(onClick = onClick, enabled = available) { Text(label) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TryItField() {
    var text by rememberSaveable { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val requester = remember { BringIntoViewRequester() }
    val keyboardHeight = WindowInsets.ime.getBottom(LocalDensity.current)
    // Again as the keyboard grows: in landscape it leaves little more than the field's height.
    LaunchedEffect(focused, keyboardHeight) {
        if (focused) requester.bringIntoView()
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(stringResource(R.string.setup_try_it)) },
        singleLine = true,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .bringIntoViewRequester(requester)
                .onFocusChanged { focused = it.isFocused },
    )
}
