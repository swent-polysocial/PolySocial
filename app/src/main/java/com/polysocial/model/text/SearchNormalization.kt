// Contributors: Claude (original normalization in EventFilter, #114); Gemini 4 Neon (high)
// (extracted to share with chat search, #646), under Lucas Pinto Ricardo's supervision and
// approval.
package com.polysocial.model.text

import java.text.Normalizer
import java.util.Locale

/**
 * Lower case without accents, so a search ignores both (#114, #646). NFD splits "é" into "e" and
 * its accent, but leaves letters such as "œ" whole, so those are spelled out ("cœur" becomes
 * "coeur").
 */
fun String.normalizedForSearch(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD)
        .replace(COMBINING_MARKS, "")
        .lowercase(Locale.ROOT)
        .replace(UNDECOMPOSED_LETTERS) { LETTER_SPELLINGS.getValue(it.value) }

private val COMBINING_MARKS = Regex("\\p{Mn}+")

private val LETTER_SPELLINGS = mapOf("œ" to "oe", "æ" to "ae", "ß" to "ss", "ø" to "o")

private val UNDECOMPOSED_LETTERS = Regex("[œæßø]")
