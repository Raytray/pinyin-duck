package dev.pinyinduck.android.ime

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.pinyinduck.android.R
import dev.pinyinduck.android.ui.SymbolIcon

/**
 * One screen of the settings activity: a top app bar over a column that scrolls, both kept
 * clear of the system bars, the display cutout and the keyboard.
 *
 * The insets pad the column's viewport, not its content, so a focused field is scrolled into
 * what is left when the keyboard comes up.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScreenScaffold(
    title: String,
    scroll: ScrollState,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            SymbolIcon(
                                R.drawable.ic_arrow_back,
                                tint = MaterialTheme.colorScheme.onSurface,
                                description = stringResource(R.string.cd_back),
                            )
                        }
                    }
                },
            )
        },
    ) { insets ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(insets)
                    .verticalScroll(scroll)
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            content = content,
        )
    }
}
