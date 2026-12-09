// Contributors: Gemini 4 Neon (high) (unit tests for SearchChatsViewModel and state mapping,
// #646), under Lucas Pinto Ricardo's supervision and approval.
package com.polysocial.ui.chat

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.chat.UNSENT_MESSAGE_TEXT
import com.polysocial.model.event.EventCategory
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchChatsViewModelTest {

  private val time = ChatTime.Today(LocalTime.of(20, 6))

  private val cineClub =
      ChatRow(
          eventId = "e1",
          groupId = "g1",
          event = ChatEvent.Known("Ciné-club: Dune", EventCategory.CULTURE),
          otherNames = listOf("Léa", "Tom"),
          otherCount = 2,
          latest = LatestMessage(Sender.Named("Tom"), "Popcorn is on me", time),
          unread = true,
      )

  private val friendLea =
      OneToOneChatRow(
          pairId = "lea~me",
          friend = ChatListFriend.Named("Léa Martin"),
          latest = LatestMessage(Sender.Unknown, "On my way", time),
      )

  private val unavailableGroup =
      ChatRow(
          eventId = "e2",
          groupId = "g2",
          event = ChatEvent.Unavailable,
          otherNames = emptyList(),
          otherCount = 0,
          latest = null,
      )

  private val unsentOneToOne =
      OneToOneChatRow(
          pairId = "me~tom",
          friend = ChatListFriend.Deleted,
          latest = LatestMessage(Sender.You, UNSENT_MESSAGE_TEXT, time),
      )

  @Test
  fun queryUpdatesClearAndSurvivesSavedStateHandle() {
    val handle = SavedStateHandle()
    val viewModel = SearchChatsViewModel(handle)

    assertEquals("", viewModel.query.value)
    viewModel.onQueryChange("dune")
    assertEquals("dune", viewModel.query.value)
    assertEquals("dune", handle.get<String>(SearchChatsViewModel.QUERY_KEY))

    val recreated = SearchChatsViewModel(handle)
    assertEquals("dune", recreated.query.value)

    recreated.clearQuery()
    assertEquals("", recreated.query.value)
  }

  @Test
  fun loadingErrorAndOfflineNothingSavedPassThrough() {
    assertEquals(SearchChatsUiState.Loading, searchChatsUiState(ChatsUiState.Loading, "lea"))
    assertEquals(SearchChatsUiState.Error, searchChatsUiState(ChatsUiState.Error, "lea"))
    assertEquals(
        SearchChatsUiState.OfflineNothingSaved,
        searchChatsUiState(ChatsUiState.OfflineNothingSaved, "lea"),
    )
  }

  @Test
  fun emptyChatListMapsToNoChats_preservingOfflineAndPartlyFailed() {
    val result =
        searchChatsUiState(
            ChatsUiState.Chats(emptyList(), isOffline = true, partlyFailed = true),
            query = "lea",
        )
    assertEquals(SearchChatsUiState.NoChats(isOffline = true, partlyFailed = true), result)
  }

  @Test
  fun blankQueryWithChatsMapsToEmptyQuery() {
    val chats = ChatsUiState.Chats(listOf(cineClub), isOffline = true, partlyFailed = false)
    assertEquals(
        SearchChatsUiState.EmptyQuery(isOffline = true, partlyFailed = false),
        searchChatsUiState(chats, "   "),
    )
  }

  @Test
  fun matchesGroupTitleMemberFriendAndLatestMessage() {
    val chats =
        ChatsUiState.Chats(
            listOf(cineClub, friendLea, unavailableGroup, unsentOneToOne),
            isOffline = false,
            partlyFailed = true,
        )

    assertEquals(
        SearchChatsUiState.Results(
            listOf(cineClub, friendLea),
            isOffline = false,
            partlyFailed = true,
        ),
        searchChatsUiState(chats, "lea"),
    )
    assertEquals(
        SearchChatsUiState.Results(listOf(cineClub), isOffline = false, partlyFailed = true),
        searchChatsUiState(chats, "popcorn"),
    )
    assertEquals(
        SearchChatsUiState.Results(listOf(friendLea), isOffline = false, partlyFailed = true),
        searchChatsUiState(chats, "martin"),
    )
  }

  @Test
  fun unavailableLoadingDeletedAndUnsentDoNotFalselyMatch() {
    val loadingGroup =
        ChatRow(
            eventId = "e3",
            groupId = "g3",
            event = ChatEvent.Loading,
            otherNames = emptyList(),
            otherCount = 1,
            latest = LatestMessage(Sender.Named("Sam"), UNSENT_MESSAGE_TEXT, time),
        )
    val loadingFriend =
        OneToOneChatRow(
            pairId = "me~sam",
            friend = ChatListFriend.Loading,
            latest = LatestMessage(Sender.Unknown, UNSENT_MESSAGE_TEXT, time),
        )
    val chats =
        ChatsUiState.Chats(
            listOf(unavailableGroup, unsentOneToOne, loadingGroup, loadingFriend),
            isOffline = false,
        )

    assertEquals(
        SearchChatsUiState.NoMatches(isOffline = false, partlyFailed = false),
        searchChatsUiState(chats, "deleted"),
    )
    assertEquals(
        SearchChatsUiState.NoMatches(isOffline = false, partlyFailed = false),
        searchChatsUiState(chats, "group"),
    )
  }
}
