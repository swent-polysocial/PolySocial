// Contributors: OpenAI Codex (offline chat outbox integration, #641).
// Contributors: Claude (Opus 5.5, Anthropic) (drafted the group chat repository contract, #237).
// Contributors: OpenAI Codex (added the retry ID and removed its legacy Kotlin bridge, #238).
// Contributors: Claude (Fable 5.2, Anthropic) (a group's latest message, for the chat list, #363).
// Contributors: Claude (Opus 5.5, Anthropic) (the results shared with one-to-one chats, #428).
// Contributors: Claude (Opus 5.5, Anthropic) (the unsend result, #435; a group chat's unsend,
// #439).
// Contributors: Claude (Opus 5.5, Anthropic) (group chats' read markers, #458).
package com.polysocial.model.chat

import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** What [MessageRepository.observeMessages] and [OneToOneChatRepository.observeMessages] emit. */
sealed interface MessagesResult {
  /** Nothing has been read yet. Emitted first, unless a newer result already replaced it. */
  data object Loading : MessagesResult

  /**
   * The chat's messages, oldest first by the server's time. A stored message that can't be read (a
   * missing or wrong-typed field) is skipped. A message queued on this device carries
   * [Message.hasPendingWrites] until the server confirms it.
   *
   * @property fromCache true when the messages come from Firestore's offline cache, for example
   *   while the device is offline. They may then be out of date.
   */
  data class Success(val messages: List<Message>, val fromCache: Boolean) : MessagesResult

  /** The messages couldn't be read because the server can't be reached. The flow then ends. */
  data object NetworkError : MessagesResult

  /**
   * Any other failure, for example nobody signed in, or a student who can't read the chat: not a
   * member of the group, or not one of the pair of a one-to-one chat. A student who leaves a group
   * while listening gets it only at the chat's next change (see
   * [MessageRepository.observeMessages]). The flow then ends.
   */
  data object UnexpectedError : MessagesResult
}

/**
 * What [MessageRepository.observeLatestMessage] and [OneToOneChatRepository.observeLatestMessage]
 * emit.
 */
sealed interface LatestMessageResult {
  /** Nothing has been read yet. Emitted first, unless a newer result already replaced it. */
  data object Loading : LatestMessageResult

  /**
   * The chat's latest message by the server's time, or null when the chat has no message yet. A
   * latest message that can't be read (a missing or wrong-typed field) also reads as null.
   *
   * @property fromCache true when it comes from Firestore's offline cache, like
   *   [MessagesResult.Success.fromCache].
   */
  data class Success(val message: Message?, val fromCache: Boolean) : LatestMessageResult

  /** The message couldn't be read because the server can't be reached. The flow then ends. */
  data object NetworkError : LatestMessageResult

  /**
   * Any other failure, for example nobody signed in, or a student who can't read the chat, like
   * [MessagesResult.UnexpectedError]. The flow then ends.
   */
  data object UnexpectedError : LatestMessageResult
}

/**
 * The newest of these messages as a [LatestMessageResult], with the same loading and failure
 * states: the last one, since [MessagesResult.Success.messages] are oldest first.
 */
fun MessagesResult.toLatestMessage(): LatestMessageResult =
    when (this) {
      MessagesResult.Loading -> LatestMessageResult.Loading
      is MessagesResult.Success -> LatestMessageResult.Success(messages.lastOrNull(), fromCache)
      MessagesResult.NetworkError -> LatestMessageResult.NetworkError
      MessagesResult.UnexpectedError -> LatestMessageResult.UnexpectedError
    }

/** Outcome of [MessageRepository.sendMessage] and [OneToOneChatRepository.sendMessage]. */
sealed interface SendMessageResult {
  /** The server stored the message or had already stored this draft under the same ID. */
  data object Sent : SendMessageResult

  /** The outbox owns the draft and will report its result after reconciliation. */
  data object Queued : SendMessageResult

  /** The text can't be sent (see [validateMessageText]). Nothing was written. */
  data class Invalid(val error: MessageTextError) : SendMessageResult

  /**
   * The server could not confirm the write. Nothing was queued. Retrying the same draft with its
   * original message ID can't duplicate the message.
   */
  data object NetworkError : SendMessageResult

  /**
   * Any other failure, for example nobody signed in, or a write the Security Rules deny because the
   * student isn't a member of the group or, in a one-to-one chat, the two aren't friends. Nothing
   * was written.
   */
  data object UnexpectedError : SendMessageResult
}

/** Outcome of [OneToOneChatRepository.unsendMessage] and [MessageRepository.unsendMessage]. */
sealed interface UnsendMessageResult {
  /** The message's text is now [UNSENT_MESSAGE_TEXT], or already was. */
  data object Unsent : UnsendMessageResult

  /** The server could not be reached. Nothing was written or queued. */
  data object NetworkError : UnsendMessageResult

  /**
   * Any other failure, for example a message that doesn't exist or isn't the student's, or a write
   * the Security Rules deny because the two students aren't friends any more or the student isn't
   * in the group any more. Nothing was written.
   */
  data object UnexpectedError : UnsendMessageResult
}

/**
 * Stores a group's chat (#237) in `events/{eventId}/groups/{groupId}/messages/{id}`: each message
 * has its sender's UID, its text and the server's time.
 *
 * Only the group's members read and send, each message as themselves, and nobody deletes one; the
 * only edit is a member unsending their own message ([unsendMessage], #439). Associations never
 * reach messages. The Security Rules enforce it, so a non-member's read, send or unsend fails with
 * an `UnexpectedError`.
 *
 * It also stores the student's delete-for-me markers on their group chats (#441), in their own
 * `users/{uid}/hiddenGroupChats`: [observeHiddenGroupChats] and [hideGroupChat], the group chats'
 * counterparts of the one-to-one chats' ([OneToOneChatRepository.observeHiddenChats]), as
 * [unsendMessage] is of [OneToOneChatRepository.unsendMessage]. Likewise its read markers (#458),
 * in `users/{uid}/readGroupChats`: [observeReadGroupChats] and [markGroupChatRead].
 *
 * All callers compile with the app, so the default argument needs only the interface's JVM
 * implementation.
 */
@JvmDefaultWithoutCompatibility
interface MessageRepository {
  /**
   * Observes the messages of the group [groupId] of the event [eventId], oldest first by the
   * server's time.
   *
   * The flow emits [MessagesResult.Loading], then on every change, including from the offline
   * cache. A slow collector gets only the latest result. It ends after a
   * [MessagesResult.NetworkError] or [MessagesResult.UnexpectedError], which is always delivered.
   * Cancelling the collection stops listening. The user is read when collection starts.
   *
   * Leaving the group doesn't end the flow at once: Firestore revokes the listener only when the
   * chat next changes (a new message), and then the flow ends with [MessagesResult.UnexpectedError]
   * without that message. To notice that the student left, observe their group instead
   * (`GroupRepository.observeMyGroup`).
   */
  fun observeMessages(eventId: String, groupId: String): Flow<MessagesResult>

  /**
   * Observes only the latest message of the group [groupId] of the event [eventId], for a chat
   * list's preview (#363): it reads one message, not the whole chat.
   *
   * The flow emits and ends like [observeMessages], with its own results, and reacts the same way
   * when the student leaves the group.
   */
  fun observeLatestMessage(eventId: String, groupId: String): Flow<LatestMessageResult>

  /**
   * Sends [text] to the group [groupId] of the event [eventId] as the signed-in student.
   *
   * The text is trimmed first (leading and trailing whitespace, line breaks included) and stored
   * trimmed. Before anything is written, it checks, in this order: the trimmed text
   * ([SendMessageResult.Invalid] when blank or too long, see [validateMessageText]), the IDs and
   * the signed-in user ([SendMessageResult.UnexpectedError]), and the connection
   * ([SendMessageResult.NetworkError] offline). Offline, the message is refused rather than queued
   * (#228): Firestore would otherwise keep the write until the device is back online, and a chat
   * waiting for it would never finish sending.
   *
   * For a retryable send, generate a Firestore document ID such as `UUID.randomUUID().toString()`
   * for each new draft. Reuse it on Try again while the trimmed text is unchanged. If the student
   * changes that text, use a new ID. If the original send already reached the server, its message
   * remains in the chat. An existing ID returns [SendMessageResult.Sent] only if it holds the same
   * sender and trimmed text, and [SendMessageResult.UnexpectedError] otherwise.
   *
   * A null [messageId] gets a fresh repository-generated ID on every call, so such calls cannot
   * deduplicate a retry.
   */
  suspend fun sendMessage(
      eventId: String,
      groupId: String,
      text: String,
      messageId: String? = null,
  ): SendMessageResult

  /**
   * Unsends the signed-in student's message [messageId] of the group [groupId] of the event
   * [eventId] (#439, decided in #365): its text becomes [UNSENT_MESSAGE_TEXT] for every member, and
   * its sender, time and place in the chat stay. Every member's message listener and latest message
   * ([observeLatestMessage]) then receive it with the empty text ([Message.isUnsent]).
   *
   * The IDs and the signed-in user are checked first ([UnsendMessageResult.UnexpectedError]), then
   * the connection ([UnsendMessageResult.NetworkError] offline, never queued).
   *
   * Then one transaction, tried once, reads the message: one that is missing, can't be read or
   * isn't the student's (another member's, or one whose author's account was deleted) is
   * [UnsendMessageResult.UnexpectedError]; one already unsent is [UnsendMessageResult.Unsent]
   * without a write (a retry after a lost answer); otherwise only its text is emptied. The Security
   * Rules allow it only while the student is a member of the group, so after leaving it (or once
   * the group is deleted) it is [UnsendMessageResult.UnexpectedError] and nothing changes;
   * rejoining allows it again. A member removed from a private event keeps their group (#295), so
   * they can still unsend.
   *
   * An attempt that read the message and then failed for any reason but being offline runs once
   * more, as for [OneToOneChatRepository.unsendMessage]: the student's other device may have unsent
   * the same message in between, and the rerun finds it unsent and writes nothing.
   */
  suspend fun unsendMessage(
      eventId: String,
      groupId: String,
      messageId: String,
  ): UnsendMessageResult

  /**
   * Observes the signed-in student's delete-for-me markers on their group chats (#441, Architecture
   * Diagram 3.8): the `hiddenUpTo` of each group chat they deleted for themselves
   * ([hideGroupChat]), by its [hiddenGroupChatId], `{eventId}~{groupId}`. One listener on their own
   * `users/{uid}/hiddenGroupChats`, which only they can read, so the other members never learn of a
   * marker. A group chat is off their Chats list while [isChatHidden], with no friendship, says so;
   * its marker stays when the chat comes back with a new message, until the next [hideGroupChat]
   * moves it forward or the student leaves the group: `GroupRepository.leaveGroup` deletes it, so a
   * rejoined group's chat is listed again at once.
   *
   * The flow emits and ends like [OneToOneChatRepository.observeHiddenChats], with the same
   * results: [HiddenChatsResult.Loading], then on every change, including from the offline cache
   * and when only `fromCache` changes; it ends after a [HiddenChatsResult.NetworkError] or
   * [HiddenChatsResult.UnexpectedError], which is always delivered. Cancelling the collection stops
   * listening. The user is read when collection starts.
   */
  fun observeHiddenGroupChats(): Flow<HiddenChatsResult>

  /**
   * Deletes the chat of the group [groupId] of the event [eventId] for the signed-in student only
   * (#441): stores their marker `users/{uid}/hiddenGroupChats/{eventId}~{groupId}` with exactly
   * `hiddenUpTo`, [upTo]: the `createdAt` of the latest message the chat's row showed or, for a
   * group chat without a message, the group's `createdAt`, so its first message brings it back. The
   * group, its messages and the other members' lists don't change.
   *
   * The IDs and the signed-in user are checked first ([HideChatResult.UnexpectedError]: the IDs
   * must give a marker ID, see [hiddenGroupChatId]), then the connection
   * ([HideChatResult.NetworkError] offline, never queued).
   *
   * Then one transaction, tried once, reads the stored marker: one already at [upTo] or later (the
   * student's other device hid the chat from a newer row, or a retry after a lost answer) is
   * [HideChatResult.Hidden] without a write, so the marker only moves forward; otherwise it sets
   * exactly `hiddenUpTo`. The Security Rules accept that write only for a group that exists and
   * lists the student, and a time no later than the server's, so anything else (a group they left,
   * or an association or a deleted account) is [HideChatResult.UnexpectedError] and nothing is
   * written.
   *
   * An attempt that read the marker and then failed for any reason but being offline runs once
   * more, as for [OneToOneChatRepository.hideChat]: the student's other device may have moved the
   * marker forward in between, which the rules refuse as moving it back, and the rerun reads the
   * newer time and writes nothing ([HideChatResult.Hidden]).
   */
  suspend fun hideGroupChat(eventId: String, groupId: String, upTo: Instant): HideChatResult

  /**
   * Observes the signed-in student's read markers on their group chats (#458): the `readUpTo` of
   * each group chat they opened ([markGroupChatRead]), by its [hiddenGroupChatId],
   * `{eventId}~{groupId}`. One listener on their own `users/{uid}/readGroupChats`, which only they
   * can read. A group chat shows as unread while [isChatUnread] says so. Leaving the group deletes
   * its marker, so a rejoined group's chat has none.
   *
   * The flow emits and ends like [OneToOneChatRepository.observeReadChats], with the same results.
   */
  fun observeReadGroupChats(): Flow<ReadChatsResult>

  /**
   * Marks the chat of the group [groupId] of the event [eventId] read for the signed-in student up
   * to [upTo], the `createdAt` of the latest message the chat screen showed them (#458): stores
   * their marker `users/{uid}/readGroupChats/{eventId}~{groupId}` with exactly `readUpTo`.
   *
   * The IDs and the signed-in user are checked first ([MarkChatReadResult.UnexpectedError]: the IDs
   * must give a marker ID, see [hiddenGroupChatId]); then it writes as
   * [OneToOneChatRepository.markChatRead] does, without reading or waiting for the server, so
   * offline it is queued. The Security Rules accept it only for a group that lists the student and
   * a time no later than the server's and no earlier than the stored one; a refused write is not
   * reported, and the cache takes the stored marker back.
   */
  fun markGroupChatRead(eventId: String, groupId: String, upTo: Instant): MarkChatReadResult
}
