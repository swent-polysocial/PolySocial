// Contributors: Claude (test fake for public profiles, #229; keyed by the requested UID, after
// review, #229).
// Contributors: Claude (Opus 5.5, Anthropic) (following one profile, #552).
package com.polysocial.model.user

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile

/**
 * In-memory [PublicProfileRepository] for tests. Put profiles in [profiles], keyed by UID; set
 * [failure] to make every read fail with that result's kind instead. Each call to the reads is
 * recorded in [requestedUids].
 *
 * [observePublicProfile] emits again only after [update], like a listener told of a write: a
 * profile put in [profiles] directly is seen by the next read, but not by a running listener. When
 * [failure] is set at that point, the listener emits that failure and ends, like a failed listener.
 */
class FakePublicProfileRepository(
    val profiles: MutableMap<String, PublicProfile> = mutableMapOf(),
) : PublicProfileRepository {
  /** When set, every read fails: [Failure.Offline] as a `NetworkError`, otherwise unexpected. */
  var failure: Failure? = null

  enum class Failure {
    Offline,
    Unexpected,
  }

  /** The UIDs each call asked for, in call order. */
  val requestedUids = mutableListOf<Collection<String>>()

  /** Bumped by [update], so the running [observePublicProfile] flows read again. */
  private val changes = MutableStateFlow(0)

  /** Stores [profile], or removes [uid]'s when null, and tells the running listeners. */
  fun update(uid: String, profile: PublicProfile?) {
    if (profile == null) profiles.remove(uid) else profiles[uid] = profile
    changes.value++
  }

  override suspend fun getPublicProfile(uid: String): PublicProfileResult {
    requestedUids += listOf(uid)
    return read(uid)
  }

  override fun observePublicProfile(uid: String): Flow<PublicProfileResult> =
      changes
          .map { read(uid) }
          .distinctUntilChanged()
          .transformWhile {
            emit(it)
            failure == null
          }

  private fun read(uid: String): PublicProfileResult =
      when (failure) {
        Failure.Offline -> PublicProfileResult.NetworkError
        Failure.Unexpected -> PublicProfileResult.UnexpectedError
        null -> profiles[uid]?.let { PublicProfileResult.Found(it) } ?: PublicProfileResult.NotFound
      }

  override suspend fun getPublicProfiles(uids: Collection<String>): PublicProfilesResult {
    requestedUids += uids
    return when (failure) {
      Failure.Offline -> PublicProfilesResult.NetworkError
      Failure.Unexpected -> PublicProfilesResult.UnexpectedError
      null ->
          PublicProfilesResult.Found(
              uids.toSet().mapNotNull { uid -> profiles[uid]?.let { uid to it } }.toMap()
          )
    }
  }
}
