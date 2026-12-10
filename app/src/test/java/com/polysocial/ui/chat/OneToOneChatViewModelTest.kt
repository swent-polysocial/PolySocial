// Contributors: OpenAI Codex (queued draft handoff from the chat ViewModel, #641).
// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, #431; the name read again on
// Retry, from #520's review; unsending, #436; closing Unsend once read-only, #589).
// Contributors: Claude (Opus 5.5, Anthropic) (the chat marked read while it shows, #458).
package com.polysocial.ui.chat

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.chat.ChatDestination
import com.polysocial.model.chat.ChatOutbox
import com.polysocial.model.chat.ChatOutboxSnapshot
import com.polysocial.model.chat.FakeMessageRepository
import com.polysocial.model.chat.FakeOneToOneChatRepository
import com.polysocial.model.chat.MessagesResult
import com.polysocial.model.chat.OneToOneChatRepository
import com.polysocial.model.chat.OutboxMessage
import com.polysocial.model.chat.QueueMessageResult
import com.polysocial.model.chat.SendMessageResult
import com.polysocial.model.chat.UnsendMessageResult
import com.polysocial.model.chat.isUnsent
import com.polysocial.model.friend.FakeFriendRepository
import com.polysocial.model.friend.Friendship
import com.polysocial.model.friend.FriendshipStatus
import com.polysocial.model.friend.friendshipId
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.PublicProfile
import com.polysocial.utils.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OneToOneChatViewModelTest {
  @get:Rule val main = MainDispatcherRule()

  private val friends = FakeFriendRepository(currentUid = ME)
  private val chats =
      FakeOneToOneChatRepository(currentUid = ME).apply { friendshipOf = friends::friendship }
  private val profiles =
      FakePublicProfileRepository(
          mutableMapOf(FRIEND to PublicProfile(FRIEND, "Léa Martin", "IN", "BA3"))
      )
  private val auth = FakeAuthRepository(AuthUser(ME, "me@epfl.ch", true))
  private val network = FakeNetworkMonitor()
  private val clock = Clock.fixed(NOW, ZoneId.of("Europe/Zurich"))

  private fun viewModel(
      pairId: String = PAIR,
      repository: OneToOneChatRepository = chats,
      outbox: ChatOutbox = emptyChatOutbox(),
  ) =
      OneToOneChatViewModel(
          SavedStateHandle(mapOf(OneToOneChatViewModel.PAIR_ID_ARG to pairId)),
          repository,
          friends,
          profiles,
          auth,
          network,
          clock,
          outbox,
      )

  /** A view model whose state is collected, as the screen does, and settled. */
  private fun TestScope.started(
      pairId: String = PAIR,
      repository: OneToOneChatRepository = chats,
      outbox: ChatOutbox = emptyChatOutbox(),
  ): OneToOneChatViewModel {
    val viewModel = viewModel(pairId, repository, outbox)
    backgroundScope.launch { viewModel.state.collect {} }
    runCurrent()
    return viewModel
  }

  private fun OneToOneChatViewModel.history() = state.value.history as ChatHistory.Ready

  private fun befriend() = friends.seedAcceptedFriendship(FRIEND, ME)

  @Test
  fun aQueuedDraftLeavesTheComposerAndItsTextStaysInTheOutbox() =
      runTest(main.dispatcher) {
        befriend()
        chats.seedChat(PAIR)
        network.online = false
        val destination = ChatDestination.Direct(PAIR)
        val pending = MutableStateFlow(ChatOutboxSnapshot())
        val outbox = mockk<ChatOutbox>()
        every { outbox.observe(destination) } returns pending
        coEvery { outbox.send(destination, any(), "On my way") } coAnswers
            {
              pending.value =
                  ChatOutboxSnapshot(
                      listOf(OutboxMessage(destination, secondArg(), ME, "On my way", NOW))
                  )
              QueueMessageResult.Queued
            }
        val viewModel = viewModel(outbox = outbox)
        backgroundScope.launch { viewModel.state.collect {} }
        runCurrent()

        viewModel.edit("On my way")
        viewModel.send(queueInExistingChat = true)
        runCurrent()

        assertEquals("", viewModel.state.value.draft.text)
        assertEquals("On my way", viewModel.queuedMessages.first().messages.single().text)
        assertTrue(viewModel.history().messages.isEmpty())
      }

  // ---- The friend and the history ----

  @Test
  fun aFriendsChat_showsTheirName_anEmptyHistory_andAnOpenComposer() =
      runTest(main.dispatcher) {
        befriend()

        val viewModel = started()

        assertEquals(ChatFriend.Named("Léa Martin", "Léa"), viewModel.state.value.friend)
        assertEquals(emptyList<Any>(), viewModel.history().messages)
        assertEquals(ChatAccess.OPEN, viewModel.state.value.access)
        assertTrue(viewModel.state.value.canWrite)
      }

  @Test
  fun theHistory_isInTheServersOrder() =
      runTest(main.dispatcher) {
        befriend()
        chats.seedChat(PAIR)
        chats.seedMessage(PAIR, "m2", ME, "Perfect, see you there!", NOW.plusSeconds(60))
        chats.seedMessage(PAIR, "m1", FRIEND, "Meet at 20:00?", NOW)

        val viewModel = started()

        assertEquals(
            listOf("Meet at 20:00?", "Perfect, see you there!"),
            viewModel.history().messages.map { it.text },
        )
      }

  @Test
  fun aChatDeletedForMe_stillOpens_withItsWholeHistory_andItsComposer() =
      runTest(main.dispatcher) {
        befriend()
        chats.seedChat(PAIR)
        chats.seedMessage(PAIR, "m1", FRIEND, "Meet at 20:00?", NOW)
        chats.seedMessage(PAIR, "m2", ME, "Perfect, see you there!", NOW.plusSeconds(60))
        chats.seedHiddenChat(PAIR, NOW.plusSeconds(60))

        val viewModel = started()

        // Delete for me only changes the Chats list (#438, decided in #365).
        assertEquals(
            listOf("Meet at 20:00?", "Perfect, see you there!"),
            viewModel.history().messages.map { it.text },
        )
        assertTrue(viewModel.state.value.canWrite)
      }

  @Test
  fun aProfileThatCantBeRead_stillOpensTheChat() =
      runTest(main.dispatcher) {
        befriend()
        profiles.failure = FakePublicProfileRepository.Failure.Unexpected

        val viewModel = started()

        assertEquals(ChatFriend.Unavailable, viewModel.state.value.friend)
        assertTrue(viewModel.state.value.canWrite)
      }

  @Test
  fun aNameThatFailedToLoad_isReadAgainOnRetry() =
      runTest(main.dispatcher) {
        befriend()
        profiles.failure = FakePublicProfileRepository.Failure.Unexpected
        val viewModel = started()
        assertEquals(ChatFriend.Unavailable, viewModel.state.value.friend)

        profiles.failure = null
        viewModel.retry()
        runCurrent()

        assertEquals(ChatFriend.Named("Léa Martin", "Léa"), viewModel.state.value.friend)
      }

  @Test
  fun aReadFailure_isFailed_andRetryReadsAgain() =
      runTest(main.dispatcher) {
        befriend()
        chats.readFailure = FakeMessageRepository.ReadFailure.NETWORK
        val viewModel = started()
        assertEquals(ChatHistory.Failed, viewModel.state.value.history)
        assertFalse(viewModel.state.value.canWrite)

        chats.readFailure = null
        viewModel.retry()
        runCurrent()

        assertEquals(emptyList<Any>(), viewModel.history().messages)
      }

  @Test
  fun aRead_thatNeverAnswers_failsAfterTenSeconds() =
      runTest(main.dispatcher) {
        befriend()
        // No message listener answers: the chat stays loading until the timeout.
        val silent =
            OneToOneChatViewModel(
                SavedStateHandle(mapOf(OneToOneChatViewModel.PAIR_ID_ARG to PAIR)),
                SilentChats(chats),
                friends,
                profiles,
                auth,
                network,
                clock,
                emptyChatOutbox(),
            )
        backgroundScope.launch { silent.state.collect {} }
        runCurrent()
        assertEquals(ChatHistory.Loading, silent.state.value.history)

        advanceTimeBy(9_999)
        assertEquals(ChatHistory.Loading, silent.state.value.history)
        advanceTimeBy(2)

        assertEquals(ChatHistory.Failed, silent.state.value.history)
      }

  @Test
  fun aPairIdThatIsntTheStudents_isFailed_withoutAName() =
      runTest(main.dispatcher) {
        val viewModel = started(pairId = checkNotNull(friendshipId(FRIEND, "someone-else")))

        assertEquals(ChatHistory.Failed, viewModel.state.value.history)
        assertEquals(ChatFriend.Unavailable, viewModel.state.value.friend)
        assertEquals(emptyList<Any>(), profiles.requestedUids)
      }

  @Test
  fun outboxFallbackCreatesTheFirstChatWithTheOriginalDraftId() =
      runTest(main.dispatcher) {
        befriend()
        val outbox = emptyChatOutbox()
        var queuedId: String? = null
        coEvery { outbox.send(ChatDestination.Direct(PAIR), any(), "Hello") } coAnswers
            {
              queuedId = secondArg()
              QueueMessageResult.DirectChatMissing
            }
        val viewModel = started(outbox = outbox)

        viewModel.edit("Hello")
        viewModel.send(queueInExistingChat = true)
        runCurrent()

        val message = chats.messagesOf(PAIR).single()
        assertEquals(queuedId, message.id)
        assertEquals("Hello", message.text)
        assertEquals(ChatDraft(), viewModel.state.value.draft)
      }

  @Test
  fun anAccountChangeDuringQueueingCannotSendThroughTheOnlineFallback() =
      runTest(main.dispatcher) {
        befriend()
        val outbox = emptyChatOutbox()
        coEvery { outbox.send(ChatDestination.Direct(PAIR), any(), "Hello") } coAnswers
            {
              auth.user = AuthUser(FRIEND, "other@epfl.ch", true)
              QueueMessageResult.StoreUnavailable
            }
        val viewModel = started(outbox = outbox)

        viewModel.edit("Hello")
        viewModel.send(queueInExistingChat = true)
        runCurrent()

        assertTrue(chats.messagesOf(PAIR).isEmpty())
        assertEquals("Hello", viewModel.state.value.draft.text)
        assertEquals(ChatDraft.Stage.FAILED, viewModel.state.value.draft.stage)
      }

  // ---- Sending ----

  @Test
  fun theFirstMessage_startsTheChat_andClearsTheDraft() =
      runTest(main.dispatcher) {
        befriend()
        val viewModel = started()

        viewModel.edit("  Coffee at 4?  ")
        viewModel.send()
        runCurrent()

        assertEquals(listOf(ME, FRIEND).sorted(), chats.uidsOf(PAIR))
        assertEquals(listOf("Coffee at 4?"), chats.messagesOf(PAIR).map { it.text })
        assertEquals(ChatDraft(), viewModel.state.value.draft)
      }

  @Test
  fun anOfflineSend_keepsTheDraft_andItsRetryUsesTheSameMessageId() =
      runTest(main.dispatcher) {
        befriend()
        val viewModel = started()
        chats.online = false

        viewModel.edit("On my way")
        viewModel.send()
        runCurrent()
        val offline = viewModel.state.value.draft
        assertEquals(ChatDraft.Stage.OFFLINE, offline.stage)
        assertEquals("On my way", offline.text)

        chats.online = true
        viewModel.send()
        runCurrent()

        assertEquals(listOf(offline.id), chats.messagesOf(PAIR).map { it.id })
        assertEquals(ChatDraft(), viewModel.state.value.draft)
      }

  @Test
  fun aFailedSend_staysEditable_andAnEditGetsANewId() =
      runTest(main.dispatcher) {
        befriend()
        val viewModel = started()
        chats.sendFailure = SendMessageResult.UnexpectedError

        viewModel.edit("Hi")
        viewModel.send()
        runCurrent()
        val failed = viewModel.state.value.draft
        assertEquals(ChatDraft.Stage.FAILED, failed.stage)

        viewModel.edit("Hi there")
        runCurrent()

        assertEquals("Hi there", viewModel.state.value.draft.text)
        assertEquals(null, viewModel.state.value.draft.id)
      }

  @Test
  fun nothingIsSent_whileTheFriendshipIsStillUnknown_orAfterTheAccountChanged() =
      runTest(main.dispatcher) {
        befriend()
        friends.readFromCache = true
        friends.deleteFriendship(PAIR)
        val viewModel = started()
        assertEquals(ChatAccess.CHECKING, viewModel.state.value.access)

        viewModel.edit("Hi")
        viewModel.send()
        runCurrent()
        assertEquals(emptyList<Any>(), chats.messagesOf(PAIR))

        befriend()
        runCurrent()
        auth.user = AuthUser("another-account", "other@epfl.ch", true)
        viewModel.send()
        runCurrent()

        assertEquals(emptyList<Any>(), chats.messagesOf(PAIR))
      }

  // ---- Unsending ----

  /** A friends' chat with the student's message [MINE] and the friend's [THEIRS], started. */
  private fun TestScope.chatWithMessages(
      repository: OneToOneChatRepository = chats
  ): OneToOneChatViewModel {
    befriend()
    chats.seedChat(PAIR)
    chats.seedMessage(PAIR, THEIRS, FRIEND, "Meet at 20:00?", NOW)
    chats.seedMessage(PAIR, MINE, ME, "Perfect, see you there!", NOW.plusSeconds(60))
    return started(repository = repository)
  }

  private fun OneToOneChatViewModel.message(id: String) = history().messages.single { it.id == id }

  @Test
  fun aConfirmedUnsend_emptiesTheMessage_forTheHistoryToo() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()

        viewModel.askUnsend(viewModel.message(MINE))
        runCurrent()
        assertEquals(
            ChatUnsend(MINE, ChatUnsend.Stage.CONFIRMING),
            viewModel.state.value.unsend,
        )
        viewModel.unsend()
        runCurrent()

        assertNull(viewModel.state.value.unsend)
        assertTrue(chats.messagesOf(PAIR).single { it.id == MINE }.isUnsent)
        // The listener brings the placeholder, in place: same order, sender and time.
        assertEquals(listOf(THEIRS, MINE), viewModel.history().messages.map { it.id })
        val unsent = viewModel.message(MINE)
        assertTrue(unsent.isUnsent)
        assertEquals(ME, unsent.senderId)
        assertEquals(NOW.plusSeconds(60), unsent.createdAt)
      }

  @Test
  fun cancellingTheConfirmation_keepsTheMessage() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()

        viewModel.askUnsend(viewModel.message(MINE))
        viewModel.closeUnsend()
        runCurrent()

        assertNull(viewModel.state.value.unsend)
        assertEquals("Perfect, see you there!", viewModel.message(MINE).text)
      }

  @Test
  fun unsendIsntOffered_onTheFriendsMessage_orAnUnsentOne() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()
        chats.seedMessage(PAIR, "gone", ME, "", NOW.plusSeconds(120))
        runCurrent()

        viewModel.askUnsend(viewModel.message(THEIRS))
        viewModel.askUnsend(viewModel.message("gone"))
        runCurrent()

        assertNull(viewModel.state.value.unsend)
      }

  @Test
  fun unsendIsntOffered_inAReadOnlyChat() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()
        friends.deleteFriendship(PAIR)
        runCurrent()

        viewModel.askUnsend(viewModel.message(MINE))
        runCurrent()

        assertNull(viewModel.state.value.unsend)
      }

  @Test
  fun anOfflineUnsend_keepsTheMessage_andTryAgainUnsendsIt() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()
        chats.online = false
        viewModel.askUnsend(viewModel.message(MINE))

        viewModel.unsend()
        runCurrent()
        assertEquals(ChatUnsend(MINE, ChatUnsend.Stage.OFFLINE), viewModel.state.value.unsend)
        assertEquals("Perfect, see you there!", viewModel.message(MINE).text)

        chats.online = true
        viewModel.unsend()
        runCurrent()

        assertNull(viewModel.state.value.unsend)
        assertTrue(viewModel.message(MINE).isUnsent)
      }

  @Test
  fun aFailedUnsend_keepsTheMessage_withTryAgain_andClosingDropsTheNotice() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()
        chats.unsendFailure = UnsendMessageResult.UnexpectedError
        viewModel.askUnsend(viewModel.message(MINE))

        viewModel.unsend()
        runCurrent()
        assertEquals(ChatUnsend(MINE, ChatUnsend.Stage.FAILED), viewModel.state.value.unsend)
        assertEquals("Perfect, see you there!", viewModel.message(MINE).text)

        viewModel.closeUnsend()
        runCurrent()

        assertNull(viewModel.state.value.unsend)
        assertEquals("Perfect, see you there!", viewModel.message(MINE).text)
      }

  @Test
  fun aChatThatTurnedReadOnly_beforeTheConfirmation_unsendsNothing() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()
        viewModel.askUnsend(viewModel.message(MINE))
        friends.deleteFriendship(PAIR)
        runCurrent()

        viewModel.unsend()
        runCurrent()

        assertNull(viewModel.state.value.unsend)
        assertEquals("Perfect, see you there!", viewModel.message(MINE).text)
      }

  @Test
  fun afterTheAccountChanged_nothingIsUnsent() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()
        viewModel.askUnsend(viewModel.message(MINE))
        auth.user = AuthUser("another-account", "other@epfl.ch", true)

        viewModel.unsend()
        runCurrent()

        assertNull(viewModel.state.value.unsend)
        assertEquals("Perfect, see you there!", viewModel.message(MINE).text)
      }

  @Test
  fun removingTheFriend_whileConfirming_closesTheConfirmation_withoutUnsending() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()
        viewModel.askUnsend(viewModel.message(MINE))
        runCurrent()
        assertEquals(ChatUnsend(MINE, ChatUnsend.Stage.CONFIRMING), viewModel.state.value.unsend)

        friends.deleteFriendship(PAIR)
        runCurrent()

        assertTrue(viewModel.state.value.readOnly)
        assertNull(viewModel.state.value.unsend)
        assertEquals("Perfect, see you there!", viewModel.message(MINE).text)
      }

  @Test
  fun removingTheFriend_closesTheOfflineNotice_andTheRepositoryIsntCalledAgain() =
      runTest(main.dispatcher) {
        val counting = CountingChats(chats)
        val viewModel = chatWithMessages(counting)
        chats.online = false
        viewModel.askUnsend(viewModel.message(MINE))
        viewModel.unsend()
        runCurrent()
        assertEquals(ChatUnsend(MINE, ChatUnsend.Stage.OFFLINE), viewModel.state.value.unsend)

        friends.deleteFriendship(PAIR)
        chats.online = true
        runCurrent()
        assertNull(viewModel.state.value.unsend)
        viewModel.unsend()
        runCurrent()

        assertEquals(1, counting.unsendCalls)
        assertEquals("Perfect, see you there!", viewModel.message(MINE).text)
      }

  @Test
  fun theOtherAccountDeleted_closesTheFailedNotice_andTheRepositoryIsntCalledAgain() =
      runTest(main.dispatcher) {
        val counting = CountingChats(chats)
        val viewModel = chatWithMessages(counting)
        chats.unsendFailure = UnsendMessageResult.UnexpectedError
        viewModel.askUnsend(viewModel.message(MINE))
        viewModel.unsend()
        runCurrent()
        assertEquals(ChatUnsend(MINE, ChatUnsend.Stage.FAILED), viewModel.state.value.unsend)

        // What deleteAccount leaves: the chat listing only the student.
        chats.seedChat(PAIR, uids = listOf(ME))
        chats.unsendFailure = null
        runCurrent()
        assertEquals(ChatAccess.ACCOUNT_DELETED, viewModel.state.value.access)
        assertNull(viewModel.state.value.unsend)
        viewModel.unsend()
        runCurrent()

        assertEquals(1, counting.unsendCalls)
        assertEquals("Perfect, see you there!", viewModel.message(MINE).text)
      }

  @Test
  fun aTransientState_keepsTheConfirmation_untilTheServerSaysNotFriends() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()
        val confirming = ChatUnsend(MINE, ChatUnsend.Stage.CONFIRMING)
        viewModel.askUnsend(viewModel.message(MINE))

        // The history reloading, then failing.
        chats.readFailure = FakeMessageRepository.ReadFailure.NETWORK
        viewModel.retry()
        runCurrent()
        assertEquals(ChatHistory.Failed, viewModel.state.value.history)
        assertEquals(confirming, viewModel.state.value.unsend)

        // A cached "not friends", waiting for the server.
        friends.readFromCache = true
        friends.deleteFriendship(PAIR)
        runCurrent()
        assertEquals(ChatAccess.CHECKING, viewModel.state.value.access)
        assertEquals(confirming, viewModel.state.value.unsend)

        friends.readFromCache = false
        runCurrent()

        assertEquals(ChatAccess.NOT_FRIENDS, viewModel.state.value.access)
        assertNull(viewModel.state.value.unsend)
      }

  @Test
  fun becomingFriendsAgain_givesUnsendBack_withoutTheOldConfirmation() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()
        viewModel.askUnsend(viewModel.message(MINE))
        friends.deleteFriendship(PAIR)
        runCurrent()

        befriend()
        runCurrent()
        assertEquals(ChatAccess.OPEN, viewModel.state.value.access)
        assertNull(viewModel.state.value.unsend)

        viewModel.askUnsend(viewModel.message(MINE))
        viewModel.unsend()
        runCurrent()

        assertTrue(viewModel.message(MINE).isUnsent)
      }

  @Test
  fun theFriendUnsendingTheirMessage_showsLive() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()

        // The friend's device unsends: the student's open chat follows its listener.
        chats.currentUid = FRIEND
        assertEquals(UnsendMessageResult.Unsent, chats.unsendMessage(PAIR, THEIRS))
        runCurrent()

        assertTrue(viewModel.message(THEIRS).isUnsent)
        assertEquals(listOf(THEIRS, MINE), viewModel.history().messages.map { it.id })
      }

  // ---- Read state (#458) ----

  @Test
  fun openingTheChat_marksItRead_upToTheFriendsLatestMessage_andANewOneMovesIt() =
      runTest(main.dispatcher) {
        val viewModel = chatWithMessages()

        // The friend's message, not the student's own later one.
        assertEquals(NOW, chats.readUpToOf(PAIR))

        chats.seedMessage(PAIR, "later", FRIEND, "On my way", NOW.plusSeconds(120))
        runCurrent()

        assertEquals(NOW.plusSeconds(120), chats.readUpToOf(PAIR))
        assertTrue(viewModel.state.value.canWrite)
      }

  @Test
  fun aReadOnlyChat_isMarkedRead_too() =
      runTest(main.dispatcher) {
        chats.seedChat(PAIR)
        chats.seedMessage(PAIR, "m1", FRIEND, "Bye", NOW)

        val viewModel = started()

        assertTrue(viewModel.state.value.readOnly)
        assertEquals(NOW, chats.readUpToOf(PAIR))
      }

  @Test
  fun aChatThatIsntShown_orAfterTheAccountChanged_isntMarkedRead() =
      runTest(main.dispatcher) {
        befriend()
        chats.seedChat(PAIR)
        chats.seedMessage(PAIR, "m1", FRIEND, "Hi", NOW)

        // Never collected, as when the screen isn't on.
        val hidden = viewModel()
        runCurrent()
        assertEquals(null, chats.readUpToOf(PAIR))

        // Shown only once another account signed in on the device.
        auth.user = AuthUser("another-account", "other@epfl.ch", true)
        backgroundScope.launch { hidden.state.collect {} }
        runCurrent()
        assertTrue(hidden.state.value.history is ChatHistory.Ready)
        assertEquals(null, chats.readUpToOf(PAIR, uid = ME))
      }

  // ---- Read-only ----

  @Test
  fun removingTheFriend_makesTheChatReadOnly_live_andKeepsTheHistory() =
      runTest(main.dispatcher) {
        befriend()
        chats.seedChat(PAIR)
        chats.seedMessage(PAIR, "m1", FRIEND, "See you", NOW)
        val viewModel = started()
        assertFalse(viewModel.state.value.readOnly)

        friends.deleteFriendship(PAIR)
        runCurrent()

        assertEquals(ChatAccess.NOT_FRIENDS, viewModel.state.value.access)
        assertTrue(viewModel.state.value.readOnly)
        assertEquals(listOf("See you"), viewModel.history().messages.map { it.text })

        befriend()
        runCurrent()
        assertEquals(ChatAccess.OPEN, viewModel.state.value.access)
      }

  @Test
  fun aPendingRequest_isReadOnly() =
      runTest(main.dispatcher) {
        friends.seedFriendship(
            Friendship(
                PAIR,
                listOf(ME, FRIEND).sorted(),
                FRIEND,
                FriendshipStatus.PENDING,
                NOW,
                null,
            )
        )

        val viewModel = started()

        assertEquals(ChatAccess.NOT_FRIENDS, viewModel.state.value.access)
      }

  @Test
  fun aCachedNotFriends_waitsForTheServer() =
      runTest(main.dispatcher) {
        friends.readFromCache = true

        val viewModel = started()

        assertEquals(ChatAccess.CHECKING, viewModel.state.value.access)
        assertFalse(viewModel.state.value.readOnly)
        assertFalse(viewModel.state.value.canWrite)

        friends.readFromCache = false
        runCurrent()
        assertEquals(ChatAccess.NOT_FRIENDS, viewModel.state.value.access)
      }

  @Test
  fun friendshipsThatCantBeRead_leaveTheComposerToTheRules() =
      runTest(main.dispatcher) {
        friends.readFailure = true

        val viewModel = started()

        assertEquals(ChatAccess.OPEN, viewModel.state.value.access)
      }

  @Test
  fun aDeletedAccount_isNamedSo_andTheChatIsReadOnly() =
      runTest(main.dispatcher) {
        // What deleteAccount leaves: the friendship gone, the chat listing only the student.
        chats.seedChat(PAIR, uids = listOf(ME))
        chats.seedMessage(PAIR, "m1", "", "Bye", NOW)

        val viewModel = started()

        assertEquals(ChatFriend.Deleted, viewModel.state.value.friend)
        assertEquals(ChatAccess.ACCOUNT_DELETED, viewModel.state.value.access)
        assertEquals(listOf("Bye"), viewModel.history().messages.map { it.text })
      }

  @Test
  fun offline_isReported_andTheCachedHistoryShows() =
      runTest(main.dispatcher) {
        befriend()
        chats.seedChat(PAIR)
        chats.seedMessage(PAIR, "m1", FRIEND, "Saved", NOW)
        network.online = false
        chats.readFromCache = true

        val viewModel = started()

        assertTrue(viewModel.state.value.offline)
        assertEquals(listOf("Saved"), viewModel.history().messages.map { it.text })
      }

  private companion object {
    const val ME = "me-uid"
    const val FRIEND = "lea-uid"
    const val MINE = "m-mine"
    const val THEIRS = "m-theirs"
    val PAIR = checkNotNull(friendshipId(ME, FRIEND))
    val NOW: Instant = Instant.parse("2030-02-01T12:00:00Z")
  }
}

/** [chats], except that the message listener never answers. */
private class SilentChats(chats: FakeOneToOneChatRepository) : OneToOneChatRepository by chats {
  override fun observeMessages(pairId: String): Flow<MessagesResult> = flow { awaitCancellation() }
}

/** [chats], counting the calls to unsend. */
private class CountingChats(private val chats: FakeOneToOneChatRepository) :
    OneToOneChatRepository by chats {
  var unsendCalls = 0
    private set

  override suspend fun unsendMessage(pairId: String, messageId: String): UnsendMessageResult {
    unsendCalls++
    return chats.unsendMessage(pairId, messageId)
  }
}
