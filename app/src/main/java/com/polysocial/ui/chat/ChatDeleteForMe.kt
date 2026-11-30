// Contributors: Claude
package com.polysocial.ui.chat

import java.time.Instant

/**
 * Delete for me on the Chats tab (#438): the one-to-one chat [pairId] the student asked to delete
 * for themselves, and where it stands.
 *
 * @property firstName the friend's first name as the row named them, or null when it couldn't be
 *   read (or hadn't been yet).
 * @property accountDeleted true when the friend's account was deleted: the chat can't come back.
 * @property upTo the time to hide the chat up to, taken from the row when the student asked.
 */
data class ChatDeleteForMe(
    val pairId: String,
    val firstName: String?,
    val accountDeleted: Boolean,
    val upTo: Instant,
    val stage: Stage,
) {
  /** Where the deletion stands. */
  enum class Stage {
    /** The confirmation sheet is open. */
    CONFIRMING,

    /** The chat is being hidden: nothing shows, and the row leaves once its marker is seen. */
    DELETING,

    /** Refused offline: "You're offline. Couldn't delete the chat.", with Try again. */
    OFFLINE,

    /** Any other failure: "Couldn't delete the chat", with Try again. */
    FAILED,
  }
}
