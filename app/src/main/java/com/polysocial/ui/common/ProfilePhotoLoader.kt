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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The photo of this result, to draw; null for every result without one. */
internal fun ProfilePhotoResult.toShownPhoto(): ShownPhoto? =
    (this as? ProfilePhotoResult.Photo)?.let { ShownPhoto(it.jpeg) }

/**
 * One student's profile photo as a screen shows it (#453), the part [ProfilePhotoLoader] (one
 * student) and [ProfilePhotoListLoader] (a list, #666) share. It reads each version of [uid]'s
 * photo once through [photos] (the device's cache first) in [scope], and gives [publish] what the
 * avatar draws: the photo, or null for the initials.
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
   * While a new version is read, the previous one stays; a failed read shows the initials. A
   * version already read, or being read, isn't read twice, except a failed read when [retryFailed].
   */
  fun show(version: Instant?, retryFailed: Boolean) {
    if (asked && version == updatedAt && !(failed && retryFailed)) return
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
  fun show(profile: PublicProfile) =
      studentPhoto(profile.uid).show(profile.photoUpdatedAt, retryFailed = true)

  /**
   * Shows the initials for the student [uid] whose profile is gone (the server found none), and
   * forgets any copy of their photo on this device, as for a profile without a photo.
   */
  fun gone(uid: String) = studentPhoto(uid).show(null, retryFailed = true)

  /** [uid]'s photo: another student's replaces the previous one, whose photo stops showing. */
  private fun studentPhoto(uid: String): StudentPhoto =
      student?.takeIf { it.uid == uid }
          ?: run {
            student?.stop()
            state.value = null
            StudentPhoto(uid, photos, scope) { state.value = it }.also { student = it }
          }
}

/**
 * The profile photos of the students a list shows (#666): the Friends list, the group roster and
 * the Chats tab's one-to-one rows, which Search chats shares. Each student is loaded as
 * [ProfilePhotoLoader] loads one, from the [PublicProfile] the screen already read, so no profile
 * is read again: each version is read once through [repository] (the device's cache first, then
 * Storage) in [scope], at most one read per student at a time, and [photos] holds what each row's
 * avatar draws. Use it from the main thread, as a ViewModel does; the reads stop with [scope], so
 * with the screen's ViewModel.
 */
internal class ProfilePhotoListLoader(
    private val repository: ProfilePhotoRepository,
    private val scope: CoroutineScope,
) {
  private val state = MutableStateFlow<Map<String, ShownPhoto>>(emptyMap())

  /**
   * Each shown student's photo, by UID; a student without one shows the initials: no photo, not
   * read yet, a failed read, or a student no longer shown. A row looks its student up by UID, so it
   * never shows another student's photo.
   */
  val photos: StateFlow<Map<String, ShownPhoto>> = state.asStateFlow()

  private val students = mutableMapOf<String, StudentPhoto>()

  /**
   * Shows the photos of the students in [profiles], each the version its profile names, and the
   * initials for those in [gone], whose profile the server no longer finds (a profile in [profiles]
   * wins). As on a profile screen, a student without a photo, or gone, shows the initials at once
   * and this device forgets any copy of their photo, once while they stay shown so; a new version
   * keeps the previous photo until it is read, and a failed read shows the initials. A student
   * already shown at that version isn't read again, unless their last read failed and
   * [retryFailed]: pass it when the list loads again (Retry, a fresh list from the server, a
   * reconnection), not on every update. Every other student is no longer shown: their read stops
   * and their photo is dropped, without forgetting anything, since a profile that couldn't be read
   * says nothing about the photo.
   */
  fun show(
      profiles: Collection<PublicProfile>,
      gone: Collection<String> = emptyList(),
      retryFailed: Boolean = false,
  ) {
    val versions: Map<String, Instant?> =
        gone.associateWith { null } + profiles.associate { it.uid to it.photoUpdatedAt }
    (students.keys - versions.keys).forEach { uid -> students.remove(uid)?.stop() }
    state.update { shown -> shown.filterKeys(versions::containsKey) }
    for ((uid, updatedAt) in versions) {
      students
          .getOrPut(uid) {
            StudentPhoto(uid, repository, scope) { photo ->
              state.update { shown -> if (photo == null) shown - uid else shown + (uid to photo) }
            }
          }
          .show(updatedAt, retryFailed)
    }
  }
}
