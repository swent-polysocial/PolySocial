// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared Kotlin test fixtures, #502).
package com.polysocial.utils

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** Clock whose test controls [now], using the app's Zurich zone by default. */
internal open class MutableTestClock(
    var now: Instant,
    private val zone: ZoneId = ZoneId.of("Europe/Zurich"),
) : Clock() {
  override fun instant(): Instant = now

  override fun getZone(): ZoneId = zone

  override fun withZone(zone: ZoneId): Clock = throw UnsupportedOperationException()
}
