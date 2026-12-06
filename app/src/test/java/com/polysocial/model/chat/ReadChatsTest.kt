// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, #458).
package com.polysocial.model.chat

import com.google.firebase.Timestamp
import com.polysocial.model.event.toTimestamp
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

  private companion object {
    const val ALICE = "alice"
    const val BOB = "bob"
    val AT_10: Instant = Instant.parse("2030-02-01T10:00:00.123456789Z")
    val AT_11: Instant = Instant.parse("2030-02-01T11:00:00Z")
    val AT_12: Instant = Instant.parse("2030-02-01T12:00:00Z")
  }
}
