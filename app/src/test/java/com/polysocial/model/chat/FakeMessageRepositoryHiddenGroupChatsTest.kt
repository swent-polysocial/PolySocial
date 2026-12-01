// Contributors: Claude
package com.polysocial.model.chat

import com.polysocial.model.chat.FakeMessageRepository.ReadFailure
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.group.GroupWriteResult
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
 * The fake's delete-for-me markers on group chats (#441) follow the [MessageRepository] contracts
 * the Chats tab (#442) will be tested against, and refuse a hide as the Security Rules do.
 */
class FakeMessageRepositoryHiddenGroupChatsTest {
  private val repository =
      FakeMessageRepository(currentUid = ALICE).apply {
        setMembers(EVENT, GROUP, setOf(ALICE, BOB))
        setMembers(EVENT, OTHER_GROUP, setOf(ALICE))
      }

  /** The first result after Loading. */
  private suspend fun hiddenGroupChats() = repository.observeHiddenGroupChats().drop(1).first()

  @Test
  fun observeHiddenGroupChats_listsOnlyTheSignedInStudentsMarkers_byChatId() = runTest {
    repository.seedHiddenGroupChat(EVENT, GROUP, AT_10)
    repository.seedHiddenGroupChat(EVENT, OTHER_GROUP, AT_11)
    repository.seedHiddenGroupChat(EVENT, GROUP, AT_11, uid = BOB)

    assertEquals(
        HiddenChatsResult.Success(mapOf(CHAT to AT_10, "e1~g2" to AT_11), fromCache = false),
        hiddenGroupChats(),
    )
    repository.currentUid = BOB
    assertEquals(
        HiddenChatsResult.Success(mapOf(CHAT to AT_11), fromCache = false),
        hiddenGroupChats(),
    )
    repository.currentUid = "carol"
    assertEquals(HiddenChatsResult.Success(emptyMap(), fromCache = false), hiddenGroupChats())
  }

  @Test
  fun observeHiddenGroupChats_emitsEachNewMarker_withTheCacheFlag() = runTest {
    repository.readFromCache = true
    val results = mutableListOf<HiddenChatsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.observeHiddenGroupChats().toList(results)
        }

    repository.seedHiddenGroupChat(EVENT, GROUP, AT_10)
    collecting.cancel()

    assertEquals(
        listOf(
            HiddenChatsResult.Loading,
            HiddenChatsResult.Success(emptyMap(), fromCache = true),
            HiddenChatsResult.Success(mapOf(CHAT to AT_10), fromCache = true),
        ),
        results,
    )
  }

  @Test
  fun observeHiddenGroupChats_keepsTheStudentItStartedWith() = runTest {
    repository.seedHiddenGroupChat(EVENT, GROUP, AT_10)
    val results = mutableListOf<HiddenChatsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.observeHiddenGroupChats().toList(results)
        }

    // Like a listener on Alice's own markers: Bob's never reach it, even once he signs in.
    repository.seedHiddenGroupChat(EVENT, GROUP, AT_11, uid = BOB)
    repository.currentUid = BOB
    collecting.cancel()

    assertEquals(
        listOf(
            HiddenChatsResult.Loading,
            HiddenChatsResult.Success(mapOf(CHAT to AT_10), fromCache = false),
        ),
        results,
    )
  }

  @Test
  fun observeHiddenGroupChats_failsAlone_orWithTheMessages_andAnotherCollectionReadsAgain() =
      runTest {
        repository.seedHiddenGroupChat(EVENT, GROUP, AT_10)
        repository.hiddenGroupChatsReadFailure = ReadFailure.NETWORK
        assertEquals(
            listOf(HiddenChatsResult.Loading, HiddenChatsResult.NetworkError),
            repository.observeHiddenGroupChats().toList(),
        )
        // The messages still read while only the markers fail.
        assertEquals(
            MessagesResult.Success(emptyList(), fromCache = false),
            repository.observeMessages(EVENT, GROUP).drop(1).first(),
        )

        repository.hiddenGroupChatsReadFailure = null
        repository.readFailure = ReadFailure.UNEXPECTED
        assertEquals(
            listOf(HiddenChatsResult.Loading, HiddenChatsResult.UnexpectedError),
            repository.observeHiddenGroupChats().toList(),
        )

        repository.readFailure = null
        assertEquals(
            HiddenChatsResult.Success(mapOf(CHAT to AT_10), fromCache = false),
            hiddenGroupChats(),
        )
      }

  @Test
  fun observeHiddenGroupChats_withNobodySignedIn_isUnexpected() = runTest {
    repository.currentUid = null

    assertEquals(
        listOf(HiddenChatsResult.Loading, HiddenChatsResult.UnexpectedError),
        repository.observeHiddenGroupChats().toList(),
    )
  }

  // hideGroupChat

  @Test
  fun hideGroupChat_storesTheStudentsOwnMarker_whichTheirListenerSees() = runTest {
    assertEquals(HideChatResult.Hidden, repository.hideGroupChat(EVENT, GROUP, AT_10))

    assertEquals(AT_10, repository.hiddenGroupChatUpToOf(EVENT, GROUP))
    assertEquals(null, repository.hiddenGroupChatUpToOf(EVENT, GROUP, uid = BOB))
    assertEquals(
        HiddenChatsResult.Success(mapOf(CHAT to AT_10), fromCache = false),
        hiddenGroupChats(),
    )
  }

  @Test
  fun hideGroupChat_onlyMovesTheMarkerForward() = runTest {
    repository.hideGroupChat(EVENT, GROUP, AT_10)

    // The same or an earlier time, from another device's older row, is Hidden without a write.
    assertEquals(HideChatResult.Hidden, repository.hideGroupChat(EVENT, GROUP, AT_10))
    assertEquals(
        HideChatResult.Hidden,
        repository.hideGroupChat(EVENT, GROUP, AT_10.minusSeconds(1)),
    )
    assertEquals(AT_10, repository.hiddenGroupChatUpToOf(EVENT, GROUP))

    assertEquals(HideChatResult.Hidden, repository.hideGroupChat(EVENT, GROUP, AT_11))
    assertEquals(AT_11, repository.hiddenGroupChatUpToOf(EVENT, GROUP))
  }

  @Test
  fun hideGroupChat_aGroupTheStudentIsNotIn_isUnexpected_unlessAlreadyHiddenThatFar() = runTest {
    repository.setMembers(EVENT, "g3", setOf(BOB))

    assertEquals(HideChatResult.UnexpectedError, repository.hideGroupChat(EVENT, "g3", AT_10))
    assertEquals(HideChatResult.UnexpectedError, repository.hideGroupChat(EVENT, "missing", AT_10))
    assertEquals(null, repository.hiddenGroupChatUpToOf(EVENT, "g3"))

    // The transaction reads the marker first: one already that far is answered without a write,
    // so no rule checks the group.
    repository.seedHiddenGroupChat(EVENT, "g3", AT_11)
    assertEquals(HideChatResult.Hidden, repository.hideGroupChat(EVENT, "g3", AT_10))
    assertEquals(AT_11, repository.hiddenGroupChatUpToOf(EVENT, "g3"))
  }

  @Test
  fun hideGroupChat_readsTheMembersFromTheGroupsFake_soItIsRefusedOnceTheStudentLeft() = runTest {
    val groups = FakeGroupRepository(currentUid = ALICE).apply { readableEventIds += "e9" }
    val messages =
        FakeMessageRepository(currentUid = ALICE).apply { membersOf = groups::memberUidsOf }
    val groupId = (groups.createGroup("e9") as GroupWriteResult.Success).groupId

    assertEquals(HideChatResult.Hidden, messages.hideGroupChat("e9", groupId, AT_10))

    groups.seedGroup("e9", listOf(BOB)).let { other ->
      assertEquals(HideChatResult.UnexpectedError, messages.hideGroupChat("e9", other.id, AT_10))
    }
    groups.leaveGroup("e9", groupId)
    assertEquals(HideChatResult.UnexpectedError, messages.hideGroupChat("e9", groupId, AT_11))
    assertEquals(AT_10, messages.hiddenGroupChatUpToOf("e9", groupId))
  }

  @Test
  fun leavingWithTheGroupsFakeWired_deletesTheMarker_soTheRejoinedChatIsListedAtOnce() = runTest {
    val groups = FakeGroupRepository(currentUid = ALICE).apply { readableEventIds += "e9" }
    val messages =
        FakeMessageRepository(currentUid = ALICE).apply { membersOf = groups::memberUidsOf }
    groups.hiddenGroupChats = messages.hiddenGroupChats
    val groupId = groups.seedGroup("e9", listOf(ALICE, BOB)).id
    val chat = "e9~$groupId"
    assertEquals(HideChatResult.Hidden, messages.hideGroupChat("e9", groupId, AT_10))
    val results = mutableListOf<HiddenChatsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          messages.observeHiddenGroupChats().toList(results)
        }

    assertEquals(GroupWriteResult.Success(groupId), groups.leaveGroup("e9", groupId))
    assertEquals(GroupWriteResult.Success(groupId), groups.joinGroup("e9", groupId))
    collecting.cancel()

    // The running listener sees the marker go with the leave, with no new message.
    assertEquals(
        listOf(
            HiddenChatsResult.Loading,
            HiddenChatsResult.Success(mapOf(chat to AT_10), fromCache = false),
            HiddenChatsResult.Success(emptyMap(), fromCache = false),
        ),
        results,
    )
    // Back in the group, the student can hide the chat again, from an older row too.
    assertEquals(HideChatResult.Hidden, messages.hideGroupChat("e9", groupId, AT_10))
    assertEquals(AT_10, messages.hiddenGroupChatUpToOf("e9", groupId))
  }

  @Test
  fun hideGroupChat_idsThatGiveNoMarkerId_orNobodySignedIn_areUnexpected_beforeTheConnection() =
      runTest {
        repository.online = false

        for ((eventId, groupId) in
            listOf("e~1" to GROUP, EVENT to "g1~", "__a" to "b__", "" to GROUP, EVENT to "g/1")) {
          assertEquals(
              "$eventId and $groupId",
              HideChatResult.UnexpectedError,
              repository.hideGroupChat(eventId, groupId, AT_10),
          )
        }
        repository.currentUid = null
        assertEquals(HideChatResult.UnexpectedError, repository.hideGroupChat(EVENT, GROUP, AT_10))
      }

  @Test
  fun hideGroupChat_offlineOrAFailure_writesNothing_andTryAgainHidesIt() = runTest {
    repository.online = false
    repository.hideFailure = HideChatResult.UnexpectedError
    assertEquals(HideChatResult.NetworkError, repository.hideGroupChat(EVENT, GROUP, AT_10))

    repository.online = true
    assertEquals(HideChatResult.UnexpectedError, repository.hideGroupChat(EVENT, GROUP, AT_10))
    assertEquals(null, repository.hiddenGroupChatUpToOf(EVENT, GROUP))

    repository.hideFailure = null
    assertEquals(HideChatResult.Hidden, repository.hideGroupChat(EVENT, GROUP, AT_10))
    assertEquals(AT_10, repository.hiddenGroupChatUpToOf(EVENT, GROUP))
  }

  private companion object {
    const val ALICE = "alice"
    const val BOB = "bob"
    const val EVENT = "e1"
    const val GROUP = "g1"
    const val OTHER_GROUP = "g2"
    const val CHAT = "e1~g1"
    val AT_10: Instant = Instant.parse("2030-02-01T10:00:00Z")
    val AT_11: Instant = Instant.parse("2030-02-01T11:00:00Z")
  }
}
