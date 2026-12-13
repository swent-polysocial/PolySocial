// Contributors: Gemini 4 Neon (high) (route tests for SearchChatsRoute on fakes, #646), under
// Lucas Pinto Ricardo's supervision and approval; Claude.
package com.polysocial.ui.chat

import android.app.Application
import android.graphics.Color
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.chat.ChatsRepository
import com.polysocial.model.chat.FakeMessageRepository
import com.polysocial.model.chat.FakeOneToOneChatRepository
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.friend.FakeFriendRepository
import com.polysocial.model.friend.friendshipId
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.photo.oneColorJpeg
import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.PublicProfile
import com.polysocial.resources.C
import com.polysocial.ui.theme.PolySocialTheme
import com.polysocial.utils.assertProfilePhotoColorIn
import com.polysocial.utils.showsProfilePhotoIn
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** [SearchChatsRoute] with real [ChatsViewModel] and [SearchChatsViewModel] on the fakes (#646). */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class SearchChatsRouteTest {

  @get:Rule val composeTestRule = createComposeRule()

  private val groups = FakeGroupRepository(currentUid = "me")
  private val messages =
      FakeMessageRepository(currentUid = "me").apply { membersOf = groups::memberUidsOf }
  private val events =
      FakeEventRepository(currentUid = "me").apply {
        seed(
            validEvent(title = "Balélec warm-up").copy(id = "party", category = EventCategory.PARTY)
        )
        seed(
            validEvent(title = "Ciné-club: Dune")
                .copy(id = "cine", category = EventCategory.CULTURE)
        )
      }
  private val friends = FakeFriendRepository(currentUid = "me")
  private val oneToOne =
      FakeOneToOneChatRepository(currentUid = "me").apply { friendshipOf = friends::friendship }
  private val network = FakeNetworkMonitor()
  private val profiles =
      FakePublicProfileRepository(
          mutableMapOf(
              "lea" to PublicProfile("lea", "Léa Martin", "IN", "BA3"),
              "tom" to PublicProfile("tom", "Tom Blanc", "SC", "BA5"),
          )
      )
  private val photos = FakeProfilePhotoRepository("me")
  private val openedGroups = mutableListOf<Pair<String, String>>()
  private val openedPairs = mutableListOf<String>()
  private var backClicks = 0

  private fun show() {
    val chatsViewModel =
        ChatsViewModel(
            ChatsRepository(groups, messages),
            oneToOne,
            messages,
            friends,
            events,
            profiles,
            photos,
            FakeAuthRepository(AuthUser("me", "me@epfl.ch", true)),
            network,
            Clock.fixed(Instant.parse("2030-01-02T11:00:00Z"), ZoneId.of("Europe/Zurich")),
        )
    val searchViewModel = SearchChatsViewModel(SavedStateHandle())
    composeTestRule.setContent {
      PolySocialTheme {
        SearchChatsRoute(
            onBack = { backClicks++ },
            onOpenChat = { e, g -> openedGroups += e to g },
            onOpenOneToOneChat = { openedPairs += it },
            chatsViewModel = chatsViewModel,
            searchViewModel = searchViewModel,
        )
      }
    }
    composeTestRule.waitForIdle()
  }

  @Test
  fun searchFiltersGroupAndOneToOneChats_andOpensMatchedChat() {
    val party = groups.seedGroup("party", listOf("me", "lea"))
    val cine = groups.seedGroup("cine", listOf("me", "tom"))
    messages.seedMessage("party", party.id, "m1", "lea", "At the entrance", NOON)
    messages.seedMessage("cine", cine.id, "m2", "tom", "Popcorn ready", NOON)
    val leaChat = checkNotNull(friendshipId("me", "lea"))
    friends.seedAcceptedFriendship("me", "lea")
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "See you there", NOON)

    show()

    composeTestRule.onNodeWithTag(SearchChatsTags.EMPTY_QUERY).assertIsDisplayed()

    composeTestRule.onNodeWithTag(SearchChatsTags.INPUT).performTextInput("balelec")
    composeTestRule
        .onNodeWithTag(ChatsTags.row("party", party.id))
        .assert(hasText("Balélec warm-up"))
    composeTestRule.onNodeWithTag(ChatsTags.row("cine", cine.id)).assertDoesNotExist()
    composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow(leaChat)).assertDoesNotExist()

    composeTestRule.onNodeWithTag(ChatsTags.row("party", party.id)).performClick()
    assertEquals(listOf("party" to party.id), openedGroups)

    composeTestRule.onNodeWithTag(SearchChatsTags.CLEAR).performClick()
    composeTestRule.onNodeWithTag(SearchChatsTags.EMPTY_QUERY).assertIsDisplayed()

    composeTestRule.onNodeWithTag(SearchChatsTags.INPUT).performTextInput("martin")
    composeTestRule.onNodeWithTag(ChatsTags.oneToOneRow(leaChat)).performClick()
    assertEquals(listOf(leaChat), openedPairs)
  }

  @Test
  fun offlineCachedChatsStaySearchable_andRetryRecoversError() {
    val party = groups.seedGroup("party", listOf("me", "lea"))
    messages.seedMessage("party", party.id, "m1", "lea", "Meet outside", NOON)
    groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
    oneToOne.readFailure = FakeMessageRepository.ReadFailure.NETWORK
    show()

    groups.readFailure = null
    oneToOne.readFailure = null
    groups.readFromCache = true
    network.online = false
    composeTestRule.onNodeWithTag(C.Tag.error_retry).performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag(SearchChatsTags.OFFLINE_BANNER).assertIsDisplayed()
    composeTestRule.onNodeWithTag(SearchChatsTags.INPUT).performTextInput("outside")
    composeTestRule.onNodeWithTag(ChatsTags.row("party", party.id)).assertIsDisplayed()

    composeTestRule.onNodeWithTag(SearchChatsTags.BACK).performClick()
    assertEquals(1, backClicks)
  }

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun aResultsFriend_showsTheirPhoto_andAFriendWithoutOneTheirInitials() {
    profiles.profiles["lea"] =
        profiles.profiles
            .getValue("lea")
            .copy(photoUpdatedAt = Instant.parse("2029-12-01T10:00:00Z"))
    photos.photos["lea"] = oneColorJpeg(Color.GREEN)
    val rows = listOf("lea", "tom").associateWith { checkNotNull(friendshipId("me", it)) }
    for ((friend, chat) in rows) {
      friends.seedAcceptedFriendship("me", friend)
      oneToOne.seedChat(chat)
      oneToOne.seedMessage(chat, "p-$friend", friend, "See you there", NOON)
    }
    val leaRow = ChatsTags.oneToOneRow(rows.getValue("lea"))
    show()

    composeTestRule.onNodeWithTag(SearchChatsTags.INPUT).performTextInput("see you")
    composeTestRule.waitUntil(5_000) { composeTestRule.showsProfilePhotoIn(leaRow) }

    composeTestRule.assertProfilePhotoColorIn(leaRow, Color.GREEN)
    composeTestRule.onNodeWithText("LM", useUnmergedTree = true).assertDoesNotExist()
    composeTestRule.onNodeWithText("TB", useUnmergedTree = true).assertIsDisplayed()
    assertFalse(composeTestRule.showsProfilePhotoIn(ChatsTags.oneToOneRow(rows.getValue("tom"))))
  }

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun narrowingTheResults_keepsEachFriendsOwnPhoto() {
    val colors = mapOf("lea" to Color.GREEN, "tom" to Color.BLUE)
    val rows = colors.keys.associateWith { checkNotNull(friendshipId("me", it)) }
    for ((friend, chat) in rows) {
      profiles.profiles[friend] =
          profiles.profiles
              .getValue(friend)
              .copy(photoUpdatedAt = Instant.parse("2029-12-01T10:00:00Z"))
      photos.photos[friend] = oneColorJpeg(colors.getValue(friend))
      friends.seedAcceptedFriendship("me", friend)
      oneToOne.seedChat(chat)
      oneToOne.seedMessage(chat, "p-$friend", friend, "See you there", NOON)
    }
    val leaRow = ChatsTags.oneToOneRow(rows.getValue("lea"))
    val tomRow = ChatsTags.oneToOneRow(rows.getValue("tom"))
    show()
    composeTestRule.onNodeWithTag(SearchChatsTags.INPUT).performTextInput("see you")
    composeTestRule.waitUntil(5_000) {
      composeTestRule.showsProfilePhotoIn(leaRow) && composeTestRule.showsProfilePhotoIn(tomRow)
    }
    composeTestRule.assertProfilePhotoColorIn(leaRow, Color.GREEN)
    composeTestRule.assertProfilePhotoColorIn(tomRow, Color.BLUE)

    // Only Tom's chat matches now, in the list's first place, where Léa's was.
    composeTestRule.onNodeWithTag(SearchChatsTags.CLEAR).performClick()
    composeTestRule.onNodeWithTag(SearchChatsTags.INPUT).performTextInput("blanc")
    composeTestRule.waitUntil(5_000) { composeTestRule.showsProfilePhotoIn(tomRow) }

    composeTestRule.onNodeWithTag(leaRow).assertDoesNotExist()
    composeTestRule.assertProfilePhotoColorIn(tomRow, Color.BLUE)
  }

  private companion object {
    val NOON: Instant = Instant.parse("2030-01-02T11:00:00Z")
  }
}
