package dev.pinyinduck.android.ime

/**
 * What to show when the dictionary could not be loaded.
 *
 * The dictionary ships inside the APK, so someone holding a phone has one thing to try: install
 * the app again. A debug build shows what actually went wrong and the command that fixes it
 * instead, from [dictionaryErrorDetail], which has a copy per build type so that a release
 * build holds none of that text (#150). The failure itself always goes to logcat.
 */
object DictionaryErrors {
    /** The debug build's account of [error], or [userMessage] in a release build. */
    fun describe(
        error: Throwable,
        userMessage: String,
        detail: (Throwable) -> String? = ::dictionaryErrorDetail,
    ): String = detail(error) ?: userMessage
}
