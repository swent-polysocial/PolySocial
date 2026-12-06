// Contributors: Claude (Opus 5.5, Anthropic) (wrote this fake for tests, #232; aligned it with
// FirestoreGroupRepository and the rules after review).
// Contributors: Claude (Fable 5.2, Anthropic) (the student's groups across events, #363).
// Contributors: Claude (Opus 5.5, Anthropic) (the members a chat fake reads, after review, #363).
// Contributors: Claude (Opus 5.5, Anthropic) (the leave deletes the read marker too, #458).
package com.polysocial.model.group

import com.polysocial.model.chat.FakeHiddenChatStore
import com.polysocial.model.chat.hiddenGroupChatId
import com.polysocial.model.event.isReadableEventId
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * In-memory [GroupRepository] for tests. It follows the [GroupRepository] contracts and checks in
 * the same order as `FirestoreGroupRepository`: IDs that can't be document IDs, then the signed-in
 * user, then [online], then [writeFailure], then the stored groups.
 *
 * Only the events in [readableEventIds] can be read: for any other event, like a missing or private
 * one, [observeGroups] ends with [GroupsResult.UnexpectedError] and the writes return
 * [GroupWriteResult.NotFound]. A member's own group doesn't need the event: [observeMyGroup] shows
 * the group whose members include the student, and [leaveGroup] lets them leave it, as the rules
 * let a member list and read their own group even once they can no longer read the event. That is
 * also how the fake finds a student's group, so it needs no separate marker. [observeMyGroups]
 * lists those groups across every event the same way, oldest first, and emits only when they
 * change. New groups get the IDs `group-1`, `group-2`… and deterministic creation times, in the
 * order they are created.
 *
 * The observe flows read [currentUid], [readFailure] and, for [observeGroups], [readableEventIds]
 * when their collection starts, as the real listeners read the user and are checked by the rules.
 * With nobody signed in, they end with their `UnexpectedError`, like the real ones. They keep
 * emitting for the user read then: changing [currentUid] later changes only the writes and the next
 * collections, so a ViewModel test can't simulate an account change with a running one.
 *
 * A `FakeMessageRepository` doesn't know these groups' members unless its `membersOf` reads them
 * from [memberUidsOf], and its group chat markers aren't deleted by [leaveGroup] unless
 * [hiddenGroupChats] and [readGroupChats] are wired to its own.
 *
 * @property currentUid the signed-in student, or null when nobody is signed in.
 */
class FakeGroupRepository(var currentUid: String? = "test-student") : GroupRepository {
  /** The events a student may read, and so observe the groups of and start or join one. */
  val readableEventIds = mutableSetOf<String>()

  /** False simulates an offline device: every write returns [GroupWriteResult.NetworkError]. */
  var online = true

  /** When set, every write returns this result instead of writing, like a failed transaction. */
  var writeFailure: GroupWriteResult? = null

  /**
   * When set, the observe flows emit Loading, then this failure and end, like a failed listener.
   */
  var readFailure: ReadFailure? = null

  /** The `fromCache` flag the observe flows report, to simulate reading from the offline cache. */
  var readFromCache = false

  /** The two ways a listener can fail, mapped to each flow's own result. */
  enum class ReadFailure {
    NETWORK,
    UNEXPECTED,
  }

  /**
   * The group chat markers [leaveGroup] deletes the leaver's from, as the real leave does (#441):
   * wire it to a `FakeMessageRepository`'s, `groups.hiddenGroupChats = messages.hiddenGroupChats`.
   * Null (the default) deletes none.
   */
  var hiddenGroupChats: FakeHiddenChatStore? = null

  /**
   * The group chat read markers [leaveGroup] deletes the leaver's from, as the real leave does
   * (#458): wire it to a `FakeMessageRepository`'s, `groups.readGroupChats =
   * messages.readGroupChats`. Null (the default) deletes none.
   */
  var readGroupChats: FakeHiddenChatStore? = null

  /** The stored groups, by event ID, oldest first. */
  private val groups = MutableStateFlow<Map<String, List<Group>>>(emptyMap())

  private var created = 0

  /**
   * Stores a group directly, like one other students formed, and returns it. Its first member is
   * its creator, so [memberUids] can't be empty: a stored group always has a member.
   */
  fun seedGroup(
      eventId: String,
      memberUids: List<String>,
      capacity: Int = GROUP_CAPACITY,
  ): Group {
    require(memberUids.isNotEmpty()) { "A group has at least one member" }
    val group = newGroup(eventId, memberUids, capacity)
    store(eventId, groupsOf(eventId) + group)
    return group
  }

  /** The stored groups of [eventId], oldest first. */
  fun groupsOf(eventId: String): List<Group> = groups.value[eventId].orEmpty()

  /**
   * The members of the stored group [groupId] of [eventId], or null when there is no such group.
   */
  fun memberUidsOf(eventId: String, groupId: String): List<String>? =
      groupsOf(eventId).firstOrNull { it.id == groupId }?.memberUids

  override fun observeGroups(eventId: String): Flow<GroupsResult> = flow {
    emit(GroupsResult.Loading)
    val failure = readFailure
    when {
      failure != null ->
          emit(
              if (failure == ReadFailure.NETWORK) GroupsResult.NetworkError
              else GroupsResult.UnexpectedError
          )
      currentUid == null || eventId !in readableEventIds -> emit(GroupsResult.UnexpectedError)
      else -> emitAll(groups.map { GroupsResult.Success(it[eventId].orEmpty(), readFromCache) })
    }
  }

  override fun observeMyGroup(eventId: String): Flow<MyGroupResult> = flow {
    emit(MyGroupResult.Loading)
    val failure = readFailure
    val uid = currentUid
    when {
      failure != null ->
          emit(
              if (failure == ReadFailure.NETWORK) MyGroupResult.NetworkError
              else MyGroupResult.UnexpectedError
          )
      uid == null || !isReadableEventId(eventId) -> emit(MyGroupResult.UnexpectedError)
      else ->
          emitAll(
              groups.map { stored ->
                MyGroupResult.Success(
                    stored[eventId].orEmpty().firstOrNull { uid in it.memberUids },
                    readFromCache,
                )
              }
          )
    }
  }

  override fun observeMyGroups(): Flow<MyGroupsResult> = flow {
    emit(MyGroupsResult.Loading)
    val failure = readFailure
    val uid = currentUid
    when {
      failure != null ->
          emit(
              if (failure == ReadFailure.NETWORK) MyGroupsResult.NetworkError
              else MyGroupsResult.UnexpectedError
          )
      uid == null -> emit(MyGroupsResult.UnexpectedError)
      else ->
          emitAll(
              groups
                  .map { stored ->
                    MyGroupsResult.Success(
                        stored.values
                            .flatten()
                            .filter { uid in it.memberUids }
                            .sortedBy { it.createdAt },
                        readFromCache,
                    )
                  }
                  .distinctUntilChanged()
          )
    }
  }

  override suspend fun createGroup(eventId: String): GroupWriteResult =
      write(eventId) { uid ->
        when {
          eventId !in readableEventIds -> GroupWriteResult.NotFound
          myGroup(eventId, uid) != null -> GroupWriteResult.AlreadyInGroup
          else -> {
            val group = newGroup(eventId, listOf(uid), GROUP_CAPACITY)
            store(eventId, groupsOf(eventId) + group)
            GroupWriteResult.Success(group.id)
          }
        }
      }

  override suspend fun joinGroup(eventId: String, groupId: String): GroupWriteResult =
      write(eventId, groupId) { uid ->
        val group = groupsOf(eventId).firstOrNull { it.id == groupId }
        when {
          eventId !in readableEventIds || group == null -> GroupWriteResult.NotFound
          uid in group.memberUids -> GroupWriteResult.Success(groupId)
          myGroup(eventId, uid) != null -> GroupWriteResult.AlreadyInGroup
          group.isFull -> GroupWriteResult.Full
          else -> {
            replace(eventId, group.copy(memberUids = group.memberUids + uid))
            GroupWriteResult.Success(groupId)
          }
        }
      }

  override suspend fun leaveGroup(eventId: String, groupId: String): GroupWriteResult =
      write(eventId, groupId) { uid ->
        val group = groupsOf(eventId).firstOrNull { it.id == groupId }
        when {
          group == null || (eventId !in readableEventIds && uid !in group.memberUids) ->
              GroupWriteResult.NotFound
          uid !in group.memberUids -> GroupWriteResult.Success(groupId)
          else -> {
            if (group.memberUids == listOf(uid)) store(eventId, groupsOf(eventId) - group)
            else replace(eventId, group.copy(memberUids = group.memberUids - uid))
            // Without reading it, and skipped without a marker ID, as in Firestore.
            hiddenGroupChatId(eventId, groupId)?.let {
              hiddenGroupChats?.delete(uid, it)
              readGroupChats?.delete(uid, it)
            }
            GroupWriteResult.Success(groupId)
          }
        }
      }

  /** The checks every write makes before touching the stored groups, in the real order. */
  private inline fun write(
      vararg ids: String,
      change: (uid: String) -> GroupWriteResult,
  ): GroupWriteResult {
    if (!ids.all(::isReadableEventId)) return GroupWriteResult.NotFound
    val uid = currentUid ?: return GroupWriteResult.UnexpectedError
    if (!online) return GroupWriteResult.NetworkError
    writeFailure?.let {
      return it
    }
    return change(uid)
  }

  private fun myGroup(eventId: String, uid: String) =
      groupsOf(eventId).firstOrNull { uid in it.memberUids }

  private fun newGroup(eventId: String, memberUids: List<String>, capacity: Int): Group {
    created++
    return Group(
        id = "group-$created",
        eventId = eventId,
        capacity = capacity,
        memberUids = memberUids,
        createdBy = memberUids.first(),
        createdAt = FIRST_CREATED_AT.plusSeconds(created.toLong()),
    )
  }

  private fun replace(eventId: String, group: Group) =
      store(eventId, groupsOf(eventId).map { if (it.id == group.id) group else it })

  private fun store(eventId: String, eventGroups: List<Group>) {
    groups.value += eventId to eventGroups
  }

  private companion object {
    val FIRST_CREATED_AT: Instant = Instant.parse("2030-01-01T12:00:00Z")
  }
}
