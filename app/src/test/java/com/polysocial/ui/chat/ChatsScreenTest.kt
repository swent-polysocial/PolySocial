// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, #364; one-to-one rows and the
// partly failed note, #432; an unsent latest message, #436; in a group chat, #440).
// Contributors: Claude (Opus 5.5, Anthropic) (unread rows, #458).
// Contributors: Claude (Opus 5.5, Anthropic) (the sync note, #643).
package com.polysocial.ui.chat

import android.app.Application
import android.content.Context
import android.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.event.EventCategory
import com.polysocial.model.photo.oneColorJpeg
import com.polysocial.resources.C
import com.polysocial.ui.common.ShownPhoto
import com.polysocial.ui.theme.PolySocialTheme
import com.polysocial.utils.assertProfilePhotoColorIn
import com.polysocial.utils.assertProfilePhotoUndescribedIn
import com.polysocial.utils.profilePhotoIn
import com.polysocial.utils.showsProfilePhotoIn
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** UI tests for the Chats list (#364), drawn from [ChatsUiState] alone. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ChatsScreenTest {

  @get:Rule val composeTestRule = createComposeRule()

  private val opened = mutableListOf<Pair<String, String>>()
  private val openedPairs = mutableListOf<String>()
  private val deletedForMe = mutableListOf<String>()
  private val deletedGroupsForMe = mutableListOf<Pair<String, String>>()
  private var retries = 0

  private fun show(
      state: ChatsUiState,
      withDeleteForMe: Boolean = true,
      withGroupDeleteForMe: Boolean = false,
      waitingToSync: Boolean = false,
  ) {
    composeTestRule.setContent {
      PolySocialTheme {
        ChatsScreen(
            state,
            onOpenChat = { e, g -> opened += e to g },
            onRetry = { retries++ },
            onOpenOneToOneChat = { openedPairs += it },
            onDeleteForMe = if (withDeleteForMe) ({ deletedForMe += it }) else null,
            onDeleteGroupChatForMe =
                if (withGroupDeleteForMe) ({ e, g -> deletedGroupsForMe += e to g }) else null,
            waitingToSync = waitingToSync,
        )
      }
    }
  }

  private fun row(
      groupId: String,
      event: ChatEvent = ChatEvent.Known("Balélec warm-up", EventCategory.PARTY),
      otherNames: List<String> = listOf("Léa", "Tom"),
      otherCount: Int = otherNames.size,
      latest: LatestMessage? =
          LatestMessage(
              Sender.Named("Léa"),
              "I'm at the entrance",
              ChatTime.Today(LocalTime.of(20, 6)),
          ),
  ) = ChatRow("party", groupId, event, otherNames, otherCount, latest)

  /** The row is one button, so its texts are merged into it, as TalkBack reads them. */
  private fun assertInRow(groupId: String, text: String) {
    composeTestRule.onNodeWithTag(ChatsTags.row("party", groupId)).assert(hasText(text))
  }

  @Test
  fun unreadRows_sayUnreadToAccessibilityServices_andReadRowsDont() {
    val unreadPair =
        OneToOneChatRow(
            "lea~me",
            ChatListFriend.Named("Léa Martin"),
            LatestMessage(Sender.Unknown, "On my way, 5 min", ChatTime.Today(LocalTime.of(20, 6))),
            unread = true,
        )
    show(
        ChatsUiState.Chats(
            listOf(
                unreadPair,
                row("g1").copy(unread = true),
                row("g2"),
                unreadPair.copy(pairId = "me~tom", unread = false),
            ),
            isOffline = false,
        )
    )

    val unread =
        SemanticsMatcher.expectValue(
            SemanticsProperties.StateDescription,
            ApplicationProvider.getApplicationContext<Context>().getString(R.string.chats_unread),
        )
    val read = SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription)
    composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow("lea~me")).assert(unread)
    composeTestRule.onNodeWithTag(ChatsTags.row("party", "g1")).assert(unread)
    composeTestRule.onNodeWithTag(ChatsTags.row("party", "g2")).assert(read)
    composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow("me~tom")).assert(read)
    // The unread rows keep their texts and still open their chats.
    assertInRow("g1", "Léa: I'm at the entrance")
    composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow("lea~me")).performClick()
    assertEquals(listOf("lea~me"), openedPairs)
  }

  @Test
  fun aRow_showsTheEventTimeMembersAndLatestMessage_andOpensItsChat() {
    show(ChatsUiState.Chats(listOf(row("g1")), isOffline = false))

    assertInRow("g1", "Balélec warm-up")
    assertInRow("g1", "20:06")
    assertInRow("g1", "Léa, Tom and you")
    assertInRow("g1", "Léa: I'm at the entrance")
    composeTestRule.onNodeWithTag(ChatsTags.OFFLINE_BANNER).assertDoesNotExist()

    composeTestRule.onNodeWithTag(ChatsTags.row("party", "g1")).performClick()

    assertEquals(listOf("party" to "g1"), opened)
  }

  @Test
  fun times_areYesterdayTheWeekdayOrTheDate() {
    fun at(time: ChatTime) = LatestMessage(Sender.You, "Hi", time)
    show(
        ChatsUiState.Chats(
            listOf(
                row("g1", latest = at(ChatTime.Yesterday)),
                row("g2", latest = at(ChatTime.ThisWeek(DayOfWeek.MONDAY))),
                row("g3", latest = at(ChatTime.Earlier(LocalDate.of(2026, 10, 2)))),
            ),
            isOffline = false,
        )
    )

    assertInRow("g1", "Yesterday")
    assertInRow("g2", "Mon")
    assertInRow("g3", "Fri 2 Oct")
    assertInRow("g1", "You: Hi")
  }

  @Test
  fun aChatWithoutMessages_saysSo_withoutATime() {
    show(ChatsUiState.Chats(listOf(row("g1", otherNames = emptyList(), latest = null)), false))

    assertInRow("g1", "No messages yet")
    assertInRow("g1", "Just you")
  }

  @Test
  fun unnamedMembers_areCounted_andSendersFallBack() {
    show(
        ChatsUiState.Chats(
            listOf(
                row(
                    "g1",
                    otherNames = emptyList(),
                    otherCount = 2,
                    latest = LatestMessage(Sender.Unknown, "See you", ChatTime.Yesterday),
                ),
                row(
                    "g2",
                    latest = LatestMessage(Sender.DeletedAccount, "Old", ChatTime.Yesterday),
                ),
            ),
            isOffline = false,
        )
    )

    assertInRow("g1", "3 members")
    assertInRow("g1", "See you")
    assertInRow("g2", "Deleted account: Old")
  }

  @Test
  fun aGroupsUnsentLatestMessage_saysItWasDeleted_withoutItsSender() {
    show(
        ChatsUiState.Chats(
            listOf(
                row("g1", latest = LatestMessage(Sender.Named("Léa"), "", ChatTime.Yesterday)),
                row("g2", latest = LatestMessage(Sender.You, "", ChatTime.Yesterday)),
            ),
            isOffline = false,
        )
    )

    assertInRow("g1", "This message was deleted")
    assertInRow("g1", "Yesterday")
    assertInRow("g2", "This message was deleted")
    composeTestRule.onNodeWithText("Léa: ", substring = true).assertDoesNotExist()
    composeTestRule.onNodeWithText("You: ", substring = true).assertDoesNotExist()
  }

  @Test
  fun aChatWhoseEventIsGone_isAGroupChat() {
    show(ChatsUiState.Chats(listOf(row("g1", event = ChatEvent.Unavailable)), false))

    assertInRow("g1", "Group chat")
  }

  @Test
  fun anEventStillLoading_hasNoTitleYet_butTheRestOfTheRow() {
    show(ChatsUiState.Chats(listOf(row("g1", event = ChatEvent.Loading)), false))

    composeTestRule.onNodeWithTag(ChatsTags.row("party", "g1")).assert(hasText("Léa, Tom and you"))
    composeTestRule.onNodeWithText("Balélec warm-up").assertDoesNotExist()
    composeTestRule.onNodeWithText("Group chat").assertDoesNotExist()
  }

  @Test
  fun offline_showsTheBannerAboveTheChats() {
    show(ChatsUiState.Chats(listOf(row("g1")), isOffline = true))

    composeTestRule.onNodeWithTag(ChatsTags.OFFLINE_BANNER).assertIsDisplayed()
    composeTestRule.onNodeWithTag(ChatsTags.row("party", "g1")).assertIsDisplayed()
  }

  @Test
  fun waitingToSync_showsTheNoteBelowTheOfflineBanner() {
    show(ChatsUiState.Chats(listOf(row("g1")), isOffline = true), waitingToSync = true)

    val banner = composeTestRule.onNodeWithTag(ChatsTags.OFFLINE_BANNER).getBoundsInRoot()
    val note =
        composeTestRule
            .onNodeWithTag(ChatTags.SYNC_NOTE)
            .assertTextEquals("Changes waiting to sync")
            .getBoundsInRoot()
    assertTrue(note.top >= banner.bottom)
    composeTestRule.onNodeWithTag(ChatsTags.row("party", "g1")).assertIsDisplayed()
  }

  @Test
  fun nothingWaitingToSync_showsNoNote() {
    show(ChatsUiState.Chats(listOf(row("g1")), isOffline = true))

    composeTestRule.onNodeWithTag(ChatTags.SYNC_NOTE).assertDoesNotExist()
  }

  @Test
  fun noChats_invitesToJoinAGroup() {
    show(ChatsUiState.Chats(emptyList(), isOffline = false))

    composeTestRule.onNodeWithTag(ChatsTags.EMPTY).assertIsDisplayed()
    composeTestRule.onNodeWithText("Join a group to chat").assertIsDisplayed()
    composeTestRule.onNodeWithTag(ChatsTags.LIST).assertDoesNotExist()
  }

  @Test
  fun couldntLoad_offersRetry() {
    show(ChatsUiState.Error)

    composeTestRule.onNodeWithText("Couldn't load your chats").assertIsDisplayed()
    composeTestRule.onNodeWithTag(C.Tag.error_retry).performClick()

    assertEquals(1, retries)
  }

  @Test
  fun offlineWithNothingSaved_saysSo_withRetry() {
    show(ChatsUiState.OfflineNothingSaved)

    composeTestRule.onNodeWithText("You're offline").assertIsDisplayed()
    composeTestRule.onNodeWithText("Join a group to chat").assertDoesNotExist()
    composeTestRule.onNodeWithTag(C.Tag.error_retry).performClick()

    assertEquals(1, retries)
  }

  @Test
  fun whileLoading_itSaysSo() {
    show(ChatsUiState.Loading)

    composeTestRule.onNodeWithText("Loading chats…").assertIsDisplayed()
  }

  // ---- One-to-one rows (#432, Figma section 25) ----

  private fun pairRow(pairId: String, friend: ChatListFriend, sender: Sender, text: String) =
      OneToOneChatRow(
          pairId,
          friend,
          LatestMessage(sender, text, ChatTime.Today(LocalTime.of(20, 6))),
      )

  @Test
  fun aOneToOneRow_namesTheFriend_prefixesYourMessage_andOpensTheChat() {
    show(
        ChatsUiState.Chats(
            listOf(
                pairRow("lea~me", ChatListFriend.Named("Léa Martin"), Sender.You, "On my way"),
                row("g1"),
            ),
            isOffline = false,
        )
    )

    val lea = composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow("lea~me"))
    lea.assert(hasText("Léa Martin"))
    lea.assert(hasText("You: On my way"))
    lea.assert(hasText("20:06"))
    lea.performClick()

    assertEquals(listOf("lea~me"), openedPairs)
    assertEquals(emptyList<Pair<String, String>>(), opened)
  }

  @Test
  fun theFriendsOwnMessage_hasNoPrefix_andADeletedAccountIsNamedSo() {
    show(
        ChatsUiState.Chats(
            listOf(
                pairRow("lea~me", ChatListFriend.Named("Léa Martin"), Sender.Unknown, "Thanks!"),
                pairRow("gone~me", ChatListFriend.Deleted, Sender.Unknown, "Bye"),
                pairRow("x~me", ChatListFriend.Unavailable, Sender.Unknown, "Hi"),
            ),
            isOffline = false,
        )
    )

    composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow("lea~me")).assert(hasText("Thanks!"))
    val deleted = composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow("gone~me"))
    deleted.assert(hasText("Deleted account"))
    deleted.assert(hasText("Bye"))
    composeTestRule
        .onNodeWithTag(ChatsTags.oneToOneRow("x~me"))
        .assert(hasText("Profile unavailable"))
  }

  @Test
  fun anUnsentLatestMessage_saysItWasDeleted_withoutAPrefix() {
    show(
        ChatsUiState.Chats(
            listOf(
                pairRow("lea~me", ChatListFriend.Named("Léa Martin"), Sender.You, ""),
                pairRow("tom~me", ChatListFriend.Named("Tom Rossi"), Sender.Unknown, ""),
            ),
            isOffline = false,
        )
    )

    val lea = composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow("lea~me"))
    lea.assert(hasText("This message was deleted"))
    lea.assert(hasText("20:06"))
    composeTestRule
        .onNodeWithTag(ChatsTags.oneToOneRow("tom~me"))
        .assert(hasText("This message was deleted"))
    composeTestRule.onNodeWithText("You: ", substring = true).assertDoesNotExist()
  }

  @Test
  fun aFriendWhoseProfileHasntAnswered_hasNoNameYet_butTheRowShows() {
    show(
        ChatsUiState.Chats(
            listOf(pairRow("lea~me", ChatListFriend.Loading, Sender.Unknown, "Hi")),
            isOffline = false,
        )
    )

    val row = composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow("lea~me"))
    row.assert(hasText("Hi"))
    row.assert(hasText("Léa Martin").not())
    row.assert(hasText("Profile unavailable").not())
  }

  @Test
  fun aPartlyFailedList_showsTheNote_andItsRetry() {
    show(ChatsUiState.Chats(listOf(row("g1")), isOffline = false, partlyFailed = true))

    composeTestRule.onNodeWithTag(ChatsTags.PARTLY_FAILED).assertIsDisplayed()
    composeTestRule.onNodeWithTag(ChatsTags.PARTLY_FAILED_RETRY).performClick()

    assertEquals(1, retries)
    assertInRow("g1", "Balélec warm-up")
  }

  @Test
  fun aFullList_hasNoPartlyFailedNote() {
    show(ChatsUiState.Chats(listOf(row("g1")), isOffline = false))

    composeTestRule.onNodeWithTag(ChatsTags.PARTLY_FAILED).assertDoesNotExist()
  }

  // ---- Delete for me (#438, Figma "Delete for me · row action") ----

  private val hasLongClick = SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)

  @Test
  fun aLongPressOnAOneToOneRow_offersDeleteForMe_forADeletedAccountAndAnUnnamedFriendToo() {
    show(
        ChatsUiState.Chats(
            listOf(
                pairRow("lea~me", ChatListFriend.Named("Léa Martin"), Sender.You, "On my way"),
                pairRow("gone~me", ChatListFriend.Deleted, Sender.Unknown, "Bye"),
                pairRow("x~me", ChatListFriend.Unavailable, Sender.Unknown, "Hi"),
            ),
            isOffline = false,
        )
    )

    for (pairId in listOf("lea~me", "gone~me", "x~me")) {
      composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow(pairId)).performTouchInput { longClick() }
      composeTestRule
          .onNodeWithTag(ChatsTags.DELETE_FOR_ME)
          .assertIsDisplayed()
          .assert(hasText("Delete for me"))
          .performClick()
      composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME).assertDoesNotExist()
    }

    assertEquals(listOf("lea~me", "gone~me", "x~me"), deletedForMe)
    assertEquals(emptyList<String>(), openedPairs)
  }

  private val deleteForMeLabel =
      SemanticsMatcher("long click labelled Delete for me") {
        it.config.getOrNull(SemanticsActions.OnLongClick)?.label == "Delete for me"
      }

  @Test
  fun deleteForMe_isNamedForAccessibility_onlyOnRowsWithTheirCallback() {
    show(
        ChatsUiState.Chats(
            listOf(
                pairRow("lea~me", ChatListFriend.Named("Léa Martin"), Sender.You, "On my way"),
                row("g1"),
            ),
            isOffline = false,
        )
    )

    composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow("lea~me")).assert(deleteForMeLabel)
    val group = composeTestRule.onNodeWithTag(ChatsTags.row("party", "g1"))
    group.assert(hasLongClick.not())
    group.performTouchInput { longClick() }
    composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME).assertDoesNotExist()
    assertEquals(emptyList<String>(), deletedForMe)
  }

  @Test
  fun withoutDeleteForMe_noRowHasTheMenu_andALongPressOpensTheChat() {
    show(
        ChatsUiState.Chats(
            listOf(pairRow("lea~me", ChatListFriend.Named("Léa Martin"), Sender.You, "Hi")),
            isOffline = false,
        ),
        withDeleteForMe = false,
    )

    val lea = composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow("lea~me"))
    lea.assert(hasLongClick.not())
    // As before the menu, a long press is then only a tap.
    lea.performTouchInput { longClick() }
    composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME).assertDoesNotExist()
    assertEquals(listOf("lea~me"), openedPairs)
  }

  // ---- Delete for me in group chats (#442) ----

  @Test
  fun aLongPressOnAGroupRow_offersDeleteForMe_forAGroupWithoutAMessageToo() {
    show(
        ChatsUiState.Chats(listOf(row("g1"), row("g2", latest = null)), isOffline = false),
        withGroupDeleteForMe = true,
    )

    for (groupId in listOf("g1", "g2")) {
      composeTestRule.onNodeWithTag(ChatsTags.row("party", groupId)).performTouchInput {
        longClick()
      }
      composeTestRule
          .onNodeWithTag(ChatsTags.DELETE_FOR_ME)
          .assertIsDisplayed()
          .assert(hasText("Delete for me"))
          .performClick()
      composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME).assertDoesNotExist()
    }

    assertEquals(listOf("party" to "g1", "party" to "g2"), deletedGroupsForMe)
    assertEquals(emptyList<String>(), deletedForMe)
    assertEquals(emptyList<Pair<String, String>>(), opened)
  }

  @Test
  fun aGroupRowsDeleteForMe_isNamedForAccessibility_andATapStillOpensTheChat() {
    show(ChatsUiState.Chats(listOf(row("g1")), isOffline = false), withGroupDeleteForMe = true)

    val group = composeTestRule.onNodeWithTag(ChatsTags.row("party", "g1"))
    group.assert(deleteForMeLabel)
    group.performClick()

    assertEquals(listOf("party" to "g1"), opened)
    assertEquals(emptyList<Pair<String, String>>(), deletedGroupsForMe)
  }

  @Test
  fun theDeleteForMeMenu_opensAtFigmasPlace_onAGroupRowAsOnAOneToOneRow() {
    show(
        ChatsUiState.Chats(
            listOf(
                row("g1"),
                pairRow("lea~me", ChatListFriend.Named("Léa Martin"), Sender.You, "Hi"),
            ),
            isOffline = false,
        ),
        withGroupDeleteForMe = true,
    )

    for (tag in listOf(ChatsTags.row("party", "g1"), ChatsTags.oneToOneRow("lea~me"))) {
      val row = composeTestRule.onNodeWithTag(tag)
      row.performTouchInput { longClick() }
      val rowNode = row.fetchSemanticsNode()
      val menu = composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME).fetchSemanticsNode()
      // Figma "Delete for me · row action": the menu's end 20 dp before the row's, its top
      // below the row's middle, 46 dp from its top.
      with(rowNode.layoutInfo.density) {
        val rowEnd = rowNode.positionOnScreen.x + rowNode.size.width
        val menuEnd = menu.positionOnScreen.x + menu.size.width
        assertEquals(rowEnd - 20.dp.toPx(), menuEnd, 1.dp.toPx())
        assertTrue(menu.positionOnScreen.y >= rowNode.positionOnScreen.y + 46.dp.toPx())
      }
      composeTestRule.onNodeWithTag(ChatsTags.DELETE_FOR_ME).performClick()
    }

    assertEquals(listOf("party" to "g1"), deletedGroupsForMe)
    assertEquals(listOf("lea~me"), deletedForMe)
  }

  // ---- Profile photos (#666) ----

  private fun showsPhotoIn(pairId: String) =
      composeTestRule.showsProfilePhotoIn(ChatsTags.oneToOneRow(pairId))

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun eachFriendsPhoto_fillsTheirAvatar_inTheirOwnRowOnly() {
    show(
        ChatsUiState.Chats(
            listOf(
                pairRow("lea~me", ChatListFriend.Named("Léa Martin"), Sender.You, "Hi")
                    .copy(photo = ShownPhoto(oneColorJpeg(Color.GREEN))),
                pairRow("me~tom", ChatListFriend.Named("Tom Rossi"), Sender.You, "Hi")
                    .copy(photo = ShownPhoto(oneColorJpeg(Color.BLUE))),
                pairRow("me~sam", ChatListFriend.Named("Sam Keller"), Sender.You, "Hi"),
                pairRow("gone~me", ChatListFriend.Deleted, Sender.Unknown, "Bye"),
                row("g1"),
            ),
            isOffline = false,
        )
    )

    composeTestRule.waitUntil(5_000) { showsPhotoIn("lea~me") && showsPhotoIn("me~tom") }
    composeTestRule.assertProfilePhotoColorIn(ChatsTags.oneToOneRow("lea~me"), Color.GREEN)
    composeTestRule.assertProfilePhotoColorIn(ChatsTags.oneToOneRow("me~tom"), Color.BLUE)
    // The photo takes the initials' place, in the same 48 dp circle.
    val photo =
        composeTestRule
            .onAllNodes(profilePhotoIn(ChatsTags.oneToOneRow("lea~me")), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .single()
    with(photo.layoutInfo.density) { assertEquals(48.dp.roundToPx(), photo.size.width) }
    composeTestRule.onNodeWithText("LM", useUnmergedTree = true).assertDoesNotExist()
    composeTestRule.onNodeWithText("TR", useUnmergedTree = true).assertDoesNotExist()
    composeTestRule.onNodeWithText("SK", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithText("?", useUnmergedTree = true).assertIsDisplayed()
    assertEquals(listOf(false, false), listOf("me~sam", "gone~me").map(::showsPhotoIn))
  }

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun aFriendsPhoto_isNotDescribed_sinceTheirNameIsNextToIt() {
    show(
        ChatsUiState.Chats(
            listOf(
                pairRow("lea~me", ChatListFriend.Named("Léa Martin"), Sender.You, "Hi")
                    .copy(photo = ShownPhoto(oneColorJpeg(Color.GREEN)))
            ),
            isOffline = false,
        )
    )

    composeTestRule.waitUntil(5_000) { showsPhotoIn("lea~me") }
    composeTestRule.assertProfilePhotoUndescribedIn(ChatsTags.oneToOneRow("lea~me"))
  }

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun aPhotoThatIsntAnImage_keepsTheInitials() {
    show(
        ChatsUiState.Chats(
            listOf(
                pairRow("lea~me", ChatListFriend.Named("Léa Martin"), Sender.You, "Hi")
                    .copy(photo = ShownPhoto(byteArrayOf(1, 2, 3))),
                pairRow("me~tom", ChatListFriend.Named("Tom Rossi"), Sender.You, "Hi")
                    .copy(photo = ShownPhoto(oneColorJpeg(Color.BLUE))),
            ),
            isOffline = false,
        )
    )

    composeTestRule.waitUntil(5_000) { showsPhotoIn("me~tom") }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithText("LM", useUnmergedTree = true).assertIsDisplayed()
    assertFalse(showsPhotoIn("lea~me"))
  }

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun aRowWhosePhotoGoes_showsTheInitialsAgain() {
    val lea = pairRow("lea~me", ChatListFriend.Named("Léa Martin"), Sender.You, "Hi")
    var state by
        mutableStateOf(
            ChatsUiState.Chats(
                listOf(lea.copy(photo = ShownPhoto(oneColorJpeg(Color.GREEN)))),
                isOffline = false,
            )
        )
    composeTestRule.setContent {
      PolySocialTheme { ChatsScreen(state, onOpenChat = { _, _ -> }, onRetry = {}) }
    }
    composeTestRule.waitUntil(5_000) { showsPhotoIn("lea~me") }

    state = ChatsUiState.Chats(listOf(lea), isOffline = false)
    composeTestRule.waitUntil(5_000) { !showsPhotoIn("lea~me") }

    composeTestRule.onNodeWithText("LM", useUnmergedTree = true).assertIsDisplayed()
  }
}
