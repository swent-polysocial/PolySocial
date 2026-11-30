// Contributors: Claude
package com.polysocial.model.chat

import com.polysocial.model.friend.Friendship
import com.polysocial.model.friend.FriendshipStatus
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Delete for me's list rule and the time it stores (#437, Architecture Diagram 3.8). */
class HiddenChatsTest {
  private val friends = friendship(FriendshipStatus.ACCEPTED, acceptedAt = at(10))

  @Test
  fun withoutAMarker_aChatIsListed() {
    assertFalse(isChatHidden(null, message(at(30)), friends))
    assertFalse(isChatHidden(null, null, friendship = null))
  }

  @Test
  fun aMarkerAtTheLatestMessagesTime_hidesIt_andANewerMessageListsItAgain() {
    assertTrue(isChatHidden(at(30), message(at(30)), friends))
    assertTrue(isChatHidden(at(31), message(at(30)), friends))

    assertFalse(isChatHidden(at(30), message(at(31)), friends))
  }

  @Test
  fun anUnsentLatestMessage_keepsItsTime_soTheChatStaysHidden() {
    val unsent = Message("m1", ALICE, "", at(30))

    assertTrue(isChatHidden(at(30), unsent, friends))
  }

  @Test
  fun aChatWithoutAMessage_isHiddenOnlyByAMarker() {
    // A one-to-one chat without a message isn't listed anyway; a group chat's is (#441).
    assertTrue(isChatHidden(at(30), null, friendship = null))
    assertTrue(isChatHidden(at(30), null, friends))
    assertFalse(isChatHidden(at(5), null, friends))
  }

  @Test
  fun unfriendingOrAPendingRequest_keepsTheChatHidden() {
    val hiddenUpTo = hideChatUpTo(message(at(30)), friends)

    assertTrue(isChatHidden(hiddenUpTo, message(at(30)), null))
    val pending = friendship(FriendshipStatus.PENDING, acceptedAt = null, createdAt = at(40))
    assertTrue(isChatHidden(hiddenUpTo, message(at(30)), pending))
    // Only an accepted friendship counts, whatever a pending one holds.
    assertTrue(isChatHidden(hiddenUpTo, message(at(30)), pending.copy(acceptedAt = at(50))))
  }

  @Test
  fun friendsAgain_listTheChatAgain_withoutANewMessage() {
    val again = friendship(FriendshipStatus.ACCEPTED, acceptedAt = at(50))

    assertFalse(isChatHidden(at(30), message(at(30)), again))
    // A friendship accepted before the deletion doesn't.
    assertTrue(isChatHidden(at(30), message(at(30)), friendship(acceptedAt = at(30))))
  }

  @Test
  fun hidingAgainAfterBecomingFriendsAgain_isUpToTheAcceptance_soItHidesTheChat() {
    val again = friendship(FriendshipStatus.ACCEPTED, acceptedAt = at(50))

    val hiddenUpTo = hideChatUpTo(message(at(30)), again)

    assertEquals(at(50), hiddenUpTo)
    assertTrue(isChatHidden(hiddenUpTo, message(at(30)), again))
    // Hiding it with the message's time alone would leave it listed.
    assertFalse(isChatHidden(at(30), message(at(30)), again))
    assertFalse(isChatHidden(hiddenUpTo, message(at(51)), again))
  }

  @Test
  fun betweenFriends_aNewerMessage_isTheTimeToHideUpTo() {
    assertEquals(at(30), hideChatUpTo(message(at(30)), friends))
  }

  @Test
  fun aReadOnlyChat_orADeletedAccount_isHiddenUpToItsLatestMessage() {
    val pending = friendship(FriendshipStatus.PENDING, acceptedAt = null, createdAt = at(40))
    // No friendship: removed, or deleted with the other student's account.
    assertEquals(at(30), hideChatUpTo(message(at(30)), null))
    assertEquals(at(30), hideChatUpTo(message(at(30)), pending))
    assertEquals(at(30), hideChatUpTo(message(at(30)), pending.copy(acceptedAt = at(50))))

    val anonymised = Message("m1", DELETED_MESSAGE_SENDER, "Bye", at(30))
    assertEquals(at(30), hideChatUpTo(anonymised, null))
    assertTrue(isChatHidden(hideChatUpTo(anonymised, null), anonymised, friendship = null))
  }

  @Test
  fun anAcceptedFriendshipWithoutAcceptedAt_countsAsNone() {
    // A malformed friendship: its missing or wrong-typed acceptedAt reads as null.
    val unread = friendship(FriendshipStatus.ACCEPTED, acceptedAt = null)

    assertTrue(isChatHidden(at(30), message(at(30)), unread))
    assertFalse(isChatHidden(at(30), message(at(31)), unread))
    assertEquals(at(30), hideChatUpTo(message(at(30)), unread))
  }

  @Test
  fun aGroupChat_withoutAFriendship_comesBackOnlyWithANewerMessage() {
    assertTrue(isChatHidden(at(30), message(at(30)), friendship = null))
    assertFalse(isChatHidden(at(30), message(at(31)), friendship = null))
  }

  private companion object {
    const val ALICE = "alice"
    const val BOB = "bob"

    fun at(minute: Long): Instant = Instant.parse("2030-02-01T10:00:00Z").plusSeconds(minute * 60)

    fun message(createdAt: Instant) = Message("m1", BOB, "Hi", createdAt)

    fun friendship(
        status: FriendshipStatus = FriendshipStatus.ACCEPTED,
        acceptedAt: Instant?,
        createdAt: Instant = at(0),
    ) = Friendship("alice~bob", listOf(ALICE, BOB), ALICE, status, createdAt, acceptedAt)
  }
}
