package dev.pinyinduck.android.ime

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import dev.pinyinduck.android.R

/**
 * One data source or bundled work: its name, the text saying who made it and under what
 * license, and the website named in that text.
 */
private class Source(
    @StringRes val name: Int,
    @StringRes val detail: Int,
    val website: String,
)

private const val LICENSE_WEBSITE = "https://creativecommons.org/licenses/by-sa/4.0/"

private val SOURCES =
    listOf(
        Source(
            R.string.settings_credit_cedict_name,
            R.string.settings_credit_cedict_detail,
            "https://www.mdbg.net/chinese/dictionary?page=cc-cedict",
        ),
        Source(
            R.string.settings_credit_frequency_name,
            R.string.settings_credit_frequency_detail,
            "https://github.com/hermitdave/FrequencyWords",
        ),
        Source(R.string.settings_credit_hsk_name, R.string.settings_credit_hsk_detail, "https://www.chinesetest.cn"),
        Source(
            R.string.settings_credit_wiktionary_name,
            R.string.settings_credit_wiktionary_detail,
            "https://en.wiktionary.org",
        ),
        Source(
            R.string.settings_credit_handedict_name,
            R.string.settings_credit_handedict_detail,
            "https://github.com/gugray/HanDeDict",
        ),
        // Not part of the dictionary, but the APK carries them.
        Source(R.string.settings_credit_icons_name, R.string.settings_credit_icons_detail, "https://fonts.google.com/icons"),
    )

/**
 * The credits. The APK bundles a CC BY-SA dictionary, and this screen is the one place in the
 * app a user can read about it, so the credit the license requires lives here.
 */
@Composable
internal fun CreditsContent() {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    Text(
        text = linked(stringResource(R.string.settings_credits_summary), LICENSE_WEBSITE),
        color = colors.onSurfaceVariant,
        fontSize = 13.sp,
        modifier = Modifier.opens(context, LICENSE_WEBSITE).padding(vertical = 10.dp),
    )
    for (source in SOURCES) {
        Column(modifier = Modifier.fillMaxWidth().opens(context, source.website).padding(vertical = 8.dp)) {
            Text(stringResource(source.name), color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(linked(stringResource(source.detail), source.website), color = colors.onSurfaceVariant, fontSize = 12.sp)
        }
    }
}

/** [text] with the part naming [website] drawn as a link. */
@Composable
private fun linked(
    text: String,
    website: String,
): AnnotatedString {
    // The texts name each site without its scheme, and some without its "www.".
    val bare = website.removePrefix("https://").removeSuffix("/")
    val shown = if (bare in text) bare else bare.removePrefix("www.")
    val style = SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
    return buildAnnotatedString {
        append(text)
        val at = text.indexOf(shown)
        if (at >= 0) addStyle(style, at, at + shown.length)
    }
}

@Composable
private fun Modifier.opens(
    context: Context,
    website: String,
): Modifier = clickable(onClickLabel = stringResource(R.string.open_website)) { openWebsite(context, website) }

private fun openWebsite(
    context: Context,
    website: String,
) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, website.toUri()))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, context.getString(R.string.no_browser, website), Toast.LENGTH_LONG).show()
    }
}
