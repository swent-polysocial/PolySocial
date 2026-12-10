// Contributors: Gemini 4 Neon (high) (SearchChatsViewModel and UI state mapping, #646), under
// Lucas Pinto Ricardo's supervision and approval.
package com.polysocial.ui.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.polysocial.model.chat.SearchableChat
import com.polysocial.model.chat.UNSENT_MESSAGE_TEXT
import com.polysocial.model.chat.filterChats
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** What the Search chats screen shows (Figma section 29, #646). */
sealed interface SearchChatsUiState {
  /** The student's chats haven't arrived yet. */
  data object Loading : SearchChatsUiState

  /** The chats couldn't be read: "Couldn't load your chats" and Retry. */
  data object Error : SearchChatsUiState

  /** Offline with no chat saved on this device: "You're offline" and Retry. */
  data object OfflineNothingSaved : SearchChatsUiState

  /** The student has no chats to search: shows the shared "Join a group to chat" empty state. */
  data class NoChats(val isOffline: Boolean, val partlyFailed: Boolean) : SearchChatsUiState

  /** The student has chats and hasn't typed a query yet: "Search your chats". */
  data class EmptyQuery(val isOffline: Boolean, val partlyFailed: Boolean) : SearchChatsUiState

  /** A non-blank query matched no chat: "No matching chats" with Clear search. */
  data class NoMatches(val isOffline: Boolean, val partlyFailed: Boolean) : SearchChatsUiState

  /** Matching group and one-to-one chats, in their original activity order. */
  data class Results(
      val rows: List<ChatListRow>,
      val isOffline: Boolean,
      val partlyFailed: Boolean,
  ) : SearchChatsUiState
}

/**
 * Owns the Search chats screen's query state (#646), preserved across configuration changes through
 * [SavedStateHandle]. The chats themselves come from the Chats tab's [ChatsViewModel], so search
 * opens immediately with already-loaded chats and issues no duplicate Firestore listeners.
 */
@HiltViewModel
class SearchChatsViewModel @Inject constructor(private val savedStateHandle: SavedStateHandle) :
    ViewModel() {
  /** The current search text entered by the student. */
  val query: StateFlow<String> = savedStateHandle.getStateFlow(QUERY_KEY, "")

  /** Updates the search query as the student types. */
  fun onQueryChange(value: String) {
    savedStateHandle[QUERY_KEY] = value
  }

  /** Resets the search query to blank. */
  fun clearQuery() {
    savedStateHandle[QUERY_KEY] = ""
  }

  companion object {
    const val QUERY_KEY = "search_chats_query"
  }
}

/**
 * Derives the [SearchChatsUiState] from the Chats tab's [chatsState] and the current [query]
 * (#646). Pure function so every branch is unit-testable without Android or Firebase.
 */
fun searchChatsUiState(chatsState: ChatsUiState, query: String): SearchChatsUiState =
    when (chatsState) {
      ChatsUiState.Loading -> SearchChatsUiState.Loading
      ChatsUiState.Error -> SearchChatsUiState.Error
      ChatsUiState.OfflineNothingSaved -> SearchChatsUiState.OfflineNothingSaved
      is ChatsUiState.Chats ->
          when {
            chatsState.rows.isEmpty() ->
                SearchChatsUiState.NoChats(chatsState.isOffline, chatsState.partlyFailed)
            query.isBlank() ->
                SearchChatsUiState.EmptyQuery(chatsState.isOffline, chatsState.partlyFailed)
            else -> {
              val matches = filterChats(chatsState.rows, query) { it.toSearchableChat() }
              if (matches.isEmpty()) {
                SearchChatsUiState.NoMatches(chatsState.isOffline, chatsState.partlyFailed)
              } else {
                SearchChatsUiState.Results(matches, chatsState.isOffline, chatsState.partlyFailed)
              }
            }
          }
    }

/**
 * Extracts the searchable text fields from a chat row (#646). Loading/unavailable titles and unsent
 * messages are omitted so placeholder copy never causes false matches. Group chats intentionally
 * match [ChatRow.otherNames] (first names only, matching what the row displays) so search reuses
 * [ChatsViewModel]'s rows without extra full-name fields.
 */
internal fun ChatListRow.toSearchableChat(): SearchableChat =
    when (this) {
      is ChatRow ->
          SearchableChat(
              title = (event as? ChatEvent.Known)?.title,
              participants = otherNames,
              latestMessage = latest?.text?.takeIf { it != UNSENT_MESSAGE_TEXT },
          )
      is OneToOneChatRow ->
          SearchableChat(
              title = (friend as? ChatListFriend.Named)?.name,
              latestMessage = latest.text.takeIf { it != UNSENT_MESSAGE_TEXT },
          )
    }
