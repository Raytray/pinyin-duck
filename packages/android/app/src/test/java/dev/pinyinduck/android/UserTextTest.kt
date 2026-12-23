package dev.pinyinduck.android

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the app says to someone holding a phone (#150). */
@RunWith(RobolectricTestRunner::class)
class UserTextTest {
    @Test
    fun noStringAsksTheUserToRunADeveloperCommand() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val offenders =
            R.string::class.java.fields
                .filter { "npm" in context.getString(it.getInt(null)) }
                .map { it.name }

        assertEquals(emptyList<String>(), offenders)
    }
}
