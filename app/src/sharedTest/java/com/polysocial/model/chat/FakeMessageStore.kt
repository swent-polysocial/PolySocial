// Contributors: Claude (Opus 5.5, Anthropic) (the stored messages, their order, IDs and server
// times, in FakeMessageRepository, #237).
// Contributors: OpenAI Codex (modeled same-ID retries in the chat fake, #238).
// Contributors: Claude (Opus 5.5, Anthropic) (moved them out of FakeMessageRepository, so the
// one-to-one chat fake shares them, #428).
// Contributors: Claude (Opus 5.5, Anthropic) (unsending a stored message, #435; its checks
// shared with the group chat fake, #439).
// Contributors: Claude (Opus 5.5, Anthropic) (a stored ID replaced, as in Firestore, #642).
package com.polysocial.model.chat

import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * The stored messages of the in-memory chats of a chat fake ([FakeMessageRepository],
 * [FakeOneToOneChatRepository]), each chat identified by a [K] of that fake: what the server holds
 * once a send got through the fake's checks.
 *
 * Messages are listed oldest first, then by ID for equal times, as Firestore orders them. Messages
 * [add] stores get the IDs `message-1`, `message-2`… and deterministic server times that put them
 * last, as the server's time would: n seconds after 2030-01-01 12:00 UTC for the n-th, or 1 s after
 * the chat's latest message when that is later.
 */
class FakeMessageStore<K> {
  private val messages = MutableStateFlow<Map<K, List<Message>>>(emptyMap())

  private var sent = 0

  /** The stored messages of [chat], oldest first. */
  fun messagesOf(chat: K): List<Message> = messages.value[chat].orEmpty()

  /** The messages of [chat], oldest first, each time any chat's messages change. */
  fun observe(chat: K): Flow<List<Message>> = messages.map { it[chat].orEmpty() }

  /**
   * Stores [message] in [chat] directly, in its place by time. A message with the same ID is
   * replaced, as Firestore replaces a document (#642: a queued message, then confirmed).
   */
  fun store(chat: K, message: Message) {
    val stored = messagesOf(chat).filterNot { it.id == message.id } + message
    messages.value +=
        chat to stored.sortedWith(compareBy<Message> { it.createdAt }.thenBy { it.id })
  }

  /**
   * What the send transaction answers when [chat] already holds a message under [messageId]:
   * [SendMessageResult.Sent] when it has the same [senderId] and [text], so a retry of a stored
   * draft adds nothing, and [SendMessageResult.UnexpectedError] otherwise, without changing it.
   * Null when [messageId] is null or holds nothing, so the message is new.
   */
  fun retryOf(chat: K, senderId: String, text: String, messageId: String?): SendMessageResult? {
    val previous = messagesOf(chat).firstOrNull { it.id == messageId } ?: return null
    return if (previous.senderId == senderId && previous.text == text) SendMessageResult.Sent
    else SendMessageResult.UnexpectedError
  }

  /**
   * What the unsend transaction does once [uid] can read [chat] (#435, #439): a missing message
   * [id] or another sender's is [UnsendMessageResult.UnexpectedError] and one already unsent is
   * [UnsendMessageResult.Unsent], both without a write; otherwise the write needs [allowed] (the
   * Security Rules' check: the friendship, or membership), and empties the text ([unsend]).
   */
  fun unsendAs(chat: K, uid: String, id: String, allowed: () -> Boolean): UnsendMessageResult {
    val stored =
        messagesOf(chat).firstOrNull { it.id == id } ?: return UnsendMessageResult.UnexpectedError
    return when {
      stored.senderId != uid -> UnsendMessageResult.UnexpectedError
      stored.isUnsent -> UnsendMessageResult.Unsent
      !allowed() -> UnsendMessageResult.UnexpectedError
      else -> {
        unsend(chat, id)
        UnsendMessageResult.Unsent
      }
    }
  }

  /**
   * Empties the text of the stored message [id] of [chat] ([UNSENT_MESSAGE_TEXT]), keeping its
   * sender, time and place. The caller checked that it exists and may be unsent.
   */
  fun unsend(chat: K, id: String) {
    messages.value +=
        chat to
            messagesOf(chat).map { if (it.id == id) it.copy(text = UNSENT_MESSAGE_TEXT) else it }
  }

  /**
   * Stores a new message [senderId] sent with [text] in [chat], as the newest at the server's time,
   * under [messageId] or, when it is null, the next generated ID. The caller checked everything
   * else first, [retryOf] included.
   */
  fun add(chat: K, senderId: String, text: String, messageId: String?) {
    sent++
    // Like the server's time, after every message already stored in the chat.
    val afterLatest = messagesOf(chat).lastOrNull()?.createdAt?.plusSeconds(1)
    val createdAt = listOfNotNull(FIRST_SENT_AT.plusSeconds(sent.toLong()), afterLatest).max()
    store(chat, Message(messageId ?: "message-$sent", senderId, text, createdAt))
  }

  private companion object {
    val FIRST_SENT_AT: Instant = Instant.parse("2030-01-01T12:00:00Z")
  }
}
