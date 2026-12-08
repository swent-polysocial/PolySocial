// Contributors: OpenAI Codex (GPT-6.2 Sol, high; profile visibility and bio for #446 under
// Lucas Pinto Ricardo’s supervision and approval).
// Contributors: Claude (Firestore public profile repository and its stored fields, #229; several
// profiles read one document each, in parallel, after review, #229; interests, and unknown codes
// left out after review, #230); Claude Opus 5.5 (the cache-only read, #368 review); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the username copied and read, #448).
// Contributors: Claude (Opus 5.5, Anthropic) (following one public profile, #552).
// Contributors: Claude (Opus 5.5, Anthropic) (the shared offline check, #527); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.user

import com.google.android.gms.tasks.Task
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.polysocial.model.firebase.isOffline
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/** Firestore collection holding the public profiles, one document per student's Auth UID. */
const val PUBLIC_PROFILES_COLLECTION = "publicProfiles"

/**
 * [PublicProfileRepository] backed by Firestore. Documents are read by hand, so the field names are
 * exactly the ones the Security Rules check (see CONTEXT.md). Several profiles are read as one
 * document read per UID, in parallel, never as a query: the rules allow reads by UID only, so no
 * student can list the whole collection. Firestore bills each document a query returns as one read,
 * so this costs the same as a query; the caller bounds how many UIDs it asks for.
 */
class FirestorePublicProfileRepository(private val database: () -> FirebaseFirestore) :
    PublicProfileRepository {
  constructor(db: FirebaseFirestore) : this({ db })

  private val collection
    get() = database().collection(PUBLIC_PROFILES_COLLECTION)

  override suspend fun getPublicProfile(uid: String): PublicProfileResult = read(uid) { it.get() }

  /** Firestore's offline cache only; a document it doesn't hold fails with UNAVAILABLE. */
  override suspend fun getCachedPublicProfile(uid: String): PublicProfileResult =
      read(uid) { it.get(Source.CACHE) }

  /**
   * A snapshot listener on `publicProfiles/[uid]`. Like the other repositories' listeners, the flow
   * is conflated, and a listener error, a snapshot that can't be read, or an unexpected exception
   * while starting ends it with a failure instead of throwing.
   */
  override fun observePublicProfile(uid: String): Flow<PublicProfileResult> = callbackFlow {
    fun fail(result: PublicProfileResult) {
      trySend(result)
      close()
    }
    // Nothing in this try suspends, so it can't catch the collector's cancellation, and
    // awaitClose still ends a cancelled collection.
    val registration =
        try {
          collection.document(uid).addSnapshotListener { snapshot, failure ->
            when {
              failure != null ->
                  fail(
                      if (failure.isOffline()) PublicProfileResult.NetworkError
                      else PublicProfileResult.UnexpectedError
                  )
              snapshot == null -> fail(PublicProfileResult.UnexpectedError)
              else ->
                  try {
                    trySend(snapshot.toPublicProfileResult())
                  } catch (e: Exception) {
                    // Thrown here, it would crash the app on Firestore's callback thread.
                    fail(PublicProfileResult.UnexpectedError)
                  }
            }
          }
        } catch (e: Exception) {
          fail(PublicProfileResult.UnexpectedError)
          null
        }
    awaitClose { registration?.remove() }
  }
      .buffer(Channel.CONFLATED)

  /** Reads `publicProfiles/[uid]` with [get]: from the server or cache, or from the cache only. */
  private suspend fun read(
      uid: String,
      get: (DocumentReference) -> Task<DocumentSnapshot>,
  ): PublicProfileResult =
      reportFailures(PublicProfileResult.NetworkError, PublicProfileResult.UnexpectedError) {
        val snapshot = get(collection.document(uid)).await()
        if (!snapshot.exists()) PublicProfileResult.NotFound
        else
            snapshot.toPublicProfile()?.let { PublicProfileResult.Found(it) }
                ?: PublicProfileResult.UnexpectedError
      }

  override suspend fun getPublicProfiles(uids: Collection<String>): PublicProfilesResult {
    val wanted = uids.distinct()
    if (wanted.isEmpty()) return PublicProfilesResult.Found(emptyMap())
    return reportFailures(PublicProfilesResult.NetworkError, PublicProfilesResult.UnexpectedError) {
      // One failed read fails them all and cancels the others: offline, a profile that isn't
      // cached may still exist on the server, so a partial answer could be wrong.
      val snapshots = coroutineScope {
        wanted.map { uid -> async { collection.document(uid).get().await() } }.awaitAll()
      }
      PublicProfilesResult.Found(
          snapshots
              .filter { it.exists() }
              .mapNotNull { it.toPublicProfile() }
              .associateBy { it.uid }
      )
    }
  }
}

/**
 * The `publicProfiles/{uid}` document of this private profile: exactly the fields the Security
 * Rules require, copied from it, with the interests in the same order as in `users/{uid}`
 * ([orderedInterests]), [username] when the stored `users/{uid}` names one (#448), and
 * [photoUpdatedAt] when it holds one (#453). The caller passes the stored values, not
 * [UserProfile.username] or [UserProfile.photoUpdatedAt]: only [UsernameRepository] and
 * [ProfilePhotoRepository] change them, and the rules refuse a copy that differs. It never holds
 * the email.
 */
internal fun UserProfile.toPublicProfileDocument(
    username: String?,
    photoUpdatedAt: Instant?,
): Map<String, Any> =
    mapOf(
        "displayName" to displayName,
        "section" to section,
        "year" to year,
        "interests" to orderedInterests(interests),
    ) +
        toProfileDetailsDocument() +
        listOfNotNull(
            username?.let { USERNAME_FIELD to it },
            photoUpdatedAt?.let { PHOTO_UPDATED_AT_FIELD to Timestamp(it) },
        )

/**
 * What a listener's snapshot says: offline, a document the cache doesn't hold may still exist on
 * the server, so only the server confirms a missing one.
 */
private fun DocumentSnapshot.toPublicProfileResult(): PublicProfileResult =
    when {
      !exists() ->
          if (metadata.isFromCache) PublicProfileResult.NetworkError
          else PublicProfileResult.NotFound
      else ->
          toPublicProfile()?.let { PublicProfileResult.Found(it) }
              ?: PublicProfileResult.UnexpectedError
    }

/**
 * The public profile in this document, or `null` if a field is missing or stored with the wrong
 * type (Firestore throws for a field of another type). Interest codes no longer in [INTERESTS] are
 * left out.
 */
private fun DocumentSnapshot.toPublicProfile(): PublicProfile? =
    try {
      readPublicProfile()
    } catch (e: RuntimeException) {
      null
    }

private fun DocumentSnapshot.readPublicProfile(): PublicProfile? {
  val interests = get("interests") as? List<*> ?: return null
  return PublicProfile(
      uid = id,
      displayName = getString("displayName") ?: return null,
      section = getString("section") ?: return null,
      year = getString("year") ?: return null,
      // A code no longer in INTERESTS is left out, so no screen gets one it has no label for.
      interests = interests.map { it as? String ?: return null }.filter { it in INTERESTS }.toSet(),
      // The rules only store a string; anything else reads as no username.
      username = get(USERNAME_FIELD) as? String,
      profileVisibility = readProfileVisibility(),
      bio = readBio(),
      photoUpdatedAt = readPhotoUpdatedAt(),
  )
}
