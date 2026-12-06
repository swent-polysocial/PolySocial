// Contributors: Claude (Opus 5.5, Anthropic) (the read markers' Firestore form, #458).
package com.polysocial.model.chat

import com.google.firebase.Timestamp
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FirebaseFirestore
import com.polysocial.model.event.toTimestamp
import com.polysocial.model.user.USERS_COLLECTION
import java.time.Instant

/**
 * A student's read markers on their one-to-one chats (#458): `users/{uid}/readChats/{pairId}`, one
 * per chat they opened, under its pair ID.
 */
const val READ_CHATS_COLLECTION = "readChats"

/**
 * A student's read markers on their group chats (#458):
 * `users/{uid}/readGroupChats/{eventId}~{groupId}`, under the chat's [hiddenGroupChatId]: a
 * collection of its own, so its IDs never meet the one-to-one markers'.
 */
const val READ_GROUP_CHATS_COLLECTION = "readGroupChats"

/** The student [uid]'s one-to-one read markers, `users/{uid}/readChats`, in this database. */
internal fun FirebaseFirestore.readChats(uid: String): CollectionReference =
    collection(USERS_COLLECTION).document(uid).collection(READ_CHATS_COLLECTION)

/** The student [uid]'s group chat read markers, `users/{uid}/readGroupChats`, in this database. */
internal fun FirebaseFirestore.readGroupChats(uid: String): CollectionReference =
    collection(USERS_COLLECTION).document(uid).collection(READ_GROUP_CHATS_COLLECTION)

/** A read marker's only field: the `createdAt` of the latest message the student was shown. */
const val READ_UP_TO = "readUpTo"

/**
 * The fields of a marker reading its chat up to [upTo]: exactly `readUpTo`, as a timestamp, the
 * only field the Security Rules accept.
 */
fun readChatFirestoreMap(upTo: Instant): Map<String, Any> = mapOf(READ_UP_TO to upTo.toTimestamp())

/**
 * Reads the `readUpTo` of a marker from its stored [data], or null when there is no data or the
 * field is missing or isn't a timestamp, so one malformed marker can't crash the Chats tab.
 */
fun readUpToFromFirestore(data: Map<String, Any?>?): Instant? =
    (data?.get(READ_UP_TO) as? Timestamp)?.toInstant()
