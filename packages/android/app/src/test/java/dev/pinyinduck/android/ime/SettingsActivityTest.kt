package dev.pinyinduck.android.ime

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.google.common.collect.ImmutableList
import dev.pinyinduck.android.engine.ScriptType
import dev.pinyinduck.android.engine.TestDictionary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * The settings screen.
 *
 * It is the only part of the app a user can reach without the keyboard being up, so it is
 * also the first thing that breaks when the app is installed wrong. These assertions cover
 * the screen rendering, the script preference round-tripping, and the dictionary health
 * check that tells a user why they are getting no candidates.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class SettingsActivityTest {
    @get:Rule
    val compose = createAndroidComposeRule<SettingsActivity>()

    private val settings
        get() = KeyboardSettings(ApplicationProvider.getApplicationContext())

    @Test
    fun itShowsTheSettings() {
        compose.onNodeWithText("PinyinDuck").assertIsDisplayed()
        compose.onNodeWithText("Characters").assertIsDisplayed()
        compose.onNodeWithText("Dictionary").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun itOffersBothScriptsAndMarksTheCurrentOne() {
        compose.onNodeWithText("Simplified").assertIsDisplayed()
        compose.onNodeWithText("Traditional").assertIsDisplayed()
        // The default is Simplified, so it is the one selected.
        compose.onNodeWithText("Simplified").assertIsSelected()
        compose.onNodeWithText("Traditional").assertIsNotSelected()
    }

    @Test
    fun choosingTraditionalPersistsThePreference() {
        compose.onNodeWithText("Traditional").performClick()

        assertEquals(ScriptType.TRADITIONAL, settings.defaultScript)
    }

    @Test
    fun choosingSimplifiedPersistsThePreference() {
        settings.defaultScript = ScriptType.TRADITIONAL

        compose.onNodeWithText("Simplified").performClick()

        assertEquals(ScriptType.SIMPLIFIED, settings.defaultScript)
    }

    @Test
    fun itOffersTheThemesAndRemembersTheChoice() {
        compose.onNodeWithText("System").performScrollTo().assertIsSelected()

        compose.onNodeWithText("Dark").performScrollTo().performClick()

        assertEquals(ThemeMode.DARK, settings.theme)
        compose.onNodeWithText("Dark").assertIsSelected()
    }

    @Test
    fun wallpaperColoursAreOffUntilSwitchedOn() {
        compose.onNodeWithText("Use wallpaper colours").performScrollTo().assertIsOff()

        compose.onNodeWithText("Use wallpaper colours").performClick()

        assertTrue(settings.wallpaperColors)
        compose.onNodeWithText("Use wallpaper colours").assertIsOn()
    }

    @Test
    @Config(sdk = [30])
    fun beforeAndroid12NoWallpaperColoursAreOffered() {
        compose.onNodeWithText("Use wallpaper colours").assertDoesNotExist()
    }

    @Test
    fun theDictionaryHealthCheckReportsTheCorpusSize() {
        // This is what distinguishes "loaded, genuinely no match" from "the keyboard is broken".
        // The asset is mapped on a background dispatcher, so the first frames still say Loading.
        compose.waitUntil(timeoutMillis = 30_000) {
            compose
                .onAllNodes(hasText("CC-CEDICT: ", substring = true))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        // What this test is actually about is that the screen reports the corpus size rather
        // than sitting on "Loading" or an error, so it pins the shape of the line and reads
        // the number back out. Hard-coding the number would re-break this every time the
        // pinned CC-CEDICT edition is bumped.
        val label =
            compose
                .onAllNodes(hasText("CC-CEDICT: ", substring = true))
                .fetchSemanticsNodes()
                .single()
                .config[SemanticsProperties.Text]
                .joinToString("") { it.text }
        assertTrue("expected a corpus size, got \"$label\"", label.matches(Regex("^CC-CEDICT: [\\d,]+ entries$")))
        val reported =
            label
                .removePrefix("CC-CEDICT: ")
                .removeSuffix(" entries")
                .replace(",", "")
                .toInt()
        assertTrue(
            "expected the full CC-CEDICT corpus, the screen reported $reported",
            reported >= TestDictionary.MIN_ENTRY_COUNT,
        )
    }

    @Test
    fun theScriptsAreARadioGroup() {
        // TalkBack says which one is "selected" from the role and the group.
        for (script in listOf("Simplified", "Traditional")) {
            val row = compose.onNodeWithText(script).fetchSemanticsNode()
            assertEquals(Role.RadioButton, row.config[SemanticsProperties.Role])
            assertTrue("$script is in no group", SemanticsProperties.SelectableGroup in row.parent!!.config)
        }
    }

    @Test
    fun nothingIsDrawnUnderTheSystemBarsOrTheCutout() {
        val view = compose.activity.window.decorView
        compose.runOnUiThread {
            val insets =
                WindowInsetsCompat
                    .Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, NAVIGATION_BAR))
                    .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(CUTOUT, 0, 0, 0))
                    .build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        compose.waitForIdle()

        val title = compose.onNodeWithText("PinyinDuck").fetchSemanticsNode().boundsInRoot
        assertTrue("the title $title is under the status bar", title.top >= STATUS_BAR)
        assertTrue("the title $title is under the cutout", title.left >= CUTOUT)
        val heading = compose.onNodeWithText("Characters").fetchSemanticsNode().boundsInRoot
        assertTrue("the settings $heading are under the cutout", heading.left >= CUTOUT)
        compose.onNodeWithText("About and credits").performScrollTo()
        val last = compose.onNodeWithText("About and credits").fetchSemanticsNode().boundsInRoot
        assertTrue("the last row $last is under the navigation bar", last.bottom <= view.height - NAVIGATION_BAR)
    }

    @Test
    fun theCreditsAreOnAScreenOfTheirOwn() {
        compose.onNodeWithText("HanDeDict").assertDoesNotExist()

        openCredits()
        compose.onNodeWithText("HanDeDict").performScrollTo().assertIsDisplayed()

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Characters").assertExists()
        compose.onNodeWithText("HanDeDict").assertDoesNotExist()
    }

    @Test
    fun systemBackLeavesTheCredits() {
        openCredits()
        compose.waitForIdle()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

        compose.onNodeWithText("Characters").assertExists()
        assertFalse(compose.activity.isFinishing)
    }

    @Test
    fun theCreditsStayOpenWhenTheScreenIsRecreated() {
        openCredits()

        compose.activityRule.scenario.recreate()

        compose.onNodeWithText("HanDeDict").assertExists()
    }

    @Test
    fun everyCreditOpensItsWebsite() {
        openCredits()
        for ((text, address) in CREDIT_LINKS) {
            compose.onNodeWithText(text, substring = true).performScrollTo().performClick()

            val started = shadowOf(compose.activity).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, started.action)
            assertEquals(address, started.dataString)
        }
    }

    @Test
    fun aLinkWithNoBrowserSaysSoInsteadOfCrashing() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).checkActivities(true)
        openCredits()

        compose.onNodeWithText("HanDeDict").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals("No browser to open https://github.com/gugray/HanDeDict", ShadowToast.getTextOfLatestToast())
    }

    private fun openCredits() {
        compose.onNodeWithText("About and credits").performScrollTo().performClick()
    }

    @Test
    fun itCreditsEveryDictionarySourceAndItsLicense() {
        // CC BY-SA 4.0 requires the credit wherever the bundled dictionary goes, and this
        // screen is the only place in the app a user can see it.
        openCredits()
        compose.onNodeWithText("licensed under CC BY-SA 4.0", substring = true).assertExists()
        for (source in listOf(
            "CC-CEDICT",
            "FrequencyWords (OpenSubtitles 2018)",
            "HSK 3.0 syllabus (2025)",
            "English Wiktionary",
            "HanDeDict",
        )) {
            compose.onNodeWithText(source).performScrollTo().assertIsDisplayed()
        }
        for (author in listOf(
            "By MDBG",
            "By Hermit Dave",
            "By Center for Language Education and Cooperation (中外语言交流合作中心)",
            "By Wiktionary contributors",
            "By HanDeDict contributors",
        )) {
            compose.onNodeWithText(author, substring = true).assertExists()
        }
        // Part of speech: the dump date and commit they were taken from, and what was taken.
        compose.onNodeWithText("dump 2026-10-01", substring = true).assertExists()
        compose.onNodeWithText("commit 0760a107", substring = true).assertExists()
        compose.onNodeWithText("CC BY-SA 2.0 DE / 3.0, adapted under 4.0", substring = true).assertExists()
        compose.onAllNodesWithText("word-class tags only, mapped", substring = true).assertCountEquals(2)
        // HSK: an unlicensed official syllabus, of which only the levels are taken.
        compose.onNodeWithText("No license · levels only", substring = true).assertExists()
        compose.onNodeWithText("Source: www.chinesetest.cn", substring = true).assertExists()
    }

    @Test
    fun beforeSetupNeitherStepIsDoneAndOnlyTheFirstCanBeTaken() {
        compose.onNodeWithText("Step 1: not done").assertIsDisplayed()
        compose.onNodeWithText("Step 2: not done").assertIsDisplayed()
        compose.onNodeWithText("Turn on PinyinDuck").assertIsEnabled()
        compose.onNodeWithText("Switch to PinyinDuck").assertIsNotEnabled()
        compose.onNodeWithText("Try it: type nihao").assertIsDisplayed()
        compose.onNodeWithText("works offline", substring = true).assertIsDisplayed()
    }

    @Test
    fun theFirstStepOpensTheSystemsKeyboardList() {
        compose.onNodeWithText("Turn on PinyinDuck").performClick()

        assertEquals(Settings.ACTION_INPUT_METHOD_SETTINGS, shadowOf(compose.activity).nextStartedActivity.action)
    }

    @Test
    fun comingBackWithTheKeyboardOnMarksTheFirstStepDone() {
        keyboards(enabled = PINYINDUCK, selected = OTHER)

        comeBack()

        compose.onNodeWithText("Step 1: done").assertIsDisplayed()
        compose.onNodeWithText("Step 2: not done").assertIsDisplayed()
        compose.onNodeWithText("Switch to PinyinDuck").assertIsEnabled()
    }

    @Test
    fun anotherKeyboardBeingOnDoesNotCount() {
        keyboards(enabled = OTHER, selected = OTHER)

        comeBack()

        compose.onNodeWithText("Step 1: not done").assertIsDisplayed()
    }

    @Test
    fun closingThePickerRefreshesTheStepsWithoutAResume() {
        keyboards(enabled = PINYINDUCK, selected = PINYINDUCK)

        // The picker is a dialog: the activity loses focus to it but stays resumed.
        compose.runOnUiThread { compose.activity.onWindowFocusChanged(true) }

        compose.onNodeWithText("PinyinDuck is on and selected.").assertIsDisplayed()
    }

    @Test
    fun switchingKeyboardsInPlaceRefreshesTheSteps() {
        keyboards(enabled = PINYINDUCK, selected = PINYINDUCK)
        // A keyboard's own switch key changes the keyboard with no dialog and no resume.
        compose.runOnUiThread {
            val resolver = compose.activity.contentResolver
            resolver.notifyChange(Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD), null)
        }

        compose.onNodeWithText("PinyinDuck is on and selected.").assertIsDisplayed()
    }

    @Test
    fun withBothStepsDoneTheyCollapseAndTheFieldStays() {
        compose.onNodeWithText("Try it: type nihao").performTextInput("你好")
        keyboards(enabled = PINYINDUCK, selected = PINYINDUCK)

        comeBack()

        compose.onNodeWithText("PinyinDuck is on and selected.").assertIsDisplayed()
        compose.onNodeWithText("Turn on PinyinDuck").assertDoesNotExist()
        compose.onNodeWithText("Switch to PinyinDuck").assertDoesNotExist()
        compose.onNodeWithText("你好").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land")
    fun theFieldStaysAboveTheKeyboard() {
        val view = compose.activity.window.decorView
        compose.onNodeWithText("Try it: type nihao").performScrollTo().performClick()
        compose.runOnUiThread {
            val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, KEYBOARD))
            ViewCompat.dispatchApplyWindowInsets(view, insets.build())
        }
        compose.waitForIdle()

        val field = compose.onNodeWithText("Try it: type nihao").fetchSemanticsNode()
        val bounds = field.boundsInRoot
        assertEquals("the field is cut off: $bounds", field.size.height.toFloat(), bounds.height, 1f)
        assertTrue("the field $bounds is under the keyboard", bounds.bottom <= view.height - KEYBOARD)
    }

    @Test
    fun theAppDoesNotAskForTheInternet() {
        // The screen says it works offline; this keeps that true of the merged manifest.
        val context = ApplicationProvider.getApplicationContext<Application>()
        val requested =
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions
                .orEmpty()

        assertFalse(requested.joinToString(), Manifest.permission.INTERNET in requested)
    }

    /** Sets which keyboard is turned on and which is in use, as the system records it. */
    private fun keyboards(
        enabled: ComponentName,
        selected: ComponentName,
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context.getSystemService(InputMethodManager::class.java))
            .setEnabledInputMethodInfoList(
                ImmutableList.of(InputMethodInfo(enabled.packageName, enabled.className, "keyboard", null)),
            )
        Settings.Secure.putString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD, selected.flattenToShortString())
    }

    private fun comeBack() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private companion object {
        val PINYINDUCK = ComponentName("dev.pinyinduck.android", "dev.pinyinduck.android.ime.PinyinDuckImeService")
        val OTHER = ComponentName("com.example.keyboard", "com.example.keyboard.Service")
        const val KEYBOARD = 220
        const val STATUS_BAR = 60
        const val NAVIGATION_BAR = 90
        const val CUTOUT = 45

        /** Text of each credit, and the website it opens. */
        val CREDIT_LINKS =
            listOf(
                "licensed under CC BY-SA 4.0" to "https://creativecommons.org/licenses/by-sa/4.0/",
                "By MDBG" to "https://www.mdbg.net/chinese/dictionary?page=cc-cedict",
                "By Hermit Dave" to "https://github.com/hermitdave/FrequencyWords",
                "Source: www.chinesetest.cn" to "https://www.chinesetest.cn",
                "By Wiktionary contributors" to "https://en.wiktionary.org",
                "By HanDeDict contributors" to "https://github.com/gugray/HanDeDict",
                "Keyboard icons by Google" to "https://fonts.google.com/icons",
            )
    }
}
