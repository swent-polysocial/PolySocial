// Contributors: OpenAI Codex (chat outbox contract for the pending-message UI, #641).
// Contributors: Claude (Opus 5.5, Anthropic) (messages queued offline in the state, Try again and
// Delete, #642).
// Contributors: Claude (Opus 5.5, Anthropic) (the one-to-one chat's state, from #430's frames,
// #431; the shared history read, the name read again on Retry and its first name, from #520's
// review; unsending the student's own messages, #436; closing Unsend once read-only, #589).
// Contributors: Claude (Opus 5.5, Anthropic) (the chat marked read while it shows, #458).
package com.polysocial.ui.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.chat.ChatDestination
import com.polysocial.model.chat.ChatOutbox
import com.polysocial.model.chat.MarkChatReadResult
import com.polysocial.model.chat.Message
import com.polysocial.model.chat.MyOneToOneChatsResult
import com.polysocial.model.chat.OneToOneChatRepository
import com.polysocial.model.chat.OutboxMessage
import com.polysocial.model.chat.SendMessageResult
import com.polysocial.model.chat.isUnsent
import com.polysocial.model.friend.FriendRepository
import com.polysocial.model.friend.FriendshipStatus
import com.polysocial.model.friend.FriendshipsResult
import com.polysocial.model.friend.uidsOfFriendshipId
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.user.PublicProfileRepository
import com.polysocial.model.user.PublicProfileResult
import com.polysocial.model.user.firstName
import com.polysocial.model.user.getPublicProfileWithCache
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Who the student chats with, as the header shows them. */
internal sealed interface ChatFriend {
  data object Loading : ChatFriend

  /**
   * Their public-profile name, and its first word ([firstName], null for a blank name), which the
   * empty chat and the read-only note use.
   */
  data class Named(val name: String, val firstName: String?) : ChatFriend

  /** Their public profile couldn't be read: the chat still opens (#431). */
  data object Unavailable : ChatFriend

  /** Their account was deleted: the chat no longer lists them (`OneToOneChat.otherUid` null). */
  data object Deleted : ChatFriend
}

/** Whether the student can write in the chat, from the friendship and the chat (#365). */
internal enum class ChatAccess {
  /** Not known yet: the composer shows, disabled. */
  CHECKING,

  /** Friends, or the friendship couldn't be read: the Security Rules still check each send. */
  OPEN,

  /** A friend removed, or a new request still pending: read-only. */
  NOT_FRIENDS,

  /** The other account was deleted: read-only. */
  ACCOUNT_DELETED;

  val readOnly: Boolean
    get() = this == NOT_FRIENDS || this == ACCOUNT_DELETED
}

internal data class OneToOneChatState(
    val friend: ChatFriend = ChatFriend.Loading,
    val history: ChatHistory = ChatHistory.Loading,
    val access: ChatAccess = ChatAccess.CHECKING,
    val draft: ChatDraft = ChatDraft(),
    val offline: Boolean = false,
    val unsend: ChatUnsend? = null,
    val queued: List<OutboxMessage> = emptyList(),
) {
  val readOnly: Boolean
    get() = access.readOnly

  val canWrite: Boolean
    get() = access == ChatAccess.OPEN && history is ChatHistory.Ready
}

/**
 * The chat between the signed-in student and a friend (#431, Figma section 25), named by the pair's
 * ID. It shows the friend's public-profile name, the messages in the server's order and the
 * composer, which shares the group chat's draft and retry ([ChatDrafts]).
 *
 * Reading doesn't depend on the friendship, so the messages stay after a friend is removed; the
 * friendship is followed live (`observeFriendships`), and the chat turns read-only once the two
 * aren't friends or the other account was deleted (the chat's `otherUid` becomes null). A cached
 * "not friends" waits for the server, so a stale cache can't hide the composer. The messages fail
 * after 10 s without an answer, with Retry, as in the group chat.
 *
 * While the student can write, they can unsend one of their own stored messages that isn't unsent
 * yet, after confirming ([ChatUnsends], #436); a failure keeps it, with Try again. The placeholder
 * then comes from the message listener, for both students. Once the chat turns read-only, the
 * confirmation or the failure notice closes (#589).
 *
 * Once the chat exists, a message is queued in the device outbox ([ChatOutbox], #641), online or
 * offline; the first message still needs a connection, as only it creates the chat. The state lists
 * the outbox messages the history doesn't show yet ([OneToOneChatState.queued], #642); a Not sent
 * one can be tried again or deleted.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class OneToOneChatViewModel
@Inject
constructor(
    savedStateHandle: SavedStateHandle,
    private val chats: OneToOneChatRepository,
    friends: FriendRepository,
    private val profiles: PublicProfileRepository,
    private val auth: AuthRepository,
    network: NetworkMonitor,
    clock: Clock,
    private val chatOutbox: ChatOutbox,
) : ViewModel() {
  private val pairId = savedStateHandle.get<String>(PAIR_ID_ARG).orEmpty()
  private val outboxDestination = ChatDestination.Direct(pairId)
  internal val queuedMessages = chatOutbox.observe(outboxDestination)

  /** Tries the Not sent message [id] again; it stays Not sent while it still can't be sent. */
  internal fun retryQueued(id: String) {
    viewModelScope.launch { chatOutbox.retry(outboxDestination, id) }
  }

  /** Removes the Not sent message [id] from this device. */
  internal fun deleteQueued(id: String) {
    viewModelScope.launch { chatOutbox.delete(outboxDestination, id) }
  }

  internal val myUid = auth.currentUser()?.uid
  internal val zone = clock.zone
  internal val today =
      chatToday(clock)
          .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), LocalDate.now(clock))

  /** The other student of the pair, or null when [pairId] isn't a pair of the student's. */
  private val friendUid =
      uidsOfFriendshipId(pairId)?.takeIf { myUid in it }?.firstOrNull { it != myUid }

  private val reads = MutableStateFlow(0)
  private val drafts = ChatDrafts(viewModelScope)
  private val unsends = ChatUnsends(viewModelScope)

  private val deleted: Flow<Boolean> =
      chats
          .observeMyChats()
          .map { result ->
            result is MyOneToOneChatsResult.Success &&
                result.chats.any { it.id == pairId && it.otherUid == null }
          }
          .onStart { emit(false) }
          .distinctUntilChanged()

  private val friendship: Flow<ChatAccess> =
      friends
          .observeFriendships()
          .map { result ->
            when (result) {
              is FriendshipsResult.Success -> {
                val stored = result.friendships.firstOrNull { it.id == pairId }
                when {
                  stored?.status == FriendshipStatus.ACCEPTED -> ChatAccess.OPEN
                  result.fromCache -> ChatAccess.CHECKING
                  else -> ChatAccess.NOT_FRIENDS
                }
              }
              FriendshipsResult.Error -> ChatAccess.OPEN
            }
          }
          .onStart { emit(ChatAccess.CHECKING) }
          .distinctUntilChanged()

  /**
   * Whether the student can write, the other account's deletion first. Turning read-only closes
   * Unsend's confirmation or failure notice (#589), as leaving closes it in the group chat; the
   * transient [ChatAccess.CHECKING] doesn't, and an unsend under way still ends as it would.
   */
  private val access: Flow<ChatAccess> =
      combine(deleted, friendship) { deleted, friendship ->
            if (deleted) ChatAccess.ACCOUNT_DELETED else friendship
          }
          .distinctUntilChanged()
          .onEach { if (it.readOnly) unsends.close() }

  /** The friend's name, read again on [retry], as the group chat reads its members again. */
  private val name: Flow<ChatFriend> = reads.flatMapLatest { readName() }

  private fun readName(): Flow<ChatFriend> = flow {
    emit(ChatFriend.Loading)
    val uid = friendUid
    val result =
        if (uid == null) null else profiles.getPublicProfileWithCache(uid, PROFILE_TIMEOUT_MILLIS)
    emit(
        (result as? PublicProfileResult.Found)?.let {
          ChatFriend.Named(it.profile.displayName, it.profile.firstName())
        } ?: ChatFriend.Unavailable
    )
  }

  /** Marks the chat read while it shows (#458), read-only ones included. */
  private val chatReads =
      ChatReads(myUid) { upTo ->
        if (auth.currentUser()?.uid != myUid) MarkChatReadResult.UnexpectedError
        else chats.markChatRead(pairId, upTo)
      }

  private val history = reads.flatMapLatest { observeHistory() }.onEach(chatReads::shown)

  internal val state =
      combine(
              combine(name, access, ::Pair),
              combine(history, queuedMessages) { history, queued ->
                history to queued.notInHistory(history)
              },
              drafts.draft,
              network.observeOnline(),
              unsends.unsend,
          ) { (name, access), (history, queued), draft, online, unsend ->
            OneToOneChatState(
                friend = if (access == ChatAccess.ACCOUNT_DELETED) ChatFriend.Deleted else name,
                history = history,
                access = access,
                draft = draft,
                offline = !online,
                unsend = unsend,
                queued = queued,
            )
          }
          .stateIn(
              viewModelScope,
              SharingStarted.WhileSubscribed(replayExpirationMillis = 0),
              OneToOneChatState(),
          )

  internal fun retry() {
    reads.value++
  }

  internal fun edit(text: String) = drafts.edit(text)

  /**
   * Sends the draft through the outbox, or with the online send when the chat doesn't exist yet or
   * the outbox can't be read.
   */
  internal fun send() {
    if (!state.value.canWrite || auth.currentUser()?.uid != myUid) return
    drafts.send deliver@{ text, id ->
      if (auth.currentUser()?.uid != myUid) return@deliver SendMessageResult.UnexpectedError
      chatOutbox.send(outboxDestination, id, text).asDraftResult()
          ?: if (auth.currentUser()?.uid == myUid) chats.sendMessage(pairId, text, id)
          else SendMessageResult.UnexpectedError
    }
  }

  /** Asks to confirm unsending [message], if it is the student's own and can still be unsent. */
  internal fun askUnsend(message: Message) {
    if (state.value.canWrite && message.senderId == myUid && !message.isUnsent) {
      unsends.ask(message.id)
    }
  }

  /** Closes Unsend's confirmation or failure notice, keeping the message. */
  internal fun closeUnsend() = unsends.close()

  /**
   * Unsends the confirmed message, or tries a failed one again. Once the chat turned read-only or
   * the account changed, it closes instead: the Security Rules would refuse it.
   */
  internal fun unsend() {
    if (!state.value.canWrite || auth.currentUser()?.uid != myUid) {
      unsends.close()
      return
    }
    unsends.confirm { id -> chats.unsendMessage(pairId, id) }
  }

  /** The messages, Loading until the first answer, as the group chat's ([failingIfSilent]). */
  private fun observeHistory() =
      chats.observeMessages(pairId).map { it.toChatHistory() }.failingIfSilent()

  internal companion object {
    const val PAIR_ID_ARG = "pairId"
    private const val PROFILE_TIMEOUT_MILLIS = 10_000L
  }
}
