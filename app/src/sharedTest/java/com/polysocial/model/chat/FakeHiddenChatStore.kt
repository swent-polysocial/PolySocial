// Contributors: Claude
package com.polysocial.model.chat

import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * The stored delete-for-me markers of a chat fake (#437): each student's markers, as their own
 * marker collection holds them, with each marker's `hiddenUpTo` by its document ID. A fake keeps
 * one store per kind of marker, so the two kinds' IDs never meet, as in Firestore.
 */
class FakeHiddenChatStore {
  /** Each student's markers' `hiddenUpTo`, by marker ID, by the student's UID. */
  private val markers = MutableStateFlow<Map<String, Map<String, Instant>>>(emptyMap())

  /** Stores the student [uid]'s marker [id] with [upTo], replacing a stored one. */
  fun store(uid: String, id: String, upTo: Instant) {
    markers.value += uid to (markers.value[uid].orEmpty() + (id to upTo))
  }

  /** Deletes the student [uid]'s marker [id], if it exists, as a delete of a missing one passes. */
  fun delete(uid: String, id: String) {
    markers.value += uid to (markers.value[uid].orEmpty() - id)
  }

  /** The `hiddenUpTo` of the student [uid]'s marker [id], or null without one. */
  fun hiddenUpToOf(uid: String, id: String): Instant? = markers.value[uid]?.get(id)

  /** The student [uid]'s markers, each time any student's markers change. */
  fun observe(uid: String): Flow<Map<String, Instant>> = markers.map { it[uid].orEmpty() }

  /**
   * What a hide transaction does once the fake's own checks passed: it reads the student [uid]'s
   * marker [id], so one already at [upTo] or later is [HideChatResult.Hidden] without a write;
   * otherwise the write needs [allowed] (the Security Rules' check of what the marker names) and
   * stores [upTo].
   */
  fun hide(uid: String, id: String, upTo: Instant, allowed: () -> Boolean): HideChatResult {
    val stored = hiddenUpToOf(uid, id)
    if (stored != null && stored >= upTo) return HideChatResult.Hidden
    if (!allowed()) return HideChatResult.UnexpectedError
    store(uid, id, upTo)
    return HideChatResult.Hidden
  }
}
