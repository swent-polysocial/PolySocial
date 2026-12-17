// Contributors: OpenAI Codex (offline chat outbox integration, #641).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; #450 under Lucas Pinto Ricardo's supervision and
// approval).
// Contributors: Claude (Fable 5.1, Anthropic) drafted the clean-cache tracking and guard blocking,
// #198; Mohamed Khellaf (reviewed and revised).
// Contributors: OpenAI Codex (logout cache reset boundary and cancellation/thread safety, #156).
// Contributors: Claude (Opus 5.5, Anthropic) (the cleanup timeout as a parameter, #631);
// Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the album's photo cache cleared with the session,
// #424); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: OpenAI Codex (clear profile sync receipts with the session, #644).
package com.polysocial.model.firebase

import com.google.firebase.FirebaseException
import com.google.firebase.firestore.FirebaseFirestore
import com.polysocial.model.chat.PreferencesChatOutboxStore
import com.polysocial.model.photo.PhotoCache
import com.polysocial.model.user.CameraPhotoFile
import com.polysocial.model.user.ProfileDetailsReceiptStore
import com.polysocial.model.user.ProfilePhotoCache
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Clears the app's own caches of the account's data, the friends lists' fingerprints, then the
 * album's photos (#424), then the profile photos (#453); a failure throws, so the session's cleanup
 * reports it. Clears queued chat text first. Last, it deletes the camera's profile photo, left when
 * the app closed while the camera app was open (#453); it still holds its location, so a photo it
 * can't delete fails it too.
 */
internal fun localCachesCleaner(
    friendsCache: ProfileFriendsCache,
    photoCache: PhotoCache,
    profilePhotoCache: ProfilePhotoCache,
    cameraPhoto: CameraPhotoFile,
    clearChatOutbox: suspend () -> Unit,
): suspend () -> Unit = {
  clearChatOutbox()
  withContext(Dispatchers.IO) { friendsCache.clear() }
  photoCache.clear()
  profilePhotoCache.clear()
  withContext(Dispatchers.IO) {
    if (!cameraPhoto.delete()) throw IOException("The camera's photo couldn't be deleted")
  }
}

enum class CacheClearResult {
  Cleared,
  UnexpectedError,
}

/** Cache cleanup must finish before another account may enter the app. */
interface SessionCache {
  /**
   * Terminates the database and clears its persisted data before allowing a fresh instance. Returns
   * [CacheClearResult.UnexpectedError] if database creation or cleanup fails, including SDK
   * cancellation or the cleanup timeout (10 seconds by default). Once cleanup starts, database
   * access stays blocked until a retry succeeds. Caller cancellation waits for started cleanup to
   * finish or time out, then propagates to the caller.
   */
  suspend fun clear(): CacheClearResult
}

/**
 * Owns the replaceable Firestore instance; persistence remains enabled between logouts. [clear]
 * also runs [clearLocalCaches], the app's own caches of the account's data: the friends lists'
 * fingerprints, the album's photos (#424), the profile photos and the camera's photo (#453).
 */
@Singleton
class FirestoreSession(
    private val clearLocalCaches: suspend () -> Unit = {},
    private val cleanupTimeoutMillis: Long = CLEANUP_TIMEOUT_MILLIS,
    private val provider: () -> FirebaseFirestore,
) : SessionCache {
  @Inject
  internal constructor(
      friendsCache: ProfileFriendsCache,
      photoCache: PhotoCache,
      profilePhotoCache: ProfilePhotoCache,
      cameraPhoto: CameraPhotoFile,
      chatOutbox: PreferencesChatOutboxStore,
      profileReceipts: ProfileDetailsReceiptStore,
  ) : this(
      localCachesCleaner(
          friendsCache,
          photoCache,
          profilePhotoCache,
          cameraPhoto,
      ) {
        chatOutbox.clear()
        withContext(Dispatchers.IO) { profileReceipts.clear() }
      },
      provider = { FirebaseFirestore.getInstance() },
  )

  private val stateLock = Any()
  private val cleanupLock = Mutex()
  private var cleanupRequired = false
  private var terminated = false
  private var current: FirebaseFirestore? = null
  /**
   * True once a [clear] succeeded in this process and no instance was opened since, so the
   * persisted cache is known to be empty. A fresh process starts `false`: its disk cache may hold
   * the previous account's documents even though no instance is open yet.
   */
  private var empty = false

  /** True while access is blocked: cleanup was requested and has not succeeded yet. */
  val isBlocked: Boolean
    get() = synchronized(stateLock) { cleanupRequired }

  /**
   * Blocks [database] until the next successful [clear], unless the persisted cache is known to be
   * empty (cleared in this process and not reopened since). Runs synchronously, so a session guard
   * can block access the moment it detects another account, before its suspending [clear] starts.
   * Returns whether a [clear] is needed.
   */
  fun blockUnlessEmpty(): Boolean =
      synchronized(stateLock) {
        if (!empty) cleanupRequired = true
        !empty
      }

  /**
   * Resolve per repository operation. During cleanup or after failed persistence removal, fail
   * through the repository's typed error path instead of returning a terminated instance or opening
   * the uncleared cache. All holder state is protected across calling threads.
   */
  val database: FirebaseFirestore
    get() =
        synchronized(stateLock) {
          check(!cleanupRequired) { "Firestore cache cleanup must finish before access" }
          current
              ?: provider().also {
                current = it
                empty = false
              }
        }

  override suspend fun clear(): CacheClearResult = cleanupLock.withLock {
    currentCoroutineContext().ensureActive()
    // Once started, finish the bounded cleanup even if the screen's scope is cancelled.
    val result =
        withContext(NonCancellable) {
          try {
            val previous =
                synchronized(stateLock) {
                  val instance = current ?: provider().also { current = it }
                  cleanupRequired = true
                  empty = false
                  instance
                }
            withTimeout(cleanupTimeoutMillis) {
              if (!synchronized(stateLock) { terminated }) {
                previous.terminate().await()
                synchronized(stateLock) { terminated = true }
              }
              previous.clearPersistence().await()
              clearLocalCaches()
            }
            synchronized(stateLock) {
              current = null
              terminated = false
              cleanupRequired = false
              empty = true
            }
            CacheClearResult.Cleared
          } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            CacheClearResult.UnexpectedError
          } catch (_: FirebaseException) {
            CacheClearResult.UnexpectedError
          } catch (_: Exception) {
            CacheClearResult.UnexpectedError
          }
        }
    currentCoroutineContext().ensureActive()
    result
  }

  companion object {
    /**
     * How long [clear] waits for Firestore's cleanup. A test against the real SDK may pass more
     * (#631): under a loaded machine, the disk cleanup alone can take longer.
     */
    const val CLEANUP_TIMEOUT_MILLIS = 10_000L
  }
}
