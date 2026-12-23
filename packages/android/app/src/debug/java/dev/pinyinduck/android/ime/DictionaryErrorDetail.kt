package dev.pinyinduck.android.ime

import dev.pinyinduck.android.data.BIGRAM_ASSET
import dev.pinyinduck.android.data.DETAIL_ASSET
import dev.pinyinduck.android.data.DICTIONARY_ASSET
import dev.pinyinduck.android.engine.BigramFormatException
import dev.pinyinduck.android.engine.DetailBuildMismatchException
import dev.pinyinduck.android.engine.DictionaryFormatException
import java.io.FileNotFoundException

/**
 * Turns a dictionary failure into something a developer can act on: what is wrong and the
 * command that fixes it. Only debug builds have this; the release copy says nothing.
 */
internal fun dictionaryErrorDetail(error: Throwable): String? =
    when {
        // `openFd` reports a compressed asset this way. It is a build-configuration mistake
        // rather than a missing file, so it names the setting that caused it.
        error is FileNotFoundException && error.message?.contains("compressed") == true ->
            "The dictionary asset is compressed. It must ship uncompressed to be mmapped; " +
                "check the noCompress setting in app/build.gradle.kts."

        // `openFd` names the asset it could not find; anything else is the dictionary.
        error is FileNotFoundException -> {
            val asset = if (error.message?.contains(DETAIL_ASSET) == true) DETAIL_ASSET else DICTIONARY_ASSET
            "$asset is missing from the app. Run \"npm run build:dict\" at the " +
                "repository root and rebuild."
        }

        // Checked before the general format failure it extends: both files are fine, they
        // just were not built together, so rebuilding both is the whole fix.
        error is DetailBuildMismatchException ->
            "$DICTIONARY_ASSET and $DETAIL_ASSET come from different builds " +
                "(${error.message}). Run \"npm run build:dict\" at the repository root and rebuild."

        // Also a format failure, but of the bigram table, which has its own build step.
        error is BigramFormatException ->
            "$BIGRAM_ASSET is unreadable (${error.message}). " +
                "Run \"npm run build:bigrams\" at the repository root and rebuild."

        error is DictionaryFormatException ->
            "The dictionary is unreadable (${error.message}). " +
                "Run \"npm run build:dict\" to regenerate it."

        // An unrecognised failure still gets a next step, because on a phone the reader has
        // no way to work out which of the above causes applied.
        else ->
            "The dictionary could not be opened: " +
                "${error.message ?: error.javaClass.simpleName}. " +
                "Reinstall the app, or run \"npm run build:dict\" at the repository root."
    }
