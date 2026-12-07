// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared emulator fixtures and seeding, #502).
package com.polysocial.emulator

import com.polysocial.model.chat.MESSAGES_COLLECTION
import com.polysocial.model.event.EVENTS_COLLECTION
import com.polysocial.model.event.Event
import com.polysocial.model.event.toFirestoreMap
import com.polysocial.model.group.GROUPS_COLLECTION
import com.polysocial.model.registration.ATTENDEES_COLLECTION
import com.polysocial.model.user.USERS_COLLECTION
import java.time.Instant

/** Stores a complete event document using the emulator's admin write. */
internal suspend fun FirebaseEmulator.seedEvent(id: String, event: Event) =
    createAsAdmin(EVENTS_COLLECTION, id, event.toFirestoreMap())

/** Stores a registration without changing the parent event's attendee count. */
internal suspend fun FirebaseEmulator.seedRegistration(
    eventId: String,
    uid: String,
    registeredAt: Instant,
) =
    createAsAdmin(
        "$EVENTS_COLLECTION/$eventId/$ATTENDEES_COLLECTION",
        uid,
        mapOf("uid" to uid, "registeredAt" to registeredAt),
    )

/** Seeds the group document. Tests that need member markers write those separately. */
internal suspend fun FirebaseEmulator.seedGroup(
    eventId: String,
    groupId: String,
    members: List<String>,
    capacity: Long,
    createdAt: Instant,
) =
    createAsAdmin(
        "$EVENTS_COLLECTION/$eventId/$GROUPS_COLLECTION",
        groupId,
        mapOf(
            "capacity" to capacity,
            "memberUids" to members,
            "createdBy" to members.first(),
            "createdAt" to createdAt,
        ),
    )

/** Seeds a message at the explicit ID and time used by its test. */
internal suspend fun FirebaseEmulator.seedMessage(
    eventId: String,
    groupId: String,
    id: String,
    senderId: String,
    text: String,
    createdAt: Instant,
) =
    createAsAdmin(
        "$EVENTS_COLLECTION/$eventId/$GROUPS_COLLECTION/$groupId/$MESSAGES_COLLECTION",
        id,
        mapOf("senderId" to senderId, "text" to text, "createdAt" to createdAt),
    )

/** Seeds the association's account with the fields its scenario needs. */
internal suspend fun FirebaseEmulator.seedAssociationAccount(
    uid: String,
    verified: Boolean,
    email: String? = null,
    displayName: String? = null,
) =
    createAsAdmin(
        USERS_COLLECTION,
        uid,
        buildMap {
          put("uid", uid)
          put("accountType", "association")
          put("isAssociationVerified", verified)
          email?.let { put("email", it) }
          displayName?.let { put("displayName", it) }
        },
    )
