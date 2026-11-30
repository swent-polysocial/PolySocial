// Contributors: OpenAI Codex (GPT-6.2 Sol, high; moved shared student presentation, #475).
// Contributors: Claude and OpenAI Codex (original group initials and friend code details).
package com.polysocial.ui.common

/** "Julia Schmid" → "JS", "Léa" → "L". */
internal fun studentInitials(name: String): String =
    name
        .split(' ')
        .filter { it.isNotBlank() }
        .let { words ->
          when {
            words.isEmpty() -> "?"
            words.size == 1 -> words.first().take(1)
            else -> words.first().take(1) + words.last().take(1)
          }
        }
        .uppercase()

/** "IN · BA3", or whichever of the two is set, or "" when neither is. */
internal fun studentDetails(section: String, year: String): String =
    listOf(section, year).filter { it.isNotBlank() }.joinToString(" · ")
