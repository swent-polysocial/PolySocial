// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, #458; hidden group chats, #442; no
// blink on return).
package com.polysocial.ui.chat

import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.chat.ChatsRepository
import com.polysocial.model.chat.FakeMessageRepository
import com.polysocial.model.chat.FakeOneToOneChatRepository
import com.polysocial.model.chat.MessageRepository
import com.polysocial.model.friend.FakeFriendRepository
import com.polysocial.model.friend.friendshipId
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.utils.MainDispatcherRule
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** [ChatsDotViewModel], the Chats icon's dot (#458), on the group, chat and friend fakes. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatsDotViewModelTest {

  @get:Rule val main = MainDispatcherRule()

  private val groups = FakeGroupRepository(currentUid = ME)
  private val messages =
      FakeMessageRepository(currentUid = ME).apply { membersOf = groups::memberUidsOf }
  private val friends = FakeFriendRepository(currentUid = ME)
  private val oneToOne =
      FakeOneToOneChatRepository(currentUid = ME).apply { friendshipOf = friends::friendship }
  private val leaChat = checkNotNull(friendshipId(ME, "lea"))

  private fun viewModel(
      auth: AuthRepository = FakeAuthRepository(AuthUser(ME, "me@epfl.ch", true))
  ) = ChatsDotViewModel(ChatsRepository(groups, messages), oneToOne, messages, friends, auth)

  /** A view model whose dot is collected, as the tab bar does, and settled. */
  private fun TestScope.shown(viewModel: ChatsDotViewModel = viewModel()): ChatsDotViewModel {
    backgroundScope.launch { viewModel.unread.collect {} }
    runCurrent()
    return viewModel
  }

  @Test
  fun anUnreadGroupChat_showsTheDot_andReadingIt_hidesIt() =
      runTest(main.dispatcher) {
        val party = groups.seedGroup("party", listOf(ME, "lea"))
        messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON)
        val viewModel = shown()
        assertTrue(viewModel.unread.value)

        // The group chat screen writes the marker (ChatReads).
        messages.markGroupChatRead("party", party.id, NOON)
        runCurrent()

        assertFalse(viewModel.unread.value)
      }

  @Test
  fun anUnreadOneToOneChat_showsTheDot_andANewerMessage_showsItAgain() =
      runTest(main.dispatcher) {
        oneToOne.seedChat(leaChat)
        oneToOne.seedMessage(leaChat, "p1", "lea", "Hi", NOON)
        oneToOne.seedReadChat(leaChat, NOON)
        val viewModel = shown()
        assertFalse(viewModel.unread.value)

        oneToOne.seedMessage(leaChat, "p2", "lea", "Still there?", NOON.plusSeconds(60))
        runCurrent()

        assertTrue(viewModel.unread.value)
      }

  @Test
  fun theStudentsOwnMessages_noMessage_orNoChat_showNoDot() =
      runTest(main.dispatcher) {
        val party = groups.seedGroup("party", listOf(ME, "lea"))
        groups.seedGroup("climb", listOf(ME, "tom"))
        messages.seedMessage("party", party.id, "m1", ME, "On my way", NOON)
        oneToOne.seedChat(leaChat)
        oneToOne.seedMessage(leaChat, "p1", ME, "Coffee?", NOON)

        assertFalse(shown().unread.value)
      }

  @Test
  fun aChatDeletedForTheStudent_showsNoDot() =
      runTest(main.dispatcher) {
        oneToOne.seedChat(leaChat)
        oneToOne.seedMessage(leaChat, "p1", "lea", "Bye", NOON)
        oneToOne.seedHiddenChat(leaChat, NOON)

        assertFalse(shown().unread.value)
      }

  @Test
  fun aGroupChatDeletedForTheStudent_showsNoDot_untilANewerMessageBringsItBack() =
      runTest(main.dispatcher) {
        val party = groups.seedGroup("party", listOf(ME, "lea"))
        messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON)
        messages.seedHiddenGroupChat("party", party.id, NOON)
        val viewModel = shown()
        // Deleted while still unread: the Chats tab no longer lists it, so no dot either.
        assertFalse(viewModel.unread.value)

        messages.seedMessage("party", party.id, "m2", "lea", "Still coming?", NOON.plusSeconds(60))
        runCurrent()

        assertTrue(viewModel.unread.value)
      }

  @Test
  fun groupDeletionsThatCantBeRead_dontCountTheGroups_butTheOneToOneChatsStill() =
      runTest(main.dispatcher) {
        val party = groups.seedGroup("party", listOf(ME, "lea"))
        messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON)
        messages.hiddenGroupChatsReadFailure = FakeMessageRepository.ReadFailure.NETWORK
        // Never listed unfiltered, so a group chat deleted for the student can't show the dot.
        assertFalse(shown().unread.value)

        oneToOne.seedChat(leaChat)
        oneToOne.seedMessage(leaChat, "p1", "lea", "Hi", NOON)
        assertTrue(shown().unread.value)
      }

  @Test
  fun deletionsOrFriendshipsThatCantBeRead_dontCountTheOneToOneChats_butTheGroupsStill() =
      runTest(main.dispatcher) {
        oneToOne.seedChat(leaChat)
        oneToOne.seedMessage(leaChat, "p1", "lea", "Hi", NOON)
        oneToOne.hiddenChatsReadFailure = FakeMessageRepository.ReadFailure.NETWORK
        // Never listed unfiltered, so a chat deleted for the student can't show the dot.
        assertFalse(shown().unread.value)

        oneToOne.hiddenChatsReadFailure = null
        friends.readFailure = true
        assertFalse(shown().unread.value)

        val party = groups.seedGroup("party", listOf(ME, "lea"))
        messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON)
        assertTrue(shown().unread.value)
      }

  @Test
  fun markersThatCantBeRead_showNoDot_ratherThanEveryChatUnread() =
      runTest(main.dispatcher) {
        val party = groups.seedGroup("party", listOf(ME, "lea"))
        messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON)
        oneToOne.seedChat(leaChat)
        oneToOne.seedMessage(leaChat, "p1", "lea", "Hi", NOON)
        oneToOne.readChatsReadFailure = FakeMessageRepository.ReadFailure.NETWORK
        messages.readGroupChatsReadFailure = FakeMessageRepository.ReadFailure.UNEXPECTED

        assertFalse(shown().unread.value)
      }

  @Test
  fun nobodySignedIn_showsNoDot() =
      runTest(main.dispatcher) {
        val party = groups.seedGroup("party", listOf(ME, "lea"))
        messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON)

        assertFalse(shown(viewModel(auth = FakeAuthRepository(null))).unread.value)
      }

  @Test
  fun aFailedRead_isTriedAgain_whenTheDotIsShownAgainAfterTheTimeout() =
      runTest(main.dispatcher) {
        val party = groups.seedGroup("party", listOf(ME, "lea"))
        messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON)
        groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
        val viewModel = viewModel()
        val bar: Job = backgroundScope.launch { viewModel.unread.collect {} }
        runCurrent()
        assertFalse(viewModel.unread.value)

        // A chat opens full screen: the bar goes, and the reads stop after the timeout.
        bar.cancel()
        groups.readFailure = null
        advanceTimeBy(ChatsDotViewModel.STOP_TIMEOUT_MILLIS + 1)
        backgroundScope.launch { viewModel.unread.collect {} }
        runCurrent()

        assertTrue(viewModel.unread.value)
      }

  @Test
  fun comingBackAfterTheTimeout_keepsTheDot_untilTheRestartedReadsAnswer() =
      runTest(main.dispatcher) {
        val party = groups.seedGroup("party", listOf(ME, "lea"))
        messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON)
        var markersAnswerAfterMillis = 0L
        val slowMarkers =
            object : MessageRepository by messages {
              override fun observeReadGroupChats() =
                  messages.observeReadGroupChats().onStart { delay(markersAnswerAfterMillis) }
            }
        val viewModel =
            ChatsDotViewModel(
                ChatsRepository(groups, messages),
                oneToOne,
                slowMarkers,
                friends,
                FakeAuthRepository(AuthUser(ME, "me@epfl.ch", true)),
            )
        val bar: Job = backgroundScope.launch { viewModel.unread.collect {} }
        runCurrent()
        assertTrue(viewModel.unread.value)

        // Back from a chat after the timeout: the reads start again, the markers take a while.
        bar.cancel()
        advanceTimeBy(ChatsDotViewModel.STOP_TIMEOUT_MILLIS + 1)
        markersAnswerAfterMillis = 1_000
        backgroundScope.launch { viewModel.unread.collect {} }
        runCurrent()

        // The dot stays on rather than blinking off until they answer.
        assertTrue(viewModel.unread.value)
        advanceTimeBy(markersAnswerAfterMillis + 1)
        assertTrue(viewModel.unread.value)
      }

  private companion object {
    const val ME = "me"
    val NOON: Instant = Instant.parse("2030-01-02T11:00:00Z")
  }
}
