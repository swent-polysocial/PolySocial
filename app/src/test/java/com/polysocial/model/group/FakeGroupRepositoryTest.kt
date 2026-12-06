// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, #232, and more after review).
// Contributors: Claude (Fable 5.2, Anthropic) (tests of the student's groups across events, #363).
// Contributors: Claude (Opus 5.5, Anthropic) (a test of memberUidsOf, after review, #363).
// Contributors: Claude (Opus 5.5, Anthropic) (the leave deletes the read marker too, #458).
package com.polysocial.model.group

import com.polysocial.model.chat.FakeHiddenChatStore
import java.time.Instant
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fake follows the [GroupRepository] contracts the screens (#233) will be tested against. */
class FakeGroupRepositoryTest {
  private val repository =
      FakeGroupRepository(currentUid = "student").apply { readableEventIds += setOf(EVENT, OTHER) }

  /** The first result after [GroupsResult.Loading]. */
  private suspend fun groups(eventId: String = EVENT) =
      repository.observeGroups(eventId).drop(1).first()

  private suspend fun myGroup(eventId: String = EVENT) =
      repository.observeMyGroup(eventId).drop(1).first()

  private fun membersOf(groupId: String, eventId: String = EVENT) =
      repository.groupsOf(eventId).single { it.id == groupId }.memberUids

  @Test
  fun createGroup_makesTheStudentItsOnlyMemberWithFourPlaces() = runTest {
    val result = repository.createGroup(EVENT)

    val group = repository.groupsOf(EVENT).single()
    assertEquals(GroupWriteResult.Success(group.id), result)
    assertEquals(listOf("student"), group.memberUids)
    assertEquals("student", group.createdBy)
    assertEquals(GROUP_CAPACITY, group.capacity)
    assertEquals(EVENT, group.eventId)
    assertEquals(MyGroupResult.Success(group, fromCache = false), myGroup())
  }

  @Test
  fun createGroup_whileInAGroupOfTheEvent_isAlreadyInGroup() = runTest {
    repository.seedGroup(EVENT, listOf("other", "student"))

    assertEquals(GroupWriteResult.AlreadyInGroup, repository.createGroup(EVENT))

    assertEquals(1, repository.groupsOf(EVENT).size)
  }

  @Test
  fun aGroupOfAnotherEvent_doesNotCount() = runTest {
    repository.seedGroup(OTHER, listOf("student"))

    assertTrue(repository.createGroup(EVENT) is GroupWriteResult.Success)
    assertEquals(MyGroupResult.Success(repository.groupsOf(OTHER).single(), false), myGroup(OTHER))
  }

  @Test
  fun joinGroup_addsTheStudentLast() = runTest {
    val group = repository.seedGroup(EVENT, listOf("creator", "other"))

    assertEquals(GroupWriteResult.Success(group.id), repository.joinGroup(EVENT, group.id))

    assertEquals(listOf("creator", "other", "student"), membersOf(group.id))
  }

  @Test
  fun joinGroup_twice_changesNothing() = runTest {
    val group = repository.seedGroup(EVENT, listOf("creator"))
    repository.joinGroup(EVENT, group.id)

    assertEquals(GroupWriteResult.Success(group.id), repository.joinGroup(EVENT, group.id))

    assertEquals(listOf("creator", "student"), membersOf(group.id))
  }

  @Test
  fun joinGroup_aFullGroup_isFullAndChangesNothing() = runTest {
    val group = repository.seedGroup(EVENT, listOf("a", "b", "c", "d"))
    assertTrue(group.isFull)

    assertEquals(GroupWriteResult.Full, repository.joinGroup(EVENT, group.id))

    assertEquals(listOf("a", "b", "c", "d"), membersOf(group.id))
  }

  @Test
  fun joinGroup_theLastPlace_fillsTheGroup() = runTest {
    val group = repository.seedGroup(EVENT, listOf("a", "b", "c"))

    repository.joinGroup(EVENT, group.id)
    repository.currentUid = "late"

    assertEquals(GroupWriteResult.Full, repository.joinGroup(EVENT, group.id))
    assertTrue(repository.groupsOf(EVENT).single().isFull)
  }

  @Test
  fun joinGroup_whileInAnotherGroupOfTheEvent_isAlreadyInGroup() = runTest {
    repository.seedGroup(EVENT, listOf("student"))
    val other = repository.seedGroup(EVENT, listOf("other"))

    assertEquals(GroupWriteResult.AlreadyInGroup, repository.joinGroup(EVENT, other.id))

    assertEquals(listOf("other"), membersOf(other.id))
  }

  @Test
  fun joinGroup_aMissingGroupOrAnUnreadableEvent_isNotFound() = runTest {
    repository.seedGroup("private", listOf("other"))

    assertEquals(GroupWriteResult.NotFound, repository.joinGroup(EVENT, "missing"))
    assertEquals(GroupWriteResult.NotFound, repository.joinGroup("private", "group-1"))
    assertEquals(GroupWriteResult.NotFound, repository.createGroup("private"))
    assertEquals(listOf("other"), membersOf("group-1", "private"))
  }

  @Test
  fun leaveGroup_removesOnlyTheStudent() = runTest {
    val group = repository.seedGroup(EVENT, listOf("creator", "student", "other"))

    assertEquals(GroupWriteResult.Success(group.id), repository.leaveGroup(EVENT, group.id))

    assertEquals(listOf("creator", "other"), membersOf(group.id))
    assertEquals(MyGroupResult.Success(null, false), myGroup())
  }

  @Test
  fun leaveGroup_theLastMember_deletesTheGroup_andLeavingAgainIsNotFound() = runTest {
    val group = repository.seedGroup(EVENT, listOf("student"))

    assertEquals(GroupWriteResult.Success(group.id), repository.leaveGroup(EVENT, group.id))

    assertEquals(emptyList<Group>(), repository.groupsOf(EVENT))
    assertEquals(GroupWriteResult.NotFound, repository.leaveGroup(EVENT, group.id))
  }

  @Test
  fun leaveGroup_aGroupTheStudentIsNotIn_changesNothing() = runTest {
    val group = repository.seedGroup(EVENT, listOf("other"))

    assertEquals(GroupWriteResult.Success(group.id), repository.leaveGroup(EVENT, group.id))

    assertEquals(listOf("other"), membersOf(group.id))
  }

  @Test
  fun leaveGroup_ofAnEventNoLongerReadable_stillLetsAMemberLeave() = runTest {
    // Like a student removed from a private event: the rules still let them read their own group.
    val group = repository.seedGroup(EVENT, listOf("student", "other"))
    repository.readableEventIds -= EVENT

    assertEquals(GroupWriteResult.Success(group.id), repository.leaveGroup(EVENT, group.id))
    assertEquals(listOf("other"), membersOf(group.id))
  }

  @Test
  fun leaveGroup_aGroupTheStudentIsNotIn_ofAnUnreadableEvent_isNotFound() = runTest {
    val group = repository.seedGroup(EVENT, listOf("other"))
    repository.readableEventIds -= EVENT

    assertEquals(GroupWriteResult.NotFound, repository.leaveGroup(EVENT, group.id))
    assertEquals(listOf("other"), membersOf(group.id))
  }

  @Test
  fun leaveGroup_deletesTheLeaversGroupChatMarker_alsoAsTheLastMember() = runTest {
    val markers = FakeHiddenChatStore().also { repository.hiddenGroupChats = it }
    val group = repository.seedGroup(EVENT, listOf("student", "other"))
    val alone = repository.seedGroup(OTHER, listOf("student"))
    val chat = "$EVENT~${group.id}"
    markers.store("student", chat, HIDDEN_UP_TO)
    markers.store("other", chat, HIDDEN_UP_TO)
    markers.store("student", "$OTHER~${alone.id}", HIDDEN_UP_TO)
    markers.store("student", "$EVENT~another-group", HIDDEN_UP_TO)

    assertEquals(GroupWriteResult.Success(group.id), repository.leaveGroup(EVENT, group.id))
    assertEquals(GroupWriteResult.Success(alone.id), repository.leaveGroup(OTHER, alone.id))

    assertNull(markers.hiddenUpToOf("student", chat))
    assertNull(markers.hiddenUpToOf("student", "$OTHER~${alone.id}"))
    // Only the leaver's marker on the group left: the others' and their other markers stay.
    assertEquals(HIDDEN_UP_TO, markers.hiddenUpToOf("other", chat))
    assertEquals(HIDDEN_UP_TO, markers.hiddenUpToOf("student", "$EVENT~another-group"))
  }

  @Test
  fun leaveGroup_deletesTheLeaversReadMarker_withTheHiddenOne() = runTest {
    val hidden = FakeHiddenChatStore().also { repository.hiddenGroupChats = it }
    val read = FakeHiddenChatStore().also { repository.readGroupChats = it }
    val group = repository.seedGroup(EVENT, listOf("student", "other"))
    val chat = "$EVENT~${group.id}"
    for (uid in listOf("student", "other")) {
      hidden.store(uid, chat, HIDDEN_UP_TO)
      read.store(uid, chat, HIDDEN_UP_TO)
    }
    read.store("student", "$EVENT~another-group", HIDDEN_UP_TO)

    assertEquals(GroupWriteResult.Success(group.id), repository.leaveGroup(EVENT, group.id))

    assertNull(hidden.hiddenUpToOf("student", chat))
    assertNull(read.hiddenUpToOf("student", chat))
    // The other member's and the leaver's other read markers stay.
    assertEquals(HIDDEN_UP_TO, read.hiddenUpToOf("other", chat))
    assertEquals(HIDDEN_UP_TO, read.hiddenUpToOf("student", "$EVENT~another-group"))
  }

  @Test
  fun aLeaveThatWritesNothing_keepsTheGroupChatMarker() = runTest {
    val markers = FakeHiddenChatStore().also { repository.hiddenGroupChats = it }
    val notMine = repository.seedGroup(EVENT, listOf("other"))
    val mine = repository.seedGroup(OTHER, listOf("student", "other"))
    markers.store("student", "$EVENT~${notMine.id}", HIDDEN_UP_TO)
    markers.store("student", "$OTHER~${mine.id}", HIDDEN_UP_TO)

    // Not in the group: a success without a write.
    assertEquals(GroupWriteResult.Success(notMine.id), repository.leaveGroup(EVENT, notMine.id))
    repository.online = false
    assertEquals(GroupWriteResult.NetworkError, repository.leaveGroup(OTHER, mine.id))
    repository.online = true
    repository.writeFailure = GroupWriteResult.UnexpectedError
    assertEquals(GroupWriteResult.UnexpectedError, repository.leaveGroup(OTHER, mine.id))

    assertEquals(HIDDEN_UP_TO, markers.hiddenUpToOf("student", "$EVENT~${notMine.id}"))
    assertEquals(HIDDEN_UP_TO, markers.hiddenUpToOf("student", "$OTHER~${mine.id}"))
  }

  @Test
  fun leaveGroup_withIdsThatGiveNoMarkerId_skipsTheMarkerDelete_andLeaves() = runTest {
    val markers = FakeHiddenChatStore().also { repository.hiddenGroupChats = it }
    // With its group's ID, the marker ID would be over Firestore's 1,500 bytes.
    val longEvent = "e".repeat(1499)
    val group = repository.seedGroup(longEvent, listOf("student", "other"))
    markers.store("student", "$longEvent~${group.id}", HIDDEN_UP_TO)

    assertEquals(GroupWriteResult.Success(group.id), repository.leaveGroup(longEvent, group.id))

    assertEquals(listOf("other"), membersOf(group.id, longEvent))
    assertEquals(HIDDEN_UP_TO, markers.hiddenUpToOf("student", "$longEvent~${group.id}"))
  }

  @Test
  fun afterLeaving_theStudentCanJoinAnotherGroup() = runTest {
    val first = repository.seedGroup(EVENT, listOf("student", "other"))
    val second = repository.seedGroup(EVENT, listOf("someone"))
    repository.leaveGroup(EVENT, first.id)

    assertEquals(GroupWriteResult.Success(second.id), repository.joinGroup(EVENT, second.id))
  }

  @Test
  fun offline_everyWriteIsANetworkErrorAndChangesNothing() = runTest {
    val group = repository.seedGroup(EVENT, listOf("student", "other"))
    val open = repository.seedGroup(OTHER, listOf("other"))
    repository.online = false

    assertEquals(GroupWriteResult.NetworkError, repository.createGroup(OTHER))
    assertEquals(GroupWriteResult.NetworkError, repository.joinGroup(OTHER, open.id))
    assertEquals(GroupWriteResult.NetworkError, repository.leaveGroup(EVENT, group.id))

    assertEquals(listOf("student", "other"), membersOf(group.id))
    assertEquals(listOf("other"), membersOf(open.id, OTHER))
  }

  @Test
  fun aWriteFailure_isReturnedWithoutChangingAnything() = runTest {
    val group = repository.seedGroup(EVENT, listOf("other"))
    repository.writeFailure = GroupWriteResult.UnexpectedError

    assertEquals(GroupWriteResult.UnexpectedError, repository.joinGroup(EVENT, group.id))

    assertEquals(listOf("other"), membersOf(group.id))
  }

  @Test
  fun idsThatCannotBeDocumentIds_areCheckedFirst_thenTheUser() = runTest {
    repository.currentUid = null

    assertEquals(GroupWriteResult.NotFound, repository.createGroup(" "))
    assertEquals(GroupWriteResult.NotFound, repository.joinGroup(EVENT, "a/b"))
    assertEquals(GroupWriteResult.NotFound, repository.leaveGroup("", "group-1"))
    assertEquals(GroupWriteResult.UnexpectedError, repository.createGroup(EVENT))
    assertEquals(
        listOf(MyGroupResult.Loading, MyGroupResult.UnexpectedError),
        repository.observeMyGroup(EVENT).toList(),
    )
  }

  @Test
  fun observeGroups_emitsLoadingThenEveryGroupOldestFirst_fullOnesIncluded() = runTest {
    val full = repository.seedGroup(EVENT, listOf("a", "b", "c", "d"))
    val open = repository.seedGroup(EVENT, listOf("e"))
    repository.seedGroup(OTHER, listOf("f"))
    repository.readFromCache = true

    assertEquals(GroupsResult.Loading, repository.observeGroups(EVENT).first())
    assertEquals(GroupsResult.Success(listOf(full, open), fromCache = true), groups())
    assertFalse(open.isFull)
  }

  @Test
  fun observing_anUnreadableEvent_isAnUnexpectedError() = runTest {
    assertEquals(
        listOf(GroupsResult.Loading, GroupsResult.UnexpectedError),
        repository.observeGroups("private").toList(),
    )
  }

  @Test
  fun observeGroups_withNobodySignedIn_isAnUnexpectedError() = runTest {
    repository.seedGroup(EVENT, listOf("other"))
    repository.currentUid = null

    assertEquals(
        listOf(GroupsResult.Loading, GroupsResult.UnexpectedError),
        repository.observeGroups(EVENT).toList(),
    )
  }

  @Test
  fun observeGroups_checksTheEventWhenCollectionStarts() = runTest {
    val group = repository.seedGroup("private", listOf("other"))
    val privateGroups = repository.observeGroups("private")

    repository.readableEventIds += "private"

    assertEquals(GroupsResult.Success(listOf(group), false), privateGroups.drop(1).first())
  }

  @Test
  fun observeMyGroup_ofAnEventNoLongerReadable_stillShowsTheGroup() = runTest {
    // Like a student removed from a private event: the rules still let them list their own group.
    val group = repository.seedGroup(EVENT, listOf("student", "other"))
    repository.readableEventIds -= EVENT

    assertEquals(MyGroupResult.Success(group, fromCache = false), myGroup())
    assertEquals(GroupsResult.UnexpectedError, groups())
  }

  @Test
  fun observeMyGroup_readsTheStudentWhenCollectionStarts() = runTest {
    val group = repository.seedGroup(EVENT, listOf("later"))
    val mine = repository.observeMyGroup(EVENT)

    repository.currentUid = "later"
    assertEquals(MyGroupResult.Success(group, fromCache = false), mine.drop(1).first())
    repository.currentUid = null
    assertEquals(listOf(MyGroupResult.Loading, MyGroupResult.UnexpectedError), mine.toList())
  }

  @Test
  fun readFailures_endBothFlowsWithTheirOwnError() = runTest {
    repository.readFailure = FakeGroupRepository.ReadFailure.NETWORK
    assertEquals(GroupsResult.NetworkError, groups())
    assertEquals(MyGroupResult.NetworkError, myGroup())

    repository.readFailure = FakeGroupRepository.ReadFailure.UNEXPECTED
    assertEquals(GroupsResult.UnexpectedError, groups())
    assertEquals(MyGroupResult.UnexpectedError, myGroup())
  }

  @Test
  fun observeMyGroups_listsOnlyTheStudentsGroupsOfEveryEvent_oldestFirst() = runTest {
    // Like a private event the student was removed from: its group is still theirs to list.
    val unreadable = repository.seedGroup("private", listOf("other", "student"))
    repository.seedGroup(EVENT, listOf("other"))
    val second = repository.seedGroup(OTHER, listOf("student"))
    val third = repository.seedGroup(EVENT, listOf("student", "other"))
    repository.readFromCache = true

    assertEquals(
        listOf(
            MyGroupsResult.Loading,
            MyGroupsResult.Success(listOf(unreadable, second, third), fromCache = true),
        ),
        repository.observeMyGroups().take(2).toList(),
    )
  }

  @Test
  fun observeMyGroups_emitsWhenTheStudentsGroupsChange_notWhenOthersDo() = runTest {
    val results = mutableListOf<MyGroupsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.observeMyGroups().collect { results += it }
        }

    val theirs = repository.seedGroup(OTHER, listOf("other"))
    repository.createGroup(EVENT)
    repository.joinGroup(OTHER, theirs.id)
    repository.leaveGroup(EVENT, repository.groupsOf(EVENT).single().id)
    collecting.cancel()

    assertEquals(
        listOf(emptyList(), listOf(EVENT), listOf(OTHER, EVENT), listOf(OTHER)),
        results.drop(1).map { result ->
          (result as MyGroupsResult.Success).groups.map { it.eventId }
        },
    )
    assertEquals(
        listOf("other", "student"),
        (results.last() as MyGroupsResult.Success).groups.single().memberUids,
    )
  }

  @Test
  fun observeMyGroups_readsTheStudentAndTheFailureWhenCollectionStarts() = runTest {
    val group = repository.seedGroup(EVENT, listOf("later"))
    val mine = repository.observeMyGroups()

    repository.currentUid = "later"
    assertEquals(MyGroupsResult.Success(listOf(group), fromCache = false), mine.drop(1).first())
    repository.currentUid = null
    assertEquals(listOf(MyGroupsResult.Loading, MyGroupsResult.UnexpectedError), mine.toList())
    repository.currentUid = "later"
    repository.readFailure = FakeGroupRepository.ReadFailure.NETWORK
    assertEquals(listOf(MyGroupsResult.Loading, MyGroupsResult.NetworkError), mine.toList())
    repository.readFailure = FakeGroupRepository.ReadFailure.UNEXPECTED
    assertEquals(listOf(MyGroupsResult.Loading, MyGroupsResult.UnexpectedError), mine.toList())
  }

  @Test
  fun observeMyGroup_withoutAGroup_isNull() = runTest {
    repository.seedGroup(EVENT, listOf("other"))

    assertNull((myGroup() as MyGroupResult.Success).group)
  }

  @Test
  fun memberUidsOf_followsTheStoredGroup_andIsNullWithoutOne() = runTest {
    val group = repository.seedGroup(EVENT, listOf("other"))
    assertEquals(listOf("other"), repository.memberUidsOf(EVENT, group.id))

    repository.joinGroup(EVENT, group.id)
    assertEquals(listOf("other", "student"), repository.memberUidsOf(EVENT, group.id))
    assertNull(repository.memberUidsOf(OTHER, group.id))
    assertNull(repository.memberUidsOf(EVENT, "missing"))
  }

  @Test
  fun seedGroup_withoutMembers_isRejected() {
    assertThrows(IllegalArgumentException::class.java) { repository.seedGroup(EVENT, emptyList()) }

    assertEquals(emptyList<Group>(), repository.groupsOf(EVENT))
  }

  private companion object {
    const val EVENT = "event-1"
    const val OTHER = "event-2"
    val HIDDEN_UP_TO: Instant = Instant.parse("2030-02-01T10:00:00Z")
  }
}
