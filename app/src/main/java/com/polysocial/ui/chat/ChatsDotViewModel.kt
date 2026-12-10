// Contributors: Claude (Opus 5.5, Anthropic) (the Chats icon's dot, from #586's Figma section 28,
// #458; hidden group chats left out, #442).
package com.polysocial.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.chat.ChatPreview
import com.polysocial.model.chat.ChatsRepository
import com.polysocial.model.chat.HiddenChatsResult
import com.polysocial.model.chat.MessageRepository
import com.polysocial.model.chat.MyChatsResult
import com.polysocial.model.chat.OneToOneChatPreview
import com.polysocial.model.chat.OneToOneChatPreviewsResult
import com.polysocial.model.chat.OneToOneChatRepository
import com.polysocial.model.chat.ReadChatsResult
import com.polysocial.model.chat.anyChatUnread
import com.polysocial.model.chat.hiddenGroupChatId
import com.polysocial.model.chat.isChatHidden
import com.polysocial.model.chat.observeChatPreviews
import com.polysocial.model.friend.FriendRepository
import com.polysocial.model.friend.FriendshipsResult
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/**
 * Holds the dot on the tab bar's Chats icon (#458, Figma section 28): [unread] is true while at
 * least one of the signed-in student's chats is unread ([anyChatUnread]), on every tab, with no
 * count.
 *
 * It reads what the Chats tab reads ([ChatsViewModel]): the group chats
 * ([ChatsRepository.observeMyChats]) without those deleted for the student (#442, from
 * [MessageRepository.observeHiddenGroupChats]), the one-to-one chats ([observeChatPreviews])
 * without those deleted for the student ([isChatHidden], from
 * [OneToOneChatRepository.observeHiddenChats] and [FriendRepository.observeFriendships]), and the
 * two kinds of read markers. Offline, all of them come from the cache, so the dot shows the cached
 * chats' state.
 *
 * Anything that hasn't answered, or couldn't be read, counts as read: the dot is only a hint, and
 * the Chats tab itself shows the failure with Retry. Each kind of chat counts only once its
 * deletions (and, for one-to-one chats, the friendships) have answered, so a chat deleted for the
 * student never shows the dot.
 *
 * The reads run while the dot is shown, and stop [STOP_TIMEOUT_MILLIS] after it no longer is (a
 * chat or another full-screen screen); coming back reads everything again, which also retries a
 * failed read. The student is the one signed in when the reads start; the ViewModel belongs to the
 * Events graph, so logout clears it.
 */
@HiltViewModel
class ChatsDotViewModel
@Inject
constructor(
    private val chats: ChatsRepository,
    private val oneToOneChats: OneToOneChatRepository,
    private val messages: MessageRepository,
    private val friends: FriendRepository,
    private val auth: AuthRepository,
) : ViewModel() {
  /** Whether the Chats icon shows its dot. False until the reads have answered. */
  val unread: StateFlow<Boolean> =
      observeUnread()
          .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

  private fun observeUnread(): Flow<Boolean> = flow {
    val me = auth.currentUser()?.uid
    if (me == null) {
      emit(false)
      return@flow
    }
    emitAll(
        combine(listedGroupChats(), readGroupChats(), listedOneToOneChats(), readChats()) {
                groups,
                readGroups,
                oneToOne,
                read ->
              anyChatUnread(groups.orEmpty(), readGroups, oneToOne.orEmpty(), read, me)
            }
            .distinctUntilChanged()
    )
  }

  /**
   * The group chats the Chats tab lists: null until the chats and their deletions have both
   * answered, or once one of them failed, as the tab never lists them unfiltered (#442).
   */
  private fun listedGroupChats(): Flow<List<ChatPreview>?> =
      combine(
          chats
              .observeMyChats()
              .filterNot { it == MyChatsResult.Loading }
              .map { (it as? MyChatsResult.Success)?.chats }
              .onStart { emit(null) },
          messages.observeHiddenGroupChats().hiddenUpTo(),
      ) { groups, hiddenUpTo ->
        if (groups == null || hiddenUpTo == null) return@combine null
        groups.filterNot {
          isChatHidden(
              hiddenGroupChatId(it.group.eventId, it.group.id)?.let(hiddenUpTo::get),
              it.latestMessage,
              friendship = null,
          )
        }
      }

  private fun readGroupChats(): Flow<Map<String, Instant>?> =
      messages.observeReadGroupChats().readUpTo()

  private fun readChats(): Flow<Map<String, Instant>?> = oneToOneChats.observeReadChats().readUpTo()

  /**
   * The one-to-one chats the Chats tab lists: null until the chats, the deletions and the
   * friendships have all answered, or once one of them failed, as the tab never lists them
   * unfiltered.
   */
  private fun listedOneToOneChats(): Flow<List<OneToOneChatPreview>?> =
      combine(
          oneToOneChats
              .observeChatPreviews()
              .filterNot { it == OneToOneChatPreviewsResult.Loading }
              .map { (it as? OneToOneChatPreviewsResult.Success)?.previews }
              .onStart { emit(null) },
          oneToOneChats.observeHiddenChats().hiddenUpTo(),
          friends
              .observeFriendships()
              .map { result ->
                (result as? FriendshipsResult.Success)?.friendships?.associateBy { it.id }
              }
              .onStart { emit(null) },
      ) { previews, hiddenUpTo, friendships ->
        if (previews == null || hiddenUpTo == null || friendships == null) return@combine null
        previews.filterNot {
          isChatHidden(hiddenUpTo[it.chat.id], it.latestMessage, friendships[it.chat.id])
        }
      }

  /** A kind of delete-for-me markers, or null until they answered or once they failed. */
  private fun Flow<HiddenChatsResult>.hiddenUpTo(): Flow<Map<String, Instant>?> = filterNot {
    it == HiddenChatsResult.Loading
  }
      .map { (it as? HiddenChatsResult.Success)?.hiddenUpTo }
      .onStart { emit(null) }

  /** A kind of read markers, or null until they answered or once they failed. */
  private fun Flow<ReadChatsResult>.readUpTo(): Flow<Map<String, Instant>?> = filterNot {
    it == ReadChatsResult.Loading
  }
      .map { (it as? ReadChatsResult.Success)?.readUpTo }
      .onStart { emit(null) }

  companion object {
    /**
     * How long the reads go on once the dot is no longer shown, so a rotation or a short screen
     * doesn't restart them.
     */
    const val STOP_TIMEOUT_MILLIS: Long = 5_000
  }
}
