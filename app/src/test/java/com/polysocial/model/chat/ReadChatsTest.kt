// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, and the Chats icon's dot's, #458).
package com.polysocial.model.chat

import com.google.firebase.Timestamp
import com.polysocial.model.event.toTimestamp
import com.polysocial.model.group.Group
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The unread rule (#458, Architecture Diagram 3.13) and the read markers' Firestore form. */
class ReadChatsTest {
  private fun message(senderId: String, at: Instant, text: String = "See you") =
      Message("m1", senderId, text, at)

  // isChatUnread

  @Test
  fun anothersMessage_newerThanTheMarker_isUnread_andOneNoNewer_isRead() {
    assertTrue(isChatUnread(AT_10, message(BOB, AT_11), ALICE))
    assertFalse(isChatUnread(AT_10, message(BOB, AT_10), ALICE))
    assertFalse(isChatUnread(AT_11, message(BOB, AT_10), ALICE))
  }

  @Test
  fun withoutAMarker_anothersMessage_isUnread() {
    // Also the chats that existed before read markers did.
    assertTrue(isChatUnread(null, message(BOB, AT_10), ALICE))
  }

  @Test
  fun theStudentsOwnLatestMessage_isNeverUnread() {
    assertFalse(isChatUnread(null, message(ALICE, AT_11), ALICE))
    assertFalse(isChatUnread(AT_10, message(ALICE, AT_11), ALICE))
  }

  @Test
  fun aChatWithoutAMessage_isNeverUnread() {
    assertFalse(isChatUnread(null, null, ALICE))
    assertFalse(isChatUnread(AT_10, null, ALICE))
  }

  @Test
  fun aDeletedAuthorsMessage_isAnothers() {
    assertTrue(isChatUnread(AT_10, message(DELETED_MESSAGE_SENDER, AT_11), ALICE))
  }

  @Test
  fun anUnsentMessage_keepsItsTime_soAReadChatStaysRead() {
    val unsent = message(BOB, AT_10, UNSENT_MESSAGE_TEXT)
    assertFalse(isChatUnread(AT_10, unsent, ALICE))
    assertTrue(isChatUnread(null, unsent, ALICE))
  }

  // readUpToShown

  @Test
  fun readUpToShown_isAnothersLatestMessage_whateverTheOrder() {
    val shown = listOf(message(BOB, AT_11), message(ALICE, AT_12), message("carol", AT_10))
    assertEquals(AT_11, readUpToShown(shown, ALICE))
  }

  @Test
  fun readUpToShown_withOnlyTheStudentsOwnMessages_orNone_isNull() {
    assertNull(readUpToShown(listOf(message(ALICE, AT_10)), ALICE))
    assertNull(readUpToShown(emptyList(), ALICE))
  }

  @Test
  fun readUpToShown_countsADeletedAuthorsMessage() {
    assertEquals(AT_10, readUpToShown(listOf(message(DELETED_MESSAGE_SENDER, AT_10)), ALICE))
  }

  // The Firestore form

  @Test
  fun aMarkerHoldsExactlyReadUpTo_asATimestamp() {
    assertEquals(mapOf(READ_UP_TO to AT_10.toTimestamp()), readChatFirestoreMap(AT_10))
  }

  @Test
  fun readUpToFromFirestore_readsTheTimestamp_toTheNanosecond() {
    assertEquals(AT_10, readUpToFromFirestore(readChatFirestoreMap(AT_10)))
  }

  @Test
  fun aMarkerThatCantBeRead_givesNull() {
    assertNull(readUpToFromFirestore(null))
    assertNull(readUpToFromFirestore(emptyMap()))
    assertNull(readUpToFromFirestore(mapOf(READ_UP_TO to "yesterday")))
    assertNull(readUpToFromFirestore(mapOf(READ_UP_TO to null)))
    // A delete-for-me marker's field isn't a read marker's.
    assertNull(readUpToFromFirestore(mapOf(HIDDEN_UP_TO to Timestamp.now())))
  }

  // anyChatUnread

  private fun groupChat(groupId: String, latest: Message?) =
      ChatPreview(Group(groupId, EVENT, 4, listOf(ALICE, BOB), BOB, AT_10), latest)

  private fun pairChat(pairId: String, latest: Message) =
      OneToOneChatPreview(OneToOneChat(pairId, BOB), latest)

  private fun groupMarker(groupId: String) = checkNotNull(hiddenGroupChatId(EVENT, groupId))

  @Test
  fun anyChatUnread_isTrue_forAnUnreadGroupChat_orAnUnreadOneToOneChat() {
    val group = groupChat("g1", message(BOB, AT_11))
    val pair = pairChat("p1", message(BOB, AT_11))

    assertTrue(anyChatUnread(listOf(group), mapOf(), listOf(), mapOf(), ALICE))
    assertTrue(anyChatUnread(listOf(), mapOf(), listOf(pair), mapOf("p1" to AT_10), ALICE))
  }

  @Test
  fun anyChatUnread_isFalse_onceEveryChatIsReadOrTheStudentsOwn() {
    val read = groupChat("g1", message(BOB, AT_10))
    val mine = groupChat("g2", message(ALICE, AT_11))
    val empty = groupChat("g3", null)
    val pairRead = pairChat("p1", message(BOB, AT_10))

    assertFalse(
        anyChatUnread(
            listOf(read, mine, empty),
            mapOf(groupMarker("g1") to AT_10),
            listOf(pairRead),
            mapOf("p1" to AT_10),
            ALICE,
        )
    )
    assertFalse(anyChatUnread(listOf(), mapOf(), listOf(), mapOf(), ALICE))
  }

  @Test
  fun anyChatUnread_countsAKindWhoseMarkersArentKnown_asRead() {
    val group = groupChat("g1", message(BOB, AT_11))
    val pair = pairChat("p1", message(BOB, AT_11))

    // Before the markers answer, or once they fail, as the Chats tab's rows.
    assertFalse(anyChatUnread(listOf(group), null, listOf(pair), null, ALICE))
    assertTrue(anyChatUnread(listOf(group), null, listOf(pair), mapOf(), ALICE))
    assertTrue(anyChatUnread(listOf(group), mapOf(), listOf(pair), null, ALICE))
  }

  @Test
  fun anyChatUnread_aGroupWithoutAMarkerId_isUnreadLikeOneWithoutAMarker() {
    // A "~" in the group ID gives no marker ID (hiddenGroupChatId), so no marker can be found.
    val group = groupChat("bad~id", message(BOB, AT_10))

    assertTrue(anyChatUnread(listOf(group), mapOf(), listOf(), null, ALICE))
  }

  private companion object {
    const val ALICE = "alice"
    const val BOB = "bob"
    const val EVENT = "party"
    val AT_10: Instant = Instant.parse("2030-02-01T10:00:00.123456789Z")
    val AT_11: Instant = Instant.parse("2030-02-01T11:00:00Z")
    val AT_12: Instant = Instant.parse("2030-02-01T12:00:00Z")
  }
}
