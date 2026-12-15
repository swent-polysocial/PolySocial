// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared Kotlin test setup, #502).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared Kotlin test fixtures, #502).
// Contributors: OpenAI Codex (tested chat, stable history and sender names, connectivity, and
// input with fakes, #238).
// Contributors: OpenAI Codex (explicit deleted-author rendering regression, #241).
// Contributors: Claude (Opus 5.5, Anthropic) (Unsend's menu, confirmation, placeholder and
// failures in the group chat, #440).
// Contributors: Claude (Opus 5.5, Anthropic) (the chat marked read while it shows, #458).
// Contributors: OpenAI Codex (group outbox handoff and online fallback tests, #641).
// Contributors: Claude (Opus 5.5, Anthropic) (pending and Not sent messages on screen, #642).
// Contributors: Claude (Opus 5.5, Anthropic) (the sync note, #643).
// Contributors: Gemini 4 Neon (high), under @LucasPintoRicardo's supervision and approval
// (tests for tapping the group chat event header to open Event detail, #689).
package com.polysocial.ui.chat

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.chat.ChatDestination
import com.polysocial.model.chat.ChatOutbox
import com.polysocial.model.chat.ChatOutboxSnapshot
import com.polysocial.model.chat.FakeMessageRepository
import com.polysocial.model.chat.MAX_MESSAGE_LENGTH
import com.polysocial.model.chat.MessageRepository
import com.polysocial.model.chat.OutboxMessage
import com.polysocial.model.chat.OutboxStatus
import com.polysocial.model.chat.QueueMessageResult
import com.polysocial.model.chat.SendMessageResult
import com.polysocial.model.chat.UnsendMessageResult
import com.polysocial.model.chat.isUnsent
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.group.GroupRepository
import com.polysocial.model.group.GroupWriteResult
import com.polysocial.model.group.MyGroupResult
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.PublicProfile
import com.polysocial.model.user.PublicProfileRepository
import com.polysocial.resources.C
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.ui.theme.PolySocialTheme
import com.polysocial.utils.MainDispatcherRule
import com.polysocial.utils.MutableTestClock
import com.polysocial.utils.settleCompose
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class GroupChatScreenTest {
  @get:Rule(order = 0) val main = MainDispatcherRule()
  @get:Rule(order = 1) val compose = createComposeRule()

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val groups = FakeGroupRepository(ME).apply { readableEventIds += EVENT }
  private val group = groups.seedGroup(EVENT, listOf(ME, PEER))
  private val messages =
      FakeMessageRepository(ME).apply { setMembers(EVENT, group.id, setOf(ME, PEER)) }
  private val events =
      FakeEventRepository().apply { seed(validEvent(title = "Campus concert").copy(id = EVENT)) }
  private val network = FakeNetworkMonitor()
  private val auth = FakeAuthRepository(AuthUser(ME, "student@epfl.ch", true))
  private val profiles =
      FakePublicProfileRepository(
          mutableMapOf(
              PEER to PublicProfile(PEER, "Test Peer", "IN", "BA3"),
          )
      )

  @Test
  fun deletedAuthorsHaveANeutralLabelWithoutLookingUpAProfile() {
    messages.seedMessage(EVENT, group.id, "anonymous", "", "Original message", NOW)
    show()
    text(R.string.chat_deleted_author).assertIsDisplayed()
    compose.onNodeWithText("Original message").assertIsDisplayed()
    text(R.string.group_unknown_member).assertDoesNotExist()
  }

  @Test
  fun emptyChatDisablesBlankSendThenShowsSentAndIncomingMessages() {
    show()
    text(R.string.chat_empty).assertIsDisplayed()
    compose.onNodeWithTag(ChatTags.SEND).assertIsNotEnabled()
    enter("  Meet at 6?  ")
    tap(ChatTags.SEND)

    assertEquals("Meet at 6?", messages.messagesOf(EVENT, group.id).single().text)
    compose.onNodeWithText("Meet at 6?").assertIsDisplayed()
    compose.onNodeWithTag(ChatTags.SEND).assertIsNotEnabled()
    messages.seedMessage(
        EVENT,
        group.id,
        "peer-message",
        PEER,
        "See you there",
        NOW.plusSeconds(20),
    )
    settle()
    compose.onNodeWithText("See you there").assertIsDisplayed()
    compose.onNodeWithText("Test Peer").assertIsDisplayed()
  }

  @Test
  fun offlineSendKeepsTheDraftUntilExplicitRetry() {
    network.online = false
    messages.online = false
    messages.readFromCache = true
    messages.seedMessage(EVENT, group.id, "cached", PEER, "Saved message", NOW)
    show()
    compose.onNodeWithTag(ChatTags.OFFLINE).assertIsDisplayed()
    compose.onNodeWithText("Saved message").assertIsDisplayed()
    enter("Still on my way")
    tap(ChatTags.SEND)
    compose.onNodeWithText("Not sent · Couldn't connect · Try again").assertIsDisplayed()
    compose.onNodeWithTag(ChatTags.INPUT).assertTextContains("Still on my way")

    network.online = true
    messages.online = true
    settle()
    compose.onNodeWithTag(ChatTags.OFFLINE).assertDoesNotExist()
    compose.onNodeWithTag(ChatTags.RETRY_SEND).assertIsEnabled()
    assertEquals(1, messages.messagesOf(EVENT, group.id).size)
    tap(ChatTags.RETRY_SEND)
    assertEquals(
        listOf("Saved message", "Still on my way"),
        messages.messagesOf(EVENT, group.id).map { it.text },
    )
    compose.onNodeWithTag(ChatTags.RETRY_SEND).assertDoesNotExist()
  }

  @Test
  fun lostAcknowledgementCanBeRetriedWithoutADuplicate() {
    val finish = CompletableDeferred<Unit>()
    var attempts = 0
    val viewModel =
        show(
            object : MessageRepository by messages {
              override suspend fun sendMessage(
                  eventId: String,
                  groupId: String,
                  text: String,
                  messageId: String?,
              ): SendMessageResult {
                if (attempts++ != 0) return messages.sendMessage(eventId, groupId, text, messageId)
                assertEquals(
                    SendMessageResult.Sent,
                    messages.sendMessage(eventId, groupId, text, messageId),
                )
                finish.await()
                error("Acknowledgement was lost")
              }
            }
        )
    enter("I'll wait outside")
    tap(ChatTags.SEND)
    text(R.string.chat_sending).assertIsDisplayed()
    compose.onAllNodesWithText("I'll wait outside").assertCountEquals(1)
    compose.onNodeWithTag(ChatTags.SEND).assertIsNotEnabled()
    viewModel.edit("Edited during send")
    viewModel.send()
    finish.complete(Unit)
    settle()
    text(R.string.chat_send_failed).assertIsDisplayed()
    compose.onNodeWithTag(ChatTags.INPUT).assertTextContains("I'll wait outside")
    viewModel.edit("  I'll wait outside  ")
    settle()
    tap(ChatTags.RETRY_SEND)
    assertEquals(1, messages.messagesOf(EVENT, group.id).size)
    assertEquals(2, attempts)
  }

  @Test
  fun readFailureCanBeRetriedAndLosingMembershipClearsTheChat() {
    messages.readFailure = FakeMessageRepository.ReadFailure.NETWORK
    show()
    text(R.string.chat_read_failed).assertIsDisplayed()

    messages.readFailure = FakeMessageRepository.ReadFailure.UNEXPECTED
    tap(C.Tag.error_retry)
    text(R.string.chat_read_failed).assertIsDisplayed()

    messages.readFailure = null
    messages.seedMessage(EVENT, group.id, "private", PEER, "Group plan", NOW)
    tap(C.Tag.error_retry)
    compose.onNodeWithText("Group plan").assertIsDisplayed()
    enter("Unsent draft")
    assertTrue(
        runBlocking { groups.leaveGroup(EVENT, group.id) }
            is com.polysocial.model.group.GroupWriteResult.Success
    )
    settle()
    text(R.string.chat_membership_ended).assertIsDisplayed()
    compose.onNodeWithText("Group plan").assertDoesNotExist()
    compose.onNodeWithText("Unsent draft").assertDoesNotExist()
  }

  @Test
  fun aSlowMembershipReadTimesOutAndOnlyTheOriginalAccountCanSend() {
    val snapshots = MutableStateFlow<MyGroupResult>(MyGroupResult.Success(null, fromCache = true))
    val viewModel =
        show(
            groupRepository =
                object : GroupRepository by groups {
                  override fun observeMyGroup(eventId: String) = snapshots
                }
        )
    text(R.string.chat_loading).assertIsDisplayed()
    enter("Meet outside")
    viewModel.send()
    assertTrue(messages.messagesOf(EVENT, group.id).isEmpty())

    main.dispatcher.scheduler.advanceTimeBy(10_001)
    settle()
    text(R.string.chat_read_failed).assertIsDisplayed()
    snapshots.value = MyGroupResult.Success(group, fromCache = false)
    settle()

    auth.user = null
    viewModel.send()
    settle()
    assertTrue(messages.messagesOf(EVENT, group.id).isEmpty())
    assertEquals("Meet outside", viewModel.state.value.draft.text)

    auth.user = AuthUser(ME, "student@epfl.ch", true)
    tap(ChatTags.SEND)
    assertEquals("Meet outside", messages.messagesOf(EVENT, group.id).single().text)
  }

  @Test
  fun aStaleRouteCannotReadTheChatAfterMembershipChanges() {
    val membership = MutableStateFlow<MyGroupResult>(MyGroupResult.NetworkError)
    var historyReads = 0
    show(
        repository =
            object : MessageRepository by messages {
              override fun observeMessages(eventId: String, groupId: String) =
                  messages.observeMessages(eventId, groupId).also { historyReads++ }
            },
        groupRepository =
            object : GroupRepository by groups {
              override fun observeMyGroup(eventId: String) = membership
            },
    )
    text(R.string.chat_read_failed).assertIsDisplayed()
    membership.value = MyGroupResult.UnexpectedError
    settle()
    text(R.string.chat_read_failed).assertIsDisplayed()

    membership.value = MyGroupResult.Success(group.copy(id = "another-group"), fromCache = false)
    settle()
    text(R.string.chat_membership_ended).assertIsDisplayed()

    membership.value =
        MyGroupResult.Success(group.copy(memberUids = listOf(PEER)), fromCache = false)
    settle()
    text(R.string.chat_membership_ended).assertIsDisplayed()
    assertEquals(0, historyReads)
  }

  @Test
  fun aCancelledSendKeepsItsDraftAndCanBeSentAfterEditing() {
    var attempts = 0
    val viewModel =
        show(
            object : MessageRepository by messages {
              override suspend fun sendMessage(
                  eventId: String,
                  groupId: String,
                  text: String,
                  messageId: String?,
              ): SendMessageResult {
                if (attempts++ == 0) throw CancellationException("Test cancelled send")
                return messages.sendMessage(eventId, groupId, text, messageId)
              }
            }
        )
    enter("Meet outside")
    tap(ChatTags.SEND)
    assertEquals("Meet outside", viewModel.state.value.draft.text)
    assertTrue(messages.messagesOf(EVENT, group.id).isEmpty())

    viewModel.edit("Meet inside")
    settle()
    tap(ChatTags.SEND)
    assertEquals("Meet inside", messages.messagesOf(EVENT, group.id).single().text)
  }

  @Test
  fun aMemberJoiningAfterTheTimeoutKeepsTheTimelineAndItsScrollPosition() {
    repeat(24) { index ->
      messages.seedMessage(
          EVENT,
          group.id,
          "m-$index",
          PEER,
          "Message $index",
          NOW.plusSeconds(index.toLong()),
      )
    }
    val membership = MutableStateFlow(MyGroupResult.Success(group, fromCache = false))
    var historyReads = 0
    show(
        object : MessageRepository by messages {
          override fun observeMessages(eventId: String, groupId: String) =
              messages.observeMessages(eventId, groupId).onStart { historyReads++ }
        },
        object : GroupRepository by groups {
          override fun observeMyGroup(eventId: String) = membership
        },
    )
    compose.onNodeWithTag(ChatTags.TIMELINE).performScrollToIndex(0)
    compose.onNodeWithText("Message 0").assertIsDisplayed()
    enter("Draft while reading")
    main.dispatcher.scheduler.advanceTimeBy(10_001)
    membership.value =
        MyGroupResult.Success(group.copy(memberUids = listOf(ME, PEER, "new")), fromCache = false)
    settle()
    compose.onNodeWithText("Message 0").assertIsDisplayed()
    compose.onNodeWithTag(ChatTags.SEND).assertIsEnabled()

    membership.value = membership.value.copy(fromCache = true)
    settle()
    assertEquals(1, historyReads)
    compose.onNodeWithText("Message 0").assertIsDisplayed()
    text(R.string.chat_read_failed).assertDoesNotExist()
  }

  @Test
  fun aMemberJoiningKeepsLoadedSenderNamesWhileProfilesRefresh() {
    val newcomer = "new"
    profiles.profiles[newcomer] = PublicProfile(newcomer, "Test Newcomer", "IN", "BA3")
    val finishProfileRead = CompletableDeferred<Unit>()
    val membership = MutableStateFlow(MyGroupResult.Success(group, fromCache = false))
    messages.seedMessage(EVENT, group.id, "peer-message", PEER, "See you there", NOW)
    show(
        groupRepository =
            object : GroupRepository by groups {
              override fun observeMyGroup(eventId: String) = membership
            },
        profileRepository =
            object : PublicProfileRepository by profiles {
              override suspend fun getPublicProfile(uid: String) =
                  profiles.getPublicProfile(uid).also {
                    if (uid == newcomer) finishProfileRead.await()
                  }
            },
    )
    compose.onNodeWithText("Test Peer").assertIsDisplayed()

    membership.value =
        membership.value.copy(group = group.copy(memberUids = listOf(ME, PEER, newcomer)))
    messages.setMembers(EVENT, group.id, setOf(ME, PEER, newcomer))
    messages.seedMessage(
        EVENT,
        group.id,
        "new-message",
        newcomer,
        "I'll be there",
        NOW.plusSeconds(1),
    )
    settle()
    compose.onNodeWithText("Test Peer").assertIsDisplayed()
    text(R.string.group_unknown_member).assertIsDisplayed()

    finishProfileRead.complete(Unit)
    settle()
    compose.onNodeWithText("Test Newcomer").assertIsDisplayed()
  }

  @Test
  fun overlongPasteKeepsThePrefixWithoutSplittingAnEmoji() {
    val viewModel = show()
    val prefix = "a".repeat(MAX_MESSAGE_LENGTH - 1)
    viewModel.edit(prefix + "😀" + "b")
    settle()
    assertEquals(prefix, viewModel.state.value.draft.text)

    val fullLength = prefix + "b"
    viewModel.edit(fullLength + "c")
    settle()
    assertEquals(fullLength, viewModel.state.value.draft.text)
    compose.onNodeWithTag(ChatTags.SEND).assertIsEnabled()
  }

  @Test
  fun dateLabelChangesAtMidnightWithoutANewMessage() {
    val zone = ZoneId.of("Europe/Zurich")
    val clock =
        object : MutableTestClock(Instant.parse("2030-01-01T22:59:59Z"), zone) {
          override fun withZone(zone: ZoneId) = Clock.fixed(now, zone)
        }
    messages.seedMessage(EVENT, group.id, "before-midnight", PEER, "Late message", clock.now)
    show(clock = clock)
    text(R.string.events_today).assertIsDisplayed()

    clock.now = clock.now.plusSeconds(1)
    main.dispatcher.scheduler.advanceTimeBy(1_001)
    settle()
    text(R.string.events_today).assertDoesNotExist()
    compose.onNodeWithText("Late message").assertIsDisplayed()
  }

  @Test
  fun aPrivateEventDoesNotHideChatAndAdjacentMessagesShareTheSenderLabel() {
    events.deniedIds += EVENT
    messages.seedMessage(EVENT, group.id, "first", PEER, "First message", NOW)
    messages.seedMessage(EVENT, group.id, "second", PEER, "Second message", NOW.plusSeconds(1))
    show()

    text(R.string.group_chat_title).assertIsDisplayed()
    compose.onNodeWithText("First message").assertIsDisplayed()
    compose.onNodeWithText("Second message").assertIsDisplayed()
    compose.onAllNodesWithText("Test Peer").assertCountEquals(1)
  }

  // ---- Read state (#458) ----

  @Test
  fun openingTheChat_marksItRead_upToThePeersLatestMessage_andANewOneMovesIt() {
    showMessages()

    // The peer's message, not the student's own later one.
    assertEquals(NOW, messages.readGroupChatUpToOf(EVENT, group.id))

    messages.seedMessage(EVENT, group.id, "later", PEER, "On my way", NOW.plusSeconds(120))
    settle()

    assertEquals(NOW.plusSeconds(120), messages.readGroupChatUpToOf(EVENT, group.id))
  }

  @Test
  fun afterLeavingTheGroup_theChatIsntMarkedRead() {
    messages.seedMessage(EVENT, group.id, THEIRS, PEER, "Meet at 20:00?", NOW)
    runBlocking {
      assertEquals(GroupWriteResult.Success(group.id), groups.leaveGroup(EVENT, group.id))
    }

    show()

    assertEquals(null, messages.readGroupChatUpToOf(EVENT, group.id))
  }

  // ---- Unsend (#440) ----

  /** The peer's message [THEIRS] and the student's [MINE], shown. */
  private fun showMessages(repository: MessageRepository = messages): GroupChatViewModel {
    messages.seedMessage(EVENT, group.id, THEIRS, PEER, "Meet at 20:00?", NOW)
    messages.seedMessage(EVENT, group.id, MINE, ME, "Perfect, see you there!", NOW.plusSeconds(60))
    return show(repository)
  }

  private fun longPress(id: String) {
    compose.onNodeWithTag(ChatUnsendTags.bubble(id)).performTouchInput { longClick() }
    settle()
  }

  private fun askToUnsendMine() {
    longPress(MINE)
    tap(ChatUnsendTags.MENU)
  }

  private fun stored(id: String) = messages.messagesOf(EVENT, group.id).single { it.id == id }

  private fun assertPlaceholder(id: String) {
    compose
        .onNodeWithTag(ChatUnsendTags.bubble(id))
        .assertTextEquals(context.getString(R.string.chat_unsent))
  }

  @Test
  fun unsendingMyMessage_asksFirst_thenShowsThePlaceholderInPlace() {
    showMessages()

    longPress(MINE)
    compose.onNodeWithTag(ChatUnsendTags.MENU).assertIsDisplayed()
    tap(ChatUnsendTags.MENU)
    text(R.string.group_chat_unsend_body).assertIsDisplayed()
    tap(ChatUnsendTags.CONFIRM)

    assertTrue(stored(MINE).isUnsent)
    compose.onNodeWithText("Perfect, see you there!").assertDoesNotExist()
    assertPlaceholder(MINE)
    compose.onNodeWithText("Meet at 20:00?").assertIsDisplayed()
    compose.onNodeWithTag(ChatUnsendTags.CONFIRM).assertDoesNotExist()
    compose.onNodeWithTag(ChatUnsendTags.NOTICE).assertDoesNotExist()
  }

  @Test
  fun cancellingTheConfirmation_keepsTheMessage() {
    showMessages()
    askToUnsendMine()

    tap(ChatUnsendTags.CANCEL)

    assertFalse(stored(MINE).isUnsent)
    compose.onNodeWithText("Perfect, see you there!").assertIsDisplayed()
    compose.onNodeWithTag(ChatUnsendTags.CONFIRM).assertDoesNotExist()
  }

  @Test
  fun anotherMembersUnsend_showsThePlaceholderLive_andTheirMessagesHaveNoMenu() {
    showMessages()
    messages.seedMessage(EVENT, group.id, "m3", PEER, "", NOW.plusSeconds(120))
    settle()
    longPress(THEIRS)
    longPress("m3")
    compose.onNodeWithTag(ChatUnsendTags.MENU).assertDoesNotExist()

    // The listener already runs for the student, so the peer's unsend reaches it as for every
    // member.
    messages.currentUid = PEER
    assertEquals(
        UnsendMessageResult.Unsent,
        runBlocking { messages.unsendMessage(EVENT, group.id, THEIRS) },
    )
    settle()

    assertPlaceholder(THEIRS)
    assertPlaceholder("m3")
    compose.onNodeWithText("Meet at 20:00?").assertDoesNotExist()
  }

  @Test
  fun myUnsentMessage_hasNoMenu() {
    messages.seedMessage(EVENT, group.id, MINE, ME, "", NOW)
    val viewModel = show()

    longPress(MINE)
    viewModel.askUnsend(stored(MINE))
    settle()

    assertPlaceholder(MINE)
    compose.onNodeWithTag(ChatUnsendTags.MENU).assertDoesNotExist()
    compose.onNodeWithTag(ChatUnsendTags.CONFIRM).assertDoesNotExist()
  }

  @Test
  fun aMessageStillSending_hasNoMenu() {
    val finish = CompletableDeferred<Unit>()
    show(
        object : MessageRepository by messages {
          override suspend fun sendMessage(
              eventId: String,
              groupId: String,
              text: String,
              messageId: String?,
          ): SendMessageResult {
            finish.await()
            return messages.sendMessage(eventId, groupId, text, messageId)
          }
        }
    )
    enter("On my way")
    tap(ChatTags.SEND)

    compose.onNodeWithText("On my way").performTouchInput { longClick() }
    settle()

    compose.onNodeWithTag(ChatUnsendTags.MENU).assertDoesNotExist()
    finish.complete(Unit)
    settle()
  }

  @Test
  fun anOfflineUnsend_saysNothingChanged_andTryAgainUnsends() {
    showMessages()
    messages.online = false

    askToUnsendMine()
    tap(ChatUnsendTags.CONFIRM)

    compose.onNodeWithText("Couldn’t connect. Nothing changed.").assertIsDisplayed()
    compose.onNodeWithText("Perfect, see you there!").assertIsDisplayed()
    messages.online = true
    tap(ChatUnsendTags.TRY_AGAIN)

    assertTrue(stored(MINE).isUnsent)
    compose.onNodeWithTag(ChatUnsendTags.NOTICE).assertDoesNotExist()
  }

  @Test
  fun aFailedUnsend_keepsTheMessage_withTryAgain() {
    showMessages()
    messages.unsendFailure = UnsendMessageResult.UnexpectedError

    askToUnsendMine()
    tap(ChatUnsendTags.CONFIRM)

    compose.onNodeWithTag(ChatUnsendTags.NOTICE).assertIsDisplayed()
    text(R.string.chat_unsend_failed).assertIsDisplayed()
    compose.onNodeWithText("Perfect, see you there!").assertIsDisplayed()
    assertFalse(stored(MINE).isUnsent)
    compose.onNodeWithTag(ChatUnsendTags.TRY_AGAIN).assertIsDisplayed()
  }

  @Test
  fun leavingTheGroupWhileConfirming_unsendsNothing_andRejoiningGivesUnsendBack() {
    val viewModel = showMessages()
    askToUnsendMine()

    assertTrue(runBlocking { groups.leaveGroup(EVENT, group.id) } is GroupWriteResult.Success)
    settle()
    viewModel.unsend()
    settle()

    assertFalse(stored(MINE).isUnsent)
    assertEquals(null, viewModel.state.value.unsend)
    viewModel.askUnsend(stored(MINE))
    settle()
    assertEquals(null, viewModel.state.value.unsend)

    assertTrue(runBlocking { groups.joinGroup(EVENT, group.id) } is GroupWriteResult.Success)
    settle()
    askToUnsendMine()
    tap(ChatUnsendTags.CONFIRM)

    assertTrue(stored(MINE).isUnsent)
  }

  @Test
  fun leavingTheGroup_closesTheConfirmationAndTheFailureNotice() {
    showMessages()
    askToUnsendMine()

    assertTrue(runBlocking { groups.leaveGroup(EVENT, group.id) } is GroupWriteResult.Success)
    settle()

    text(R.string.chat_membership_ended).assertIsDisplayed()
    compose.onNodeWithTag(ChatUnsendTags.CONFIRM).assertDoesNotExist()

    assertTrue(runBlocking { groups.joinGroup(EVENT, group.id) } is GroupWriteResult.Success)
    settle()
    messages.unsendFailure = UnsendMessageResult.UnexpectedError
    askToUnsendMine()
    tap(ChatUnsendTags.CONFIRM)
    compose.onNodeWithTag(ChatUnsendTags.NOTICE).assertIsDisplayed()

    assertTrue(runBlocking { groups.leaveGroup(EVENT, group.id) } is GroupWriteResult.Success)
    settle()

    text(R.string.chat_membership_ended).assertIsDisplayed()
    compose.onNodeWithTag(ChatUnsendTags.NOTICE).assertDoesNotExist()
  }

  @Test
  fun newMessagesWhileUnsending_keepTheConfirmationAndTheNoticeOnMyMessage() {
    showMessages()
    askToUnsendMine()

    messages.seedMessage(EVENT, group.id, "later", PEER, "On my way", NOW.plusSeconds(120))
    settle()
    compose.onNodeWithText("On my way").assertExists()
    messages.unsendFailure = UnsendMessageResult.UnexpectedError
    tap(ChatUnsendTags.CONFIRM)
    compose.onNodeWithTag(ChatUnsendTags.NOTICE).assertIsDisplayed()

    messages.seedMessage(EVENT, group.id, "latest", PEER, "Here!", NOW.plusSeconds(180))
    settle()
    compose.onNodeWithText("Here!").assertExists()
    messages.unsendFailure = null
    tap(ChatUnsendTags.TRY_AGAIN)

    assertTrue(stored(MINE).isUnsent)
    assertFalse(stored("later").isUnsent)
    assertFalse(stored("latest").isUnsent)
  }

  @Test
  fun tryAgainAfterAnUnsendThatFailedAsTheStudentLeft_closesItWithoutCallingAgain() {
    val finish = CompletableDeferred<Unit>()
    var calls = 0
    showMessages(
        object : MessageRepository by messages {
          override suspend fun unsendMessage(
              eventId: String,
              groupId: String,
              messageId: String,
          ): UnsendMessageResult {
            calls++
            finish.await()
            return messages.unsendMessage(eventId, groupId, messageId)
          }
        }
    )
    askToUnsendMine()
    tap(ChatUnsendTags.CONFIRM)

    assertTrue(runBlocking { groups.leaveGroup(EVENT, group.id) } is GroupWriteResult.Success)
    // The rules read the group, so they refuse the unsend under way.
    messages.setMembers(EVENT, group.id, setOf(PEER))
    settle()
    finish.complete(Unit)
    settle()

    // It ended after leaving, so close() didn't remove it: its notice shows over the note.
    text(R.string.chat_membership_ended).assertIsDisplayed()
    compose.onNodeWithTag(ChatUnsendTags.NOTICE).assertIsDisplayed()
    tap(ChatUnsendTags.TRY_AGAIN)

    assertEquals(1, calls)
    compose.onNodeWithTag(ChatUnsendTags.NOTICE).assertDoesNotExist()
    assertFalse(stored(MINE).isUnsent)
  }

  @Test
  fun signingOut_closesTheConfirmationWithoutUnsending() {
    val viewModel = showMessages()
    askToUnsendMine()

    auth.user = null
    viewModel.unsend()
    settle()

    assertFalse(stored(MINE).isUnsent)
    compose.onNodeWithTag(ChatUnsendTags.CONFIRM).assertDoesNotExist()
  }

  @Test
  fun anotherAccount_cantConfirmTheUnsend() {
    val viewModel = showMessages()
    askToUnsendMine()

    auth.user = AuthUser(PEER, "peer@epfl.ch", true)
    viewModel.unsend()
    settle()

    assertFalse(stored(MINE).isUnsent)
    compose.onNodeWithTag(ChatUnsendTags.CONFIRM).assertDoesNotExist()
  }

  @Test
  fun anotherMembersMessage_cantBeAskedToUnsend() {
    val viewModel = showMessages()

    viewModel.askUnsend(stored(THEIRS))
    settle()

    assertEquals(null, viewModel.state.value.unsend)
  }

  @Test
  fun queuedDraftLeavesTheComposerAndRefusedDraftCanBeRetriedAndDeleted() {
    val destination = ChatDestination.Group(EVENT, group.id)
    val snapshot = MutableStateFlow(ChatOutboxSnapshot())
    val outbox = mockk<ChatOutbox>()
    every { outbox.observe(destination) } returns snapshot
    coEvery { outbox.send(destination, any(), "Meet at six") } coAnswers
        {
          snapshot.value =
              ChatOutboxSnapshot(
                  listOf(OutboxMessage(destination, secondArg(), ME, "Meet at six", NOW))
              )
          QueueMessageResult.Queued
        }
    val viewModel = show(chatOutbox = outbox)
    network.online = false
    enter("Meet at six")
    tap(ChatTags.SEND)

    // Offline, the composer queues it: it shows, waiting, and nothing reached the server.
    val pending = snapshot.value.messages.single()
    assertEquals(ChatDraft(), viewModel.state.value.draft)
    compose.onNodeWithText("Meet at six").assertIsDisplayed()
    compose
        .onNodeWithTag(ChatTags.state(pending.id))
        .assertTextEquals(context.getString(R.string.chat_waiting_for_connection))
    assertTrue(messages.messagesOf(EVENT, group.id).isEmpty())

    // Refused once back online: kept with its text, and Try again leaves it Not sent if it fails.
    network.online = true
    snapshot.value = ChatOutboxSnapshot(listOf(pending.copy(status = OutboxStatus.NotSent)))
    coEvery { outbox.retry(destination, pending.id) } returns QueueMessageResult.UnexpectedError
    coEvery { outbox.delete(destination, pending.id) } coAnswers
        {
          snapshot.value = ChatOutboxSnapshot()
          true
        }
    settle()
    text(R.string.chat_not_sent).assertIsDisplayed()
    tap(ChatTags.retryNotSent(pending.id))
    coVerify(exactly = 1) { outbox.retry(destination, pending.id) }
    text(R.string.chat_not_sent).assertIsDisplayed()

    tap(ChatTags.deleteNotSent(pending.id))
    coVerify(exactly = 1) { outbox.delete(destination, pending.id) }
    compose.onNodeWithText("Meet at six").assertDoesNotExist()
    text(R.string.chat_empty).assertIsDisplayed()
  }

  @Test
  fun aRetriedMessageWaitsAgainUntilTheServerHasIt() {
    val destination = ChatDestination.Group(EVENT, group.id)
    val notSent = OutboxMessage(destination, "queued", ME, "On my way", NOW, OutboxStatus.NotSent)
    val snapshot = MutableStateFlow(ChatOutboxSnapshot(listOf(notSent)))
    val outbox = mockk<ChatOutbox>()
    every { outbox.observe(destination) } returns snapshot
    coEvery { outbox.retry(destination, notSent.id) } coAnswers
        {
          snapshot.value = ChatOutboxSnapshot(listOf(notSent.copy(status = OutboxStatus.Pending)))
          QueueMessageResult.Queued
        }
    show(chatOutbox = outbox)

    tap(ChatTags.retryNotSent(notSent.id))
    compose
        .onNodeWithTag(ChatTags.state(notSent.id))
        .assertTextEquals(context.getString(R.string.chat_sending))

    // Firestore's listener shows it, then the server confirms it: a normal message, shown once.
    messages.seedMessage(EVENT, group.id, notSent.id, ME, "On my way", NOW, hasPendingWrites = true)
    settle()
    compose.onAllNodesWithText("On my way").assertCountEquals(1)
    compose
        .onNodeWithTag(ChatTags.state(notSent.id))
        .assertTextEquals(context.getString(R.string.chat_sending))
    snapshot.value = ChatOutboxSnapshot()
    messages.seedMessage(EVENT, group.id, notSent.id, ME, "On my way", NOW)
    settle()
    compose.onAllNodesWithText("On my way").assertCountEquals(1)
    compose.onNodeWithTag(ChatTags.state(notSent.id)).assertDoesNotExist()
  }

  @Test
  fun aPendingMessageWaitsForTheConnectionAndCantBeUnsentYet() {
    messages.seedMessage(EVENT, group.id, MINE, ME, "Running late", NOW, hasPendingWrites = true)
    network.online = false
    show()

    text(R.string.chat_offline).assertIsDisplayed()
    compose
        .onNodeWithTag(ChatTags.state(MINE))
        .assertTextEquals(context.getString(R.string.chat_waiting_for_connection))
    compose.onNodeWithTag(ChatUnsendTags.bubble(MINE)).performTouchInput { longClick() }
    settle()
    compose.onNodeWithTag(ChatUnsendTags.MENU).assertDoesNotExist()

    network.online = true
    settle()
    compose
        .onNodeWithTag(ChatTags.state(MINE))
        .assertTextEquals(context.getString(R.string.chat_sending))
  }

  @Test
  fun offline_thePendingMessagesNoteShowsBelowTheBanner_untilTheyAreSent() {
    val destination = ChatDestination.Group(EVENT, group.id)
    val pending =
        MutableStateFlow(
            ChatOutboxSnapshot(listOf(OutboxMessage(destination, "queued", ME, "Meet at six", NOW)))
        )
    val syncOutbox = syncOutboxOf(pending)
    network.online = false
    show(syncOutbox = syncOutbox)

    val banner = compose.onNodeWithTag(ChatTags.OFFLINE).getBoundsInRoot()
    val note = compose.onNodeWithTag(ChatTags.SYNC_NOTE).assertIsDisplayed().getBoundsInRoot()
    assertTrue(note.top >= banner.bottom)

    pending.value = ChatOutboxSnapshot()
    settle()
    compose.onNodeWithTag(ChatTags.SYNC_NOTE).assertDoesNotExist()
  }

  @Test
  fun anUnreadableOutboxUsesTheExistingOnlineSend() {
    val destination = ChatDestination.Group(EVENT, group.id)
    val outbox = emptyChatOutbox()
    coEvery { outbox.send(destination, any(), "Meet at six") } returns
        QueueMessageResult.StoreUnavailable
    val viewModel = show(chatOutbox = outbox)

    enter("Meet at six")
    viewModel.send()
    settle()

    assertEquals("Meet at six", messages.messagesOf(EVENT, group.id).single().text)
    assertEquals("", viewModel.state.value.draft.text)
  }

  @Test
  fun tappingTheEventHeaderOpensTheEventWhenLoaded() {
    var opened = 0
    show(onOpenEvent = { opened++ })

    compose
        .onNodeWithContentDescription(
            context.getString(R.string.chat_open_event),
            useUnmergedTree = true,
        )
        .assertIsDisplayed()
    tap(GroupChatTags.EVENT_HEADER)

    assertEquals(1, opened)
  }

  @Test
  fun eventHeaderIsNotClickableWhenTheEventIsUnavailable() {
    var opened = 0
    events.remove(EVENT)
    show(onOpenEvent = { opened++ })

    compose
        .onNodeWithContentDescription(
            context.getString(R.string.chat_open_event),
            useUnmergedTree = true,
        )
        .assertDoesNotExist()
    compose.onNodeWithTag(GroupChatTags.EVENT_HEADER).assertHasNoClickAction()
    assertEquals(0, opened)
  }

  private fun show(
      repository: MessageRepository = messages,
      groupRepository: GroupRepository = groups,
      clock: Clock = Clock.fixed(NOW, ZoneId.of("Europe/Zurich")),
      profileRepository: PublicProfileRepository = profiles,
      chatOutbox: ChatOutbox = emptyChatOutbox(),
      syncOutbox: ChatOutbox = emptyChatOutbox(),
      onOpenEvent: (() -> Unit)? = null,
  ): GroupChatViewModel {
    val viewModel =
        GroupChatViewModel(
            SavedStateHandle(
                mapOf(
                    EventDetailViewModel.EVENT_ID_ARG to EVENT,
                    GroupChatViewModel.GROUP_ID_ARG to group.id,
                )
            ),
            groupRepository,
            repository,
            profileRepository,
            auth,
            network,
            events,
            clock,
            chatOutbox,
        )
    val syncViewModel = ChatSyncViewModel(syncOutbox)
    compose.setContent {
      PolySocialTheme {
        GroupChatRoute(
            onBack = {},
            onOpenEvent = onOpenEvent,
            viewModel = viewModel,
            syncViewModel = syncViewModel,
        )
      }
    }
    settle()
    return viewModel
  }

  private fun text(id: Int) = compose.onNodeWithText(context.getString(id))

  private fun enter(value: String) {
    compose.onNodeWithTag(ChatTags.INPUT).performTextInput(value)
    settle()
  }

  private fun tap(tag: String) {
    compose.onNodeWithTag(tag).performClick()
    settle()
  }

  private fun settle() = settleCompose(compose) { main.dispatcher.scheduler.runCurrent() }

  private companion object {
    const val ME = "student"
    const val PEER = "peer"
    const val EVENT = "event"
    const val THEIRS = "theirs"
    const val MINE = "mine"
    val NOW = Instant.parse("2030-01-01T12:00:00Z")
  }
}
