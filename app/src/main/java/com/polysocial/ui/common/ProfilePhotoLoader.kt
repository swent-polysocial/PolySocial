// Contributors: Claude
package com.polysocial.ui.common

import com.polysocial.model.user.ProfilePhotoRepository
import com.polysocial.model.user.ProfilePhotoResult
import com.polysocial.model.user.PublicProfile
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
 * One student's profile photo as a screen shows it (#453), for [ProfilePhotoLoader]. It reads each
 * version of [uid]'s photo once through [photos] (the device's cache first) in [scope], and gives
 * [publish] what the avatar draws: the photo, or null for the initials.
 */
private class StudentPhoto(
    val uid: String,
    private val photos: ProfilePhotoRepository,
    private val scope: CoroutineScope,
    private val publish: (ShownPhoto?) -> Unit,
) {
  private var asked = false
  private var updatedAt: Instant? = null
  private var failed = false
  private var read: Job? = null

  /**
   * Shows the version [version]: without one, the initials at once, and this device forgets any
   * copy of the photo ([ProfilePhotoRepository.forgetPhoto]); otherwise that version, once read.
   * While a new version is read, the previous one stays; a failed read shows the initials, and
   * showing that version again reads it again. A version already read, or being read, isn't read
   * twice.
   */
  fun show(version: Instant?) {
    if (asked && version == updatedAt && !failed) return
    read?.cancel()
    asked = true
    updatedAt = version
    failed = false
    if (version == null) {
      publish(null)
      // Not [read]: showing another version next doesn't stop it, and at worst downloads again.
      scope.launch { photos.forgetPhoto(uid) }
      return
    }
    read = scope.launch {
      val result = photos.readPhoto(uid, version)
      failed =
          result == ProfilePhotoResult.NetworkError || result == ProfilePhotoResult.UnexpectedError
      publish(result.toShownPhoto())
    }
  }

  /** Stops a read in flight, whose answer then never shows: the student is no longer shown. */
  fun stop() {
    read?.cancel()
  }
}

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

  /** The student last asked for. */
  private var student: StudentPhoto? = null

  /**
   * Shows [profile]'s photo: without one, the initials at once, and this device forgets any copy of
   * it ([ProfilePhotoRepository.forgetPhoto]), so a removed photo doesn't stay cached here;
   * otherwise its version, once read. While a new version of the same student's photo is read, the
   * previous one stays; a failed read shows the initials, and showing that version again reads it
   * again. A version already read, or being read, isn't read twice.
   */
  fun show(profile: PublicProfile) = studentPhoto(profile.uid).show(profile.photoUpdatedAt)

  /**
   * Shows the initials for the student [uid] whose profile is gone (the server found none), and
   * forgets any copy of their photo on this device, as for a profile without a photo.
   */
  fun gone(uid: String) = studentPhoto(uid).show(null)

  /** [uid]'s photo: another student's replaces the previous one, whose photo stops showing. */
  private fun studentPhoto(uid: String): StudentPhoto =
      student?.takeIf { it.uid == uid }
          ?: run {
            student?.stop()
            state.value = null
            StudentPhoto(uid, photos, scope) { state.value = it }.also { student = it }
          }
}
