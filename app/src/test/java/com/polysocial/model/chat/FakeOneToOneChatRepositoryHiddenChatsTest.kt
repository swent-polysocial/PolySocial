// Contributors: Claude
package com.polysocial.model.chat

import com.polysocial.model.chat.FakeMessageRepository.ReadFailure
import java.time.Instant
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The fake's delete-for-me markers (#437) follow the [OneToOneChatRepository] contracts the Chats
 * tab (#438) is tested against.
 */
class FakeOneToOneChatRepositoryHiddenChatsTest {
  private val repository = FakeOneToOneChatRepository(currentUid = ALICE)

  /** The first result after Loading. */
  private suspend fun hiddenChats() = repository.observeHiddenChats().drop(1).first()

  @Test
  fun observeHiddenChats_listsOnlyTheSignedInStudentsMarkers() = runTest {
    repository.seedHiddenChat(PAIR, AT_10)
    repository.seedHiddenChat("alice~dave", AT_11)
    repository.seedHiddenChat(PAIR, AT_11, uid = BOB)

    assertEquals(
        HiddenChatsResult.Success(mapOf(PAIR to AT_10, "alice~dave" to AT_11), fromCache = false),
        hiddenChats(),
    )
    repository.currentUid = BOB
    assertEquals(HiddenChatsResult.Success(mapOf(PAIR to AT_11), fromCache = false), hiddenChats())
    repository.currentUid = "carol"
    assertEquals(HiddenChatsResult.Success(emptyMap(), fromCache = false), hiddenChats())
  }

  @Test
  fun observeHiddenChats_emitsEachNewMarker_andEachChangeOfTheCacheFlag() = runTest {
    val results = mutableListOf<HiddenChatsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.observeHiddenChats().toList(results)
        }

    repository.readFromCache = true
    repository.seedHiddenChat(PAIR, AT_10)
    repository.readFromCache = false
    collecting.cancel()

    assertEquals(
        listOf(
            HiddenChatsResult.Loading,
            HiddenChatsResult.Success(emptyMap(), fromCache = false),
            HiddenChatsResult.Success(emptyMap(), fromCache = true),
            HiddenChatsResult.Success(mapOf(PAIR to AT_10), fromCache = true),
            HiddenChatsResult.Success(mapOf(PAIR to AT_10), fromCache = false),
        ),
        results,
    )
  }

  @Test
  fun observeHiddenChats_failsAlone_orWithTheOtherFlows_andAnotherCollectionReadsAgain() = runTest {
    repository.seedHiddenChat(PAIR, AT_10)
    repository.hiddenChatsReadFailure = ReadFailure.NETWORK
    assertEquals(
        listOf(HiddenChatsResult.Loading, HiddenChatsResult.NetworkError),
        repository.observeHiddenChats().toList(),
    )
    // The chats still read while only the markers fail.
    assertEquals(
        MyOneToOneChatsResult.Success(emptyList(), fromCache = false),
        repository.observeMyChats().drop(1).first(),
    )

    repository.hiddenChatsReadFailure = null
    repository.readFailure = ReadFailure.UNEXPECTED
    assertEquals(
        listOf(HiddenChatsResult.Loading, HiddenChatsResult.UnexpectedError),
        repository.observeHiddenChats().toList(),
    )

    repository.readFailure = null
    assertEquals(
        HiddenChatsResult.Success(mapOf(PAIR to AT_10), fromCache = false),
        hiddenChats(),
    )
  }

  @Test
  fun observeHiddenChats_keepsTheStudentItStartedWith_andOtherStudentsMarkersChangeNothing() =
      runTest {
        repository.seedHiddenChat(PAIR, AT_10)
        val results = mutableListOf<HiddenChatsResult>()
        val collecting =
            launch(UnconfinedTestDispatcher(testScheduler)) {
              repository.observeHiddenChats().toList(results)
            }

        // Like a listener on Alice's own markers: Bob's never reach it, even once he signs in.
        repository.seedHiddenChat(PAIR, AT_11, uid = BOB)
        repository.currentUid = BOB
        repository.seedHiddenChat("bob~carol", AT_11)
        collecting.cancel()

        assertEquals(
            listOf(
                HiddenChatsResult.Loading,
                HiddenChatsResult.Success(mapOf(PAIR to AT_10), fromCache = false),
            ),
            results,
        )
      }

  @Test
  fun observeHiddenChats_withNobodySignedIn_isUnexpected() = runTest {
    repository.currentUid = null

    assertEquals(
        listOf(HiddenChatsResult.Loading, HiddenChatsResult.UnexpectedError),
        repository.observeHiddenChats().toList(),
    )
  }

  // hideChat

  @Test
  fun hideChat_storesTheStudentsOwnMarker_whichTheirListenerSees() = runTest {
    repository.seedChat(PAIR)

    assertEquals(HideChatResult.Hidden, repository.hideChat(PAIR, AT_10))

    assertEquals(AT_10, repository.hiddenUpToOf(PAIR))
    assertEquals(null, repository.hiddenUpToOf(PAIR, uid = BOB))
    assertEquals(HiddenChatsResult.Success(mapOf(PAIR to AT_10), fromCache = false), hiddenChats())
  }

  @Test
  fun hideChat_onlyMovesTheMarkerForward() = runTest {
    repository.seedChat(PAIR)
    repository.hideChat(PAIR, AT_10)

    // The same or an earlier time, from another device's older row, is Hidden without a write.
    assertEquals(HideChatResult.Hidden, repository.hideChat(PAIR, AT_10))
    assertEquals(HideChatResult.Hidden, repository.hideChat(PAIR, AT_10.minusSeconds(1)))
    assertEquals(AT_10, repository.hiddenUpToOf(PAIR))

    assertEquals(HideChatResult.Hidden, repository.hideChat(PAIR, AT_11))
    assertEquals(AT_11, repository.hiddenUpToOf(PAIR))
  }

  @Test
  fun hideChat_aChatThatDoesNotExist_isUnexpected_unlessAlreadyHiddenThatFar() = runTest {
    assertEquals(HideChatResult.UnexpectedError, repository.hideChat(PAIR, AT_10))
    assertEquals(null, repository.hiddenUpToOf(PAIR))

    // The transaction reads the marker first: one already that far is answered without a write.
    repository.seedHiddenChat(PAIR, AT_11)
    assertEquals(HideChatResult.Hidden, repository.hideChat(PAIR, AT_10))
  }

  @Test
  fun hideChat_aMarkerAlreadyAtThatTime_isHidden_evenForAChatThatDoesNotExist() = runTest {
    // As in Firestore: nothing is written, so no rule checks the chat.
    repository.seedHiddenChat(PAIR, AT_10)

    assertEquals(HideChatResult.Hidden, repository.hideChat(PAIR, AT_10))
    assertEquals(AT_10, repository.hiddenUpToOf(PAIR))
  }

  @Test
  fun hideChat_offline_isANetworkError_beforeASetFailure() = runTest {
    repository.seedChat(PAIR)
    repository.online = false
    repository.hideFailure = HideChatResult.UnexpectedError

    assertEquals(HideChatResult.NetworkError, repository.hideChat(PAIR, AT_10))
  }

  @Test
  fun hideChat_badIdsOrNobodySignedIn_areUnexpected_beforeTheConnection() = runTest {
    repository.seedChat("bob~carol")
    repository.online = false

    for (pairId in listOf("bob~carol", "bob~alice", "alice~bob~", "alice", "alice~alice", "")) {
      assertEquals(pairId, HideChatResult.UnexpectedError, repository.hideChat(pairId, AT_10))
    }
    repository.currentUid = null
    assertEquals(HideChatResult.UnexpectedError, repository.hideChat(PAIR, AT_10))
    assertEquals(null, repository.hiddenUpToOf("bob~carol", uid = ALICE))
  }

  @Test
  fun hideChat_offlineOrAFailure_writesNothing_andTryAgainHidesIt() = runTest {
    repository.seedChat(PAIR)
    repository.online = false
    assertEquals(HideChatResult.NetworkError, repository.hideChat(PAIR, AT_10))

    repository.online = true
    repository.hideFailure = HideChatResult.UnexpectedError
    assertEquals(HideChatResult.UnexpectedError, repository.hideChat(PAIR, AT_10))
    assertEquals(null, repository.hiddenUpToOf(PAIR))

    repository.hideFailure = null
    assertEquals(HideChatResult.Hidden, repository.hideChat(PAIR, AT_10))
    assertEquals(AT_10, repository.hiddenUpToOf(PAIR))
  }

  private companion object {
    const val ALICE = "alice"
    const val BOB = "bob"
    const val PAIR = "alice~bob"
    val AT_10: Instant = Instant.parse("2030-02-01T10:00:00Z")
    val AT_11: Instant = Instant.parse("2030-02-01T11:00:00Z")
  }
}
