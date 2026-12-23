package dev.pinyinduck.android.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * One of the app's Material Symbols.
 *
 * Sized in `sp`, so it grows with the system font size as the text beside it does. [description]
 * is null where the control around it already says what it does.
 */
@Composable
internal fun SymbolIcon(
    @DrawableRes icon: Int,
    tint: Color,
    modifier: Modifier = Modifier,
    description: String? = null,
    size: TextUnit = 22.sp,
) {
    Icon(
        painter = painterResource(icon),
        contentDescription = description,
        tint = tint,
        modifier = modifier.size(with(LocalDensity.current) { size.toDp() }),
    )
}
