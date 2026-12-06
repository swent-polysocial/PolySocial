// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, #458).
package com.polysocial.model.chat

import com.polysocial.model.friend.friendshipId
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The fakes' read markers (#458) follow the [OneToOneChatRepository] and [MessageRepository]
 * contracts the Chats tab will be tested against: the signed-in student's own markers, written at
 * once (also offline), and stored only as the Security Rules accept them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FakeChatReadMarkersTest {
  private val chats = FakeOneToOneChatRepository(currentUid = ALICE).apply { seedChat(PAIR) }
  private val messages =
      FakeMessageRepository(currentUid = ALICE).apply {
        setMembers(EVENT, GROUP, setOf(ALICE, BOB))
        setMembers(EVENT, OTHER_GROUP, setOf(BOB))
      }

  private suspend fun readChats() = chats.observeReadChats().drop(1).first()

  private suspend fun readGroupChats() = messages.observeReadGroupChats().drop(1).first()

  // One-to-one chats

  @Test
  fun observeReadChats_listsOnlyTheSignedInStudentsMarkers_byPairId() = runTest {
    chats.seedReadChat(PAIR, AT_10)
    chats.seedReadChat(PAIR, AT_11, uid = BOB)

    assertEquals(ReadChatsResult.Success(mapOf(PAIR to AT_10), fromCache = false), readChats())
    chats.currentUid = BOB
    assertEquals(ReadChatsResult.Success(mapOf(PAIR to AT_11), fromCache = false), readChats())
  }

  @Test
  fun observeReadChats_emitsEachNewMarker_withTheCacheFlag() = runTest {
    chats.readFromCache = true
    val results = mutableListOf<ReadChatsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) { chats.observeReadChats().toList(results) }

    chats.markChatRead(PAIR, AT_10)
    collecting.cancel()

    assertEquals(
        listOf(
            ReadChatsResult.Loading,
            ReadChatsResult.Success(emptyMap(), fromCache = true),
            ReadChatsResult.Success(mapOf(PAIR to AT_10), fromCache = true),
        ),
        results,
    )
  }

  @Test
  fun observeReadChats_failures_andNobodySignedIn() = runTest {
    chats.readChatsReadFailure = FakeMessageRepository.ReadFailure.NETWORK
    assertEquals(
        listOf(ReadChatsResult.Loading, ReadChatsResult.NetworkError),
        chats.observeReadChats().toList(),
    )
    chats.readChatsReadFailure = FakeMessageRepository.ReadFailure.UNEXPECTED
    assertEquals(ReadChatsResult.UnexpectedError, chats.observeReadChats().toList().last())
    chats.readChatsReadFailure = null
    chats.currentUid = null
    assertEquals(ReadChatsResult.UnexpectedError, chats.observeReadChats().toList().last())
  }

  @Test
  fun markChatRead_storesTheMarker_alsoOffline_andOnlyForward() {
    chats.online = false
    assertEquals(MarkChatReadResult.Marked, chats.markChatRead(PAIR, AT_10))
    assertEquals(AT_10, chats.readUpToOf(PAIR))

    assertEquals(MarkChatReadResult.Marked, chats.markChatRead(PAIR, AT_11))
    assertEquals(AT_11, chats.readUpToOf(PAIR))
    // Behind the stored time, as a write queued on another device: refused, nothing changes.
    assertEquals(MarkChatReadResult.Marked, chats.markChatRead(PAIR, AT_10))
    assertEquals(AT_11, chats.readUpToOf(PAIR))
    assertNull(chats.readUpToOf(PAIR, uid = BOB))
  }

  @Test
  fun markChatRead_forAChatThatDoesntExist_isRefusedByTheRules() {
    val missing = checkNotNull(friendshipId(ALICE, "carol"))

    assertEquals(MarkChatReadResult.Marked, chats.markChatRead(missing, AT_10))

    assertNull(chats.readUpToOf(missing))
  }

  @Test
  fun markChatRead_withAnotherPairsId_orNobodySignedIn_isUnexpected() {
    assertEquals(MarkChatReadResult.UnexpectedError, chats.markChatRead("bob~carol", AT_10))
    chats.currentUid = null
    assertEquals(MarkChatReadResult.UnexpectedError, chats.markChatRead(PAIR, AT_10))
    assertNull(chats.readUpToOf(PAIR, uid = ALICE))
  }

  // Group chats

  @Test
  fun observeReadGroupChats_listsOnlyTheSignedInStudentsMarkers_byChatId() = runTest {
    messages.seedReadGroupChat(EVENT, GROUP, AT_10)
    messages.seedReadGroupChat(EVENT, GROUP, AT_11, uid = BOB)

    assertEquals(
        ReadChatsResult.Success(mapOf("e1~g1" to AT_10), fromCache = false),
        readGroupChats(),
    )
    messages.readGroupChatsReadFailure = FakeMessageRepository.ReadFailure.NETWORK
    assertEquals(ReadChatsResult.NetworkError, messages.observeReadGroupChats().toList().last())
    messages.readGroupChatsReadFailure = null
    messages.currentUid = null
    assertEquals(ReadChatsResult.UnexpectedError, messages.observeReadGroupChats().toList().last())
  }

  @Test
  fun markGroupChatRead_storesTheMarker_onlyForAGroupThatListsTheStudent_andOnlyForward() {
    messages.online = false
    assertEquals(MarkChatReadResult.Marked, messages.markGroupChatRead(EVENT, GROUP, AT_11))
    assertEquals(MarkChatReadResult.Marked, messages.markGroupChatRead(EVENT, GROUP, AT_10))
    assertEquals(AT_11, messages.readGroupChatUpToOf(EVENT, GROUP))

    assertEquals(MarkChatReadResult.Marked, messages.markGroupChatRead(EVENT, OTHER_GROUP, AT_10))
    assertNull(messages.readGroupChatUpToOf(EVENT, OTHER_GROUP))
  }

  @Test
  fun markGroupChatRead_withIdsThatGiveNoMarkerId_orNobodySignedIn_isUnexpected() {
    assertEquals(
        MarkChatReadResult.UnexpectedError,
        messages.markGroupChatRead("e~1", GROUP, AT_10),
    )
    messages.currentUid = null
    assertEquals(
        MarkChatReadResult.UnexpectedError,
        messages.markGroupChatRead(EVENT, GROUP, AT_10),
    )
    assertNull(messages.readGroupChatUpToOf(EVENT, GROUP, uid = ALICE))
  }

  private companion object {
    const val ALICE = "alice"
    const val BOB = "bob"
    const val EVENT = "e1"
    const val GROUP = "g1"
    const val OTHER_GROUP = "g2"
    val PAIR = checkNotNull(friendshipId(ALICE, BOB))
    val AT_10: Instant = Instant.parse("2030-02-01T10:00:00Z")
    val AT_11: Instant = Instant.parse("2030-02-01T11:00:00Z")
  }
}
