package dev.pinyinduck.android.ime

import dev.pinyinduck.android.engine.BigramFormatException
import dev.pinyinduck.android.engine.DetailBuildMismatchException
import dev.pinyinduck.android.engine.DictionaryFormatException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

/**
 * The failure messages.
 *
 * A keyboard cannot show a stack trace, so these strings are the app's only error reporting.
 * In a debug build each has to name what is actually wrong and the command that fixes it; a
 * release build only says what the reader of it can do (#150).
 */
class DictionaryErrorsTest {
    @Test
    fun aMissingAssetSaysHowToRegenerateIt() {
        val message = dictionaryErrorDetail(FileNotFoundException("dictionary.btree"))!!
        assertTrue(message, message.contains("missing"))
        assertTrue(message, message.contains("build:dict"))
    }

    @Test
    fun aCompressedAssetNamesTheSettingThatBrokeIt() {
        // `openFd` reports a compressed asset this way, and it is a build mistake rather than
        // a missing file, so telling the user to rebuild the dictionary would be wrong.
        val compressed =
            FileNotFoundException(
                "This file can not be opened as a file descriptor; it is probably compressed",
            )
        val message = dictionaryErrorDetail(compressed)!!

        assertTrue(message, message.contains("compressed"))
        assertTrue(message, message.contains("noCompress"))
        assertTrue("must not send the user down the wrong path", !message.contains("build:dict"))
    }

    @Test
    fun aMalformedAssetRepeatsTheFormatProblem() {
        val message =
            dictionaryErrorDetail(
                DictionaryFormatException("The dictionary payload is not a PinyinDuck B-tree asset"),
            )!!
        assertTrue(message, message.contains("unreadable"))
        assertTrue(message, message.contains("not a PinyinDuck B-tree"))
        assertTrue(message, message.contains("build:dict"))
    }

    @Test
    fun aBrokenBigramTableIsNamedWithTheCommandThatRebuildsIt() {
        // bigrams.bin has its own build step, so pointing at build:dict would not fix it.
        val message =
            dictionaryErrorDetail(
                BigramFormatException("The bigram file was built with format 2, but this reader expects 1."),
            )!!
        assertTrue(message, message.contains("bigrams.bin is unreadable"))
        assertTrue(message, message.contains("built with format 2"))
        assertTrue(message, message.contains("build:bigrams"))
    }

    @Test
    fun aDetailFileFromAnotherBuildSaysToRebuildBoth() {
        // The pair is built together, so a mismatch means stale assets, not a corrupt one.
        val message = dictionaryErrorDetail(DetailBuildMismatchException(0x07, 0x08))!!
        assertTrue(message, message.contains("detail.bin"))
        assertTrue(message, message.contains("different builds"))
        assertTrue(message, message.contains("00000007"))
        assertTrue(message, message.contains("build:dict"))
    }

    @Test
    fun aMissingDetailAssetIsNamed() {
        // `openFd` names the asset it could not find, and blaming dictionary.btree would
        // send the reader looking at the wrong file.
        val message = dictionaryErrorDetail(FileNotFoundException("detail.bin"))!!
        assertTrue(message, message.contains("detail.bin is missing"))
        assertTrue(message, message.contains("build:dict"))
    }

    @Test
    fun anUnknownFailureStillReportsSomethingUseful() {
        val message = dictionaryErrorDetail(IOException("device went away"))!!
        assertTrue(message, message.contains("could not be opened"))
        assertTrue(message, message.contains("device went away"))
    }

    @Test
    fun aFailureWithNoMessageStillNamesTheException() {
        val message = dictionaryErrorDetail(IOException())!!
        assertTrue(message, message.contains("IOException"))
    }

    @Test
    fun everyMessageNamesTheCommandThatFixesIt() {
        // Whatever went wrong, the user needs a next step.
        val failures =
            listOf(
                FileNotFoundException("dictionary.btree"),
                FileNotFoundException("... probably compressed"),
                DictionaryFormatException("bad magic"),
                IOException("io"),
                IOException(),
            )
        failures.forEach { failure ->
            val message = dictionaryErrorDetail(failure)!!
            assertTrue(
                "no next step for ${failure.javaClass.simpleName}: $message",
                message.contains("build:dict") || message.contains("noCompress"),
            )
        }
    }

    @Test
    fun aDebugBuildShowsTheTechnicalText() {
        val message = DictionaryErrors.describe(FileNotFoundException("detail.bin"), USER_MESSAGE)
        assertTrue(message, message.contains("build:dict"))
    }

    @Test
    fun aReleaseBuildShowsOnlyWhatTheUserCanDo() {
        // The release copy of dictionaryErrorDetail answers null to everything.
        val message = DictionaryErrors.describe(FileNotFoundException("detail.bin"), USER_MESSAGE, detail = { null })
        assertEquals(USER_MESSAGE, message)
    }

    private companion object {
        const val USER_MESSAGE = "Couldn't load the dictionary. Reinstall the app."
    }
}
