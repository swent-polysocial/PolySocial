// Contributors: Claude
package com.polysocial.ui.profile

/** Edit profile's photo (#453): whether there is one, and what is happening to it. */
data class EditPhotoState(
    /** Whether the profile has a photo now, so Change photo and Remove photo are offered. */
    val hasPhoto: Boolean = false,
    val busy: Busy? = null,
    val problem: Problem? = null,
    /** What Try again does after [Problem.OFFLINE] or [Problem.FAILED]; null otherwise. */
    val retry: Retry? = null,
) {
  enum class Busy {
    SAVING,
    REMOVING,
  }

  enum class Problem {
    /**
     * The device is offline: nothing is queued, but a connection lost after the file step may
     * already have changed the photo, so the message only asks to connect and try again.
     */
    OFFLINE,
    FAILED,
    /** The picked or taken file isn't an image the app can use. */
    INVALID_IMAGE,
    CAMERA_DENIED,
    /** No camera app could take a photo, or there was no file to give it. */
    CAMERA_UNAVAILABLE,
    GALLERY_UNAVAILABLE,
  }

  sealed interface Retry {
    /** Uploads [jpeg] again: the photo already prepared, never picked twice. */
    class Upload(val jpeg: ByteArray) : Retry

    data object Remove : Retry
  }
}
