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
  fun observeHiddenChats_withNobodySignedIn_isUnexpected() = runTest {
    repository.currentUid = null

    assertEquals(
        listOf(HiddenChatsResult.Loading, HiddenChatsResult.UnexpectedError),
        repository.observeHiddenChats().toList(),
    )
  }

  private companion object {
    const val ALICE = "alice"
    const val BOB = "bob"
    const val PAIR = "alice~bob"
    val AT_10: Instant = Instant.parse("2030-02-01T10:00:00Z")
    val AT_11: Instant = Instant.parse("2030-02-01T11:00:00Z")
  }
}
