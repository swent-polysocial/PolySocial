// Contributors: Claude
package com.polysocial.model.chat

import com.google.firebase.Timestamp
import com.polysocial.model.event.toTimestamp
import java.time.Instant

/**
 * A student's delete-for-me markers on their one-to-one chats (#365):
 * `users/{uid}/hiddenChats/{pairId}`, one per chat they deleted for themselves, under its pair ID.
 */
const val HIDDEN_CHATS_COLLECTION = "hiddenChats"

/** A delete-for-me marker's only field: the time its chat is hidden up to. */
const val HIDDEN_UP_TO = "hiddenUpTo"

/**
 * The fields of a marker hiding its chat up to [upTo]: exactly `hiddenUpTo`, as a timestamp, the
 * only field the Security Rules accept.
 */
fun hiddenChatFirestoreMap(upTo: Instant): Map<String, Any> =
    mapOf(HIDDEN_UP_TO to upTo.toTimestamp())

/**
 * Reads the `hiddenUpTo` of a marker from its stored [data], or null when there is no data or the
 * field is missing or isn't a timestamp, so one malformed marker can't crash the Chats tab.
 */
fun hiddenUpToFromFirestore(data: Map<String, Any?>?): Instant? =
    (data?.get(HIDDEN_UP_TO) as? Timestamp)?.toInstant()
