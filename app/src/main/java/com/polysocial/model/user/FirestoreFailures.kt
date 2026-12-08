// Contributors: Claude (the shared failure reporting, moved here from
// FirestoreUserProfileRepository
// to share it with FirestorePublicProfileRepository, #229).
// Contributors: Claude (Opus 5.5, Anthropic) (the offline check shared with a listener, #552).
// Contributors: Claude (Opus 5.5, Anthropic) (the shared offline check, #527); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.user

import com.google.firebase.FirebaseException
import com.google.firebase.storage.StorageException
import com.polysocial.model.firebase.isOffline
import com.polysocial.model.photo.StorageFailure
import com.polysocial.model.photo.storageFailureOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Runs [call] and turns its failures into results, so the caller never hangs on "saving": offline
 * becomes [offline]; any other Firebase failure, a Firebase task cancelled while the caller is
 * still running, or any other exception (for example a Firestore client that was shut down) becomes
 * [failed]. Cancelling the caller's coroutine still cancels it.
 */
internal suspend fun <T> reportFailures(offline: T, failed: T, call: suspend () -> T): T =
    try {
      call()
    } catch (e: FirebaseException) {
      if (e.isUnreachable()) offline else failed
    } catch (e: CancellationException) {
      currentCoroutineContext().ensureActive()
      failed
    } catch (e: Exception) {
      failed
    }

/**
 * Whether the backend couldn't be reached, so trying again may succeed: Firestore's shared offline
 * check ([isOffline], #527), or Cloud Storage's retries ran out or its connection failed (the
 * profile photo, #453).
 */
internal fun FirebaseException.isUnreachable(): Boolean =
    isOffline() || (this is StorageException && storageFailureOf(this) == StorageFailure.NETWORK)
