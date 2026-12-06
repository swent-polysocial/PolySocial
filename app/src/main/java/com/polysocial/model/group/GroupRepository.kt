// Contributors: Claude (Opus 5.5, Anthropic) (drafted the group repository contract, #232, and
// revised it after review).
// Contributors: Claude (Fable 5.2, Anthropic) (the student's groups across events, #363).
// Contributors: Claude (Opus 5.5, Anthropic) (the leave deletes the read marker too, #458).
package com.polysocial.model.group

import kotlinx.coroutines.flow.Flow

/** Outcome of [GroupRepository.createGroup], [GroupRepository.joinGroup] and `leaveGroup`. */
sealed interface GroupWriteResult {
  /**
   * The write is done, or there was nothing to do: joining a group the student is already in, or
   * leaving one they aren't in, changes nothing and still succeeds.
   *
   * @property groupId the group the student started, joined or left.
   */
  data class Success(val groupId: String) : GroupWriteResult

  /** The group has no place left. Nothing was written. */
  data object Full : GroupWriteResult

  /** The student is already in another group of this event. Nothing was written. */
  data object AlreadyInGroup : GroupWriteResult

  /**
   * There is no event or group the student can read under these IDs: it never existed, it was
   * deleted, it can't be read back, or the event is private and the student isn't allowed in. These
   * look the same on purpose, like `EventResult.NotFound`. Nothing was written.
   */
  data object NotFound : GroupWriteResult

  /** The device is offline. Nothing was written or queued, so the student can try again. */
  data object NetworkError : GroupWriteResult

  /**
   * Any other failure, for example nobody signed in or a write the Security Rules deny. Nothing was
   * written.
   */
  data object UnexpectedError : GroupWriteResult
}

/** What [GroupRepository.observeGroups] emits. */
sealed interface GroupsResult {
  /** Nothing has been read yet. Emitted first, unless a newer result already replaced it. */
  data object Loading : GroupsResult

  /**
   * The event's groups, oldest first, full ones included ([Group.isFull]): matching (#231) leaves
   * them out. A stored group that can't be read (a missing or wrong-typed field) is skipped.
   *
   * @property fromCache true when the groups come from Firestore's offline cache, for example while
   *   the device is offline. They may then be out of date.
   */
  data class Success(val groups: List<Group>, val fromCache: Boolean) : GroupsResult

  /** The groups couldn't be read because the server can't be reached. The flow then ends. */
  data object NetworkError : GroupsResult

  /** Any other failure, for example an event the student can't read. The flow then ends. */
  data object UnexpectedError : GroupsResult
}

/** What [GroupRepository.observeMyGroup] emits. */
sealed interface MyGroupResult {
  /** Nothing has been read yet. Emitted first, unless a newer result already replaced it. */
  data object Loading : MyGroupResult

  /**
   * The signed-in student's group for the event, or null when they aren't in one.
   *
   * @property fromCache true when it comes from Firestore's offline cache, like
   *   [GroupsResult.Success.fromCache].
   */
  data class Success(val group: Group?, val fromCache: Boolean) : MyGroupResult

  /** The group couldn't be read because the server can't be reached. The flow then ends. */
  data object NetworkError : MyGroupResult

  /** Any other failure, for example nobody signed in. The flow then ends. */
  data object UnexpectedError : MyGroupResult
}

/** What [GroupRepository.observeMyGroups] emits. */
sealed interface MyGroupsResult {
  /** Nothing has been read yet. Emitted first, unless a newer result already replaced it. */
  data object Loading : MyGroupsResult

  /**
   * Every group the signed-in student is in, across events, oldest first; empty when they are in
   * none. A stored group that can't be read (a missing or wrong-typed field) is skipped.
   *
   * @property fromCache true when they come from Firestore's offline cache, like
   *   [GroupsResult.Success.fromCache].
   */
  data class Success(val groups: List<Group>, val fromCache: Boolean) : MyGroupsResult

  /** The groups couldn't be read because the server can't be reached. The flow then ends. */
  data object NetworkError : MyGroupsResult

  /**
   * Any other failure, for example nobody signed in, or an association, whose read the Security
   * Rules deny. The flow then ends.
   */
  data object UnexpectedError : MyGroupsResult
}

/**
 * Stores the groups students form to go to an event together (Find a group, #228), in
 * `events/{eventId}/groups/{groupId}`, and keeps each student in at most one group per event with
 * the marker `events/{eventId}/groupMembers/{uid}`, which holds the student's `groupId`.
 *
 * A student who can read the event may start and join its groups, and a member may leave theirs
 * even once they can no longer read the event. Each changes only their own membership; associations
 * never reach groups. The Security Rules enforce it and check the capacity.
 *
 * Every write checks, in this order and before anything is written: IDs that can't be document IDs
 * ([GroupWriteResult.NotFound]), the signed-in user ([GroupWriteResult.UnexpectedError] without
 * one) and the connection ([GroupWriteResult.NetworkError] offline, since Firestore would queue the
 * write instead of failing). Then it reads and writes in one transaction, so two students can't
 * take the last place, and a student's membership and marker always change together.
 */
interface GroupRepository {
  /**
   * Observes the groups of the event [eventId], for Find a group.
   *
   * The flow emits [GroupsResult.Loading], then on every change, including from the offline cache.
   * A slow collector gets only the latest result. It ends after a [GroupsResult.NetworkError] or
   * [GroupsResult.UnexpectedError], which is always delivered. Cancelling the collection stops
   * listening.
   */
  fun observeGroups(eventId: String): Flow<GroupsResult>

  /**
   * Observes the signed-in student's group for the event [eventId], for the group card on the
   * detail and the Group screen. It emits like [observeGroups]; the user is read when collection
   * starts.
   */
  fun observeMyGroup(eventId: String): Flow<MyGroupResult>

  /**
   * Observes every group the signed-in student is in, across events (#363); each [Group.eventId]
   * names its event. A member lists their own groups without reading the events, so the groups of a
   * private event they were removed from, or of a deleted event, are listed too. It emits like
   * [observeGroups]; the user is read when collection starts.
   *
   * The Chats tab reads them with each group's latest message through
   * `ChatsRepository.observeMyChats`.
   */
  fun observeMyGroups(): Flow<MyGroupsResult>

  /**
   * Starts a new group for the event [eventId], with the signed-in student as its only member.
   *
   * Returns [GroupWriteResult.Success] with the new group's ID, [GroupWriteResult.NotFound] for an
   * event the student can't read, and [GroupWriteResult.AlreadyInGroup] when they are already in a
   * group of this event.
   */
  suspend fun createGroup(eventId: String): GroupWriteResult

  /**
   * Adds the signed-in student to the group [groupId] of the event [eventId].
   *
   * The results, in the order they are checked: [GroupWriteResult.NotFound] for a group the student
   * can't read; [GroupWriteResult.Success] without a write when they are already in this group;
   * [GroupWriteResult.AlreadyInGroup] when they are in another group of this event;
   * [GroupWriteResult.Full] when the group has no place left; otherwise [GroupWriteResult.Success]
   * once they are added. When two students race for the last place, one joins and the other gets
   * [GroupWriteResult.Full].
   */
  suspend fun joinGroup(eventId: String, groupId: String): GroupWriteResult

  /**
   * Removes the signed-in student from the group [groupId] of the event [eventId]; the last member
   * to leave deletes the group. A member can leave even once they can no longer read the event, for
   * example after being removed from a private event. Leaving a group the student isn't in changes
   * nothing and succeeds; a group that doesn't exist (anymore), or one they aren't in of an event
   * they can't read, is [GroupWriteResult.NotFound].
   *
   * Leaving also deletes the student's delete-for-me marker on the group's chat (#441,
   * `users/{uid}/hiddenGroupChats/{eventId}~{groupId}`, see `MessageRepository.hideGroupChat`), in
   * the same write, so a student who rejoins has the chat on their Chats list again at once,
   * without waiting for a new message, and their read marker on it (#458,
   * `users/{uid}/readGroupChats/{eventId}~{groupId}`, see `MessageRepository.markGroupChatRead`),
   * so a rejoined group's chat starts unread. The markers aren't read first: deleting a missing one
   * passes, so the leave costs no extra read, whether or not the student hid or opened the chat,
   * the last member's leave included. The deletes are skipped when the IDs give no marker ID
   * (`hiddenGroupChatId`: a `~`, a reserved `__…__` ID, over 1,500 bytes): no marker can exist
   * there, and the delete would fail the whole leave (refused by the Security Rules, or
   * `INVALID_ARGUMENT` for a reserved ID).
   */
  suspend fun leaveGroup(eventId: String, groupId: String): GroupWriteResult
}
