// Contributors: OpenAI Codex (offline chat outbox integration, #641).
// Contributors: Claude (Opus 5.5, Anthropic) (drafted the chat message model, #237).
// Contributors: OpenAI Codex (explicit deleted message author, #241).
// Contributors: Claude (Opus 5.5, Anthropic) (a one-to-one chat's messages, #428).
// Contributors: Claude (Opus 5.5, Anthropic) (the unsent text, #435).
package com.polysocial.model.chat

import java.time.Instant

/** Empty senderId written only by account cleanup; it links to no account. */
const val DELETED_MESSAGE_SENDER = ""

/**
 * The text of a message its sender unsent (#365, Architecture Diagram 3.8): the message stays, with
 * its sender and time, and only its text is emptied, so the chat shows "This message was deleted"
 * in its place. No send can store it (a text has 1 to [MAX_MESSAGE_LENGTH] characters), so it can't
 * be forged, and no other field marks an unsent message.
 */
const val UNSENT_MESSAGE_TEXT = ""

/**
 * The most characters a message's text may have, as the Security Rules check. Counted in UTF-16
 * units, like Kotlin's `String.length` and the rules' `size()`, so an emoji counts as 2.
 */
const val MAX_MESSAGE_LENGTH = 1000

/**
 * A chat message, with the same fields in both kinds of chat: a group's, stored as
 * `events/{eventId}/groups/{groupId}/messages/{id}`, and one between two friends, stored as
 * `chats/{pairId}/messages/{id}` (#365), which is its own collection, not a group.
 *
 * @property senderId the sender UID, or [DELETED_MESSAGE_SENDER] after account deletion.
 * @property text what they wrote, 1 to [MAX_MESSAGE_LENGTH] characters, or [UNSENT_MESSAGE_TEXT]
 *   once its sender unsent it (see [isUnsent]).
 * @property createdAt the server time, or Firestore's estimate until the write is confirmed.
 * @property hasPendingWrites whether this device still has a local write for the message.
 */
data class Message(
    val id: String,
    val senderId: String,
    val text: String,
    val createdAt: Instant,
    val hasPendingWrites: Boolean = false,
)

/** Whether its sender unsent this message, which then shows "This message was deleted". */
val Message.isUnsent: Boolean
  get() = text == UNSENT_MESSAGE_TEXT

/** Why a text can't be sent as a message. */
enum class MessageTextError {
  /** Nothing but whitespace (spaces, tabs, line breaks), or nothing at all. */
  BLANK,

  /** Longer than [MAX_MESSAGE_LENGTH] once trimmed. */
  TOO_LONG,
}

/**
 * Checks [text] as [MessageRepository.sendMessage] and [OneToOneChatRepository.sendMessage] do, so
 * a screen can disable Send or explain the limit before sending. The text is trimmed first (leading
 * and trailing whitespace, line breaks included), since that is what gets sent; returns null when
 * the trimmed text can be sent.
 */
fun validateMessageText(text: String): MessageTextError? {
  val trimmed = text.trim()
  return when {
    trimmed.isEmpty() -> MessageTextError.BLANK
    trimmed.length > MAX_MESSAGE_LENGTH -> MessageTextError.TOO_LONG
    else -> null
  }
}
