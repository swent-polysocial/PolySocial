// Contributors: Claude
package com.polysocial.model.chat

import com.polysocial.model.friend.Friendship
import com.polysocial.model.friend.FriendshipStatus
import java.time.Instant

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
 * A group chat (#441) calls it without a friendship: only its latest message brings it back.
 *
 * @param hiddenUpTo the `hiddenUpTo` of the student's marker on the chat, or null without one.
 * @param latestMessage the chat's latest message, or null while it has none.
 * @param friendship the pair's friendship of a one-to-one chat, or null when there is none.
 */
fun isChatHidden(
    hiddenUpTo: Instant?,
    latestMessage: Message?,
    friendship: Friendship? = null,
): Boolean {
  if (hiddenUpTo == null) return false
  val messageAt = latestMessage?.createdAt
  val acceptedAt = friendship.acceptedAtWhileFriends()
  return (messageAt == null || messageAt <= hiddenUpTo) &&
      (acceptedAt == null || acceptedAt <= hiddenUpTo)
}

/** The friendship's `acceptedAt` while it is accepted, null for none or a pending request. */
private fun Friendship?.acceptedAtWhileFriends(): Instant? =
    this?.takeIf { it.status == FriendshipStatus.ACCEPTED }?.acceptedAt
