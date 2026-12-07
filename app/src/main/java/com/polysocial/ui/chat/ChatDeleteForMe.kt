// Contributors: Claude
package com.polysocial.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.polysocial.R
import com.polysocial.ui.common.CenteredConfirmationSheet
import com.polysocial.ui.common.NoticeSnackbar
import java.time.Instant

/**
 * Delete for me on the Chats tab (#438, #442): the [chat] the student asked to delete for
 * themselves, and where it stands.
 *
 * @property upTo the time to hide the chat up to, taken from the row when the student asked.
 */
data class ChatDeleteForMe(
    val chat: DeleteForMeChat,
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

/** The chat Delete for me acts on, as its confirmation names it. */
sealed interface DeleteForMeChat {
  /**
   * The one-to-one chat [pairId] (#438).
   *
   * @property firstName the friend's first name as the row named them, or null when it couldn't be
   *   read (or hadn't been yet).
   * @property accountDeleted true when the friend's account was deleted: the chat can't come back.
   */
  data class OneToOne(
      val pairId: String,
      val firstName: String?,
      val accountDeleted: Boolean,
  ) : DeleteForMeChat

  /** The chat of the group [groupId] of the event [eventId] (#442). */
  data class Group(val eventId: String, val groupId: String) : DeleteForMeChat
}

/**
 * Delete for me's confirmation and failure (#438, #442, Figma section 25, "Delete for me ·
 * confirm", "· group row" and "· failed"), from [deleteForMe] alone: the sheet while confirming,
 * whose button calls [onDelete] and whose Cancel calls [onClose]; the notice after a failure, whose
 * Try again calls [onDelete]; nothing otherwise. [modifier] places the notice.
 */
@Composable
internal fun DeleteForMe(
    deleteForMe: ChatDeleteForMe?,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
  when (deleteForMe?.stage) {
    ChatDeleteForMe.Stage.CONFIRMING -> DeleteForMeSheet(deleteForMe, onDelete, onClose)
    ChatDeleteForMe.Stage.OFFLINE,
    ChatDeleteForMe.Stage.FAILED ->
        NoticeSnackbar(
            message =
                stringResource(
                    if (deleteForMe.stage == ChatDeleteForMe.Stage.OFFLINE)
                        R.string.chats_delete_for_me_offline
                    else R.string.chats_delete_for_me_failed
                ),
            action = stringResource(R.string.chats_delete_for_me_try_again),
            onAction = onDelete,
            onDismiss = onClose,
            tag = ChatsTags.DELETE_FOR_ME_NOTICE,
            actionTag = ChatsTags.DELETE_FOR_ME_TRY_AGAIN,
            modifier = modifier,
        )
    ChatDeleteForMe.Stage.DELETING,
    null -> Unit
  }
}

/**
 * The confirmation (Figma "Delete for me · confirm"): "Léa isn't told…" names the friend; a friend
 * whose name couldn't be read is "the other student", and a deleted account's chat can't come back.
 * A group chat's says the group isn't told (Figma "Delete for me · group row").
 */
@Composable
private fun DeleteForMeSheet(
    deleteForMe: ChatDeleteForMe,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
  CenteredConfirmationSheet(
      icon = R.drawable.ic_chats_delete_for_me,
      title = stringResource(R.string.chats_delete_for_me_title),
      body =
          when (val chat = deleteForMe.chat) {
            is DeleteForMeChat.OneToOne -> oneToOneBody(chat)
            is DeleteForMeChat.Group -> stringResource(R.string.chats_delete_for_me_body_group)
          },
      confirm = stringResource(R.string.chats_delete_for_me),
      keep = R.string.chats_delete_for_me_cancel,
      confirmTag = ChatsTags.DELETE_FOR_ME_CONFIRM,
      keepTag = ChatsTags.DELETE_FOR_ME_CANCEL,
      onConfirm = onDelete,
      onKeep = onClose,
  )
}

/**
 * "Léa isn't told…", the other student's when the name couldn't be read, or a deleted account's.
 */
@Composable
private fun oneToOneBody(chat: DeleteForMeChat.OneToOne): String {
  val firstName = chat.firstName
  return when {
    chat.accountDeleted -> stringResource(R.string.chats_delete_for_me_body_deleted)
    firstName == null -> stringResource(R.string.chats_delete_for_me_body)
    else -> stringResource(R.string.chats_delete_for_me_body_named, firstName)
  }
}
