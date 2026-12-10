// Contributors: Claude; Claude (Opus 5.5, Anthropic) (the shared listing filters, #458, #442).
package com.polysocial.model.chat

import com.polysocial.model.event.isReadableEventId
import com.polysocial.model.friend.Friendship
import com.polysocial.model.friend.FriendshipStatus
import com.polysocial.model.qr.RESERVED_ID
import java.time.Instant

/**
 * What [OneToOneChatRepository.observeHiddenChats] and [MessageRepository.observeHiddenGroupChats]
 * emit.
 */
sealed interface HiddenChatsResult {
  /** Nothing has been read yet. Emitted first, unless a newer result already replaced it. */
  data object Loading : HiddenChatsResult

  /**
   * The signed-in student's delete-for-me markers of one kind: the `hiddenUpTo` of each, by its
   * chat's ID (a one-to-one chat's pair ID, or a group chat's [hiddenGroupChatId]); empty when they
   * have none. A stored marker that can't be read (a missing or wrong-typed `hiddenUpTo`) is left
   * out, so its chat stays listed. Pass a chat's entry to [isChatHidden].
   *
   * @property fromCache true when they come from Firestore's offline cache, for example while the
   *   device is offline. They may then be out of date.
   */
  data class Success(val hiddenUpTo: Map<String, Instant>, val fromCache: Boolean) :
      HiddenChatsResult

  /** The markers couldn't be read because the server can't be reached. The flow then ends. */
  data object NetworkError : HiddenChatsResult

  /**
   * Any other failure, for example nobody signed in, or an association or a deleted account, whose
   * read the Security Rules deny. The flow then ends.
   */
  data object UnexpectedError : HiddenChatsResult
}

/** Outcome of [OneToOneChatRepository.hideChat] and [MessageRepository.hideGroupChat]. */
sealed interface HideChatResult {
  /**
   * The student's marker on the chat now holds the time given, or already held it or a later one.
   * The chat leaves their list when the markers' listener sees the marker
   * ([OneToOneChatRepository.observeHiddenChats], [MessageRepository.observeHiddenGroupChats]).
   */
  data object Hidden : HideChatResult

  /**
   * The server couldn't be reached or couldn't confirm the write. Nothing was queued; hiding again
   * is safe (a marker already that far is left as it is).
   */
  data object NetworkError : HideChatResult

  /**
   * Any other failure, for example nobody signed in, an ID that isn't the student's pair ID or IDs
   * that give no group chat marker ID ([hiddenGroupChatId]), or a write the Security Rules deny: a
   * chat that doesn't exist, a group that doesn't list the student, a time later than the server's,
   * or an association or a deleted account. Nothing was written.
   */
  data object UnexpectedError : HideChatResult
}

/**
 * The time to delete a one-to-one chat for the signed-in student up to (#365, Architecture Diagram
 * 3.8, "Delete for me"): the `hiddenUpTo` that `OneToOneChatRepository.hideChat` stores, picked
 * from what the chat's row showed. It is the later of [latestMessage]'s `createdAt` and, while the
 * two are friends ([friendship] accepted), the friendship's `acceptedAt`: a chat back on the list
 * after the two became friends again has no newer message, so the message's time alone would hide
 * nothing.
 *
 * A read-only chat (no friendship, or a request still pending) and a chat whose other account was
 * deleted are hidden up to their latest message's time. Times the row showed, never the time of the
 * deletion: a message stored between the row's last update and the deletion stays listed.
 *
 * @param latestMessage the row's latest message: a one-to-one chat is listed only once it has one.
 * @param friendship the pair's friendship as the row's screen last read it, or null when there is
 *   none.
 */
fun hideChatUpTo(latestMessage: Message, friendship: Friendship?): Instant {
  val acceptedAt = friendship.acceptedAtWhileFriends()
  return if (acceptedAt == null) latestMessage.createdAt
  else maxOf(latestMessage.createdAt, acceptedAt)
}

/**
 * Whether a chat is off the signed-in student's Chats list because they deleted it for themselves
 * (#365): they have a marker on it ([hiddenUpTo]), its latest message, if any, is no newer than the
 * marker, and neither is the `acceptedAt` of [friendship] when it is accepted. So a new message
 * from either student brings the chat back, and so does becoming friends again after unfriending,
 * without a message. An unsent message keeps its time and a pending request has no `acceptedAt`, so
 * neither does. Whether a chat without a message is listed at all is the caller's rule, not this
 * one's (a one-to-one chat is listed only once it has a message).
 *
 * A group chat (#441) calls it with a null [friendship]: only its latest message brings it back. A
 * one-to-one chat always passes its pair's friendship, read with the row, so a chat back after
 * becoming friends again isn't kept off the list.
 *
 * @param hiddenUpTo the `hiddenUpTo` of the student's marker on the chat, or null without one.
 * @param latestMessage the chat's latest message, or null while it has none.
 * @param friendship the pair's friendship of a one-to-one chat, or null when there is none.
 */
fun isChatHidden(
    hiddenUpTo: Instant?,
    latestMessage: Message?,
    friendship: Friendship?,
): Boolean {
  if (hiddenUpTo == null) return false
  val messageAt = latestMessage?.createdAt
  val acceptedAt = friendship.acceptedAtWhileFriends()
  return (messageAt == null || messageAt <= hiddenUpTo) &&
      (acceptedAt == null || acceptedAt <= hiddenUpTo)
}

/**
 * The one-to-one chats the Chats tab lists, and the Chats icon's dot counts: [previews] without
 * those the student deleted for themselves ([isChatHidden], with their marker in [hiddenUpTo] by
 * pair ID and the pair's friendship in [friendships]). The one place this filter lives, so the tab
 * and the dot can't disagree.
 */
fun visibleOneToOneChats(
    previews: List<OneToOneChatPreview>,
    hiddenUpTo: Map<String, Instant>,
    friendships: Map<String, Friendship>,
): List<OneToOneChatPreview> = previews.filterNot {
  isChatHidden(hiddenUpTo[it.chat.id], it.latestMessage, friendships[it.chat.id])
}

/**
 * The group chats the Chats tab lists, and the Chats icon's dot counts (#442): [chats] without
 * those the student deleted for themselves, by their marker in [hiddenUpTo] under
 * [hiddenGroupChatId], with no friendship. The one place this filter lives, as for
 * [visibleOneToOneChats].
 */
fun visibleGroupChats(
    chats: List<ChatPreview>,
    hiddenUpTo: Map<String, Instant>,
): List<ChatPreview> = chats.filterNot {
  isChatHidden(
      hiddenGroupChatId(it.group.eventId, it.group.id)?.let(hiddenUpTo::get),
      it.latestMessage,
      friendship = null,
  )
}

/** The friendship's `acceptedAt` while it is accepted, null for none or a pending request. */
private fun Friendship?.acceptedAtWhileFriends(): Instant? =
    this?.takeIf { it.status == FriendshipStatus.ACCEPTED }?.acceptedAt

/** Joins a group chat marker's two IDs; the Security Rules split the ID on it. */
private const val GROUP_CHAT_ID_SEPARATOR = '~'

/** The longest document ID Firestore accepts, in UTF-8 bytes. */
private const val MAX_DOCUMENT_ID_BYTES = 1500

/**
 * The ID of a student's delete-for-me marker on the chat of the group [groupId] of the event
 * [eventId] (#441, Architecture Diagram 3.8): `{eventId}~{groupId}`, in their own
 * `users/{uid}/hiddenGroupChats`. This is the only place it is built, so every write, delete and
 * lookup of a group chat's marker names it the same way.
 *
 * Returns null when no marker can be stored for the group, so nothing is written or deleted: either
 * ID contains a `~` (the Security Rules accept only an ID of exactly two non-empty parts) or can't
 * name a document ([isReadableEventId]: blank, or with a `/`), the joined ID is one Firestore
 * reserves (`__.*__`: the valid IDs `__a` and `b__` give `__a~b__`), or it is over Firestore's
 * 1,500 bytes. The app's generated IDs always give one.
 */
fun hiddenGroupChatId(eventId: String, groupId: String): String? {
  val ids = listOf(eventId, groupId)
  if (ids.any { !isReadableEventId(it) || GROUP_CHAT_ID_SEPARATOR in it }) return null
  val id = ids.joinToString(GROUP_CHAT_ID_SEPARATOR.toString())
  return id.takeUnless {
    RESERVED_ID.matches(it) || it.encodeToByteArray().size > MAX_DOCUMENT_ID_BYTES
  }
}
