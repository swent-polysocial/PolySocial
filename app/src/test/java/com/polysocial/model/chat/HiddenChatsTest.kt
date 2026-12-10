// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared Kotlin test fixtures, #502).
// Contributors: Claude; Claude (Opus 5.5, Anthropic) (the shared listing filters' tests, #458).
package com.polysocial.model.chat

import com.polysocial.model.friend.FriendshipStatus
import com.polysocial.model.friend.testFriendship
import com.polysocial.model.group.Group
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Delete for me's list rule and the time it stores (#437), and a group chat's marker ID (#441),
 * Architecture Diagram 3.8.
 */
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

  @Test
  fun aGroupChatWithoutAMessage_hiddenUpToTheGroupsCreation_comesBackWithItsFirstMessage() {
    // A group chat without a message is listed (#364), so its marker holds the group's createdAt.
    val groupCreatedAt = at(20)

    assertTrue(isChatHidden(groupCreatedAt, null, friendship = null))
    assertFalse(isChatHidden(groupCreatedAt, message(at(21)), friendship = null))
  }

  @Test
  fun aGroupChatsMarkerId_isTheEventAndTheGroupJoinedByATilde() {
    assertEquals("e1~g1", hiddenGroupChatId("e1", "g1"))
    // Firestore's generated IDs, as the app's events and groups have.
    assertEquals(
        "AbCdEfGhIjKlMnOpQrSt~uVwXyZ0123456789_-ab",
        hiddenGroupChatId("AbCdEfGhIjKlMnOpQrSt", "uVwXyZ0123456789_-ab"),
    )
  }

  @Test
  fun aGroupChatsMarkerId_isNotBuilt_whenEitherIdHasATilde() {
    // The rules accept only two non-empty parts: e~1~g1 has three, e1~g1~ reads as e1~g1.
    for ((eventId, groupId) in
        listOf("e~1" to "g1", "e1" to "g~1", "e1~" to "g1", "e1" to "g1~", "~" to "g1")) {
      assertNull("$eventId and $groupId", hiddenGroupChatId(eventId, groupId))
    }
  }

  @Test
  fun aGroupChatsMarkerId_isNotBuilt_forIdsThatCantNameADocument() {
    for ((eventId, groupId) in
        listOf("" to "g1", "e1" to "", " " to "g1", "e1" to " ", "e/1" to "g1", "e1" to "g/1")) {
      assertNull("'$eventId' and '$groupId'", hiddenGroupChatId(eventId, groupId))
    }
  }

  @Test
  fun aGroupChatsMarkerId_isNotBuilt_whenFirestoreReservesTheJoinedId() {
    // Two valid IDs whose join is reserved.
    assertNull(hiddenGroupChatId("__a", "b__"))
    assertNull(hiddenGroupChatId("__", "__"))
    // Reserved only at both ends.
    assertEquals("__a~b", hiddenGroupChatId("__a", "b"))
    assertEquals("a~b__", hiddenGroupChatId("a", "b__"))
  }

  @Test
  fun aGroupChatsMarkerId_isBuiltUpTo1500Bytes_countedInUtf8() {
    // 'é' is 2 bytes: 749 of them, the '~' and one letter make 1,500 bytes, but 751 characters.
    val eventId = "é".repeat(749)

    assertEquals("$eventId~g", hiddenGroupChatId(eventId, "g"))
    assertNull(hiddenGroupChatId(eventId, "gg"))
    assertEquals("a".repeat(1498) + "~g", hiddenGroupChatId("a".repeat(1498), "g"))
    assertNull(hiddenGroupChatId("a".repeat(1499), "g"))
  }

  @Test
  fun visibleOneToOneChats_leavesOutOnlyTheChatsHiddenUpToTheirLatestMessage() {
    val hidden = OneToOneChatPreview(OneToOneChat("hidden", BOB), message(at(30)))
    val newer = OneToOneChatPreview(OneToOneChat("newer", BOB), message(at(31)))
    val unmarked = OneToOneChatPreview(OneToOneChat("unmarked", BOB), message(at(30)))

    val visible =
        visibleOneToOneChats(
            listOf(hidden, newer, unmarked),
            hiddenUpTo = mapOf("hidden" to at(30), "newer" to at(30)),
            friendships = mapOf("hidden" to friends, "newer" to friends),
        )

    assertEquals(listOf(newer, unmarked), visible)
  }

  @Test
  fun visibleOneToOneChats_listsAHiddenChatAgain_onceTheFriendshipIsAcceptedAfterTheMarker() {
    val chat = OneToOneChatPreview(OneToOneChat("pair", BOB), message(at(30)))
    val again = friendship(FriendshipStatus.ACCEPTED, acceptedAt = at(50))

    assertEquals(
        listOf(chat),
        visibleOneToOneChats(listOf(chat), mapOf("pair" to at(30)), mapOf("pair" to again)),
    )
  }

  @Test
  fun visibleGroupChats_findsEachMarkerUnderTheGroupsMarkerId_andANewerMessageListsItAgain() {
    val hidden = groupChat("party", message(at(30)))
    val newer = groupChat("climb", message(at(31)))
    val noMessage = groupChat("quiz", latestMessage = null)
    val hiddenUpTo =
        mapOf(
            checkNotNull(hiddenGroupChatId("event", "party")) to at(30),
            checkNotNull(hiddenGroupChatId("event", "climb")) to at(30),
            // A one-to-one marker under the group's ID alone hides nothing.
            "quiz" to at(30),
        )

    assertEquals(
        listOf(newer, noMessage),
        visibleGroupChats(listOf(hidden, newer, noMessage), hiddenUpTo),
    )
  }

  @Test
  fun visibleGroupChats_listsEveryChat_withoutMarkers() {
    val chats = listOf(groupChat("party", message(at(30))), groupChat("quiz", latestMessage = null))

    assertEquals(chats, visibleGroupChats(chats, emptyMap()))
  }

  private companion object {
    const val ALICE = "alice"
    const val BOB = "bob"

    fun at(minute: Long): Instant = Instant.parse("2030-02-01T10:00:00Z").plusSeconds(minute * 60)

    fun message(createdAt: Instant) = Message("m1", BOB, "Hi", createdAt)

    fun groupChat(groupId: String, latestMessage: Message?) =
        ChatPreview(Group(groupId, "event", 4, listOf(ALICE, BOB), BOB, at(0)), latestMessage)

    fun friendship(
        status: FriendshipStatus = FriendshipStatus.ACCEPTED,
        acceptedAt: Instant?,
        createdAt: Instant = at(0),
    ) = testFriendship(ALICE, BOB, ALICE, status, createdAt, acceptedAt)
  }
}
