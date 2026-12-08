// Contributors: Claude
package com.polysocial.ui.profile

import com.polysocial.model.user.ProfilePhotoRepository
import com.polysocial.model.user.ProfilePhotoResult
import com.polysocial.model.user.PublicProfile
import com.polysocial.ui.common.ShownPhoto
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The photo of this result, to draw; null for every result without one. */
internal fun ProfilePhotoResult.toShownPhoto(): ShownPhoto? =
    (this as? ProfilePhotoResult.Photo)?.let { ShownPhoto(it.jpeg) }

/**
 * The profile photo of the student a screen shows (#453), for its ViewModel: My profile and another
 * student's profile. It reads each version once through [photos] (the device's cache first) in
 * [scope], and [photo] is what the avatar draws.
 */
internal class ProfilePhotoLoader(
    private val photos: ProfilePhotoRepository,
    private val scope: CoroutineScope,
) {
  private val state = MutableStateFlow<ShownPhoto?>(null)

  /** The photo to draw, or null for the initials: no photo, not read yet, or a failed read. */
  val photo: StateFlow<ShownPhoto?> = state.asStateFlow()

  /** The student and photo version last asked for. */
  private var version: Pair<String, Instant?>? = null
  private var failed = false
  private var read: Job? = null

  /**
   * Shows [profile]'s photo: without one, the initials at once, and this device forgets any copy of
   * it ([ProfilePhotoRepository.forgetPhoto]), so a removed photo doesn't stay cached here;
   * otherwise its version, once read. While a new version of the same student's photo is read, the
   * previous one stays; a failed read shows the initials, and showing that version again reads it
   * again. A version already read, or being read, isn't read twice.
   */
  fun show(profile: PublicProfile) = show(profile.uid, profile.photoUpdatedAt)

  /**
   * Shows the initials for the student [uid] whose profile is gone (the server found none), and
   * forgets any copy of their photo on this device, as for a profile without a photo.
   */
  fun gone(uid: String) = show(uid, null)

  private fun show(uid: String, updatedAt: Instant?) {
    val next = uid to updatedAt
    if (next == version && !failed) return
    read?.cancel()
    if (uid != version?.first) state.value = null
    version = next
    failed = false
    if (updatedAt == null) {
      state.value = null
      // Not [read]: showing another version next doesn't stop it, and at worst downloads again.
      scope.launch { photos.forgetPhoto(uid) }
      return
    }
    read = scope.launch {
      val result = photos.readPhoto(uid, updatedAt)
      failed =
          result == ProfilePhotoResult.NetworkError || result == ProfilePhotoResult.UnexpectedError
      state.value = result.toShownPhoto()
    }
  }
}
