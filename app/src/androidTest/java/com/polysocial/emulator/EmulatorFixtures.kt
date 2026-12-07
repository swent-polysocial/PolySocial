// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared emulator fixtures and seeding, #502).
package com.polysocial.emulator

import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.Event
import com.polysocial.model.event.EventCategory
import com.polysocial.model.user.UserProfile
import java.time.Instant

/** Valid public study event used by the emulator repository tests. */
internal fun emulatorPublicEvent(organizerUid: String, start: Instant): Event =
    Event(
        title = "Test event",
        description = "A fictional event.",
        category = EventCategory.STUDY,
        location = Coordinates(46.5191, 6.5668),
        startTime = start,
        isPrivate = false,
        createdBy = organizerUid,
        organizerIds = listOf(organizerUid),
        allowedUids = listOf(organizerUid),
    )

/** Fictional IN bachelor profile saved through the emulator's profile repositories. */
internal fun emulatorStudentProfile(uid: String, email: String, name: String): UserProfile =
    UserProfile(uid = uid, email = email, displayName = name, section = "IN", year = "BA3")
