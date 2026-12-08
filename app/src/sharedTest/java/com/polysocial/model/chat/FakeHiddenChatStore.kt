// Contributors: Claude
// Contributors: Claude (Opus 5.5, Anthropic) (read markers and the shared marker listener, #458).
package com.polysocial.model.chat

import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * A fake's listener on the signed-in student's markers of one kind (#437, #458), as the Firestore
 * repositories' listener behaves: it emits [loading], then for a [failure] ([networkError] or
 * [unexpectedError]) or nobody signed in ([uid] null, [unexpectedError]) that result and ends;
 * otherwise each distinct result of [success] for the student. [failure] and [uid] are read when
 * collection starts, as the real repositories read the user.
 */
internal fun <R> fakeMarkerResults(
    failure: () -> FakeMessageRepository.ReadFailure?,
    uid: () -> String?,
    loading: R,
    networkError: R,
    unexpectedError: R,
    success: (uid: String) -> Flow<R>,
): Flow<R> = flow {
  emit(loading)
  val failed = failure()
  val student = uid()
  when {
    failed != null ->
        emit(
            if (failed == FakeMessageRepository.ReadFailure.NETWORK) networkError
            else unexpectedError
        )
    student == null -> emit(unexpectedError)
    else -> emitAll(success(student).distinctUntilChanged())
  }
}

/**
 * The stored markers of a chat fake, delete-for-me (#437) or read (#458): each student's markers,
 * as their own marker collection holds them, with each marker's time (`hiddenUpTo` or `readUpTo`)
 * by its document ID. A fake keeps one store per kind of marker, so the kinds' IDs never meet, as
 * in Firestore.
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

  /** The time of the student [uid]'s marker [id], or null without one. */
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

  /**
   * What the server does with a read marker's write once it arrives (#458): it stores [upTo] for
   * the student [uid]'s marker [id] when [allowed] (the Security Rules' check of what the marker
   * names) and [upTo] is no earlier than the stored time; otherwise it refuses it and keeps the
   * stored marker, as the cache then does. Returns whether it stored it.
   */
  fun markRead(uid: String, id: String, upTo: Instant, allowed: () -> Boolean): Boolean {
    val stored = hiddenUpToOf(uid, id)
    if (!allowed() || (stored != null && stored > upTo)) return false
    store(uid, id, upTo)
    return true
  }
}
