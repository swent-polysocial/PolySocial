// Contributors: Claude (Opus 5.5, Anthropic) (the read markers' results and the unread rule; the
// Chats icon's dot, #458).
package com.polysocial.model.chat

import java.time.Instant

/**
 * What [OneToOneChatRepository.observeReadChats] and [MessageRepository.observeReadGroupChats]
 * emit.
 */
sealed interface ReadChatsResult {
  /** Nothing has been read yet. Emitted first, unless a newer result already replaced it. */
  data object Loading : ReadChatsResult

  /**
   * The signed-in student's read markers of one kind: the `readUpTo` of each, by its chat's ID (a
   * one-to-one chat's pair ID, or a group chat's [hiddenGroupChatId], the same ID as its
   * delete-for-me marker); empty when they have none. A stored marker that can't be read (a missing
   * or wrong-typed `readUpTo`) is left out, so its chat counts as having no marker. Pass a chat's
   * entry to [isChatUnread].
   *
   * @property fromCache true when they come from Firestore's offline cache, for example while the
   *   device is offline. They may then be out of date.
   */
  data class Success(val readUpTo: Map<String, Instant>, val fromCache: Boolean) : ReadChatsResult

  /** The markers couldn't be read because the server can't be reached. The flow then ends. */
  data object NetworkError : ReadChatsResult

  /**
   * Any other failure, for example nobody signed in, or an association or a deleted account, whose
   * read the Security Rules deny. The flow then ends.
   */
  data object UnexpectedError : ReadChatsResult
}

/** Outcome of [OneToOneChatRepository.markChatRead] and [MessageRepository.markGroupChatRead]. */
sealed interface MarkChatReadResult {
  /**
   * The marker was written to the device's cache, so the markers' listener shows it at once, and
   * Firestore sends it to the server, now or once the device is back online. The server may still
   * refuse it (a newer time already stored, by the student's other device, or a chat they are no
   * longer in): the cache then takes the stored marker back, which the listener shows, and nothing
   * else changes.
   */
  data object Marked : MarkChatReadResult

  /**
   * Nothing was written: nobody signed in, an ID that isn't the student's pair ID or IDs that give
   * no group chat marker ID ([hiddenGroupChatId]), or a database that refused the write at once
   * (for example while the session's cache is cleared, #198).
   */
  data object UnexpectedError : MarkChatReadResult
}

/**
 * Whether a chat shows as unread on the signed-in student's Chats tab (#458, Architecture Diagram
 * 3.13): it has a latest message, that message isn't the student's own (a deleted author's, with an
 * empty sender, counts as another's), and either the student has no read marker on the chat or the
 * message is newer than the marker's `readUpTo`.
 *
 * So a chat the student never opened is unread as soon as someone else wrote in it, also the chats
 * that existed before read markers did; their own message never makes a chat unread; and an unsend
 * keeps its message's time, so it changes nothing.
 *
 * @param readUpTo the `readUpTo` of the student's marker on the chat, or null without one.
 * @param latestMessage the chat's latest message, or null while it has none.
 * @param myUid the signed-in student's UID.
 */
fun isChatUnread(readUpTo: Instant?, latestMessage: Message?, myUid: String): Boolean {
  if (latestMessage == null || latestMessage.senderId == myUid) return false
  return readUpTo == null || latestMessage.createdAt > readUpTo
}

/**
 * The time a chat screen showing [messages] marks it read up to (#458): the latest `createdAt` of a
 * message that isn't the signed-in student's ([myUid]), or null when none is shown, so nothing is
 * written.
 *
 * The student's own messages are left out: a chat whose latest message is theirs is never unread
 * ([isChatUnread]), and their message's time may still be the device's estimate while it is being
 * sent, which can be later than the server's and so be refused. Another student's message comes
 * from the server, with the server's time.
 */
fun readUpToShown(messages: List<Message>, myUid: String?): Instant? =
    messages.filter { it.senderId != myUid }.maxOfOrNull { it.createdAt }

/**
 * Whether the signed-in student ([myUid]) has an unread chat (#458, Architecture Diagram 3.13): the
 * dot on the tab bar's Chats icon. A chat counts when [isChatUnread] says so, as its row on the
 * Chats tab would show it in bold.
 *
 * A kind of chats whose markers are null (they haven't answered, or couldn't be read) counts as
 * read, as its rows do on the Chats tab, so the dot doesn't show for every chat before they answer.
 * A group chat without a marker ID ([hiddenGroupChatId]) has no marker, as on the Chats tab.
 *
 * @param groupChats the group chats the student is in.
 * @param readGroupChats the student's group chat markers, by [hiddenGroupChatId], or null.
 * @param oneToOneChats the one-to-one chats the Chats tab lists: those deleted for the student
 *   (#438) already left out.
 * @param readChats the student's one-to-one chat markers, by pair ID, or null.
 */
fun anyChatUnread(
    groupChats: List<ChatPreview>,
    readGroupChats: Map<String, Instant>?,
    oneToOneChats: List<OneToOneChatPreview>,
    readChats: Map<String, Instant>?,
    myUid: String,
): Boolean {
  val groupUnread =
      readGroupChats != null &&
          groupChats.any { chat ->
            val markerId = hiddenGroupChatId(chat.group.eventId, chat.group.id)
            isChatUnread(markerId?.let(readGroupChats::get), chat.latestMessage, myUid)
          }
  val oneToOneUnread =
      readChats != null &&
          oneToOneChats.any { isChatUnread(readChats[it.chat.id], it.latestMessage, myUid) }
  return groupUnread || oneToOneUnread
}
