// Contributors: Claude (Opus 5.5, Anthropic) (the Chats list, from #362's Figma section 16, #364;
// the first name moved to model/user for Find a group, #497; one-to-one chats merged into it, from
// #430's Figma section 25, #432).
// Contributors: Claude (Opus 5.5, Anthropic) (unread chats, from #586's Figma section 28, #458).
package com.polysocial.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.chat.ChatPreview
import com.polysocial.model.chat.ChatsRepository
import com.polysocial.model.chat.DELETED_MESSAGE_SENDER
import com.polysocial.model.chat.HiddenChatsResult
import com.polysocial.model.chat.HideChatResult
import com.polysocial.model.chat.Message
import com.polysocial.model.chat.MessageRepository
import com.polysocial.model.chat.MyChatsResult
import com.polysocial.model.chat.OneToOneChatPreview
import com.polysocial.model.chat.OneToOneChatPreviewsResult
import com.polysocial.model.chat.OneToOneChatRepository
import com.polysocial.model.chat.ReadChatsResult
import com.polysocial.model.chat.hiddenGroupChatId
import com.polysocial.model.chat.hideChatUpTo
import com.polysocial.model.chat.isChatHidden
import com.polysocial.model.chat.isChatUnread
import com.polysocial.model.chat.observeChatPreviews
import com.polysocial.model.chat.visibleGroupChats
import com.polysocial.model.chat.visibleOneToOneChats
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.EventRepository
import com.polysocial.model.event.EventResult
import com.polysocial.model.friend.FriendRepository
import com.polysocial.model.friend.Friendship
import com.polysocial.model.friend.FriendshipsResult
import com.polysocial.model.friend.uidsOfFriendshipId
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.user.ProfilePhotoRepository
import com.polysocial.model.user.PublicProfile
import com.polysocial.model.user.PublicProfileRepository
import com.polysocial.model.user.PublicProfilesResult
import com.polysocial.model.user.firstName
import com.polysocial.ui.common.ProfilePhotoListLoader
import com.polysocial.ui.common.ShownPhoto
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Duration as JavaDuration
import java.time.Instant
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the Chats tab shows (#364). */
sealed interface ChatsUiState {
  /** The chats haven't arrived yet, for at most [ChatsViewModel.LOAD_TIMEOUT]. */
  data object Loading : ChatsUiState

  /** The chats couldn't be read, or didn't arrive in time: "Couldn't load your chats" and Retry. */
  data object Error : ChatsUiState

  /**
   * Offline with no chat saved on this device: "You're offline" and Retry, rather than "Join a
   * group to chat", which a student in groups would read as having none (#444 review, as My
   * events).
   */
  data object OfflineNothingSaved : ChatsUiState

  /**
   * The student's group and one-to-one chats in one list, newest activity first (a group without a
   * message by its creation time, as [ChatsRepository] orders them); empty when they have none
   * ("Join a group to chat"). Offline with none saved is [OfflineNothingSaved].
   *
   * @property isOffline true when the list comes from the cache and the device is offline: the
   *   screen shows its offline banner above the chats.
   * @property partlyFailed true when one of the two kinds of chats couldn't be read: the other is
   *   listed, with a note and Retry (#432).
   */
  data class Chats(
      val rows: List<ChatListRow>,
      val isOffline: Boolean,
      val partlyFailed: Boolean = false,
  ) : ChatsUiState
}

/** One row of the Chats list: a group chat ([ChatRow]) or a one-to-one chat ([OneToOneChatRow]). */
sealed interface ChatListRow

/**
 * One row of the Chats list: a group the student is in.
 *
 * @property event the group's event, as far as it is known.
 * @property otherNames the first names of the other members whose public profile was read, in the
 *   group's order.
 * @property otherCount how many other members the group has, named or not.
 * @property latest the latest message, or null while the group has none.
 * @property unread whether the chat shows as unread (#458, [isChatUnread]): its row is in bold.
 */
data class ChatRow(
    val eventId: String,
    val groupId: String,
    val event: ChatEvent,
    val otherNames: List<String>,
    val otherCount: Int,
    val latest: LatestMessage?,
    val unread: Boolean = false,
) : ChatListRow

/**
 * One row of the Chats list: a chat with a friend (#432, Figma section 25), which is listed only
 * once it has a message. A read-only chat looks like any other (decided in #365).
 *
 * @property pairId the chat's pair ID, which opens it (#431).
 * @property latest the latest message: "You: …" for the student's own, the text alone for the
 *   friend's, since the row names them.
 * @property unread whether the chat shows as unread (#458, [isChatUnread]): its row is in bold.
 * @property photo the friend's profile photo for their avatar (#666), or null for their initials:
 *   no photo, not read yet, a failed read, or a deleted account.
 */
data class OneToOneChatRow(
    val pairId: String,
    val friend: ChatListFriend,
    val latest: LatestMessage,
    val unread: Boolean = false,
    val photo: ShownPhoto? = null,
) : ChatListRow

/** Who a one-to-one row is with, as it names them. */
sealed interface ChatListFriend {
  /** Their public profile hasn't answered yet. */
  data object Loading : ChatListFriend

  /** Their public-profile name. */
  data class Named(val name: String) : ChatListFriend

  /** Their public profile couldn't be read: the row still shows. */
  data object Unavailable : ChatListFriend

  /** Their account was deleted: "Deleted account". */
  data object Deleted : ChatListFriend
}

/** A chat's event, read separately from the chat. */
sealed interface ChatEvent {
  /** The event hasn't answered yet. */
  data object Loading : ChatEvent

  /** The event's title and category, for the row's title and tile. */
  data class Known(val title: String, val category: EventCategory) : ChatEvent

  /**
   * The student can't read the event any more (deleted, or a private event they were removed from),
   * or it isn't saved on this device while offline: the row says "Group chat", as the group chat's
   * own header does. The chat stays the student's.
   */
  data object Unavailable : ChatEvent
}

/** A row's latest message: who sent it, its text and when. */
data class LatestMessage(val sender: Sender, val text: String, val time: ChatTime)

/** Who sent a latest message, as the row names them. */
sealed interface Sender {
  /** The signed-in student: "You: …". */
  data object You : Sender

  /** Another member, by first name: "Léa: …". */
  data class Named(val firstName: String) : Sender

  /** An account deleted since, whose messages keep an empty sender (#241). */
  data object DeletedAccount : Sender

  /** A member whose public profile couldn't be read: the text alone. */
  data object Unknown : Sender
}

/**
 * Holds the Chats tab (#364, Figma section 16): every group chat the student is in
 * ([ChatsRepository.observeMyChats]), each with its event's title and category
 * ([EventRepository.getEvent], one listener per event) and its members' and latest sender's first
 * names ([PublicProfileRepository.getPublicProfiles], read once per student), and their one-to-one
 * chats with a message ([observeChatPreviews], #432), each named by the friend's public profile.
 *
 * The two kinds share one list, ordered by their latest activity. It shows once both have answered;
 * titles and names fill in as their own reads answer. If one kind can't be read, or hasn't answered
 * within [LOAD_TIMEOUT], the other is listed with a note; if neither can, it shows the error state.
 * [retry] reads both again. A name that can't be read leaves its member unnamed (a friend's row
 * says so); an event that can't be read gives the row "Group chat". Times are taken from [clock]
 * when each list is built, and again at midnight, so "23:58" turns into "Yesterday".
 *
 * Delete for me (#438, Architecture Diagram 3.8): the one-to-one chats the student deleted for
 * themselves are left out ([isChatHidden]), from their markers
 * ([OneToOneChatRepository.observeHiddenChats]) and their friendships
 * ([FriendRepository.observeFriendships]), so a chat comes back with a newer message or once the
 * two are friends again. Both are part of the one-to-one chats' read: the first list waits for
 * them, and if either fails or doesn't answer in time, the one-to-one chats fail as a whole (never
 * listed unfiltered), with the note and Retry. [askDeleteForMe], [deleteForMe] and
 * [closeDeleteForMe] run the action ([deleteForMeState]).
 *
 * Delete for me in group chats (#442): the group chats the student deleted for themselves are left
 * out too, from their markers ([MessageRepository.observeHiddenGroupChats], found by
 * [hiddenGroupChatId]) with [isChatHidden] and no friendship, so a chat comes back with any newer
 * message. The markers are part of the group chats' read: the first list waits for them, and if
 * they fail or don't answer in time, the group chats fail as a whole, as when the groups can't be
 * read. Leaving a group deletes its marker, so a group rejoined is listed again at once.
 * [askDeleteGroupChatForMe] asks to delete a group chat, then [deleteForMe] and [closeDeleteForMe]
 * run it as for a one-to-one chat.
 *
 * Unread chats (#458, Architecture Diagram 3.13): each row is unread while [isChatUnread] says so,
 * from the student's read markers ([OneToOneChatRepository.observeReadChats],
 * [MessageRepository.observeReadGroupChats]). They don't hold the list back: until a kind's markers
 * have answered, or if they can't be read, its rows show as read rather than all unread, and a
 * failure is tried again with [retry] or the next reading.
 *
 * Profile photos (#666): each listed one-to-one row shows its friend's photo
 * ([OneToOneChatRow.photo]), the version their public profile names, so no profile is read again
 * ([ProfilePhotoListLoader]: the device's cache first, one read per friend and version); group rows
 * keep their event's tile. A photo that couldn't be read shows the initials and is read again when
 * the one-to-one chats answer from the server again (a new message, a reconnection) or after
 * [retry]. A friend whose profile shows no photo, or whose profile the read doesn't return, has any
 * cached copy of their photo forgotten; a profile read that fails forgets nothing.
 */
@HiltViewModel
class ChatsViewModel
@Inject
constructor(
    private val chats: ChatsRepository,
    private val oneToOneChats: OneToOneChatRepository,
    private val messages: MessageRepository,
    private val friends: FriendRepository,
    private val events: EventRepository,
    private val profiles: PublicProfileRepository,
    profilePhotos: ProfilePhotoRepository,
    private val auth: AuthRepository,
    private val network: NetworkMonitor,
    private val clock: Clock,
) : ViewModel() {
  private val _state = MutableStateFlow<ChatsUiState>(ChatsUiState.Loading)
  val state: StateFlow<ChatsUiState> = _state.asStateFlow()

  private val _deleteForMe = MutableStateFlow<ChatDeleteForMe?>(null)

  /**
   * The chat, one-to-one (#438) or group (#442), being deleted for the student and where it stands,
   * or null.
   */
  val deleteForMeState: StateFlow<ChatDeleteForMe?> = _deleteForMe.asStateFlow()

  /** Everything one reading of the chats started: cancelled by [retry]. */
  private var session: Job? = null

  private var me: String? = null
  private var groups: Read<MyChatsResult.Success> = Read.Waiting
  private var oneToOne: Read<OneToOneChatPreviewsResult.Success> = Read.Waiting
  private var markers: Read<HiddenChatsResult.Success> = Read.Waiting
  private var friendships: Read<Map<String, Friendship>> = Read.Waiting
  private var groupMarkers: Read<HiddenChatsResult.Success> = Read.Waiting

  /** The read markers by chat ID, one-to-one and group (#458), or null until they answered. */
  private var readChats: Map<String, Instant>? = null
  private var readGroupChats: Map<String, Instant>? = null

  /** The one-to-one chats the last list showed, by pair ID: the rows Delete for me can act on. */
  private var listedChats: Map<String, OneToOneChatPreview> = emptyMap()

  /** The group chats the last list showed, by event and group ID, for Delete for me (#442). */
  private var listedGroupChats: Map<Pair<String, String>, ChatPreview> = emptyMap()

  private var eventsById: Map<String, ChatEvent> = emptyMap()
  private var profilesById: Map<String, PublicProfile> = emptyMap()

  /** The profiles whose last read failed: a friend's row says so until a read succeeds. */
  private var unreadable: Set<String> = emptySet()

  /** The events listened to and the profiles read or being read, so each is read once. */
  private val listened = mutableSetOf<String>()
  private val requested = mutableSetOf<String>()

  /** The profiles the last read of each didn't return: a friend's photo is forgotten (#666). */
  private var notFound: Set<String> = emptySet()

  /** The friends' photos of the one-to-one rows (#666), by UID. */
  private val photoLoader = ProfilePhotoListLoader(profilePhotos, viewModelScope)

  /**
   * Whether the next list reads again the photos that couldn't be read: the chats answered again.
   */
  private var retryPhotos = false

  init {
    observe()
  }

  /**
   * Reads the chats again, after the error, offline or partly failed state. Does nothing otherwise.
   */
  fun retry() {
    val state = _state.value
    val failed =
        state == ChatsUiState.Error ||
            state == ChatsUiState.OfflineNothingSaved ||
            (state as? ChatsUiState.Chats)?.partlyFailed == true
    if (!failed) return
    _state.value = ChatsUiState.Loading
    observe()
  }

  /**
   * Asks to confirm deleting the listed one-to-one chat [pairId] for the student (#438), replacing
   * a failure's notice. The time to hide it up to is taken now, from the row as it shows
   * ([hideChatUpTo]: its latest message, and the friendship while the two are friends), so a
   * message that arrives later brings the chat back. Ignored for a chat that isn't listed and while
   * a deletion runs.
   */
  fun askDeleteForMe(pairId: String) {
    if (_deleteForMe.value?.stage == ChatDeleteForMe.Stage.DELETING) return
    val preview = listedChats[pairId] ?: return
    val otherUid = preview.chat.otherUid
    _deleteForMe.value =
        ChatDeleteForMe(
            DeleteForMeChat.OneToOne(
                pairId = pairId,
                firstName = otherUid?.let { profilesById[it]?.firstName() },
                accountDeleted = otherUid == null,
            ),
            upTo =
                hideChatUpTo(
                    preview.latestMessage,
                    (friendships as? Read.Done)?.value?.get(pairId),
                ),
            stage = ChatDeleteForMe.Stage.CONFIRMING,
        )
  }

  /**
   * Asks to confirm deleting the listed chat of the group [groupId] of the event [eventId] for the
   * student (#442), as [askDeleteForMe] does for a one-to-one chat. The time to hide it up to is
   * taken now, from the row as it shows: its latest message's, or the group's creation time while
   * it has none, so its first message brings it back. Ignored for a chat that isn't listed, while a
   * deletion runs, and for a group with no message whose creation time isn't stored (nothing to
   * hide it up to; the app's groups always have one).
   */
  fun askDeleteGroupChatForMe(eventId: String, groupId: String) {
    if (_deleteForMe.value?.stage == ChatDeleteForMe.Stage.DELETING) return
    val preview = listedGroupChats[eventId to groupId] ?: return
    val upTo = preview.latestMessage?.createdAt ?: preview.group.createdAt ?: return
    _deleteForMe.value =
        ChatDeleteForMe(
            DeleteForMeChat.Group(eventId, groupId),
            upTo = upTo,
            stage = ChatDeleteForMe.Stage.CONFIRMING,
        )
  }

  /** Closes Delete for me's confirmation or failure notice, keeping the chat. Not while it runs. */
  fun closeDeleteForMe() {
    _deleteForMe.update { if (it?.stage == ChatDeleteForMe.Stage.DELETING) it else null }
  }

  /**
   * Deletes the confirmed chat for the student, or tries a failed deletion again with the same time
   * ([OneToOneChatRepository.hideChat], or [MessageRepository.hideGroupChat] for a group chat).
   * Once it is hidden, the markers' listener takes the row off the list; offline or any other
   * failure keeps the row, with a notice and Try again. A change of account since the confirmation
   * closes it instead.
   */
  fun deleteForMe() {
    val asked = _deleteForMe.value ?: return
    if (asked.stage == ChatDeleteForMe.Stage.DELETING) return
    if (auth.currentUser()?.uid != me) {
      _deleteForMe.value = null
      return
    }
    val pending = asked.copy(stage = ChatDeleteForMe.Stage.DELETING)
    if (!_deleteForMe.compareAndSet(asked, pending)) return
    viewModelScope.launch {
      val result =
          try {
            when (val chat = asked.chat) {
              is DeleteForMeChat.OneToOne -> oneToOneChats.hideChat(chat.pairId, asked.upTo)
              is DeleteForMeChat.Group ->
                  messages.hideGroupChat(chat.eventId, chat.groupId, asked.upTo)
            }
          } catch (cancelled: CancellationException) {
            _deleteForMe.compareAndSet(pending, asked)
            throw cancelled
          } catch (_: Exception) {
            HideChatResult.UnexpectedError
          }
      _deleteForMe.compareAndSet(
          pending,
          when (result) {
            HideChatResult.Hidden -> null
            HideChatResult.NetworkError -> pending.copy(stage = ChatDeleteForMe.Stage.OFFLINE)
            HideChatResult.UnexpectedError -> pending.copy(stage = ChatDeleteForMe.Stage.FAILED)
          },
      )
    }
  }

  private fun observe() {
    session?.cancel()
    me = auth.currentUser()?.uid
    groups = Read.Waiting
    oneToOne = Read.Waiting
    markers = Read.Waiting
    groupMarkers = Read.Waiting
    friendships = Read.Waiting
    readChats = null
    readGroupChats = null
    listened.clear()
    requested.clear()
    retryPhotos = true
    session = viewModelScope.launch {
      val reads = this
      // A friend's photo, once read, shows in their row.
      launch { photoLoader.photos.collect { show() } }
      launch {
        delay(LOAD_TIMEOUT)
        if (groups == Read.Waiting) groups = Read.Failed
        if (oneToOne == Read.Waiting) oneToOne = Read.Failed
        if (markers == Read.Waiting) markers = Read.Failed
        if (groupMarkers == Read.Waiting) groupMarkers = Read.Failed
        if (friendships == Read.Waiting) friendships = Read.Failed
        show()
      }
      launch {
        oneToOneChats.observeHiddenChats().collect { result ->
          markers = result.toRead() ?: return@collect
          show()
        }
      }
      launch {
        oneToOneChats.observeReadChats().collect { result ->
          readChats = readUpToOrNull(result)
          show()
        }
      }
      launch {
        messages.observeReadGroupChats().collect { result ->
          readGroupChats = readUpToOrNull(result)
          show()
        }
      }
      launch {
        friends.observeFriendships().collect { result ->
          friendships =
              when (result) {
                is FriendshipsResult.Success -> Read.Done(result.friendships.associateBy { it.id })
                FriendshipsResult.Error -> Read.Failed
              }
          show()
        }
      }
      launch {
        messages.observeHiddenGroupChats().collect { result ->
          groupMarkers = result.toRead() ?: return@collect
          show()
        }
      }
      // At midnight "23:58" becomes "Yesterday", as the group chat's days turn (#444 review).
      launch {
        while (true) {
          delay(untilMidnight())
          show()
        }
      }
      launch {
        oneToOneChats.observeChatPreviews().collect { result ->
          when (result) {
            OneToOneChatPreviewsResult.Loading -> Unit
            is OneToOneChatPreviewsResult.Success -> {
              oneToOne = Read.Done(result)
              if (!result.fromCache) retryPhotos = true
              reads.readProfiles(result.previews.mapNotNull { it.chat.otherUid })
              show()
            }
            OneToOneChatPreviewsResult.Failed -> {
              oneToOne = Read.Failed
              show()
            }
          }
        }
      }
      chats.observeMyChats().collect { result ->
        when (result) {
          MyChatsResult.Loading -> Unit
          is MyChatsResult.Success -> {
            groups = Read.Done(result)
            reads.listenToEvents(result.chats)
            reads.readProfiles(
                result.chats.flatMap {
                  it.group.memberUids + listOfNotNull(it.latestMessage?.senderId)
                }
            )
            show()
          }
          MyChatsResult.NetworkError,
          MyChatsResult.UnexpectedError -> {
            groups = Read.Failed
            show()
          }
        }
      }
    }
  }

  private fun CoroutineScope.listenToEvents(previews: List<ChatPreview>) {
    previews
        .map { it.group.eventId }
        .filter(listened::add)
        .forEach { eventId ->
          launch {
            events.getEvent(eventId).collect { result ->
              val event =
                  when (result) {
                    is EventResult.Found ->
                        ChatEvent.Known(result.event.title, result.event.category)
                    EventResult.NotFound,
                    EventResult.NotCached -> ChatEvent.Unavailable
                  }
              eventsById = eventsById + (eventId to event)
              show()
            }
          }
        }
  }

  /**
   * Reads the public profiles of [uids] not read yet: the members, latest senders and friends. A
   * failed read forgets them, so the next list tries again.
   */
  private fun CoroutineScope.readProfiles(uids: List<String>) {
    val wanted = uids.filter { it != DELETED_MESSAGE_SENDER && it != me && requested.add(it) }
    if (wanted.isEmpty()) return
    launch {
      when (val result = profiles.getPublicProfiles(wanted)) {
        is PublicProfilesResult.Found -> {
          profilesById = profilesById + result.profiles
          val missing = wanted.filterNot(result.profiles::containsKey)
          unreadable = unreadable - wanted.toSet() + missing
          notFound = notFound - wanted.toSet() + missing
          show()
        }
        PublicProfilesResult.NetworkError,
        PublicProfilesResult.UnexpectedError -> {
          requested.removeAll(wanted.toSet())
          unreadable = unreadable + wanted
          show()
        }
      }
    }
  }

  /** The markers of [result], or null while they haven't answered or couldn't be read. */
  private fun readUpToOrNull(result: ReadChatsResult): Map<String, Instant>? =
      (result as? ReadChatsResult.Success)?.readUpTo

  /**
   * Whether the chat [chatId] is unread with [latest] as its latest message, from [markers]: never
   * while the markers haven't answered or nobody is signed in, so the rows don't all show as unread
   * before they do.
   */
  private fun unread(
      markers: Map<String, Instant>?,
      chatId: String?,
      latest: Message?,
  ): Boolean {
    val uid = me
    if (markers == null || uid == null) return false
    return isChatUnread(chatId?.let(markers::get), latest, uid)
  }

  /** The time left until the next midnight in [clock]'s zone, at least 1 ms. */
  private fun untilMidnight(): Long {
    val now = clock.instant()
    val midnight = now.atZone(clock.zone).toLocalDate().plusDays(1).atStartOfDay(clock.zone)
    return JavaDuration.between(now, midnight.toInstant()).toMillis().coerceAtLeast(1)
  }

  /**
   * The one-to-one chats to list: waiting until the chats, the markers and the friendships have all
   * answered, failed if any of them failed (never listed without the markers), and otherwise
   * without the chats the student deleted for themselves.
   */
  private fun listedOneToOne(): Read<OneToOneChatPreviewsResult.Success> {
    val chats = oneToOne
    val markers = markers
    val friendships = friendships
    if (chats == Read.Failed || markers == Read.Failed || friendships == Read.Failed) {
      return Read.Failed
    }
    if (chats !is Read.Done || markers !is Read.Done || friendships !is Read.Done) {
      return Read.Waiting
    }
    return Read.Done(
        chats.value.copy(
            previews =
                visibleOneToOneChats(
                    chats.value.previews,
                    markers.value.hiddenUpTo,
                    friendships.value,
                )
        )
    )
  }

  /**
   * The group chats to list: waiting until the groups and their markers have both answered, failed
   * if either failed (never listed without the markers), and otherwise without the chats the
   * student deleted for themselves (#442).
   */
  private fun listedGroups(): Read<MyChatsResult.Success> {
    val groups = groups
    val markers = groupMarkers
    if (groups == Read.Failed || markers == Read.Failed) return Read.Failed
    if (groups !is Read.Done || markers !is Read.Done) return Read.Waiting
    return Read.Done(
        groups.value.copy(chats = visibleGroupChats(groups.value.chats, markers.value.hiddenUpTo))
    )
  }

  private fun show() {
    val groups = listedGroups()
    val oneToOne = listedOneToOne()
    // The first list waits for both kinds, so its order doesn't change when the slower one answers.
    if (groups == Read.Waiting || oneToOne == Read.Waiting) return
    if (groups == Read.Failed && oneToOne == Read.Failed) {
      _state.value = ChatsUiState.Error
      return
    }
    val groupChats = (groups as? Read.Done)?.value
    val friendChats = (oneToOne as? Read.Done)?.value
    showPhotos(friendChats?.previews.orEmpty())
    listedChats = friendChats?.previews.orEmpty().associateBy { it.chat.id }
    listedGroupChats = groupChats?.chats.orEmpty().associateBy { it.group.eventId to it.group.id }
    val now = clock.instant()
    val rows =
        (groupChats?.chats.orEmpty().map {
              (it.latestMessage?.createdAt ?: it.group.createdAt) to row(it, now)
            } + friendChats?.previews.orEmpty().map { it.latestMessage.createdAt to row(it, now) })
            .sortedWith(compareByDescending(nullsLast()) { it.first })
            .map { it.second }
    val isOffline =
        (groupChats?.fromCache == true || friendChats?.fromCache == true) && !network.isOnline()
    val partlyFailed = groups == Read.Failed || oneToOne == Read.Failed
    _state.value =
        when {
          // Nothing to list beside the failure: the error state, with Retry.
          rows.isEmpty() && partlyFailed -> ChatsUiState.Error
          rows.isEmpty() && isOffline -> ChatsUiState.OfflineNothingSaved
          else -> ChatsUiState.Chats(rows, isOffline, partlyFailed)
        }
  }

  private fun row(preview: ChatPreview, now: Instant): ChatRow {
    val group = preview.group
    val others = group.memberUids.filter { it != me }
    return ChatRow(
        eventId = group.eventId,
        groupId = group.id,
        event = eventsById[group.eventId] ?: ChatEvent.Loading,
        otherNames = others.mapNotNull { profilesById[it]?.firstName() },
        otherCount = others.size,
        latest =
            preview.latestMessage?.let { message ->
              LatestMessage(
                  sender =
                      when {
                        message.senderId == DELETED_MESSAGE_SENDER -> Sender.DeletedAccount
                        message.senderId == me -> Sender.You
                        else ->
                            profilesById[message.senderId]?.firstName()?.let(Sender::Named)
                                ?: Sender.Unknown
                      },
                  text = message.text,
                  time = chatTime(message.createdAt, now, clock.zone),
              )
            },
        unread =
            unread(
                readGroupChats,
                hiddenGroupChatId(group.eventId, group.id),
                preview.latestMessage,
            ),
    )
  }

  private fun row(preview: OneToOneChatPreview, now: Instant): OneToOneChatRow {
    val friend = preview.chat.otherUid
    val message = preview.latestMessage
    return OneToOneChatRow(
        pairId = preview.chat.id,
        friend =
            when {
              friend == null -> ChatListFriend.Deleted
              friend in profilesById ->
                  ChatListFriend.Named(profilesById.getValue(friend).displayName)
              friend in unreadable -> ChatListFriend.Unavailable
              else -> ChatListFriend.Loading
            },
        latest =
            LatestMessage(
                // The row names the friend, so only the student's own message gets a sender.
                sender = if (message.senderId == me) Sender.You else Sender.Unknown,
                text = message.text,
                time = chatTime(message.createdAt, now, clock.zone),
            ),
        unread = unread(readChats, preview.chat.id, message),
        photo = friend?.let(photoLoader.photos.value::get),
    )
  }

  /**
   * Shows the photos of the friends of the one-to-one chats [previews] lists (#666), from the
   * profiles already read: the initials for a friend whose profile the read didn't return or whose
   * account was deleted, with their photo forgotten. Friends no longer listed lose their photo.
   */
  private fun showPhotos(previews: List<OneToOneChatPreview>) {
    val friends = previews.mapNotNull { it.chat.otherUid }
    // A deleted account's chat no longer lists the friend, but its pair ID still names them.
    val deleted =
        previews
            .filter { it.chat.otherUid == null }
            .mapNotNull { preview -> uidsOfFriendshipId(preview.chat.id)?.firstOrNull { it != me } }
    photoLoader.show(
        // A profile the last read didn't return is gone, though its name stays from an earlier one.
        friends.filterNot(notFound::contains).mapNotNull(profilesById::get),
        gone = friends.filter(notFound::contains) + deleted,
        retryFailed = retryPhotos,
    )
    retryPhotos = false
  }

  /** Where one kind of chats stands. */
  private sealed interface Read<out T> {
    data object Waiting : Read<Nothing>

    data class Done<T>(val value: T) : Read<T>

    data object Failed : Read<Nothing>
  }

  /** Where a read of delete-for-me markers stands after [this], or null while it is loading. */
  private fun HiddenChatsResult.toRead(): Read<HiddenChatsResult.Success>? =
      when (this) {
        HiddenChatsResult.Loading -> null
        is HiddenChatsResult.Success -> Read.Done(this)
        HiddenChatsResult.NetworkError,
        HiddenChatsResult.UnexpectedError -> Read.Failed
      }

  companion object {
    /** How long the first list may take before the error state, as on the other tabs. */
    val LOAD_TIMEOUT: Duration = 10.seconds
  }
}
