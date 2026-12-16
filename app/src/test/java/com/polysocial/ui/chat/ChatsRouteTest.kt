// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, #364).
// Contributors: Claude (Opus 5.5, Anthropic) (the one-to-one chats' fake, #432).
// Contributors: Claude (Opus 5.5, Anthropic) (the sync note ViewModel passed in, and the note on
// the Chats tab, #643).
package com.polysocial.ui.chat

import android.app.Application
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.chat.ChatDestination
import com.polysocial.model.chat.ChatOutbox
import com.polysocial.model.chat.ChatOutboxSnapshot
import com.polysocial.model.chat.ChatsRepository
import com.polysocial.model.chat.FakeMessageRepository
import com.polysocial.model.chat.FakeOneToOneChatRepository
import com.polysocial.model.chat.HideChatResult
import com.polysocial.model.chat.OutboxMessage
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.friend.FakeFriendRepository
import com.polysocial.model.friend.friendshipId
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.PublicProfile
import com.polysocial.resources.C
import com.polysocial.ui.theme.PolySocialTheme
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** [ChatsRoute] with a real [ChatsViewModel] on the fakes (#364). */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ChatsRouteTest {

  @get:Rule val composeTestRule = createComposeRule()

  private val groups = FakeGroupRepository(currentUid = "me")
  private val messages =
      FakeMessageRepository(currentUid = "me").apply { membersOf = groups::memberUidsOf }
  private val events =
      FakeEventRepository(currentUid = "me").apply {
        seed(
            validEvent(title = "Balélec warm-up").copy(id = "party", category = EventCategory.PARTY)
        )
      }
  private val friends = FakeFriendRepository(currentUid = "me")
  private val oneToOne =
      FakeOneToOneChatRepository(currentUid = "me").apply { friendshipOf = friends::friendship }
  private val opened = mutableListOf<Pair<String, String>>()

  private fun show(syncOutbox: ChatOutbox = emptyChatOutbox()) {
    val viewModel =
        ChatsViewModel(
            ChatsRepository(groups, messages),
            oneToOne,
            messages,
            friends,
            events,
            FakePublicProfileRepository(
                mutableMapOf("lea" to PublicProfile("lea", "Léa Martin", "IN", "BA3"))
            ),
            FakeProfilePhotoRepository("me"),
            FakeAuthRepository(AuthUser("me", "me@epfl.ch", true)),
            FakeNetworkMonitor(),
            Clock.fixed(Instant.parse("2030-01-02T11:00:00Z"), ZoneId.of("Europe/Zurich")),
        )
    val syncViewModel = ChatSyncViewModel(syncOutbox)
    composeTestRule.setContent {
      PolySocialTheme {
        ChatsRoute(
            onOpenChat = { e, g -> opened += e to g },
            viewModel = viewModel,
            syncViewModel = syncViewModel,
        )
      }
    }
    composeTestRule.waitForIdle()
  }

  @Test
  fun theStudentsChats_showAndOpen() {
    val party = groups.seedGroup("party", listOf("me", "lea"))
    messages.seedMessage(
        "party",
        party.id,
        "m1",
        "lea",
        "On my way",
        Instant.parse("2030-01-02T10:00:00Z"),
    )

    show()

    val row = composeTestRule.onNodeWithTag(ChatsTags.row("party", party.id))
    row.assert(hasText("Balélec warm-up")).assert(hasText("Léa: On my way"))
    row.performClick()
    assertEquals(listOf("party" to party.id), opened)
  }

  @Test
  fun retry_readsTheChatsAgain() {
    groups.seedGroup("party", listOf("me"))
    groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
    show()

    groups.readFailure = null
    composeTestRule.onNodeWithTag(C.Tag.error_retry).performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag(ChatsTags.row("party", "group-1")).assert(hasText("Just you"))
  }

  @Test
  fun aPendingMessage_showsTheSyncNoteOnTheChatsTab_untilItIsSent() {
    val party = groups.seedGroup("party", listOf("me", "lea"))
    val queued =
        OutboxMessage(
            ChatDestination.Group("party", party.id),
            "queued",
            "me",
            "On my way",
            Instant.parse("2030-01-02T10:30:00Z"),
        )
    val outbox = MutableStateFlow(ChatOutboxSnapshot(listOf(queued)))
    show(syncOutbox = syncOutboxOf(outbox))

    composeTestRule.onNodeWithTag(ChatTags.SYNC_NOTE).assertIsDisplayed()

    outbox.value = ChatOutboxSnapshot()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag(ChatTags.SYNC_NOTE).assertDoesNotExist()
  }

  // ---- Delete for me (#438) ----

  private val leaChat = checkNotNull(friendshipId("me", "lea"))

  /** Léa's chat, the two friends, with her message at noon. */
  private fun seedLeasChat() {
    friends.seedAcceptedFriendship("me", "lea")
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "See you there", NOON)
  }

  private fun deleteLeasChatFromItsRow() = deleteFromItsRow(ChatsTags.oneToOneRow(leaChat))

  /** Deletes the chat of the row tagged [rowTag] for the student, through its menu and sheet. */
  private fun deleteFromItsRow(rowTag: String) {
    openDeleteForMe(rowTag)
    composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME_CONFIRM).performClick()
    composeTestRule.waitForIdle()
  }

  /** Opens Delete for me's confirmation for the row tagged [rowTag]. */
  private fun openDeleteForMe(rowTag: String) {
    composeTestRule.onNodeWithTag(rowTag).performTouchInput { longClick() }
    composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME).performClick()
    composeTestRule.onNodeWithText("Delete this chat for you?").assertExists()
  }

  @Test
  fun aOneToOneRow_isDeletedForMe_afterItsConfirmation() {
    seedLeasChat()
    show()

    deleteLeasChatFromItsRow()

    composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow(leaChat)).assertDoesNotExist()
    assertEquals(NOON, oneToOne.hiddenUpToOf(leaChat))
  }

  @Test
  fun offline_theRowStays_withTheNotice_andTryAgainDeletesIt() {
    seedLeasChat()
    oneToOne.online = false
    show()

    deleteLeasChatFromItsRow()

    composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME_NOTICE).assertExists()
    composeTestRule.onNodeWithText("Couldn’t connect. Couldn’t delete the chat.").assertExists()
    composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow(leaChat)).assert(hasText("Léa Martin"))

    oneToOne.online = true
    composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME_TRY_AGAIN).performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME_NOTICE).assertDoesNotExist()
    composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow(leaChat)).assertDoesNotExist()
  }

  // ---- Delete for me in group chats (#442) ----

  /** The party group, Léa's and the student's, with her message at noon. */
  private fun seedParty() =
      groups.seedGroup("party", listOf("lea", "me")).also {
        messages.seedMessage("party", it.id, "m1", "lea", "See you there", NOON)
      }

  @Test
  fun aGroupRow_isDeletedForMe_afterTheGroupsConfirmation_andCancelWritesNothing() {
    val party = seedParty()
    show()
    val row = ChatsTags.row("party", party.id)

    openDeleteForMe(row)
    composeTestRule
        .onNodeWithText("The group isn’t told. The chat comes back with a new message.")
        .assertExists()
    composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME_CANCEL).performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag(row).assertExists()
    assertEquals(null, messages.hiddenGroupChatUpToOf("party", party.id))

    deleteFromItsRow(row)

    composeTestRule.onNodeWithTag(row).assertDoesNotExist()
    assertEquals(NOON, messages.hiddenGroupChatUpToOf("party", party.id))
  }

  @Test
  fun offline_aGroupRowStays_withTheNotice_andTryAgainDeletesIt() {
    val party = seedParty()
    messages.online = false
    show()
    val row = ChatsTags.row("party", party.id)

    deleteFromItsRow(row)

    composeTestRule.onNodeWithText("Couldn’t connect. Couldn’t delete the chat.").assertExists()
    composeTestRule.onNodeWithTag(row).assert(hasText("Balélec warm-up"))

    messages.online = true
    composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME_TRY_AGAIN).performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME_NOTICE).assertDoesNotExist()
    composeTestRule.onNodeWithTag(row).assertDoesNotExist()
  }

  @Test
  fun aGroupRowThatCantBeDeleted_staysWithTheNotice() {
    val party = seedParty()
    messages.hideFailure = HideChatResult.UnexpectedError
    show()
    val row = ChatsTags.row("party", party.id)

    deleteFromItsRow(row)

    composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME_NOTICE).assertExists()
    composeTestRule.onNodeWithText("Couldn’t delete the chat").assertExists()
    composeTestRule.onNodeWithTag(row).assert(hasText("Léa: See you there"))
    assertEquals(null, messages.hiddenGroupChatUpToOf("party", party.id))
  }

  @Test
  fun groupMarkersThatCantBeRead_showTheNote_andRetryListsTheGroupsWithoutTheDeletedOne() {
    val party = seedParty()
    val other = groups.seedGroup("party", listOf("me"))
    messages.seedHiddenGroupChat("party", party.id, NOON)
    seedLeasChat()
    messages.hiddenGroupChatsReadFailure = FakeMessageRepository.ReadFailure.NETWORK
    show()

    composeTestRule.onNodeWithTag(ChatsTags.PARTLY_FAILED).assertExists()
    composeTestRule.onNodeWithTag(ChatsTags.row("party", party.id)).assertDoesNotExist()
    composeTestRule.onNodeWithTag(ChatsTags.row("party", other.id)).assertDoesNotExist()
    composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow(leaChat)).assertExists()

    messages.hiddenGroupChatsReadFailure = null
    composeTestRule.onNodeWithTag(ChatsTags.PARTLY_FAILED_RETRY).performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag(ChatsTags.PARTLY_FAILED).assertDoesNotExist()
    composeTestRule.onNodeWithTag(ChatsTags.row("party", party.id)).assertDoesNotExist()
    composeTestRule.onNodeWithTag(ChatsTags.row("party", other.id)).assertExists()
    composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow(leaChat)).assertExists()
  }

  private companion object {
    val NOON: Instant = Instant.parse("2030-01-02T11:00:00Z")
  }
}
