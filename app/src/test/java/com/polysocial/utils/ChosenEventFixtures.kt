// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared Kotlin test fixtures, #502).
package com.polysocial.utils

import com.polysocial.model.event.TEST_NOW
import com.polysocial.model.event.validEvent
import java.time.Duration

/** Builds a chosen event starting [startsIn] relative to the fixed test date. */
internal fun chosenEvent(id: String, startsIn: Duration) =
    validEvent(title = "Event $id", startTime = TEST_NOW.plus(startsIn)).copy(id = id)

/** Builds a chosen private event which [reader] is allowed to read. */
internal fun readableChosenEvent(id: String, startsIn: Duration, reader: String) =
    chosenEvent(id, startsIn).copy(isPrivate = true, allowedUids = listOf("organizer", reader))

internal val chosenEventTomorrow = chosenEvent("tomorrow", Duration.ofDays(1))
internal val chosenEventInTwoMonths = chosenEvent("inTwoMonths", Duration.ofDays(60))
internal val chosenEventLastWeek = chosenEvent("lastWeek", Duration.ofDays(-7))
