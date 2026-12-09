// Contributors: Gemini 4 Neon (high) (SearchChatsScreen and SearchChatsRoute from Figma section
// 29, #646), under Lucas Pinto Ricardo's supervision and approval.
package com.polysocial.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.polysocial.R
import com.polysocial.resources.C
import com.polysocial.ui.common.ErrorState
import com.polysocial.ui.common.LoadingState
import com.polysocial.ui.common.OfflineBanner
import com.polysocial.ui.common.SubpageHeader
import com.polysocial.ui.common.secondaryTextStyle
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.Ink3
import com.polysocial.ui.theme.Surface

/** Test tags of the Search chats screen (#646). */
object SearchChatsTags {
  const val SCREEN = C.Tag.search_chats_screen
  const val BACK = C.Tag.search_chats_back
  const val INPUT = C.Tag.search_chats_input
  const val CLEAR = C.Tag.search_chats_clear
  const val EMPTY_QUERY = C.Tag.search_chats_empty_query
  const val NO_MATCHES = C.Tag.search_chats_no_matches
  const val CLEAR_ACTION = C.Tag.search_chats_clear_action
  const val RESULTS = C.Tag.search_chats_results
  const val OFFLINE_BANNER = C.Tag.search_chats_offline_banner
}

/** User callbacks handled by [SearchChatsScreen] (#646). */
data class SearchChatsActions(
    val onQueryChange: (String) -> Unit,
    val onClearQuery: () -> Unit,
    val onBack: () -> Unit,
    val onOpenChat: (eventId: String, groupId: String) -> Unit,
    val onOpenOneToOneChat: (pairId: String) -> Unit,
    val onRetry: () -> Unit,
)

/**
 * The Search chats destination (#646, Figma section 29), opened from the Chats tab's search icon.
 * Shares the Chats tab's [ChatsViewModel] (scoped to [chatsViewModelStoreOwner]) so loaded chats
 * are searchable immediately without extra Firestore reads, while [searchViewModel] keeps the
 * search query scoped to this screen.
 */
@Composable
fun SearchChatsRoute(
    onBack: () -> Unit,
    onOpenChat: (eventId: String, groupId: String) -> Unit,
    onOpenOneToOneChat: (pairId: String) -> Unit,
    modifier: Modifier = Modifier,
    chatsViewModelStoreOwner: ViewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current),
    chatsViewModel: ChatsViewModel = hiltViewModel(chatsViewModelStoreOwner),
    searchViewModel: SearchChatsViewModel = hiltViewModel(),
) {
  val chatsState by chatsViewModel.state.collectAsStateWithLifecycle()
  val query by searchViewModel.query.collectAsStateWithLifecycle()
  val state = remember(chatsState, query) { searchChatsUiState(chatsState, query) }
  SearchChatsScreen(
      query = query,
      state = state,
      actions =
          SearchChatsActions(
              onQueryChange = searchViewModel::onQueryChange,
              onClearQuery = searchViewModel::clearQuery,
              onBack = onBack,
              onOpenChat = onOpenChat,
              onOpenOneToOneChat = onOpenOneToOneChat,
              onRetry = chatsViewModel::retry,
          ),
      modifier = modifier,
  )
}

/**
 * Stateless Search chats screen from [query] and [state] alone (Figma section 29, #646): a Back
 * control paired with a pill search input, optional offline / partly-failed notes, and the matching
 * chats or state message below.
 */
@Composable
fun SearchChatsScreen(
    query: String,
    state: SearchChatsUiState,
    actions: SearchChatsActions,
    modifier: Modifier = Modifier,
) {
  Column(modifier.fillMaxSize().background(Bg).testTag(SearchChatsTags.SCREEN)) {
    SubpageHeader(tag = SearchChatsTags.BACK, onBack = actions.onBack) {
      SearchChatsField(query, actions.onQueryChange, actions.onClearQuery)
    }
    SearchChatsBody(state = state, actions = actions, modifier = Modifier.weight(1f))
  }
}

@Composable
private fun SearchChatsField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
) {
  val focusManager = LocalFocusManager.current
  val placeholder = stringResource(R.string.search_chats_placeholder)
  val clearDescription = stringResource(R.string.search_chats_clear)
  val textStyle = MaterialTheme.typography.bodyLarge.copy(lineHeight = 20.sp, color = Ink)
  Box(
      modifier =
          Modifier.fillMaxWidth().height(44.dp).background(Surface, RoundedCornerShape(22.dp)),
      contentAlignment = Alignment.CenterEnd,
  ) {
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = textStyle,
        cursorBrush = SolidColor(Ink),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        modifier =
            Modifier.fillMaxWidth()
                .padding(end = if (query.isNotEmpty()) 40.dp else 0.dp)
                .testTag(SearchChatsTags.INPUT),
        decorationBox = { innerTextField ->
          Row(
              modifier = Modifier.fillMaxWidth().height(44.dp).padding(start = 14.dp, end = 10.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
                painterResource(R.drawable.ic_search),
                contentDescription = null,
                tint = Ink2,
                modifier = Modifier.size(18.dp),
            )
            Box(Modifier.weight(1f)) {
              if (query.isEmpty()) Text(placeholder, style = textStyle, color = Ink3)
              innerTextField()
            }
          }
        },
    )
    if (query.isNotEmpty()) {
      Box(
          modifier =
              Modifier.padding(end = 4.dp)
                  .size(36.dp)
                  .clip(CircleShape)
                  .clickable(role = Role.Button, onClick = onClearQuery)
                  .semantics { contentDescription = clearDescription }
                  .testTag(SearchChatsTags.CLEAR),
          contentAlignment = Alignment.Center,
      ) {
        Icon(
            painterResource(R.drawable.ic_close),
            contentDescription = null,
            tint = Ink2,
            modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

@Composable
private fun SearchChatsBody(
    state: SearchChatsUiState,
    actions: SearchChatsActions,
    modifier: Modifier,
) {
  when (state) {
    SearchChatsUiState.Loading -> LoadingState(stringResource(R.string.loading_chats), modifier)
    SearchChatsUiState.Error ->
        ErrorState(
            stringResource(R.string.chats_error_title),
            stringResource(R.string.chats_error_body),
            actions.onRetry,
            modifier,
        )
    SearchChatsUiState.OfflineNothingSaved ->
        ErrorState(
            stringResource(R.string.chats_offline_title),
            stringResource(R.string.chats_offline_nothing_saved),
            actions.onRetry,
            modifier,
        )
    is SearchChatsUiState.NoChats ->
        LoadedSearchColumn(state.isOffline, state.partlyFailed, actions.onRetry, modifier) {
          EmptyChats(Modifier.weight(1f))
        }
    is SearchChatsUiState.EmptyQuery ->
        LoadedSearchColumn(state.isOffline, state.partlyFailed, actions.onRetry, modifier) {
          SearchPromptState(
              title = stringResource(R.string.search_chats_empty_title),
              body = stringResource(R.string.search_chats_empty_body),
              tag = SearchChatsTags.EMPTY_QUERY,
              modifier = Modifier.weight(1f),
          )
        }
    is SearchChatsUiState.NoMatches ->
        LoadedSearchColumn(state.isOffline, state.partlyFailed, actions.onRetry, modifier) {
          SearchPromptState(
              title = stringResource(R.string.search_chats_no_matches_title),
              body = stringResource(R.string.search_chats_no_matches_body),
              tag = SearchChatsTags.NO_MATCHES,
              onClear = actions.onClearQuery,
              modifier = Modifier.weight(1f),
          )
        }
    is SearchChatsUiState.Results ->
        LoadedSearchColumn(state.isOffline, state.partlyFailed, actions.onRetry, modifier) {
          LazyColumn(
              Modifier.fillMaxSize().testTag(SearchChatsTags.RESULTS),
              contentPadding = PaddingValues(horizontal = 20.dp),
          ) {
            items(state.rows, key = ::rowKey) { row ->
              // Long-press Delete for me is intentionally omitted on search results and stays on
              // the Chats tab (Figma section 29, #646).
              when (row) {
                is ChatRow ->
                    ChatRowItem(
                        row,
                        onClick = { actions.onOpenChat(row.eventId, row.groupId) },
                        onDeleteForMe = null,
                    )
                is OneToOneChatRow ->
                    OneToOneRowItem(
                        row,
                        onClick = { actions.onOpenOneToOneChat(row.pairId) },
                        onDeleteForMe = null,
                    )
              }
            }
          }
        }
  }
}

@Composable
private fun LoadedSearchColumn(
    isOffline: Boolean,
    partlyFailed: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
  Column(modifier.fillMaxSize()) {
    if (isOffline) {
      OfflineBanner(
          stringResource(R.string.chats_offline),
          SearchChatsTags.OFFLINE_BANNER,
          Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 14.dp),
          textStyle = secondaryTextStyle(),
          verticalAlignment = Alignment.Top,
      )
    }
    if (partlyFailed) PartlyFailedNote(onRetry)
    content()
  }
}

@Composable
private fun SearchPromptState(
    title: String,
    body: String,
    tag: String,
    modifier: Modifier,
    onClear: (() -> Unit)? = null,
) {
  Column(
      modifier.fillMaxWidth().padding(horizontal = 40.dp).testTag(tag),
      verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
      horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Box(
        Modifier.size(72.dp).background(Surface, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
      Icon(painterResource(R.drawable.ic_search), null, Modifier.size(28.dp), tint = Ink2)
    }
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        color = Ink,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
    Text(
        body,
        style = MaterialTheme.typography.bodyLarge,
        color = Ink2,
        textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(max = 280.dp),
    )
    if (onClear != null) {
      TextButton(onClear, Modifier.testTag(SearchChatsTags.CLEAR_ACTION)) {
        Text(
            stringResource(R.string.search_chats_clear),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = Ink,
        )
      }
    }
  }
}
