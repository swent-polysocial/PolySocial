// Contributors: Claude (Opus 5.5, Anthropic) wrote these tests of Find a group's ViewModel, #233,
// and the friends cases, #497.
// Contributors: Claude (Opus 5.5, Anthropic) (the "offline, groups not saved" cases, #668).
package com.polysocial.ui.group

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.friend.FakeFriendRepository
import com.polysocial.model.friend.FriendRepository
import com.polysocial.model.friend.FriendshipsResult
import com.polysocial.model.friend.friendshipId
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.group.GroupRepository
import com.polysocial.model.group.GroupWriteResult
import com.polysocial.model.group.GroupsResult
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.PublicProfile
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FindGroupViewModelTest {
  @get:Rule val main = MainDispatcherRule()

  private val events = FakeEventRepository()
  private val groups = FakeGroupRepository(currentUid = ME).apply { readableEventIds += EVENT }
  private val profiles = FakePublicProfileRepository()
  private val friends = FakeFriendRepository(currentUid = ME)
  private val network = FakeNetworkMonitor()

  private lateinit var vm: FindGroupViewModel

  /** The sample data of #227's frames, which matches #231's scores: 15, 7 and 1. */
  private fun seedFigmaGroups() {
    profiles.profiles +=
        listOf(
                profile(ME, "You", "IN", "BA3", "climbing", "hiking", "techno"),
                profile("julia", "Julia", "IN", "BA1", "climbing", "hiking"),
                profile("ana", "Ana", "IN", "MA1", "techno"),
                profile("noe", "Noé", "IN", "BA5", "cinema"),
                profile("lea", "Léa", "IN", "BA3", "climbing", "board games"),
                profile("tom", "Tom", "SC", "BA3", "cinema", "football"),
                profile("marc", "Marc", "GC", "BA3", "football"),
            )
            .associateBy { it.uid }
    // Oldest first: Marc's group, then Léa's, then Julia's, so the order shown comes from the
    // score.
    groups.seedGroup(EVENT, listOf("marc"))
    groups.seedGroup(EVENT, listOf("lea", "tom"))
    groups.seedGroup(EVENT, listOf("julia", "ana", "noe"))
  }

  private fun profile(
      uid: String,
      name: String,
      section: String,
      year: String,
      vararg interests: String,
  ) = PublicProfile(uid, name, section, year, interests.toSet())

  /**
   * Makes [other] the student's friend through the fake's own calls: [other] sends a request and
   * the student accepts it.
   */
  private suspend fun befriend(other: String) {
    friends.currentUid = other
    friends.sendRequest(ME)
    friends.currentUid = ME
    friends.accept(checkNotNull(friends.friendship(checkNotNull(friendshipId(ME, other)))))
  }

  /** Builds the ViewModel and collects its state, like the screen does. */
  private fun TestScope.open(
      groupRepository: GroupRepository = groups,
      friendRepository: FriendRepository = friends,
  ) {
    events.seed(validEvent(title = "Balélec warm-up").copy(id = EVENT))
    vm =
        FindGroupViewModel(
            SavedStateHandle(mapOf(EventDetailViewModel.EVENT_ID_ARG to EVENT)),
            events,
            groupRepository,
            profiles,
            friendRepository,
            FakeAuthRepository(AuthUser(ME, "fictional.student@epfl.ch", true)),
            network,
            Clock.fixed(Instant.parse("2026-10-01T10:00:00Z"), ZoneId.of("Europe/Zurich")),
        )
    backgroundScope.launch { vm.uiState.collect {} }
    advanceUntilIdle()
  }

  private val loaded
    get() = vm.uiState.value as FindGroupUiState.Loaded

  @Test
  fun theOpenGroups_areRankedBestMatchFirst_withWhyEachFits() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        open()

        val (julia, lea, marc) = loaded.suggestions
        assertEquals(listOf("group-3", "group-2", "group-1"), loaded.suggestions.map { it.groupId })
        assertEquals(
            Triple(3, "IN", null),
            Triple(julia.sharedInterests, julia.sameSection, julia.sameYear),
        )
        assertEquals(
            Triple(1, "IN", "BA3"),
            Triple(lea.sharedInterests, lea.sameSection, lea.sameYear),
        )
        assertEquals(
            Triple(0, null, "BA3"),
            Triple(marc.sharedInterests, marc.sameSection, marc.sameYear),
        )
        assertEquals(listOf("Léa", "Tom"), lea.members.map { it.profile?.displayName })
        assertEquals(4, lea.capacity)
        assertEquals("Balélec warm-up", loaded.event?.event?.title)
        assertEquals(false, loaded.isOffline)
      }

  @Test
  fun fullGroupsAndTheStudentsOwn_areLeftOut() =
      runTest(main.dispatcher) {
        groups.seedGroup(EVENT, listOf("a", "b", "c", "d"))
        groups.seedGroup(EVENT, listOf("e", ME))
        val open = groups.seedGroup(EVENT, listOf("f"))
        open()

        assertEquals(listOf(open.id), loaded.suggestions.map { it.groupId })
      }

  @Test
  fun noOpenGroup_isAnEmptyList() =
      runTest(main.dispatcher) {
        open()

        assertEquals(emptyList<GroupSuggestion>(), loaded.suggestions)
      }

  @Test
  fun profilesThatCantBeRead_leaveTheGroupsShown_withoutNames() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        profiles.failure = FakePublicProfileRepository.Failure.Offline
        open()

        assertEquals(listOf("group-1", "group-2", "group-3"), loaded.suggestions.map { it.groupId })
        assertTrue(loaded.suggestions.flatMap { it.members }.all { it.profile == null })
        assertEquals(0, loaded.suggestions.sumOf { it.sharedInterests })
      }

  @Test
  fun anEarlierMessageShown_doesntClearANewerOne() =
      runTest(main.dispatcher) {
        val group = groups.seedGroup(EVENT, listOf("lea"))
        open()
        groups.writeFailure = GroupWriteResult.NetworkError
        vm.join(group.id)
        advanceUntilIdle()
        groups.writeFailure = GroupWriteResult.UnexpectedError
        vm.join(group.id)
        advanceUntilIdle()

        // The first Snackbar, cancelled by the second message, reports it was shown.
        vm.onMessageShown(FindGroupMessage.OFFLINE)

        assertEquals(FindGroupMessage.UNEXPECTED, vm.message.value)
      }

  @Test
  fun profilesThatCouldntBeRead_areReadAgain_whenTheSameGroupsComeBack() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        val stored = groups.groupsOf(EVENT)
        val results = MutableStateFlow<GroupsResult>(GroupsResult.Success(stored, true))
        profiles.failure = FakePublicProfileRepository.Failure.Offline
        open(
            object : GroupRepository by groups {
              override fun observeGroups(eventId: String) = results
            }
        )
        assertTrue(loaded.suggestions.flatMap { it.members }.all { it.profile == null })

        // Back online: the same groups, now confirmed by the server.
        profiles.failure = null
        results.value = GroupsResult.Success(stored, false)
        advanceUntilIdle()

        assertEquals(2, profiles.requestedUids.size)
        assertEquals(listOf("group-3", "group-2", "group-1"), loaded.suggestions.map { it.groupId })
        assertEquals(
            listOf("Léa", "Tom"),
            loaded.suggestions[1].members.map { it.profile?.displayName },
        )
      }

  @Test
  fun theProfiles_areReadAgainOnlyWhenTheGroupsChange() =
      runTest(main.dispatcher) {
        val stored = groups.seedGroup(EVENT, listOf("lea"))
        val results = MutableStateFlow<GroupsResult>(GroupsResult.Success(listOf(stored), true))
        open(
            object : GroupRepository by groups {
              override fun observeGroups(eventId: String) = results
            }
        )
        assertEquals(1, profiles.requestedUids.size)

        // The same groups, now confirmed by the server.
        results.value = GroupsResult.Success(listOf(stored), false)
        advanceUntilIdle()
        assertEquals(1, profiles.requestedUids.size)

        results.value =
            GroupsResult.Success(listOf(stored.copy(memberUids = listOf("lea", "tom"))), false)
        advanceUntilIdle()
        assertEquals(2, profiles.requestedUids.size)
        assertEquals(listOf("lea", "tom"), loaded.suggestions.single().members.map { it.uid })
      }

  @Test
  fun aFailedRead_couldNotLoad_andRetryReadsAgain() =
      runTest(main.dispatcher) {
        groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
        groups.seedGroup(EVENT, listOf("lea"))
        open()
        assertEquals(FindGroupUiState.CouldNotLoad, vm.uiState.value)

        groups.readFailure = null
        vm.retry()
        advanceUntilIdle()

        assertEquals(listOf("group-1"), loaded.suggestions.map { it.groupId })
      }

  @Test
  fun joining_addsTheStudent_andReportsJoined() =
      runTest(main.dispatcher) {
        val group = groups.seedGroup(EVENT, listOf("lea"))
        open()

        vm.join(group.id)
        advanceUntilIdle()

        assertEquals(FindGroupDone.JOINED, vm.done.value)
        assertEquals(listOf("lea", ME), groups.groupsOf(EVENT).single().memberUids)
        assertNull(vm.message.value)
        assertNull(loaded.pending)
      }

  @Test
  fun startingAGroup_reportsStarted() =
      runTest(main.dispatcher) {
        open()

        vm.start()
        advanceUntilIdle()

        assertEquals(FindGroupDone.STARTED, vm.done.value)
        assertEquals(listOf(ME), groups.groupsOf(EVENT).single().memberUids)
      }

  @Test
  fun aGroupThatFilledUpMeanwhile_saysSo_andReportsNoSuccess() =
      runTest(main.dispatcher) {
        val group = groups.seedGroup(EVENT, listOf("a", "b", "c"))
        open()
        // Someone else takes the last place before the student's Join arrives.
        groups.currentUid = "d"
        groups.joinGroup(EVENT, group.id)
        groups.currentUid = ME

        vm.join(group.id)
        advanceUntilIdle()

        assertEquals(FindGroupMessage.GROUP_FULL, vm.message.value)
        assertNull(vm.done.value)
        assertEquals(emptyList<GroupSuggestion>(), loaded.suggestions)
      }

  @Test
  fun eachRefusal_hasItsMessage_andNeverReportsASuccess() =
      runTest(main.dispatcher) {
        val group = groups.seedGroup(EVENT, listOf("lea"))
        open()
        val cases =
            listOf(
                GroupWriteResult.AlreadyInGroup to FindGroupMessage.ALREADY_IN_GROUP,
                GroupWriteResult.NotFound to FindGroupMessage.GROUP_GONE,
                GroupWriteResult.NetworkError to FindGroupMessage.OFFLINE,
                GroupWriteResult.UnexpectedError to FindGroupMessage.UNEXPECTED,
            )
        for ((result, message) in cases) {
          groups.writeFailure = result
          vm.join(group.id)
          advanceUntilIdle()
          assertEquals(message, vm.message.value)
          vm.onMessageShown(message)
          assertNull(vm.message.value)
        }
        groups.writeFailure = GroupWriteResult.NotFound
        vm.start()
        advanceUntilIdle()

        assertEquals(FindGroupMessage.EVENT_GONE, vm.message.value)
        assertNull(vm.done.value)
        assertEquals(listOf("lea"), groups.groupsOf(EVENT).single().memberUids)
      }

  @Test
  fun aWriteThatThrows_isUnexpected() =
      runTest(main.dispatcher) {
        val group = groups.seedGroup(EVENT, listOf("lea"))
        open(
            object : GroupRepository by groups {
              override suspend fun joinGroup(eventId: String, groupId: String) =
                  throw IllegalStateException("test failure")
            }
        )

        vm.join(group.id)
        advanceUntilIdle()

        assertEquals(FindGroupMessage.UNEXPECTED, vm.message.value)
        assertNull(loaded.pending)
      }

  @Test
  fun offline_disablesJoinAndStart_withoutAnyWrite() =
      runTest(main.dispatcher) {
        val group = groups.seedGroup(EVENT, listOf("lea"))
        network.online = false
        open()
        assertTrue(loaded.isOffline)

        vm.join(group.id)
        vm.start()
        advanceUntilIdle()

        assertEquals(listOf("lea"), groups.groupsOf(EVENT).single().memberUids)
        assertNull(vm.done.value)
        assertNull(vm.message.value)
      }

  @Test
  fun aSecondTapWhileAWriteRuns_isIgnored() =
      runTest(main.dispatcher) {
        val group = groups.seedGroup(EVENT, listOf("lea"))
        var joins = 0
        val gate = CompletableDeferred<Unit>()
        open(
            object : GroupRepository by groups {
              override suspend fun joinGroup(eventId: String, groupId: String): GroupWriteResult {
                joins++
                gate.await()
                return groups.joinGroup(eventId, groupId)
              }
            }
        )

        vm.join(group.id)
        advanceUntilIdle()
        assertEquals(PendingGroupWrite.Join(group.id), loaded.pending)
        vm.join(group.id)
        vm.start()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, joins)
        assertEquals(FindGroupDone.JOINED, vm.done.value)
        assertEquals(1, groups.groupsOf(EVENT).size)
      }

  /** The order of the Figma groups without friends: Julia's (15), Léa's (7), Marc's (1). */
  private val withoutFriends = listOf("group-3", "group-2", "group-1")

  @Test
  fun aGroupWithAFriend_comesFirst_andSaysWhoTheFriendIs() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        befriend("tom")
        open()

        // Léa's group: 7 + 10 for Tom, ahead of Julia's 15.
        assertEquals(listOf("group-2", "group-3", "group-1"), loaded.suggestions.map { it.groupId })
        val (withTom, julias, marcs) = loaded.suggestions
        assertEquals(listOf("tom"), withTom.friends.map { it.uid })
        assertEquals("Tom", withTom.friends.single().profile?.displayName)
        assertEquals(emptyList<GroupMember>(), julias.friends)
        assertEquals(emptyList<GroupMember>(), marcs.friends)
        // The other reasons don't change.
        assertEquals(
            Triple(1, "IN", "BA3"),
            Triple(withTom.sharedInterests, withTom.sameSection, withTom.sameYear),
        )
      }

  @Test
  fun twoFriendsInAGroup_areBothGiven_inMemberOrder() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        befriend("tom")
        befriend("lea")
        open()

        assertEquals(listOf("lea", "tom"), loaded.suggestions.first().friends.map { it.uid })
      }

  @Test
  fun aPendingRequest_isNotAFriend() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        // Tom asked the student, and the student asked Marc: neither has accepted.
        friends.currentUid = "tom"
        friends.sendRequest(ME)
        friends.currentUid = ME
        friends.sendRequest("marc")
        open()

        assertEquals(withoutFriends, loaded.suggestions.map { it.groupId })
        assertTrue(loaded.suggestions.all { it.friends.isEmpty() })
      }

  @Test
  fun aFriendWhoseProfileCantBeRead_stillCounts_withoutAName() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        profiles.profiles.remove("tom")
        befriend("tom")
        open()

        // Léa's group: 6 for Léa + 10 for Tom, whose profile is missing, ahead of Julia's 15.
        assertEquals("group-2", loaded.suggestions.first().groupId)
        assertEquals(listOf(GroupMember("tom", null)), loaded.suggestions.first().friends)
      }

  @Test
  fun aNewOrRemovedFriend_ranksTheGroupsAgain_withoutReadingTheProfilesAgain() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        open()
        assertEquals(withoutFriends, loaded.suggestions.map { it.groupId })
        val reads = profiles.requestedUids.size

        befriend("tom")
        advanceUntilIdle()
        assertEquals(listOf("group-2", "group-3", "group-1"), loaded.suggestions.map { it.groupId })

        friends.remove(checkNotNull(friends.friendship(checkNotNull(friendshipId(ME, "tom")))))
        advanceUntilIdle()
        assertEquals(withoutFriends, loaded.suggestions.map { it.groupId })
        assertTrue(loaded.suggestions.all { it.friends.isEmpty() })
        assertEquals(reads, profiles.requestedUids.size)
      }

  @Test
  fun friendshipsThatCantBeRead_rankWithoutFriends_andCountOnceBackOnline() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        befriend("tom")
        friends.readFailure = true
        open()

        assertEquals(withoutFriends, loaded.suggestions.map { it.groupId })
        assertTrue(loaded.suggestions.all { it.friends.isEmpty() })
        assertEquals(false, loaded.isOffline)

        // The friendships can be read again once the device is back online.
        friends.readFailure = false
        network.online = false
        advanceUntilIdle()
        network.online = true
        advanceUntilIdle()

        assertEquals(listOf("group-2", "group-3", "group-1"), loaded.suggestions.map { it.groupId })
        assertEquals(listOf("tom"), loaded.suggestions.first().friends.map { it.uid })
      }

  @Test
  fun friendshipsThatStopBeingRead_rankWithoutFriends_untilBackOnline() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        befriend("tom")
        open()
        assertEquals("group-2", loaded.suggestions.first().groupId)

        friends.failListeners()
        advanceUntilIdle()
        assertEquals(withoutFriends, loaded.suggestions.map { it.groupId })

        network.online = false
        advanceUntilIdle()
        network.online = true
        advanceUntilIdle()
        assertEquals(listOf("group-2", "group-3", "group-1"), loaded.suggestions.map { it.groupId })
      }

  @Test
  fun retry_readsTheFriendshipsAgain_withTheGroups() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        befriend("tom")
        groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
        friends.readFailure = true
        open()
        assertEquals(FindGroupUiState.CouldNotLoad, vm.uiState.value)

        // Both can be read again, and the device never went offline: only Retry reads them.
        groups.readFailure = null
        friends.readFailure = false
        vm.retry()
        advanceUntilIdle()

        assertEquals(listOf("group-2", "group-3", "group-1"), loaded.suggestions.map { it.groupId })
        assertEquals(listOf("tom"), loaded.suggestions.first().friends.map { it.uid })
      }

  @Test
  fun friendshipsThatDontAnswer_neverHoldBackTheGroups() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        befriend("tom")
        open(
            friendRepository =
                object : FriendRepository by friends {
                  override fun observeFriendships() =
                      flow<FriendshipsResult> { awaitCancellation() }
                }
        )

        assertEquals(withoutFriends, loaded.suggestions.map { it.groupId })
      }

  @Test
  fun offline_theFriendsSavedOnThePhone_stillCount() =
      runTest(main.dispatcher) {
        seedFigmaGroups()
        befriend("tom")
        friends.readFromCache = true
        network.online = false
        open()

        assertTrue(loaded.isOffline)
        assertEquals("group-2", loaded.suggestions.first().groupId)
      }

  @Test
  fun offline_withNoGroupSaved_theGroupsAreNotSaved() =
      runTest(main.dispatcher) {
        groups.readFromCache = true
        network.online = false
        open()

        assertTrue(loaded.groupsNotSaved)
        assertTrue(loaded.isOffline)
        assertEquals(emptyList<GroupSuggestion>(), loaded.suggestions)
      }

  @Test
  fun offline_withGroupsSaved_showsThem_asToday() =
      runTest(main.dispatcher) {
        groups.seedGroup(EVENT, listOf("lea"))
        groups.readFromCache = true
        network.online = false
        open()

        assertFalse(loaded.groupsNotSaved)
        assertEquals(listOf("group-1"), loaded.suggestions.map { it.groupId })
      }

  @Test
  fun online_noGroupFromTheCache_isStillNoGroupYet() =
      runTest(main.dispatcher) {
        groups.readFromCache = true
        open()

        assertFalse(loaded.groupsNotSaved)
        assertEquals(emptyList<GroupSuggestion>(), loaded.suggestions)
      }

  @Test
  fun backOnline_theServersAnswer_replacesGroupsNotSaved() =
      runTest(main.dispatcher) {
        val answers = MutableStateFlow<GroupsResult>(GroupsResult.Success(emptyList(), true))
        network.online = false
        open(
            object : GroupRepository by groups {
              override fun observeGroups(eventId: String) = answers
            }
        )
        assertTrue(loaded.groupsNotSaved)

        network.online = true
        answers.value = GroupsResult.Success(emptyList(), fromCache = false)
        advanceUntilIdle()

        assertFalse(loaded.groupsNotSaved)
        assertFalse(loaded.isOffline)
      }

  @Test
  fun retry_whileStillOffline_staysNotSaved() =
      runTest(main.dispatcher) {
        groups.readFromCache = true
        network.online = false
        open()

        vm.retry()
        advanceUntilIdle()

        assertTrue(loaded.groupsNotSaved)
      }

  private companion object {
    const val EVENT = "party"
    const val ME = "me"
  }
}
