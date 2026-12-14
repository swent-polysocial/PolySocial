// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared Kotlin test fixtures, #502).
// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, #364; one-to-one chats in the
// list, #432; one-to-one chats that don't answer in time, from #521's review; an unsent latest
// message, #436; an unsent group message, #440).
// Contributors: Claude (Opus 5.5, Anthropic) (unread chats, #458).
package com.polysocial.ui.chat

import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.chat.ChatsRepository
import com.polysocial.model.chat.FakeMessageRepository
import com.polysocial.model.chat.FakeOneToOneChatRepository
import com.polysocial.model.chat.HiddenChatsResult
import com.polysocial.model.chat.HideChatResult
import com.polysocial.model.chat.MessageRepository
import com.polysocial.model.chat.MyOneToOneChatsResult
import com.polysocial.model.chat.OneToOneChatRepository
import com.polysocial.model.chat.ReadChatsResult
import com.polysocial.model.chat.UNSENT_MESSAGE_TEXT
import com.polysocial.model.chat.UnsendMessageResult
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.friend.FakeFriendRepository
import com.polysocial.model.friend.FriendRepository
import com.polysocial.model.friend.Friendship
import com.polysocial.model.friend.FriendshipStatus
import com.polysocial.model.friend.FriendshipsResult
import com.polysocial.model.friend.friendshipId
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.group.Group
import com.polysocial.model.group.GroupRepository
import com.polysocial.model.group.GroupWriteResult
import com.polysocial.model.group.MyGroupsResult
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.ProfilePhotoResult
import com.polysocial.model.user.PublicProfile
import com.polysocial.utils.MainDispatcherRule
import com.polysocial.utils.MutableTestClock
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** [ChatsViewModel] on the group, message, event and profile fakes (#364). */
class ChatsViewModelTest {

  @get:Rule val mainDispatcherRule = MainDispatcherRule()

  private val groups = FakeGroupRepository(currentUid = ME)
  private val messages =
      FakeMessageRepository(currentUid = ME).apply { membersOf = groups::memberUidsOf }
  private val events = FakeEventRepository(currentUid = ME)
  private val profiles =
      FakePublicProfileRepository(
          listOf(
                  PublicProfile("lea", "Léa Martin", "IN", "BA3"),
                  PublicProfile("tom", "Tom Rossi", "SC", "BA3"),
              )
              .associateBy { it.uid }
              .toMutableMap()
      )
  private val network = FakeNetworkMonitor()
  private val photos = FakeProfilePhotoRepository(ME)
  private val friends = FakeFriendRepository(currentUid = ME)
  private val oneToOne =
      FakeOneToOneChatRepository(currentUid = ME).apply { friendshipOf = friends::friendship }

  /** 2030-01-02, 12:00 in Lausanne, a day after the fake groups' creation times. */
  private val clock =
      object : MutableTestClock(Instant.parse("2030-01-02T11:00:00Z")) {
        override fun withZone(zone: ZoneId): Clock = this
      }

  init {
    events.seed(
        validEvent(title = "Balélec warm-up").copy(id = "party", category = EventCategory.PARTY),
        validEvent(title = "Climbing session").copy(id = "climb", category = EventCategory.SPORTS),
    )
  }

  private fun viewModel(
      groupRepository: GroupRepository = groups,
      oneToOneRepository: OneToOneChatRepository = oneToOne,
      friendRepository: FriendRepository = friends,
      authRepository: AuthRepository = FakeAuthRepository(AuthUser(ME, "me@epfl.ch", true)),
      messageRepository: MessageRepository = messages,
  ) =
      ChatsViewModel(
          ChatsRepository(groupRepository, messages),
          oneToOneRepository,
          messageRepository,
          friendRepository,
          events,
          profiles,
          photos,
          authRepository,
          network,
          clock,
      )

  private fun runPending() = mainDispatcherRule.dispatcher.scheduler.runCurrent()

  private fun ChatsViewModel.rows() =
      (state.value as ChatsUiState.Chats).rows.filterIsInstance<ChatRow>()

  @Test
  fun eachChat_hasItsEventMembersAndLatestMessage_newestFirst() {
    val party = groups.seedGroup("party", listOf(ME, "lea", "tom"))
    groups.seedGroup("climb", listOf("lea", ME))
    messages.seedMessage("party", party.id, "m1", "lea", "I'm at the entrance", NOON)

    val viewModel = viewModel()
    runPending()

    assertEquals(
        listOf(
            ChatRow(
                eventId = "party",
                groupId = party.id,
                event = ChatEvent.Known("Balélec warm-up", EventCategory.PARTY),
                otherNames = listOf("Léa", "Tom"),
                otherCount = 2,
                latest =
                    LatestMessage(
                        Sender.Named("Léa"),
                        "I'm at the entrance",
                        ChatTime.Today(LocalTime.of(12, 0)),
                    ),
                // Léa's message, and no read marker yet (#458).
                unread = true,
            ),
            ChatRow(
                eventId = "climb",
                groupId = "group-2",
                event = ChatEvent.Known("Climbing session", EventCategory.SPORTS),
                otherNames = listOf("Léa"),
                otherCount = 1,
                latest = null,
            ),
        ),
        viewModel.rows(),
    )
    assertFalse((viewModel.state.value as ChatsUiState.Chats).isOffline)
  }

  @Test
  fun theLatestSender_isYou_aDeletedAccount_orUnnamedWithoutAProfile() {
    val mine = groups.seedGroup("party", listOf(ME, "lea"))
    val deleted = groups.seedGroup("climb", listOf(ME))
    val stranger = groups.seedGroup("party", listOf(ME, "ghost"))
    messages.seedMessage("party", mine.id, "m1", ME, "On my way", NOON)
    messages.seedMessage("climb", deleted.id, "m2", "", "Old message", NOON.minusSeconds(60))
    messages.seedMessage("party", stranger.id, "m3", "ghost", "Hi", NOON.minusSeconds(120))

    val viewModel = viewModel()
    runPending()

    val senders = viewModel.rows().associate { it.groupId to it.latest?.sender }
    assertEquals(Sender.You, senders[mine.id])
    assertEquals(Sender.DeletedAccount, senders[deleted.id])
    assertEquals(Sender.Unknown, senders[stranger.id])
    // Without a profile, the other member counts but has no name.
    val unnamed = viewModel.rows().single { it.groupId == stranger.id }
    assertEquals(emptyList<String>() to 1, unnamed.otherNames to unnamed.otherCount)
  }

  @Test
  fun aChatWhoseEventIsGone_isUnavailable() {
    groups.seedGroup("deleted-event", listOf(ME))

    val viewModel = viewModel()
    runPending()

    assertEquals(ChatEvent.Unavailable, viewModel.rows().single().event)
  }

  @Test
  fun aStudentInNoGroup_hasAnEmptyList() {
    val viewModel = viewModel()
    runPending()

    assertEquals(ChatsUiState.Chats(emptyList(), isOffline = false), viewModel.state.value)
  }

  @Test
  fun chatsThatDontAnswerInTime_showTheError_andRetryReadsThemAgain() {
    var silent = true
    val sometimesSilent =
        object : GroupRepository by groups {
          override fun observeMyGroups(): Flow<MyGroupsResult> =
              if (silent)
                  flow {
                    emit(MyGroupsResult.Loading)
                    awaitCancellation()
                  }
              else groups.observeMyGroups()
        }
    groups.seedGroup("party", listOf(ME))
    val viewModel = viewModel(sometimesSilent)
    runPending()
    assertEquals(ChatsUiState.Loading, viewModel.state.value)

    mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(
        ChatsViewModel.LOAD_TIMEOUT.inWholeMilliseconds + 1
    )
    assertEquals(ChatsUiState.Error, viewModel.state.value)

    silent = false
    viewModel.retry()
    assertEquals(ChatsUiState.Loading, viewModel.state.value)
    runPending()
    assertEquals(1, viewModel.rows().size)
  }

  @Test
  fun chatsThatCantBeRead_showTheError_andRetryWorksOnceTheyCan() {
    groups.seedGroup("party", listOf(ME))
    groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
    val viewModel = viewModel()
    runPending()
    assertEquals(ChatsUiState.Error, viewModel.state.value)

    groups.readFailure = null
    viewModel.retry()
    runPending()

    assertEquals(1, viewModel.rows().size)
  }

  @Test
  fun anUnexpectedFailure_showsTheErrorToo_andStopsReadingTheEvents() {
    groups.seedGroup("party", listOf(ME))
    groups.readFailure = FakeGroupRepository.ReadFailure.UNEXPECTED

    val viewModel = viewModel()
    runPending()

    assertEquals(ChatsUiState.Error, viewModel.state.value)
    // A later event change doesn't bring a list back.
    events.remove("party")
    runPending()
    assertEquals(ChatsUiState.Error, viewModel.state.value)
  }

  @Test
  fun retry_doesNothingWhileTheListShows() {
    groups.seedGroup("party", listOf(ME, "lea"))
    val viewModel = viewModel()
    runPending()
    val shown = viewModel.state.value

    viewModel.retry()

    assertEquals(shown, viewModel.state.value)
    assertEquals(1, profiles.requestedUids.size)
  }

  @Test
  fun aListFromTheCacheWhileOffline_showsTheBanner_butNotWhileOnline() {
    groups.seedGroup("party", listOf(ME))
    groups.readFromCache = true
    network.online = false
    assertTrue((viewModel().also { runPending() }.state.value as ChatsUiState.Chats).isOffline)

    network.online = true
    assertFalse((viewModel().also { runPending() }.state.value as ChatsUiState.Chats).isOffline)
  }

  @Test
  fun offlineWithNoChatSaved_saysSo_insteadOfNoGroup_andRetryReadsAgain() {
    groups.readFromCache = true
    network.online = false
    val viewModel = viewModel()
    runPending()
    assertEquals(ChatsUiState.OfflineNothingSaved, viewModel.state.value)

    groups.readFromCache = false
    network.online = true
    groups.seedGroup("party", listOf(ME))
    viewModel.retry()
    runPending()

    assertEquals(1, viewModel.rows().size)
  }

  @Test
  fun eachStudentsProfile_isReadOnce_andAgainOnlyAfterAFailure() {
    val party = groups.seedGroup("party", listOf(ME, "lea"))
    profiles.failure = FakePublicProfileRepository.Failure.Offline
    val viewModel = viewModel()
    runPending()
    assertEquals(emptyList<String>(), viewModel.rows().single().otherNames)

    profiles.failure = null
    messages.seedMessage("party", party.id, "m1", "lea", "Hello", NOON)
    runPending()
    messages.seedMessage("party", party.id, "m2", "lea", "Anyone?", NOON.plusSeconds(60))
    runPending()

    assertEquals(listOf("Léa"), viewModel.rows().single().otherNames)
    assertEquals(listOf(listOf("lea"), listOf("lea")), profiles.requestedUids)
  }

  @Test
  fun anEventChangingItsTitle_updatesTheRow() {
    groups.seedGroup("party", listOf(ME))
    val viewModel = viewModel()
    runPending()

    events.remove("party")
    events.seed(
        validEvent(title = "Balélec after-party").copy(id = "party", category = EventCategory.PARTY)
    )
    runPending()

    assertEquals(
        ChatEvent.Known("Balélec after-party", EventCategory.PARTY),
        viewModel.rows().single().event,
    )
  }

  @Test
  fun atMidnight_todaysTimeTurnsIntoYesterday() {
    // 23:00 in Lausanne; the message was sent at 22:58.
    clock.now = Instant.parse("2030-01-02T22:00:00Z")
    val party = groups.seedGroup("party", listOf(ME))
    messages.seedMessage(
        "party",
        party.id,
        "m1",
        ME,
        "Good night",
        Instant.parse("2030-01-02T21:58:00Z"),
    )
    val viewModel = viewModel()
    runPending()
    assertEquals(ChatTime.Today(LocalTime.of(22, 58)), viewModel.rows().single().latest?.time)

    clock.now = Instant.parse("2030-01-02T23:00:01Z")
    mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(60 * 60 * 1000L + 1)

    assertEquals(ChatTime.Yesterday, viewModel.rows().single().latest?.time)
  }

  // ---- One-to-one chats in the list (#432) ----

  private val leaChat = checkNotNull(friendshipId(ME, "lea"))
  private val tomChat = checkNotNull(friendshipId(ME, "tom"))

  private fun ChatsViewModel.allRows() = (state.value as ChatsUiState.Chats).rows

  private fun ChatsViewModel.oneToOneRows() = allRows().filterIsInstance<OneToOneChatRow>()

  @Test
  fun groupAndOneToOneChats_shareOneList_newestActivityFirst() {
    val party = groups.seedGroup("party", listOf(ME, "lea"))
    groups.seedGroup("climb", listOf(ME, "tom")) // no message: its creation time, a day earlier
    messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON.minusSeconds(60))
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "Newest", NOON)
    oneToOne.seedChat(tomChat)
    oneToOne.seedMessage(tomChat, "p2", "tom", "Oldest message", NOON.minusSeconds(3_600))

    val viewModel = viewModel()
    runPending()

    assertEquals(
        listOf("pair/$leaChat", "group/${party.id}", "pair/$tomChat", "group/group-2"),
        viewModel.allRows().map {
          when (it) {
            is ChatRow -> "group/${it.groupId}"
            is OneToOneChatRow -> "pair/${it.pairId}"
          }
        },
    )
  }

  @Test
  fun aOneToOneRow_namesTheFriend_andPrefixesOnlyTheStudentsOwnMessage() {
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", ME, "On my way, 5 min", NOON)
    oneToOne.seedChat(tomChat)
    oneToOne.seedMessage(tomChat, "p2", "tom", "Thanks!", NOON.minusSeconds(60))

    val viewModel = viewModel()
    runPending()

    assertEquals(
        listOf(
            OneToOneChatRow(
                leaChat,
                ChatListFriend.Named("Léa Martin"),
                LatestMessage(Sender.You, "On my way, 5 min", ChatTime.Today(LocalTime.of(12, 0))),
            ),
            OneToOneChatRow(
                tomChat,
                ChatListFriend.Named("Tom Rossi"),
                LatestMessage(Sender.Unknown, "Thanks!", ChatTime.Today(LocalTime.of(11, 59))),
                // Tom's message, and no read marker yet (#458).
                unread = true,
            ),
        ),
        viewModel.oneToOneRows(),
    )
  }

  @Test
  fun unsendingTheLatestMessage_updatesItsRowLive_withoutChangingTheOrder() {
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", ME, "On my way, 5 min", NOON)
    oneToOne.seedChat(tomChat)
    oneToOne.seedMessage(tomChat, "p2", "tom", "Thanks!", NOON.minusSeconds(60))
    val viewModel = viewModel()
    runPending()

    friends.seedAcceptedFriendship("lea", ME)
    assertEquals(
        UnsendMessageResult.Unsent,
        runBlocking { oneToOne.unsendMessage(leaChat, "p1") },
    )
    runPending()

    assertEquals(
        listOf(
            OneToOneChatRow(
                leaChat,
                ChatListFriend.Named("Léa Martin"),
                LatestMessage(Sender.You, UNSENT_MESSAGE_TEXT, ChatTime.Today(LocalTime.of(12, 0))),
            ),
            OneToOneChatRow(
                tomChat,
                ChatListFriend.Named("Tom Rossi"),
                LatestMessage(Sender.Unknown, "Thanks!", ChatTime.Today(LocalTime.of(11, 59))),
                // Tom's message, and no read marker yet (#458).
                unread = true,
            ),
        ),
        viewModel.oneToOneRows(),
    )
  }

  @Test
  fun unsendingAGroupsLatestMessage_updatesItsRowLive_withoutChangingTheOrder() {
    val party = groups.seedGroup("party", listOf(ME, "lea"))
    val climb = groups.seedGroup("climb", listOf(ME, "tom"))
    messages.seedMessage("party", party.id, "m1", ME, "On my way", NOON)
    messages.seedMessage("climb", climb.id, "m2", "tom", "See you", NOON.minusSeconds(60))
    val viewModel = viewModel()
    runPending()

    assertEquals(
        UnsendMessageResult.Unsent,
        runBlocking { messages.unsendMessage("party", party.id, "m1") },
    )
    runPending()

    assertEquals(
        listOf(
            party.id to
                LatestMessage(Sender.You, UNSENT_MESSAGE_TEXT, ChatTime.Today(LocalTime.of(12, 0))),
            climb.id to
                LatestMessage(
                    Sender.Named("Tom"),
                    "See you",
                    ChatTime.Today(LocalTime.of(11, 59)),
                ),
        ),
        viewModel.rows().map { it.groupId to it.latest },
    )
  }

  @Test
  fun aDeletedAccount_isNamedSo_andAnUnreadableProfile_stillShowsItsRow() {
    oneToOne.seedChat(leaChat, uids = listOf(ME))
    oneToOne.seedMessage(leaChat, "p1", "", "Bye", NOON)
    val ghostChat = checkNotNull(friendshipId(ME, "ghost"))
    oneToOne.seedChat(ghostChat)
    oneToOne.seedMessage(ghostChat, "p2", "ghost", "Hi", NOON.minusSeconds(60))

    val viewModel = viewModel()
    runPending()

    assertEquals(
        listOf(ChatListFriend.Deleted, ChatListFriend.Unavailable),
        viewModel.oneToOneRows().map { it.friend },
    )
  }

  @Test
  fun aFriendsProfileThatFailsToLoad_saysSo_andTheNextListReadsItAgain() {
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "Hi", NOON)
    profiles.failure = FakePublicProfileRepository.Failure.Unexpected
    val viewModel = viewModel()
    runPending()
    assertEquals(ChatListFriend.Unavailable, viewModel.oneToOneRows().single().friend)

    profiles.failure = null
    oneToOne.seedMessage(leaChat, "p2", ME, "Still there?", NOON.plusSeconds(60))
    runPending()

    assertEquals(ChatListFriend.Named("Léa Martin"), viewModel.oneToOneRows().single().friend)
  }

  @Test
  fun aOneToOneChatWithoutAMessage_isNotListed() {
    oneToOne.seedChat(leaChat)

    val viewModel = viewModel()
    runPending()

    assertEquals(ChatsUiState.Chats(emptyList(), isOffline = false), viewModel.state.value)
  }

  @Test
  fun oneToOneChatsThatCantBeRead_leaveTheGroupsListed_andRetryReadsBoth() {
    groups.seedGroup("party", listOf(ME))
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "Hi", NOON)
    oneToOne.readFailure = FakeMessageRepository.ReadFailure.UNEXPECTED
    val viewModel = viewModel()
    runPending()

    val partial = viewModel.state.value as ChatsUiState.Chats
    assertTrue(partial.partlyFailed)
    assertEquals(1, viewModel.rows().size)
    assertEquals(emptyList<OneToOneChatRow>(), viewModel.oneToOneRows())

    oneToOne.readFailure = null
    viewModel.retry()
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(2, viewModel.allRows().size)
  }

  @Test
  fun groupChatsThatCantBeRead_leaveTheOneToOneChatsListed() {
    groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "Hi", NOON)

    val viewModel = viewModel()
    runPending()

    val partial = viewModel.state.value as ChatsUiState.Chats
    assertTrue(partial.partlyFailed)
    assertEquals(listOf(leaChat), viewModel.oneToOneRows().map { it.pairId })
  }

  @Test
  fun oneToOneChatsThatDontAnswerInTime_leaveTheGroupsListed_andRetryReadsThemAgain() {
    var silent = true
    val sometimesSilent =
        object : OneToOneChatRepository by oneToOne {
          override fun observeMyChats(): Flow<MyOneToOneChatsResult> =
              if (silent)
                  flow {
                    emit(MyOneToOneChatsResult.Loading)
                    awaitCancellation()
                  }
              else oneToOne.observeMyChats()
        }
    groups.seedGroup("party", listOf(ME))
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "Hi", NOON)
    val viewModel = viewModel(oneToOneRepository = sometimesSilent)
    runPending()
    assertEquals(ChatsUiState.Loading, viewModel.state.value)

    mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(
        ChatsViewModel.LOAD_TIMEOUT.inWholeMilliseconds + 1
    )
    val partial = viewModel.state.value as ChatsUiState.Chats
    assertTrue(partial.partlyFailed)
    assertEquals(1, viewModel.rows().size)
    assertEquals(emptyList<OneToOneChatRow>(), viewModel.oneToOneRows())

    silent = false
    viewModel.retry()
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf(leaChat), viewModel.oneToOneRows().map { it.pairId })
  }

  @Test
  fun bothKindsFailing_isTheError() {
    groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
    oneToOne.readFailure = FakeMessageRepository.ReadFailure.NETWORK

    val viewModel = viewModel()
    runPending()

    assertEquals(ChatsUiState.Error, viewModel.state.value)
  }

  @Test
  fun offline_theCachedOneToOneChatsShow_withTheBanner() {
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "Saved", NOON)
    oneToOne.readFromCache = true
    network.online = false

    val viewModel = viewModel()
    runPending()

    val chats = viewModel.state.value as ChatsUiState.Chats
    assertTrue(chats.isOffline)
    assertEquals(1, chats.rows.size)
  }

  // ---- Delete for me (#438) ----

  /** Léa's chat with her message at noon: friends since before it (the fake's earlier time). */
  private fun leaChatAtNoon() {
    friends.seedAcceptedFriendship(ME, "lea")
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "See you there", NOON)
  }

  private fun ChatsViewModel.listedPairs() = oneToOneRows().map { it.pairId }

  private fun ChatsViewModel.deleteForMe(pairId: String) {
    askDeleteForMe(pairId)
    deleteForMe()
    runPending()
  }

  /** The repository with [observeHiddenChats] answering only once [gate] completes. */
  private fun markersAfter(gate: CompletableDeferred<Unit>) = markersGatedBy { gate }

  /**
   * The repository whose markers' listener, each time it starts, waits for the gate [gate] gives
   * then, if any, before reading the fake's.
   */
  private fun markersGatedBy(gate: () -> CompletableDeferred<Unit>?) =
      object : OneToOneChatRepository by oneToOne {
        override fun observeHiddenChats(): Flow<HiddenChatsResult> =
            gatedBy(gate) { oneToOne.observeHiddenChats() }
      }

  /** [markers], after Loading and, if [gate] gives one, once that gate completes. */
  private fun gatedBy(
      gate: () -> CompletableDeferred<Unit>?,
      markers: () -> Flow<HiddenChatsResult>,
  ): Flow<HiddenChatsResult> = flow {
    emit(HiddenChatsResult.Loading)
    gate()?.await()
    emitAll(markers())
  }

  /**
   * The repository whose running markers' listeners fail, as on a listener error, once [failed].
   */
  private fun markersFailingWhen(failed: MutableStateFlow<Boolean>) =
      object : OneToOneChatRepository by oneToOne {
        override fun observeHiddenChats(): Flow<HiddenChatsResult> =
            oneToOne.observeHiddenChats().failingWhen(failed)
      }

  /** [this], until [failed]: then a listener error, which ends it. */
  private fun Flow<HiddenChatsResult>.failingWhen(failed: MutableStateFlow<Boolean>) =
      combine(failed) { result, fail -> if (fail) HiddenChatsResult.NetworkError else result }
          .transformWhile {
            emit(it)
            it != HiddenChatsResult.NetworkError
          }

  /**
   * The friendships' listener that, each time it starts, waits for the gate [gate] gives then, if
   * any, before reading the fake's.
   */
  private fun friendshipsGatedBy(gate: () -> CompletableDeferred<Unit>?) =
      object : FriendRepository by friends {
        override fun observeFriendships(): Flow<FriendshipsResult> = flow {
          gate()?.await()
          emitAll(friends.observeFriendships())
        }
      }

  @Test
  fun deleteForMe_asksFirst_thenHidesTheChatUpToItsLatestMessage_andItsRowLeaves() {
    leaChatAtNoon()
    groups.seedGroup("party", listOf(ME))
    val viewModel = viewModel()
    runPending()

    viewModel.askDeleteForMe(leaChat)

    assertEquals(
        ChatDeleteForMe(
            DeleteForMeChat.OneToOne(leaChat, firstName = "Léa", accountDeleted = false),
            upTo = NOON,
            stage = ChatDeleteForMe.Stage.CONFIRMING,
        ),
        viewModel.deleteForMeState.value,
    )
    assertNull(oneToOne.hiddenUpToOf(leaChat))

    viewModel.deleteForMe()
    runPending()

    assertEquals(NOON, oneToOne.hiddenUpToOf(leaChat))
    assertNull(viewModel.deleteForMeState.value)
    assertEquals(emptyList<String>(), viewModel.listedPairs())
    assertEquals(1, viewModel.rows().size)
  }

  @Test
  fun closingTheConfirmation_keepsTheChat_andWritesNothing() {
    leaChatAtNoon()
    val viewModel = viewModel()
    runPending()

    viewModel.askDeleteForMe(leaChat)
    viewModel.closeDeleteForMe()
    viewModel.deleteForMe()
    runPending()

    assertNull(viewModel.deleteForMeState.value)
    assertNull(oneToOne.hiddenUpToOf(leaChat))
    assertEquals(listOf(leaChat), viewModel.listedPairs())
  }

  @Test
  fun aDeletedChat_comesBackWithANewMessage_fromEitherStudent() {
    leaChatAtNoon()
    val viewModel = viewModel()
    runPending()
    viewModel.deleteForMe(leaChat)

    oneToOne.seedMessage(leaChat, "p2", "lea", "Are you coming?", NOON.plusSeconds(60))
    runPending()
    assertEquals("Are you coming?", viewModel.oneToOneRows().single().latest.text)

    viewModel.deleteForMe(leaChat)
    assertEquals(NOON.plusSeconds(60), oneToOne.hiddenUpToOf(leaChat))
    assertEquals(emptyList<String>(), viewModel.listedPairs())

    oneToOne.seedMessage(leaChat, "p3", ME, "On my way", NOON.plusSeconds(120))
    runPending()
    assertEquals(listOf(leaChat), viewModel.listedPairs())
  }

  @Test
  fun anUnsentLatestMessage_orAPendingRequest_doesntBringItBack() {
    leaChatAtNoon()
    val viewModel = viewModel()
    runPending()
    viewModel.deleteForMe(leaChat)

    // Unsending empties the latest message's text and keeps its time.
    oneToOne.seedMessage(leaChat, "p1", "lea", "", NOON)
    runPending()
    assertEquals(emptyList<String>(), viewModel.listedPairs())

    friends.deleteFriendship(leaChat)
    friends.seedFriendship(
        Friendship(
            leaChat,
            listOf(ME, "lea").sorted(),
            requestedBy = "lea",
            status = FriendshipStatus.PENDING,
            createdAt = NOON.plusSeconds(3_600),
            acceptedAt = null,
        )
    )
    runPending()
    assertEquals(emptyList<String>(), viewModel.listedPairs())
  }

  @Test
  fun friendsAgain_bringsItBackWithoutAMessage_andDeletingItAgainUsesTheFriendship() {
    leaChatAtNoon()
    val viewModel = viewModel()
    runPending()
    viewModel.deleteForMe(leaChat)
    friends.deleteFriendship(leaChat)
    runPending()
    assertEquals(emptyList<String>(), viewModel.listedPairs())

    friends.now = NOON.plusSeconds(3_600)
    val again = friends.seedAcceptedFriendship("lea", ME)
    runPending()
    assertEquals("See you there", viewModel.oneToOneRows().single().latest.text)

    viewModel.askDeleteForMe(leaChat)
    assertEquals(again.acceptedAt, viewModel.deleteForMeState.value?.upTo)
    viewModel.deleteForMe()
    runPending()

    assertEquals(again.acceptedAt, oneToOne.hiddenUpToOf(leaChat))
    assertEquals(emptyList<String>(), viewModel.listedPairs())
  }

  @Test
  fun aReadOnlyChat_andADeletedAccountsChat_areDeletedUpToTheirLatestMessage() {
    oneToOne.seedChat(leaChat) // no friendship: read-only
    oneToOne.seedMessage(leaChat, "p1", "lea", "Bye", NOON)
    oneToOne.seedChat(tomChat, uids = listOf(ME)) // Tom's account was deleted
    oneToOne.seedMessage(tomChat, "p2", "", "So long", NOON.minusSeconds(60))
    val viewModel = viewModel()
    runPending()

    viewModel.askDeleteForMe(tomChat)
    assertEquals(
        ChatDeleteForMe(
            DeleteForMeChat.OneToOne(tomChat, firstName = null, accountDeleted = true),
            upTo = NOON.minusSeconds(60),
            stage = ChatDeleteForMe.Stage.CONFIRMING,
        ),
        viewModel.deleteForMeState.value,
    )
    viewModel.deleteForMe()
    runPending()
    viewModel.deleteForMe(leaChat)

    assertEquals(NOON, oneToOne.hiddenUpToOf(leaChat))
    assertEquals(NOON.minusSeconds(60), oneToOne.hiddenUpToOf(tomChat))
    assertEquals(ChatsUiState.Chats(emptyList(), isOffline = false), viewModel.state.value)
  }

  @Test
  fun offline_keepsTheRow_withItsNotice_andTryAgainDeletesIt() {
    leaChatAtNoon()
    oneToOne.online = false
    val viewModel = viewModel()
    runPending()

    viewModel.deleteForMe(leaChat)

    assertEquals(ChatDeleteForMe.Stage.OFFLINE, viewModel.deleteForMeState.value?.stage)
    assertEquals(listOf(leaChat), viewModel.listedPairs())
    assertNull(oneToOne.hiddenUpToOf(leaChat))

    oneToOne.online = true
    viewModel.deleteForMe()
    runPending()

    assertNull(viewModel.deleteForMeState.value)
    assertEquals(NOON, oneToOne.hiddenUpToOf(leaChat))
    assertEquals(emptyList<String>(), viewModel.listedPairs())
  }

  @Test
  fun aFailure_keepsTheRow_andTryAgain_keepsTheTimeTheRowShowed() {
    leaChatAtNoon()
    oneToOne.hideFailure = HideChatResult.UnexpectedError
    val viewModel = viewModel()
    runPending()

    viewModel.deleteForMe(leaChat)
    assertEquals(ChatDeleteForMe.Stage.FAILED, viewModel.deleteForMeState.value?.stage)
    assertEquals(listOf(leaChat), viewModel.listedPairs())

    // A message the student hasn't seen in the row yet when they confirmed stays listed.
    oneToOne.seedMessage(leaChat, "p2", "lea", "Wait!", NOON.plusSeconds(60))
    oneToOne.hideFailure = null
    viewModel.deleteForMe()
    runPending()

    assertNull(viewModel.deleteForMeState.value)
    assertEquals(NOON, oneToOne.hiddenUpToOf(leaChat))
    assertEquals("Wait!", viewModel.oneToOneRows().single().latest.text)
  }

  @Test
  fun aHideThatThrows_isAFailure_andTheNoticeCanBeClosed() {
    leaChatAtNoon()
    val throwing =
        object : OneToOneChatRepository by oneToOne {
          override suspend fun hideChat(pairId: String, upTo: Instant): HideChatResult =
              throw IllegalStateException("fictional failure")
        }
    val viewModel = viewModel(oneToOneRepository = throwing)
    runPending()

    viewModel.deleteForMe(leaChat)
    assertEquals(ChatDeleteForMe.Stage.FAILED, viewModel.deleteForMeState.value?.stage)

    viewModel.closeDeleteForMe()
    assertNull(viewModel.deleteForMeState.value)
    assertEquals(listOf(leaChat), viewModel.listedPairs())
  }

  @Test
  fun whileDeleting_nothingElseStarts_andAChatThatIsntListedCantBeAsked() {
    leaChatAtNoon()
    oneToOne.seedChat(tomChat)
    oneToOne.seedMessage(tomChat, "p2", "tom", "Hi", NOON)
    val answer = CompletableDeferred<HideChatResult>()
    var calls = 0
    val slow =
        object : OneToOneChatRepository by oneToOne {
          override suspend fun hideChat(pairId: String, upTo: Instant): HideChatResult {
            calls++
            return answer.await()
          }
        }
    val viewModel = viewModel(oneToOneRepository = slow)
    runPending()

    viewModel.askDeleteForMe("nobody~me")
    assertNull(viewModel.deleteForMeState.value)

    viewModel.deleteForMe(leaChat)
    viewModel.askDeleteForMe(tomChat)
    viewModel.closeDeleteForMe()
    viewModel.deleteForMe()
    runPending()

    assertEquals(ChatDeleteForMe.Stage.DELETING, viewModel.deleteForMeState.value?.stage)
    assertEquals(
        leaChat,
        (viewModel.deleteForMeState.value?.chat as? DeleteForMeChat.OneToOne)?.pairId,
    )
    assertEquals(1, calls)

    answer.complete(HideChatResult.NetworkError)
    runPending()
    assertEquals(ChatDeleteForMe.Stage.OFFLINE, viewModel.deleteForMeState.value?.stage)
  }

  @Test
  fun aMarkerFromTheStudentsOtherDevice_takesTheRowOffLive() {
    leaChatAtNoon()
    val viewModel = viewModel()
    runPending()

    oneToOne.seedHiddenChat(leaChat, NOON)
    runPending()

    assertEquals(emptyList<String>(), viewModel.listedPairs())
  }

  @Test
  fun theFirstList_waitsForTheMarkers_soADeletedChatNeverShows() {
    leaChatAtNoon()
    oneToOne.seedChat(tomChat)
    oneToOne.seedMessage(tomChat, "p2", "tom", "Hi", NOON.minusSeconds(60))
    oneToOne.seedHiddenChat(leaChat, NOON)
    groups.seedGroup("party", listOf(ME))
    val gate = CompletableDeferred<Unit>()
    val viewModel = viewModel(oneToOneRepository = markersAfter(gate))
    runPending()
    assertEquals(ChatsUiState.Loading, viewModel.state.value)

    gate.complete(Unit)
    runPending()

    assertEquals(listOf(tomChat), viewModel.listedPairs())
    assertEquals(1, viewModel.rows().size)
  }

  @Test
  fun theFirstList_waitsForTheFriendships_soAChatBackOnceFriendsAgainShowsAtOnce() {
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "See you there", NOON)
    oneToOne.seedHiddenChat(leaChat, NOON)
    friends.now = NOON.plusSeconds(3_600)
    friends.seedAcceptedFriendship("lea", ME)
    val gate = CompletableDeferred<Unit>()
    val viewModel = viewModel(friendRepository = friendshipsGatedBy { gate })
    runPending()
    assertEquals(ChatsUiState.Loading, viewModel.state.value)

    gate.complete(Unit)
    runPending()

    assertEquals(listOf(leaChat), viewModel.listedPairs())
  }

  @Test
  fun markersThatCantBeRead_failTheOneToOneChats_neverUnfiltered_andRetryRestoresThem() {
    leaChatAtNoon()
    oneToOne.seedChat(tomChat)
    oneToOne.seedMessage(tomChat, "p2", "tom", "Hi", NOON.minusSeconds(60))
    oneToOne.seedHiddenChat(tomChat, NOON.minusSeconds(60))
    groups.seedGroup("party", listOf(ME))
    oneToOne.hiddenChatsReadFailure = FakeMessageRepository.ReadFailure.NETWORK
    val viewModel = viewModel()
    runPending()

    val partial = viewModel.state.value as ChatsUiState.Chats
    assertTrue(partial.partlyFailed)
    assertEquals(1, viewModel.rows().size)
    assertEquals(emptyList<String>(), viewModel.listedPairs())

    oneToOne.hiddenChatsReadFailure = null
    viewModel.retry()
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf(leaChat), viewModel.listedPairs())
    assertEquals(1, viewModel.rows().size)
  }

  @Test
  fun friendshipsThatCantBeRead_failTheOneToOneChats_andRetryRestoresThem() {
    leaChatAtNoon()
    groups.seedGroup("party", listOf(ME))
    friends.readFailure = true
    val viewModel = viewModel()
    runPending()

    assertTrue((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(emptyList<String>(), viewModel.listedPairs())
    assertEquals(1, viewModel.rows().size)

    friends.readFailure = false
    viewModel.retry()
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf(leaChat), viewModel.listedPairs())
  }

  @Test
  fun friendshipsFailingLater_takeTheOneToOneChatsOff_andRetryBringsThemBack() {
    leaChatAtNoon()
    oneToOne.seedChat(tomChat)
    oneToOne.seedMessage(tomChat, "p2", "tom", "Hi", NOON.minusSeconds(60))
    oneToOne.seedHiddenChat(tomChat, NOON.minusSeconds(60))
    groups.seedGroup("party", listOf(ME))
    val viewModel = viewModel()
    runPending()
    assertEquals(listOf(leaChat), viewModel.listedPairs())

    friends.failListeners()
    runPending()
    assertTrue((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(emptyList<String>(), viewModel.listedPairs())
    assertEquals(1, viewModel.rows().size)

    viewModel.retry()
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf(leaChat), viewModel.listedPairs())
    assertEquals(1, viewModel.rows().size)
  }

  @Test
  fun markersThatDontAnswerInTime_failTheOneToOneChats_andRetryReadsThemAgain() {
    leaChatAtNoon()
    groups.seedGroup("party", listOf(ME))
    val gate = CompletableDeferred<Unit>()
    val viewModel = viewModel(oneToOneRepository = markersAfter(gate))
    runPending()
    assertEquals(ChatsUiState.Loading, viewModel.state.value)

    mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(
        ChatsViewModel.LOAD_TIMEOUT.inWholeMilliseconds + 1
    )
    assertTrue((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(emptyList<String>(), viewModel.listedPairs())

    gate.complete(Unit)
    viewModel.retry()
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf(leaChat), viewModel.listedPairs())
  }

  @Test
  fun friendshipsThatDontAnswerInTime_failTheOneToOneChats_andRetryReadsThemAgain() {
    leaChatAtNoon()
    groups.seedGroup("party", listOf(ME))
    var gate: CompletableDeferred<Unit>? = CompletableDeferred()
    val viewModel = viewModel(friendRepository = friendshipsGatedBy { gate })
    runPending()
    assertEquals(ChatsUiState.Loading, viewModel.state.value)

    mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(
        ChatsViewModel.LOAD_TIMEOUT.inWholeMilliseconds + 1
    )
    assertTrue((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(emptyList<String>(), viewModel.listedPairs())
    assertEquals(1, viewModel.rows().size)

    gate = null
    viewModel.retry()
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf(leaChat), viewModel.listedPairs())
    assertEquals(1, viewModel.rows().size)
  }

  @Test
  fun markersFailingLater_takeTheOneToOneChatsOff_andRetryBringsThemBack() {
    leaChatAtNoon()
    oneToOne.seedChat(tomChat)
    oneToOne.seedMessage(tomChat, "p2", "tom", "Hi", NOON.minusSeconds(60))
    oneToOne.seedHiddenChat(tomChat, NOON.minusSeconds(60))
    groups.seedGroup("party", listOf(ME))
    val failed = MutableStateFlow(false)
    val viewModel = viewModel(oneToOneRepository = markersFailingWhen(failed))
    runPending()
    assertEquals(listOf(leaChat), viewModel.listedPairs())

    failed.value = true
    runPending()
    assertTrue((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(emptyList<String>(), viewModel.listedPairs())
    assertEquals(1, viewModel.rows().size)

    failed.value = false
    viewModel.retry()
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf(leaChat), viewModel.listedPairs())
    assertEquals(1, viewModel.rows().size)
  }

  @Test
  fun markersTheRulesDeny_withNoGroupChat_areTheErrorState_andRetryListsTheChats() {
    // Until #437's rules are deployed, the markers' read is denied (CONTEXT.md).
    leaChatAtNoon()
    oneToOne.hiddenChatsReadFailure = FakeMessageRepository.ReadFailure.UNEXPECTED
    val viewModel = viewModel()
    runPending()

    assertEquals(ChatsUiState.Error, viewModel.state.value)

    oneToOne.hiddenChatsReadFailure = null
    viewModel.retry()
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf(leaChat), viewModel.listedPairs())
  }

  @Test
  fun retry_waitsAgainForTheMarkersAndTheFriendships_beforeTheNextList() {
    leaChatAtNoon()
    oneToOne.seedChat(tomChat)
    oneToOne.seedMessage(tomChat, "p2", "tom", "Hi", NOON.minusSeconds(60))
    oneToOne.seedHiddenChat(tomChat, NOON.minusSeconds(60))
    groups.seedGroup("party", listOf(ME))
    oneToOne.hiddenChatsReadFailure = FakeMessageRepository.ReadFailure.NETWORK
    friends.readFailure = true
    var markersGate: CompletableDeferred<Unit>? = null
    var friendshipsGate: CompletableDeferred<Unit>? = null
    val viewModel =
        viewModel(
            oneToOneRepository = markersGatedBy { markersGate },
            friendRepository = friendshipsGatedBy { friendshipsGate },
        )
    runPending()
    assertTrue((viewModel.state.value as ChatsUiState.Chats).partlyFailed)

    oneToOne.hiddenChatsReadFailure = null
    friends.readFailure = false
    val markersAnswer = CompletableDeferred<Unit>().also { markersGate = it }
    val friendshipsAnswer = CompletableDeferred<Unit>().also { friendshipsGate = it }
    viewModel.retry()
    runPending()
    // Not the last reading's failure again: the new list waits for both.
    assertEquals(ChatsUiState.Loading, viewModel.state.value)

    markersAnswer.complete(Unit)
    runPending()
    assertEquals(ChatsUiState.Loading, viewModel.state.value)

    friendshipsAnswer.complete(Unit)
    runPending()
    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf(leaChat), viewModel.listedPairs())
    assertEquals(1, viewModel.rows().size)
  }

  @Test
  fun anotherAccountSinceTheConfirmation_orTheNotice_closesIt_andWritesNothing() {
    leaChatAtNoon()
    val auth = FakeAuthRepository(AuthUser(ME, "me@epfl.ch", true))
    val viewModel = viewModel(authRepository = auth)
    runPending()

    viewModel.askDeleteForMe(leaChat)
    auth.user = AuthUser("sam", "sam@epfl.ch", true)
    viewModel.deleteForMe()
    runPending()

    assertNull(viewModel.deleteForMeState.value)
    assertNull(oneToOne.hiddenUpToOf(leaChat, ME))

    // A failed deletion's Try again after signing out closes its notice the same way.
    auth.user = AuthUser(ME, "me@epfl.ch", true)
    oneToOne.online = false
    viewModel.deleteForMe(leaChat)
    assertEquals(ChatDeleteForMe.Stage.OFFLINE, viewModel.deleteForMeState.value?.stage)
    auth.user = null
    oneToOne.online = true
    viewModel.deleteForMe()
    runPending()

    assertNull(viewModel.deleteForMeState.value)
    assertNull(oneToOne.hiddenUpToOf(leaChat, ME))
    assertEquals(listOf(leaChat), viewModel.listedPairs())
  }

  @Test
  fun aHideThatIsCancelled_givesTheConfirmationBack_insteadOfStayingStuck() {
    leaChatAtNoon()
    var cancel = true
    val cancelling =
        object : OneToOneChatRepository by oneToOne {
          override suspend fun hideChat(pairId: String, upTo: Instant): HideChatResult =
              if (cancel) throw CancellationException("fictional cancellation")
              else oneToOne.hideChat(pairId, upTo)
        }
    val viewModel = viewModel(oneToOneRepository = cancelling)
    runPending()

    viewModel.deleteForMe(leaChat)

    assertEquals(ChatDeleteForMe.Stage.CONFIRMING, viewModel.deleteForMeState.value?.stage)
    assertNull(oneToOne.hiddenUpToOf(leaChat))

    cancel = false
    viewModel.deleteForMe()
    runPending()

    assertNull(viewModel.deleteForMeState.value)
    assertEquals(NOON, oneToOne.hiddenUpToOf(leaChat))
    assertEquals(emptyList<String>(), viewModel.listedPairs())
  }

  // ---- Unread chats (#458) ----

  private fun ChatsViewModel.unreadRows(): List<String> =
      allRows()
          .filter {
            when (it) {
              is ChatRow -> it.unread
              is OneToOneChatRow -> it.unread
            }
          }
          .map {
            when (it) {
              is ChatRow -> "group/${it.groupId}"
              is OneToOneChatRow -> "pair/${it.pairId}"
            }
          }

  @Test
  fun aChatIsUnread_whileAnothersLatestMessageIsNewerThanTheMarker_orWithoutOne() {
    val party = groups.seedGroup("party", listOf(ME, "lea"))
    val climb = groups.seedGroup("climb", listOf(ME, "tom"))
    messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON)
    messages.seedMessage("climb", climb.id, "m2", "tom", "See you", NOON)
    messages.seedReadGroupChat("climb", climb.id, NOON)
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "Newest", NOON)
    oneToOne.seedReadChat(leaChat, NOON.minusSeconds(60))
    oneToOne.seedChat(tomChat)
    oneToOne.seedMessage(tomChat, "p2", "tom", "Read", NOON)
    oneToOne.seedReadChat(tomChat, NOON)

    val viewModel = viewModel()
    runPending()

    // The party chat has no marker; Léa's message is newer than its marker; the others are read.
    assertEquals(setOf("pair/$leaChat", "group/${party.id}"), viewModel.unreadRows().toSet())
  }

  @Test
  fun theStudentsOwnLatestMessage_orNoMessage_isNeverUnread() {
    val party = groups.seedGroup("party", listOf(ME, "lea"))
    groups.seedGroup("climb", listOf(ME, "tom"))
    messages.seedMessage("party", party.id, "m1", ME, "On my way", NOON)
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", ME, "Coffee?", NOON)

    val viewModel = viewModel()
    runPending()

    assertEquals(emptyList<String>(), viewModel.unreadRows())
  }

  @Test
  fun markingAChatRead_elsewhere_makesItsRowRead_live() {
    val party = groups.seedGroup("party", listOf(ME, "lea"))
    messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON)
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "Hi", NOON)
    val viewModel = viewModel()
    runPending()
    assertEquals(2, viewModel.unreadRows().size)

    // The chat screens write the markers (ChatReads).
    oneToOne.markChatRead(leaChat, NOON)
    messages.markGroupChatRead("party", party.id, NOON)
    runPending()

    assertEquals(emptyList<String>(), viewModel.unreadRows())
  }

  @Test
  fun markersThatCantBeRead_showTheRowsAsRead_andTheListStillShows() {
    val party = groups.seedGroup("party", listOf(ME, "lea"))
    messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON)
    oneToOne.seedChat(leaChat)
    oneToOne.seedMessage(leaChat, "p1", "lea", "Hi", NOON)
    oneToOne.readChatsReadFailure = FakeMessageRepository.ReadFailure.NETWORK
    messages.readGroupChatsReadFailure = FakeMessageRepository.ReadFailure.UNEXPECTED

    val viewModel = viewModel()
    runPending()

    assertEquals(2, viewModel.allRows().size)
    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(emptyList<String>(), viewModel.unreadRows())
  }

  @Test
  fun markersThatHaventAnsweredYet_dontHoldTheListBack_andShowNothingUnread() {
    val party = groups.seedGroup("party", listOf(ME, "lea"))
    messages.seedMessage("party", party.id, "m1", "lea", "Group news", NOON)
    val silent =
        object : MessageRepository by messages {
          override fun observeReadGroupChats() =
              flow<ReadChatsResult> {
                emit(ReadChatsResult.Loading)
                awaitCancellation()
              }
        }

    val viewModel = viewModel(messageRepository = silent)
    runPending()

    assertEquals(
        listOf("group/${party.id}"),
        viewModel.allRows().map { "group/${(it as ChatRow).groupId}" },
    )
    assertEquals(emptyList<String>(), viewModel.unreadRows())
  }

  // ---- Delete for me in group chats (#442) ----

  /** The party group, Léa's (its creator) and the student's, with her message at noon. */
  private fun partyAtNoon(): Group {
    val party = groups.seedGroup("party", listOf("lea", ME))
    messages.seedMessage("party", party.id, "m1", "lea", "See you there", NOON)
    return party
  }

  private fun ChatsViewModel.listedGroups() = rows().map { it.groupId }

  /** The repository whose group markers' listener is gated as [markersGatedBy]'s is. */
  private fun groupMarkersGatedBy(gate: () -> CompletableDeferred<Unit>?) =
      object : MessageRepository by messages {
        override fun observeHiddenGroupChats(): Flow<HiddenChatsResult> =
            gatedBy(gate) { messages.observeHiddenGroupChats() }
      }

  /** The repository whose running group markers' listeners fail once [failed]. */
  private fun groupMarkersFailingWhen(failed: MutableStateFlow<Boolean>) =
      object : MessageRepository by messages {
        override fun observeHiddenGroupChats(): Flow<HiddenChatsResult> =
            messages.observeHiddenGroupChats().failingWhen(failed)
      }

  @Test
  fun aGroupChatDeletedForMe_isLeftOut_untilANewerMessage_fromAnotherMemberOrTheStudent() {
    val party = partyAtNoon()
    groups.seedGroup("climb", listOf(ME))
    messages.seedHiddenGroupChat("party", party.id, NOON)
    val viewModel = viewModel()
    runPending()
    assertEquals(listOf("group-2"), viewModel.listedGroups())

    messages.seedMessage("party", party.id, "m2", "lea", "Are you coming?", NOON.plusSeconds(60))
    runPending()
    assertEquals(listOf(party.id, "group-2"), viewModel.listedGroups())

    // Deleted again on the student's other device, then back with their own message.
    messages.seedHiddenGroupChat("party", party.id, NOON.plusSeconds(60))
    runPending()
    assertEquals(listOf("group-2"), viewModel.listedGroups())
    messages.seedMessage("party", party.id, "m3", ME, "On my way", NOON.plusSeconds(120))
    runPending()
    assertEquals(listOf(party.id, "group-2"), viewModel.listedGroups())
  }

  @Test
  fun anUnsentLatestMessage_doesntBringAGroupChatBack() {
    val party = groups.seedGroup("party", listOf("lea", ME))
    messages.seedMessage("party", party.id, "m1", ME, "On my way", NOON)
    messages.seedHiddenGroupChat("party", party.id, NOON)
    val viewModel = viewModel()
    runPending()
    assertEquals(emptyList<String>(), viewModel.listedGroups())

    assertEquals(
        UnsendMessageResult.Unsent,
        runBlocking { messages.unsendMessage("party", party.id, "m1") },
    )
    runPending()

    // Unsending empties the text and keeps the message's time, so the chat stays off.
    assertEquals(UNSENT_MESSAGE_TEXT, messages.messagesOf("party", party.id).single().text)
    assertEquals(emptyList<String>(), viewModel.listedGroups())
  }

  @Test
  fun aGroupWithoutAMessage_isHiddenUpToItsCreation_andItsFirstMessageBringsItBack() {
    val climb = groups.seedGroup("climb", listOf(ME))
    messages.seedHiddenGroupChat("climb", climb.id, checkNotNull(climb.createdAt))
    val viewModel = viewModel()
    runPending()
    assertEquals(ChatsUiState.Chats(emptyList(), isOffline = false), viewModel.state.value)

    messages.seedMessage("climb", climb.id, "m1", ME, "Who's in?", NOON)
    runPending()

    assertEquals(listOf(climb.id), viewModel.listedGroups())
  }

  @Test
  fun leavingAndRejoining_listsTheGroupChatAgainAtOnce_withoutANewMessage() {
    groups.hiddenGroupChats = messages.hiddenGroupChats
    groups.readableEventIds += "party"
    val party = partyAtNoon()
    messages.seedHiddenGroupChat("party", party.id, NOON)
    val viewModel = viewModel()
    runPending()
    assertEquals(emptyList<String>(), viewModel.listedGroups())

    assertEquals(
        GroupWriteResult.Success(party.id),
        runBlocking { groups.leaveGroup("party", party.id) },
    )
    runPending()
    assertNull(messages.hiddenGroupChatUpToOf("party", party.id))
    assertEquals(
        GroupWriteResult.Success(party.id),
        runBlocking { groups.joinGroup("party", party.id) },
    )
    runPending()

    assertEquals(listOf(party.id), viewModel.listedGroups())
    assertEquals("See you there", viewModel.rows().single().latest?.text)
  }

  @Test
  fun offline_theCachedGroupMarkersStillLeaveADeletedGroupChatOut() {
    val party = partyAtNoon()
    groups.seedGroup("climb", listOf(ME))
    messages.seedHiddenGroupChat("party", party.id, NOON)
    groups.readFromCache = true
    messages.readFromCache = true
    network.online = false

    val viewModel = viewModel()
    runPending()

    assertTrue((viewModel.state.value as ChatsUiState.Chats).isOffline)
    assertEquals(listOf("group-2"), viewModel.listedGroups())
  }

  @Test
  fun theFirstList_waitsForTheGroupMarkers_soADeletedGroupChatNeverShows() {
    val party = partyAtNoon()
    groups.seedGroup("climb", listOf(ME))
    messages.seedHiddenGroupChat("party", party.id, NOON)
    leaChatAtNoon()
    val gate = CompletableDeferred<Unit>()
    val viewModel = viewModel(messageRepository = groupMarkersGatedBy { gate })
    runPending()
    assertEquals(ChatsUiState.Loading, viewModel.state.value)

    gate.complete(Unit)
    runPending()

    assertEquals(listOf("group-2"), viewModel.listedGroups())
    assertEquals(listOf(leaChat), viewModel.listedPairs())
  }

  @Test
  fun deleteGroupChatForMe_asksFirst_thenHidesItUpToItsLatestMessage_andItsRowLeaves() {
    val party = partyAtNoon()
    leaChatAtNoon()
    val viewModel = viewModel()
    runPending()

    viewModel.askDeleteGroupChatForMe("party", party.id)

    assertEquals(
        ChatDeleteForMe(
            DeleteForMeChat.Group("party", party.id),
            upTo = NOON,
            stage = ChatDeleteForMe.Stage.CONFIRMING,
        ),
        viewModel.deleteForMeState.value,
    )
    assertNull(messages.hiddenGroupChatUpToOf("party", party.id))

    viewModel.deleteForMe()
    runPending()

    assertEquals(NOON, messages.hiddenGroupChatUpToOf("party", party.id))
    assertNull(viewModel.deleteForMeState.value)
    assertEquals(emptyList<String>(), viewModel.listedGroups())
    assertEquals(listOf(leaChat), viewModel.listedPairs())
  }

  @Test
  fun anEmptyGroupsChat_isDeletedUpToTheGroupsCreation_andItsFirstMessageBringsItBack() {
    val climb = groups.seedGroup("climb", listOf(ME))
    val viewModel = viewModel()
    runPending()

    viewModel.askDeleteGroupChatForMe("climb", climb.id)
    assertEquals(climb.createdAt, viewModel.deleteForMeState.value?.upTo)
    viewModel.deleteForMe()
    runPending()

    assertEquals(climb.createdAt, messages.hiddenGroupChatUpToOf("climb", climb.id))
    assertEquals(ChatsUiState.Chats(emptyList(), isOffline = false), viewModel.state.value)

    messages.seedMessage("climb", climb.id, "m1", ME, "Who's in?", NOON)
    runPending()
    assertEquals(listOf(climb.id), viewModel.listedGroups())
  }

  @Test
  fun closingAGroupChatsConfirmation_keepsIt_andWritesNothing() {
    val party = partyAtNoon()
    val viewModel = viewModel()
    runPending()

    viewModel.askDeleteGroupChatForMe("party", party.id)
    viewModel.closeDeleteForMe()
    viewModel.deleteForMe()
    runPending()

    assertNull(viewModel.deleteForMeState.value)
    assertNull(messages.hiddenGroupChatUpToOf("party", party.id))
    assertEquals(listOf(party.id), viewModel.listedGroups())
  }

  @Test
  fun offline_keepsTheGroupRow_withItsNotice_andTryAgainDeletesIt() {
    val party = partyAtNoon()
    messages.online = false
    val viewModel = viewModel()
    runPending()

    viewModel.askDeleteGroupChatForMe("party", party.id)
    viewModel.deleteForMe()
    runPending()

    assertEquals(ChatDeleteForMe.Stage.OFFLINE, viewModel.deleteForMeState.value?.stage)
    assertEquals(listOf(party.id), viewModel.listedGroups())
    assertNull(messages.hiddenGroupChatUpToOf("party", party.id))

    messages.online = true
    viewModel.deleteForMe()
    runPending()

    assertNull(viewModel.deleteForMeState.value)
    assertEquals(NOON, messages.hiddenGroupChatUpToOf("party", party.id))
    assertEquals(emptyList<String>(), viewModel.listedGroups())
  }

  @Test
  fun aGroupHideFailure_keepsTheRow_andTryAgain_keepsTheTimeTheRowShowed() {
    val party = partyAtNoon()
    messages.hideFailure = HideChatResult.UnexpectedError
    val viewModel = viewModel()
    runPending()

    viewModel.askDeleteGroupChatForMe("party", party.id)
    viewModel.deleteForMe()
    runPending()
    assertEquals(ChatDeleteForMe.Stage.FAILED, viewModel.deleteForMeState.value?.stage)
    assertEquals(listOf(party.id), viewModel.listedGroups())

    // A message the student hasn't seen in the row yet when they confirmed stays listed.
    messages.seedMessage("party", party.id, "m2", "lea", "Wait!", NOON.plusSeconds(60))
    messages.hideFailure = null
    viewModel.deleteForMe()
    runPending()

    assertNull(viewModel.deleteForMeState.value)
    assertEquals(NOON, messages.hiddenGroupChatUpToOf("party", party.id))
    assertEquals("Wait!", viewModel.rows().single().latest?.text)
  }

  @Test
  fun aGroupChatThatIsntListed_orWhileADeletionRuns_cantBeAsked() {
    val party = partyAtNoon()
    val climb = groups.seedGroup("climb", listOf(ME))
    groups.seedGroup("party", listOf("tom")) // not the student's
    messages.seedHiddenGroupChat("climb", climb.id, NOON)
    leaChatAtNoon()
    val answer = CompletableDeferred<HideChatResult>()
    val slow =
        object : OneToOneChatRepository by oneToOne {
          override suspend fun hideChat(pairId: String, upTo: Instant): HideChatResult =
              answer.await()
        }
    val viewModel = viewModel(oneToOneRepository = slow)
    runPending()

    viewModel.askDeleteGroupChatForMe("climb", climb.id) // deleted for the student already
    viewModel.askDeleteGroupChatForMe("party", "group-3") // Tom's group
    viewModel.askDeleteGroupChatForMe("climb", party.id) // another event's group ID
    assertNull(viewModel.deleteForMeState.value)

    viewModel.deleteForMe(leaChat)
    viewModel.askDeleteGroupChatForMe("party", party.id)
    assertEquals(
        DeleteForMeChat.OneToOne(leaChat, firstName = "Léa", accountDeleted = false),
        viewModel.deleteForMeState.value?.chat,
    )
    answer.complete(HideChatResult.Hidden)
    runPending()
  }

  @Test
  fun aGroupWithNeitherAMessageNorAStoredCreationTime_cantBeAsked() {
    val climb = groups.seedGroup("climb", listOf(ME))
    val untimed =
        object : GroupRepository by groups {
          override fun observeMyGroups(): Flow<MyGroupsResult> =
              groups.observeMyGroups().map { result ->
                if (result is MyGroupsResult.Success)
                    result.copy(groups = result.groups.map { it.copy(createdAt = null) })
                else result
              }
        }
    val viewModel = viewModel(groupRepository = untimed)
    runPending()
    assertEquals(listOf(climb.id), viewModel.listedGroups())

    viewModel.askDeleteGroupChatForMe("climb", climb.id)

    assertNull(viewModel.deleteForMeState.value)
  }

  @Test
  fun groupMarkersThatCantBeRead_failTheGroupChats_neverUnfiltered_andRetryRestoresThem() {
    val party = partyAtNoon()
    groups.seedGroup("climb", listOf(ME))
    messages.seedHiddenGroupChat("party", party.id, NOON)
    leaChatAtNoon()
    messages.hiddenGroupChatsReadFailure = FakeMessageRepository.ReadFailure.NETWORK
    val viewModel = viewModel()
    runPending()

    assertTrue((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(emptyList<String>(), viewModel.listedGroups())
    assertEquals(listOf(leaChat), viewModel.listedPairs())

    messages.hiddenGroupChatsReadFailure = null
    viewModel.retry()
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf("group-2"), viewModel.listedGroups())
    assertEquals(listOf(leaChat), viewModel.listedPairs())
  }

  @Test
  fun groupMarkersThatDontAnswerInTime_failTheGroupChats_andRetryWaitsForThemAgain() {
    val party = partyAtNoon()
    leaChatAtNoon()
    var gate = CompletableDeferred<Unit>()
    val viewModel = viewModel(messageRepository = groupMarkersGatedBy { gate })
    runPending()
    assertEquals(ChatsUiState.Loading, viewModel.state.value)

    mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(
        ChatsViewModel.LOAD_TIMEOUT.inWholeMilliseconds + 1
    )
    assertTrue((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(emptyList<String>(), viewModel.listedGroups())
    assertEquals(listOf(leaChat), viewModel.listedPairs())

    gate = CompletableDeferred()
    viewModel.retry()
    runPending()
    // Not the last reading's failure again: the new list waits for the markers.
    assertEquals(ChatsUiState.Loading, viewModel.state.value)

    gate.complete(Unit)
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf(party.id), viewModel.listedGroups())
    assertEquals(listOf(leaChat), viewModel.listedPairs())
  }

  @Test
  fun groupMarkersFailingLater_takeTheGroupChatsOff_andRetryBringsThemBack() {
    val party = partyAtNoon()
    groups.seedGroup("climb", listOf(ME))
    messages.seedHiddenGroupChat("party", party.id, NOON)
    leaChatAtNoon()
    val failed = MutableStateFlow(false)
    val viewModel = viewModel(messageRepository = groupMarkersFailingWhen(failed))
    runPending()
    assertEquals(listOf("group-2"), viewModel.listedGroups())

    failed.value = true
    runPending()
    assertTrue((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(emptyList<String>(), viewModel.listedGroups())
    assertEquals(listOf(leaChat), viewModel.listedPairs())

    failed.value = false
    viewModel.retry()
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf("group-2"), viewModel.listedGroups())
  }

  @Test
  fun groupMarkersTheRulesDeny_withNoOneToOneChat_areTheErrorState_andRetryListsTheChats() {
    // Until #441's rules are deployed, the group markers' read is denied.
    partyAtNoon()
    messages.hiddenGroupChatsReadFailure = FakeMessageRepository.ReadFailure.UNEXPECTED
    val viewModel = viewModel()
    runPending()

    assertEquals(ChatsUiState.Error, viewModel.state.value)

    messages.hiddenGroupChatsReadFailure = null
    viewModel.retry()
    runPending()

    assertFalse((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(listOf("group-1"), viewModel.listedGroups())
  }

  @Test
  fun whileTheGroupChatsCantBeRead_noGroupChatCanBeAsked_butAOneToOneChatCan() {
    val party = partyAtNoon()
    leaChatAtNoon()
    val failed = MutableStateFlow(false)
    val viewModel = viewModel(messageRepository = groupMarkersFailingWhen(failed))
    runPending()
    assertEquals(listOf(party.id), viewModel.listedGroups())

    failed.value = true
    runPending()
    // The row the student saw is gone with the group chats: asking for it does nothing.
    viewModel.askDeleteGroupChatForMe("party", party.id)
    assertNull(viewModel.deleteForMeState.value)
    viewModel.askDeleteForMe(leaChat)
    assertEquals(
        DeleteForMeChat.OneToOne(leaChat, firstName = "Léa", accountDeleted = false),
        viewModel.deleteForMeState.value?.chat,
    )
    viewModel.closeDeleteForMe()

    failed.value = false
    viewModel.retry()
    runPending()
    viewModel.askDeleteGroupChatForMe("party", party.id)

    assertEquals(
        ChatDeleteForMe(
            DeleteForMeChat.Group("party", party.id),
            upTo = NOON,
            stage = ChatDeleteForMe.Stage.CONFIRMING,
        ),
        viewModel.deleteForMeState.value,
    )
  }

  @Test
  fun aGroupDeletionTriedAgainWhileTheGroupChatsFail_keepsItsTime_andRetryListsTheRestOnce() {
    val party = partyAtNoon()
    groups.seedGroup("climb", listOf(ME))
    leaChatAtNoon()
    val failed = MutableStateFlow(false)
    val viewModel = viewModel(messageRepository = groupMarkersFailingWhen(failed))
    runPending()
    viewModel.askDeleteGroupChatForMe("party", party.id)
    messages.online = false
    viewModel.deleteForMe()
    runPending()
    assertEquals(ChatDeleteForMe.Stage.OFFLINE, viewModel.deleteForMeState.value?.stage)

    // The group chats fail while the notice shows: the notice stays, the one-to-one chat too.
    failed.value = true
    runPending()
    assertTrue((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertEquals(ChatDeleteForMe.Stage.OFFLINE, viewModel.deleteForMeState.value?.stage)
    assertEquals(listOf(leaChat), viewModel.listedPairs())

    clock.now = NOON.plusSeconds(3600)
    messages.online = true
    viewModel.deleteForMe()
    runPending()
    assertNull(viewModel.deleteForMeState.value)
    assertEquals(NOON, messages.hiddenGroupChatUpToOf("party", party.id))

    failed.value = false
    viewModel.retry()
    runPending()

    val list = viewModel.state.value as ChatsUiState.Chats
    assertFalse(list.partlyFailed)
    assertEquals(listOf("group-2"), viewModel.listedGroups())
    assertEquals(listOf(leaChat), viewModel.listedPairs())
    assertEquals(2, list.rows.size)
  }

  @Test
  fun aGroupAndAOneToOneChat_replaceEachOthersConfirmationOrNotice_andOnlyTheLastIsDeleted() {
    val party = partyAtNoon()
    leaChatAtNoon()
    messages.hideFailure = HideChatResult.UnexpectedError
    val viewModel = viewModel()
    runPending()

    viewModel.askDeleteForMe(leaChat)
    viewModel.askDeleteGroupChatForMe("party", party.id)
    assertEquals(DeleteForMeChat.Group("party", party.id), viewModel.deleteForMeState.value?.chat)
    viewModel.deleteForMe()
    runPending()
    assertEquals(ChatDeleteForMe.Stage.FAILED, viewModel.deleteForMeState.value?.stage)

    viewModel.askDeleteForMe(leaChat)
    assertEquals(
        ChatDeleteForMe(
            DeleteForMeChat.OneToOne(leaChat, firstName = "Léa", accountDeleted = false),
            upTo = NOON,
            stage = ChatDeleteForMe.Stage.CONFIRMING,
        ),
        viewModel.deleteForMeState.value,
    )
    viewModel.deleteForMe()
    runPending()

    assertNull(viewModel.deleteForMeState.value)
    assertEquals(NOON, oneToOne.hiddenUpToOf(leaChat))
    assertNull(messages.hiddenGroupChatUpToOf("party", party.id))
    assertEquals(listOf(party.id), viewModel.listedGroups())
    assertEquals(emptyList<String>(), viewModel.listedPairs())
  }

  @Test
  fun whileAGroupChatIsBeingDeleted_aOneToOneChatCantBeAsked_andNothingRunsTwice() {
    val party = partyAtNoon()
    leaChatAtNoon()
    val answer = CompletableDeferred<Unit>()
    var calls = 0
    val slow =
        object : MessageRepository by messages {
          override suspend fun hideGroupChat(
              eventId: String,
              groupId: String,
              upTo: Instant,
          ): HideChatResult {
            calls++
            answer.await()
            return messages.hideGroupChat(eventId, groupId, upTo)
          }
        }
    val viewModel = viewModel(messageRepository = slow)
    runPending()
    viewModel.askDeleteGroupChatForMe("party", party.id)
    viewModel.deleteForMe()
    runPending()

    viewModel.askDeleteForMe(leaChat)
    viewModel.closeDeleteForMe()
    viewModel.deleteForMe()
    runPending()
    assertEquals(
        ChatDeleteForMe(
            DeleteForMeChat.Group("party", party.id),
            upTo = NOON,
            stage = ChatDeleteForMe.Stage.DELETING,
        ),
        viewModel.deleteForMeState.value,
    )

    answer.complete(Unit)
    runPending()

    assertEquals(1, calls)
    assertNull(viewModel.deleteForMeState.value)
    assertEquals(emptyList<String>(), viewModel.listedGroups())
    assertEquals(listOf(leaChat), viewModel.listedPairs())
    assertNull(oneToOne.hiddenUpToOf(leaChat))
  }

  @Test
  fun twoGroupsOfOneEvent_areDeletedForMeEachByItsOwnMarker() {
    val first = partyAtNoon()
    val second = groups.seedGroup("party", listOf("tom", ME))
    messages.seedMessage("party", second.id, "m2", "tom", "Hi", NOON.minusSeconds(60))
    // A marker of another group of the event, which the student isn't in.
    messages.seedHiddenGroupChat("party", "group-9", NOON.plusSeconds(60))
    val viewModel = viewModel()
    runPending()
    assertEquals(listOf(first.id, second.id), viewModel.listedGroups())

    viewModel.askDeleteGroupChatForMe("party", second.id)
    viewModel.deleteForMe()
    runPending()

    assertEquals(NOON.minusSeconds(60), messages.hiddenGroupChatUpToOf("party", second.id))
    assertNull(messages.hiddenGroupChatUpToOf("party", first.id))
    assertEquals(listOf(first.id), viewModel.listedGroups())
  }

  @Test
  fun theGroupMarkers_haveOneListener_whileGroupsAndMessagesChange() {
    var listeners = 0
    val counted =
        object : MessageRepository by messages {
          override fun observeHiddenGroupChats(): Flow<HiddenChatsResult> = flow {
            listeners++
            emitAll(messages.observeHiddenGroupChats())
          }
        }
    val party = partyAtNoon()
    val viewModel = viewModel(messageRepository = counted)
    runPending()

    groups.seedGroup("climb", listOf(ME))
    messages.seedMessage("party", party.id, "m2", ME, "On my way", NOON.plusSeconds(60))
    messages.seedHiddenGroupChat("party", party.id, NOON.plusSeconds(60))
    runPending()

    assertEquals(listOf("group-2"), viewModel.listedGroups())
    assertEquals(1, listeners)
  }

  // ---- Profile photos (#666) ----

  private val firstPhoto: Instant = Instant.parse("2029-12-01T10:00:00Z")
  private val secondPhoto: Instant = Instant.parse("2029-12-05T10:00:00Z")

  /** Gives [uid]'s public profile a photo, [jpeg], changed at [at]. */
  private fun withPhoto(uid: String, jpeg: ByteArray, at: Instant = firstPhoto) {
    profiles.profiles[uid] = profiles.profiles.getValue(uid).copy(photoUpdatedAt = at)
    photos.photos[uid] = jpeg
  }

  /** The chat with [uid], holding their message at noon; returns its pair ID. */
  private fun chatWith(uid: String): String {
    val pairId = checkNotNull(friendshipId(ME, uid))
    oneToOne.seedChat(pairId)
    oneToOne.seedMessage(pairId, "p-$uid", uid, "Hi", NOON)
    return pairId
  }

  /** The photo the one-to-one row [pairId] shows, as its JPEG, or null for the initials. */
  private fun ChatsViewModel.photoOf(pairId: String): ByteArray? =
      oneToOneRows().single { it.pairId == pairId }.photo?.jpeg

  @Test
  fun aFriendsPhoto_showsInTheirRow_fromTheProfileTheListAlreadyRead() {
    withPhoto("lea", byteArrayOf(1))
    // Tom has a photo too, but he is only in a group, whose row keeps its event's tile.
    withPhoto("tom", byteArrayOf(2))
    groups.seedGroup("party", listOf(ME, "lea", "tom"))
    chatWith("lea")

    val viewModel = viewModel()
    runPending()

    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))
    assertEquals(listOf("lea" to firstPhoto), photos.reads)
    assertEquals(listOf("lea", "tom"), profiles.requestedUids.flatten().sorted())
  }

  @Test
  fun twoFriendsPhotos_eachShowInTheirOwnRow() {
    withPhoto("lea", byteArrayOf(1))
    withPhoto("tom", byteArrayOf(2))
    val tomChat = chatWith("tom")
    chatWith("lea")

    val viewModel = viewModel()
    runPending()

    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))
    assertArrayEquals(byteArrayOf(2), viewModel.photoOf(tomChat))
  }

  @Test
  fun noPhoto_noProfile_orADeletedAccount_showTheInitials_andForgetTheCachedPhotoOnce() {
    val tomChat = chatWith("tom")
    val ghostChat = chatWith("ghost")
    oneToOne.seedChat(leaChat, uids = listOf(ME))
    oneToOne.seedMessage(leaChat, "p1", "", "Bye", NOON)
    val viewModel = viewModel()
    runPending()

    oneToOne.seedMessage(tomChat, "p2", ME, "Still there?", NOON.plusSeconds(60))
    runPending()

    assertEquals(
        listOf(null, null, null),
        listOf(tomChat, ghostChat, leaChat).map { viewModel.photoOf(it) },
    )
    assertEquals(emptyList<Pair<String, Instant>>(), photos.reads)
    assertEquals(listOf("ghost", "lea", "tom"), photos.forgotten.sorted())
  }

  @Test
  fun aProfileGoneOnRetry_forgetsTheCachedPhoto_andItsReturnShowsItAgain() {
    withPhoto("lea", byteArrayOf(1))
    val lea = profiles.profiles.getValue("lea")
    chatWith("lea")
    // The groups fail, so the list shows the error and Retry reads the profiles again.
    groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
    val viewModel = viewModel()
    runPending()
    assertEquals(listOf("lea" to firstPhoto), photos.reads)

    profiles.profiles.remove("lea")
    viewModel.retry()
    runPending()
    assertEquals(listOf("lea"), photos.forgotten)

    profiles.profiles["lea"] = lea
    groups.readFailure = null
    viewModel.retry()
    runPending()

    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))
    assertEquals(listOf("lea"), photos.forgotten)
  }

  @Test
  fun aProfileThatCantBeRead_forgetsNothing_andTheNextListShowsThePhoto() {
    withPhoto("lea", byteArrayOf(1))
    chatWith("lea")
    profiles.failure = FakePublicProfileRepository.Failure.Offline
    val viewModel = viewModel()
    runPending()
    assertNull(viewModel.photoOf(leaChat))

    profiles.failure = null
    oneToOne.seedMessage(leaChat, "p2", ME, "Still there?", NOON.plusSeconds(60))
    runPending()

    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))
    assertEquals(emptyList<String>(), photos.forgotten)
  }

  @Test
  fun aFailedPhotoRead_showsTheInitials_andIsReadAgainWhenTheChatsAnswerFromTheServer() {
    withPhoto("lea", byteArrayOf(1))
    chatWith("lea")
    val party = groups.seedGroup("party", listOf(ME))
    photos.readFailures["lea"] = ProfilePhotoResult.NetworkError
    val viewModel = viewModel()
    runPending()
    assertNull(viewModel.photoOf(leaChat))

    photos.readFailures.clear()
    // Offline, the chats from the cache and a group's new message don't read it again.
    oneToOne.readFromCache = true
    runPending()
    messages.seedMessage("party", party.id, "m1", ME, "Hello", NOON)
    runPending()
    assertNull(viewModel.photoOf(leaChat))
    assertEquals(1, photos.reads.size)

    oneToOne.readFromCache = false
    runPending()

    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))
    assertEquals(listOf("lea" to firstPhoto, "lea" to firstPhoto), photos.reads)
  }

  @Test
  fun aFailedPhotoRead_isReadAgainOnRetry_evenWithTheChatsFromTheCache() {
    withPhoto("lea", byteArrayOf(1))
    chatWith("lea")
    oneToOne.readFromCache = true
    groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
    photos.readFailures["lea"] = ProfilePhotoResult.UnexpectedError
    val viewModel = viewModel()
    runPending()
    assertTrue((viewModel.state.value as ChatsUiState.Chats).partlyFailed)
    assertNull(viewModel.photoOf(leaChat))

    groups.readFailure = null
    photos.readFailures.clear()
    viewModel.retry()
    runPending()

    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))
    assertEquals(2, photos.reads.size)
  }

  @Test
  fun aNewPhotoVersion_keepsThePreviousPhoto_untilItIsRead() {
    withPhoto("lea", byteArrayOf(1))
    chatWith("lea")
    groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
    val viewModel = viewModel()
    runPending()
    val previous = viewModel.oneToOneRows().single().photo

    // Retry reads Léa's profile again, which now names a new version.
    withPhoto("lea", byteArrayOf(2), at = secondPhoto)
    val download = CompletableDeferred<Unit>()
    photos.readGates["lea"] = download
    groups.readFailure = null
    viewModel.retry()
    runPending()
    assertSame(previous, viewModel.oneToOneRows().single().photo)

    download.complete(Unit)
    runPending()

    assertArrayEquals(byteArrayOf(2), viewModel.photoOf(leaChat))
    assertEquals(listOf("lea" to firstPhoto, "lea" to secondPhoto), photos.reads)
  }

  @Test
  fun aPhotoBeingRead_showsTheInitials_andAServerAnswerMeanwhileDoesntReadItTwice() {
    withPhoto("lea", byteArrayOf(1))
    chatWith("lea")
    val download = CompletableDeferred<Unit>()
    photos.readGates["lea"] = download
    val viewModel = viewModel()
    runPending()
    assertNull(viewModel.photoOf(leaChat))

    // Léa's next message, from the server, while her photo is still being read.
    oneToOne.seedMessage(leaChat, "p2", "lea", "Here?", NOON.plusSeconds(60))
    runPending()
    assertNull(viewModel.photoOf(leaChat))

    download.complete(Unit)
    runPending()

    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))
    assertEquals(listOf("lea" to firstPhoto), photos.reads)
  }

  @Test
  fun aFailedPhotoRead_isReadAgain_whenAOneToOneMessageArrivesFromTheServer() {
    withPhoto("lea", byteArrayOf(1))
    chatWith("lea")
    photos.readFailures["lea"] = ProfilePhotoResult.NetworkError
    val viewModel = viewModel()
    runPending()
    assertNull(viewModel.photoOf(leaChat))

    // Online all along: a new message, not a reconnection, answers from the server.
    photos.readFailures.clear()
    oneToOne.seedMessage(leaChat, "p2", "lea", "Here?", NOON.plusSeconds(60))
    runPending()

    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))
    assertEquals(listOf("lea" to firstPhoto, "lea" to firstPhoto), photos.reads)
  }

  @Test
  fun aPhotoArriving_changesOnlyItsRow_andKeepsTheRestOfTheList() {
    profiles.profiles["sam"] = PublicProfile("sam", "Sam Keller", "MA", "BA1")
    withPhoto("lea", byteArrayOf(1))
    withPhoto("sam", byteArrayOf(3))
    chatWith("lea")
    chatWith("tom")
    // Sam's chat is deleted for the student: not listed, so his photo isn't read.
    oneToOne.seedHiddenChat(chatWith("sam"), NOON)
    groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
    oneToOne.readFromCache = true
    network.online = false
    val download = CompletableDeferred<Unit>()
    photos.readGates["lea"] = download
    val viewModel = viewModel()
    runPending()
    viewModel.askDeleteForMe(leaChat)
    val before = viewModel.state.value as ChatsUiState.Chats
    val asked = viewModel.deleteForMeState.value
    val profileReads = profiles.requestedUids.toList()
    // Offline, partly failed, both chats unread (no marker) and Delete for me asked.
    assertTrue(before.isOffline && before.partlyFailed)
    assertEquals(listOf(true, true), viewModel.oneToOneRows().map { it.unread })
    assertEquals(ChatDeleteForMe.Stage.CONFIRMING, asked?.stage)

    download.complete(Unit)
    runPending()

    val photo = viewModel.oneToOneRows().single { it.pairId == leaChat }.photo
    assertArrayEquals(byteArrayOf(1), photo?.jpeg)
    assertEquals(
        before.copy(
            rows =
                before.rows.map {
                  if (it is OneToOneChatRow && it.pairId == leaChat) it.copy(photo = photo) else it
                }
        ),
        viewModel.state.value,
    )
    assertEquals(asked, viewModel.deleteForMeState.value)
    assertEquals(profileReads, profiles.requestedUids)
    assertEquals(listOf("lea" to firstPhoto), photos.reads)

    viewModel.deleteForMe()
    runPending()

    assertEquals(listOf(tomChat), viewModel.listedPairs())
    // Only Tom, who has no photo, is forgotten: not Léa, whose chat was deleted, nor hidden Sam.
    assertEquals(listOf("tom"), photos.forgotten)
  }

  @Test
  fun aChatDeletedForMe_dropsThePhotoWithoutForgettingIt_andItsReturnShowsItAgain() {
    withPhoto("lea", byteArrayOf(1))
    leaChatAtNoon()
    val viewModel = viewModel()
    runPending()
    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))

    viewModel.deleteForMe(leaChat)
    assertEquals(emptyList<String>(), viewModel.listedPairs())

    oneToOne.seedMessage(leaChat, "p2", "lea", "Are you coming?", NOON.plusSeconds(60))
    runPending()

    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))
    // Dropped while hidden, so its return reads it again (the device's cache first).
    assertEquals(listOf("lea" to firstPhoto, "lea" to firstPhoto), photos.reads)
    assertEquals(emptyList<String>(), photos.forgotten)
  }

  @Test
  fun oneToOneChatsFailingLater_dropThePhotoWithoutForgettingIt_andRetryShowsItAgain() {
    withPhoto("lea", byteArrayOf(1))
    leaChatAtNoon()
    groups.seedGroup("party", listOf(ME))
    val failed = MutableStateFlow(false)
    val viewModel = viewModel(oneToOneRepository = markersFailingWhen(failed))
    runPending()
    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))

    failed.value = true
    runPending()
    assertEquals(emptyList<String>(), viewModel.listedPairs())

    failed.value = false
    viewModel.retry()
    runPending()

    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))
    assertEquals(emptyList<String>(), photos.forgotten)
  }

  @Test
  fun aFriendsAccountDeleted_takesThePhotoOffTheirRow_andForgetsItOnce() {
    withPhoto("lea", byteArrayOf(1))
    chatWith("lea")
    val viewModel = viewModel()
    runPending()
    assertArrayEquals(byteArrayOf(1), viewModel.photoOf(leaChat))

    // The account deletion leaves the chat to the student alone: the row says "?", and the pair
    // ID still names Léa, so her cached photo is forgotten.
    oneToOne.seedChat(leaChat, uids = listOf(ME))
    runPending()

    assertEquals(ChatListFriend.Deleted, viewModel.oneToOneRows().single().friend)
    assertNull(viewModel.photoOf(leaChat))
    assertEquals(listOf("lea"), photos.forgotten)

    oneToOne.seedMessage(leaChat, "p2", ME, "Still there?", NOON.plusSeconds(60))
    runPending()

    assertEquals(listOf("lea"), photos.forgotten)
  }

  private companion object {
    const val ME = "me"

    /** 12:00 in Lausanne on the clock's day. */
    val NOON: Instant = Instant.parse("2030-01-02T11:00:00Z")
  }
}
