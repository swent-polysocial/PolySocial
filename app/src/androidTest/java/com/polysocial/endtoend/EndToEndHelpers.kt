// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared end-to-end test helpers, #409).
// Contributors: Claude (dateDigits, written for the M1 end-to-end test, #136; moved here to share
// it between the end-to-end tests, #276; awaitNode, shared from the friend chat test, #434).
package com.polysocial.endtoend

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.Event
import com.polysocial.model.event.EventCategory
import java.time.Instant
import java.time.LocalDate
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

/**
 * [date] as the digits the date picker's text field expects, in the order of the device locale's
 * short date pattern (MMddyyyy in English (US)), as Material 3 reads it.
 */
internal fun dateDigits(date: LocalDate): String {
  val pattern =
      DateTimeFormatterBuilder.getLocalizedDateTimePattern(
          FormatStyle.SHORT,
          null,
          IsoChronology.INSTANCE,
          Locale.getDefault(),
      )
  return pattern
      .filter { it in "dMy" }
      .toList()
      .distinct()
      .joinToString("") {
        when (it) {
          'd' -> "%02d".format(date.dayOfMonth)
          'M' -> "%02d".format(date.monthValue)
          else -> "%04d".format(date.year)
        }
      }
}

/** Timeout for a node to appear on a freshly booted CI emulator. */
internal const val END_TO_END_TIMEOUT_MILLIS = 30_000L

/** Waits for the node with [tag] using the end-to-end navigation timeout. */
internal fun ComposeTestRule.awaitTag(tag: String) =
    awaitNode(hasTestTag(tag), END_TO_END_TIMEOUT_MILLIS)

/**
 * Waits up to [timeoutMillis] for a node matching [matcher], failing with the matcher's description
 * if none appears, then returns that node.
 */
internal fun ComposeTestRule.awaitNode(
    matcher: SemanticsMatcher,
    timeoutMillis: Long = END_TO_END_TIMEOUT_MILLIS,
): SemanticsNodeInteraction {
  waitUntil(matcher.description, timeoutMillis) {
    onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
  }
  return onNode(matcher)
}

/** Fixed test clock for scenarios where [upcomingPartyFixture] belongs under Tomorrow. */
internal val UPCOMING_PARTY_NOW: Instant = Instant.parse("2026-03-02T08:00:00Z")

/** Public event on the evening after [UPCOMING_PARTY_NOW], with the scenario's own publisher. */
internal fun upcomingPartyFixture(
    organizerUid: String,
    allowedUids: List<String> = emptyList(),
): Event =
    Event(
        id = "party",
        title = "Balelec warm-up",
        description = "Meet before the concerts.",
        category = EventCategory.PARTY,
        location = Coordinates(latitude = 46.5197, longitude = 6.5657),
        startTime = Instant.parse("2026-03-03T19:00:00Z"),
        endTime = Instant.parse("2026-03-03T22:00:00Z"),
        capacity = null,
        isPrivate = false,
        createdBy = organizerUid,
        organizerIds = listOf(organizerUid),
        allowedUids = allowedUids,
    )
