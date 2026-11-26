package dev.pinyinduck.android

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.rules.ExternalResource

/**
 * Makes PinyinDuck the selected keyboard for one test and puts the device's input method
 * settings back afterwards: the selected keyboard, the enabled list and the "show with a
 * hardware keyboard" setting.
 *
 * Before anything else it checks that the APK has the bigram table. Without it Sentence
 * candidates are scored on unigram frequencies alone and the keyboard quietly offers other
 * sentences (我想和咖啡 for `woxianghekafei`), so every device test would fail on a diff that
 * hides the cause.
 */
class PinyinDuckImeRule : ExternalResource() {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** What the device had before the test changed it, or null when nothing was changed yet. */
    private var saved: SavedImeSettings? = null

    override fun before() {
        assertBigramsPackaged()
        enableDeviceOverlays()

        saved =
            SavedImeSettings(
                defaultIme = shell("settings get secure default_input_method"),
                wasEnabled = PINYIN_DUCK in shell("ime list -s").lines(),
                showWithHardKeyboard = shell("settings get secure show_ime_with_hard_keyboard"),
            )

        // After install, never before: reinstalling the app drops its input method binding.
        shell("ime enable $PINYIN_DUCK")
        shell("ime set $PINYIN_DUCK")
        // An emulator usually reports a hardware keyboard, which hides every soft keyboard.
        shell("settings put secure show_ime_with_hard_keyboard 1")

        assertEquals(
            "PinyinDuck did not become the selected input method",
            PINYIN_DUCK,
            shell("settings get secure default_input_method"),
        )
    }

    override fun after() {
        val saved = saved ?: return
        if (saved.defaultIme.isSet()) shell("ime set ${saved.defaultIme}")
        if (!saved.wasEnabled) shell("ime disable $PINYIN_DUCK")
        if (saved.showWithHardKeyboard.isSet()) {
            shell("settings put secure show_ime_with_hard_keyboard ${saved.showWithHardKeyboard}")
        } else {
            shell("settings delete secure show_ime_with_hard_keyboard")
        }
    }

    private fun assertBigramsPackaged() {
        val assets =
            instrumentation.targetContext.assets
                .list("")
                .orEmpty()
        assertTrue(
            "bigrams.bin is not in the app's assets. Run `npm run build:bigrams` at the " +
                "repository root, then run the device test again.",
            "bigrams.bin" in assets,
        )
    }

    /**
     * Makes the emulator look like the Pixel 6 the managed device is, punch-hole cutout included.
     *
     * The emulator turns these overlays on itself over adb after the first boot, and the boot
     * snapshot keeps them. On the homelab runner a snapshot was saved without them, so the phone
     * had no cutout and the landscape keyboard gained the 48 dp the cutout insets, enough for the
     * landscape Sentence slot inputs to stop overflowing. Enabling them here makes every run
     * match the device, whichever snapshot it booted from. Left on afterwards: the managed
     * device boots read-only, so nothing outlives the run. Only missing ones are enabled, since
     * each change re-lays out every window.
     */
    private fun enableDeviceOverlays() {
        val missing = disabledDeviceOverlays()
        if (missing.isEmpty()) return
        missing.forEach { shell("cmd overlay enable-exclusive --category $it") }
        UiDevice.getInstance(instrumentation).waitForIdle()
        val stillMissing = disabledDeviceOverlays()
        assertTrue("Could not enable the Pixel 6 device overlays $stillMissing", stillMissing.isEmpty())
    }

    private fun disabledDeviceOverlays(): List<String> {
        val enabled = shell("cmd overlay list").lines().filter { it.contains("[x]") }
        return DEVICE_OVERLAYS.filter { overlay -> enabled.none { it.trim().endsWith(" $overlay") } }
    }

    private data class SavedImeSettings(
        val defaultIme: String,
        val wasEnabled: Boolean,
        val showWithHardKeyboard: String,
    )

    private fun String.isSet() = isNotEmpty() && this != "null"

    private companion object {
        const val PINYIN_DUCK = "$PACKAGE/.ime.PinyinDuckImeService"

        /** The overlays the emulator enables for the `Pixel 6` device: the display, and System UI. */
        val DEVICE_OVERLAYS =
            listOf("com.android.internal.emulation.pixel_6", "com.android.systemui.emulation.pixel_6")
    }
}
