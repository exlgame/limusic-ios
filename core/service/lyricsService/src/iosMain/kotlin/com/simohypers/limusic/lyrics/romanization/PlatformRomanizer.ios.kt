package com.simohypers.limusic.lyrics.romanization

/**
 * Japanese and Chinese romanization on iOS: no analyzer, and that is the contract.
 *
 * [japanese] and [chinese] answer null, which every caller already reads as "leave the line as it
 * is" rather than an error. The alternative — embedding kuromoji's ipadic pack and a pinyin
 * lexicon into the app — is ~13 MB of dictionaries for a feature most listeners never use. When
 * the port reaches the point where that is worth it, this is the one file to fill in; nothing
 * upstream has to change.
 */
internal actual object PlatformRomanizer {
    actual fun japanese(line: String): String? = null

    actual fun chinese(line: String): String? = null
}
