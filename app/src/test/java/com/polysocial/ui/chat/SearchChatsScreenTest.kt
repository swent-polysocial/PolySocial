// Contributors: Gemini 4 Neon (high) (UI tests for SearchChatsScreen from Figma section 29,
// #646), under Lucas Pinto Ricardo's supervision and approval.
package com.polysocial.ui.chat

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.event.EventCategory
import com.polysocial.resources.C
import com.polysocial.ui.theme.PolySocialTheme
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** UI tests for [SearchChatsScreen] (#646), driven from [SearchChatsUiState] alone. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class SearchChatsScreenTest {

  @get:Rule val composeTestRule = createComposeRule()

  private var backClicks = 0
  private var clearClicks = 0
  private var retryClicks = 0
  private val queries = mutableListOf<String>()
  private val openedGroups = mutableListOf<Pair<String, String>>()
  private val openedPairs = mutableListOf<String>()

  private val groupRow =
      ChatRow(
          eventId = "party",
          groupId = "g1",
          event = ChatEvent.Known("Balélec warm-up", EventCategory.PARTY),
          otherNames = listOf("Léa", "Tom"),
          otherCount = 2,
          latest =
              LatestMessage(Sender.Named("Léa"), "On my way", ChatTime.Today(LocalTime.of(20, 6))),
          unread = true,
      )

  private val friendRow =
      OneToOneChatRow(
          pairId = "lea~me",
          friend = ChatListFriend.Named("Léa Martin"),
          latest =
              LatestMessage(Sender.Unknown, "See you soon", ChatTime.Today(LocalTime.of(20, 8))),
      )

  private fun actions(
      onQueryChange: (String) -> Unit = { queries += it },
      onClearQuery: () -> Unit = { clearClicks++ },
  ) =
      SearchChatsActions(
          onQueryChange = onQueryChange,
          onClearQuery = onClearQuery,
          onBack = { backClicks++ },
          onOpenChat = { e, g -> openedGroups += e to g },
          onOpenOneToOneChat = { openedPairs += it },
          onRetry = { retryClicks++ },
      )

  private fun show(query: String, state: SearchChatsUiState) {
    composeTestRule.setContent { PolySocialTheme { SearchChatsScreen(query, state, actions()) } }
  }

  @Test
  fun emptyQuery_showsPrompt_hidesClearButton_andBackForwards() {
    show("", SearchChatsUiState.EmptyQuery(isOffline = false, partlyFailed = false))

    composeTestRule.onNodeWithTag(SearchChatsTags.SCREEN).assertIsDisplayed()
    composeTestRule.onNodeWithTag(SearchChatsTags.EMPTY_QUERY).assertIsDisplayed()
    composeTestRule.onNodeWithText("Search your chats").assertIsDisplayed()
    composeTestRule.onNodeWithTag(SearchChatsTags.CLEAR).assertDoesNotExist()

    composeTestRule.onNodeWithTag(SearchChatsTags.INPUT).performTextInput("lea")
    assertEquals(listOf("lea"), queries)

    composeTestRule.onNodeWithTag(SearchChatsTags.BACK).performClick()
    assertEquals(1, backClicks)
  }

  @Test
  fun results_showGroupAndOneToOneRows_openOnTap_andClearQuery() {
    show(
        "lea",
        SearchChatsUiState.Results(
            listOf(groupRow, friendRow),
            isOffline = false,
            partlyFailed = false,
        ),
    )

    composeTestRule.onNodeWithTag(SearchChatsTags.RESULTS).assertIsDisplayed()
    composeTestRule
        .onNodeWithTag(ChatsTags.row("party", "g1"))
        .assert(hasText("Balélec warm-up"))
        .performClick()
    composeTestRule
        .onNodeWithTag(ChatsTags.oneToOneRow("lea~me"))
        .assert(hasText("Léa Martin"))
        .performClick()

    assertEquals(listOf("party" to "g1"), openedGroups)
    assertEquals(listOf("lea~me"), openedPairs)

    composeTestRule.onNodeWithTag(SearchChatsTags.INPUT).performImeAction()
    composeTestRule.onNodeWithTag(SearchChatsTags.CLEAR).performClick()
    assertEquals(1, clearClicks)
  }

  @Test
  fun noMatches_showsEmptyFilterAndClearSearchAction() {
    show("ski", SearchChatsUiState.NoMatches(isOffline = false, partlyFailed = false))

    composeTestRule.onNodeWithTag(SearchChatsTags.NO_MATCHES).assertIsDisplayed()
    composeTestRule.onNodeWithText("No matching chats").assertIsDisplayed()
    composeTestRule.onNodeWithTag(SearchChatsTags.CLEAR_ACTION).performClick()
    assertEquals(1, clearClicks)
  }

  @Test
  fun offlineAndPartlyFailedBannersShowAboveResults_andRetryForwards() {
    show(
        "lea",
        SearchChatsUiState.Results(listOf(groupRow), isOffline = true, partlyFailed = true),
    )

    composeTestRule.onNodeWithTag(SearchChatsTags.OFFLINE_BANNER).assertIsDisplayed()
    composeTestRule.onNodeWithTag(ChatsTags.PARTLY_FAILED).assertIsDisplayed()
    composeTestRule.onNodeWithTag(ChatsTags.PARTLY_FAILED_RETRY).performClick()
    assertEquals(1, retryClicks)
  }

  @Test
  fun loadingState_showsSharedLoadingIndicator() {
    show("", SearchChatsUiState.Loading)
    composeTestRule.onNodeWithTag(C.Tag.loading_state).assertIsDisplayed()
  }

  @Test
  fun errorState_showsErrorAndRetry() {
    show("", SearchChatsUiState.Error)
    composeTestRule.onNodeWithText("Couldn't load your chats").assertIsDisplayed()
    composeTestRule.onNodeWithTag(C.Tag.error_retry).performClick()
    assertEquals(1, retryClicks)
  }

  @Test
  fun offlineNothingSavedState_showsOfflineErrorAndRetry() {
    show("", SearchChatsUiState.OfflineNothingSaved)
    composeTestRule.onNodeWithText("You're offline").assertIsDisplayed()
    composeTestRule.onNodeWithTag(C.Tag.error_retry).performClick()
    assertEquals(1, retryClicks)
  }

  @Test
  fun noChatsState_showsSharedEmptyChats() {
    show("", SearchChatsUiState.NoChats(isOffline = false, partlyFailed = false))
    composeTestRule.onNodeWithTag(ChatsTags.EMPTY).assertIsDisplayed()
  }

  @Test
  fun liveQueryTransitions_updateBetweenPromptResultsAndNoMatches() {
    var query by mutableStateOf("")
    var state by
        mutableStateOf<SearchChatsUiState>(
            SearchChatsUiState.EmptyQuery(isOffline = false, partlyFailed = false)
        )
    composeTestRule.setContent {
      PolySocialTheme {
        SearchChatsScreen(
            query,
            state,
            actions(onQueryChange = { query = it }, onClearQuery = { query = "" }),
        )
      }
    }

    composeTestRule.onNodeWithTag(SearchChatsTags.EMPTY_QUERY).assertIsDisplayed()
    query = "lea"
    state = SearchChatsUiState.Results(listOf(groupRow), isOffline = false, partlyFailed = false)
    composeTestRule.onNodeWithTag(SearchChatsTags.RESULTS).assertIsDisplayed()
    query = "ski"
    state = SearchChatsUiState.NoMatches(isOffline = false, partlyFailed = false)
    composeTestRule.onNodeWithTag(SearchChatsTags.NO_MATCHES).assertIsDisplayed()
    composeTestRule.onNodeWithTag(SearchChatsTags.CLEAR_ACTION).performClick()
    state = SearchChatsUiState.EmptyQuery(isOffline = false, partlyFailed = false)
    composeTestRule.onNodeWithTag(SearchChatsTags.EMPTY_QUERY).assertIsDisplayed()
  }
}
