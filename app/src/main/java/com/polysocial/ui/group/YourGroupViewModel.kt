// Contributors: OpenAI Codex (live roster, connectivity recovery and confirmed leave, #234).
// Contributors: OpenAI Codex (shared group member and event reads with chat, #238).
// Contributors: Claude (Opus 5.5, Anthropic) (the members' check-ins, #471); Ayoub Fechtane
// (directed and owns it).
package com.polysocial.ui.group

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.checkin.CheckInRepository
import com.polysocial.model.checkin.CheckInStatus
import com.polysocial.model.checkin.checkInWindow
import com.polysocial.model.event.EventRepository
import com.polysocial.model.event.EventResult
import com.polysocial.model.group.GroupRepository
import com.polysocial.model.group.GroupWriteResult
import com.polysocial.model.group.MyGroupResult
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.user.ProfilePhotoRepository
import com.polysocial.model.user.PublicProfile
import com.polysocial.model.user.PublicProfileRepository
import com.polysocial.model.user.PublicProfileResult
import com.polysocial.ui.common.ProfilePhotoListLoader
import com.polysocial.ui.common.ShownPhoto
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.ui.event.detail.EventDetails
import com.polysocial.ui.event.detail.eventDetails
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal data class YourGroupScreenState(
    val event: EventDetails? = null,
    val roster: GroupRoster = GroupRoster.Loading,
    val leave: LeaveGroupRequest? = null,
    val offline: Boolean = false,
    /** The members' check-ins (#471), or null before the window opens or while it is unknown. */
    val checkIns: GroupCheckIns? = null,
    /** The members' profile photos (#666), by UID; a member without one shows the initials. */
    val photos: Map<String, ShownPhoto> = emptyMap(),
)

/**
 * Who in the group has checked in (#471), from the window's opening on, also once it has closed.
 * [members] holds only the members whose check-in could be read; a member missing from it shows no
 * status. Only the time is kept: never a location, a distance or the method.
 */
internal data class GroupCheckIns(val members: Map<String, MemberCheckIn>) {
  /** How many members have checked in, for "Members · 3 of 4 checked in". */
  val checkedIn: Int
    get() = members.values.count { it is MemberCheckIn.CheckedIn }
}

/** One member's check-in, as the group screen shows it. */
internal sealed interface MemberCheckIn {
  /** Checked in at [time], the server's time read in the device's zone. */
  data class CheckedIn(val time: LocalTime) : MemberCheckIn

  data object NotCheckedIn : MemberCheckIn
}

internal sealed interface GroupRoster {
  data object Loading : GroupRoster

  enum class Unavailable : GroupRoster {
    OFFLINE,
    MISSING,
    FAILED,
  }

  data class Members(
      val groupId: String,
      val capacity: Int,
      val people: List<GroupMember>,
      val myUid: String?,
  ) : GroupRoster
}

internal data class LeaveGroupRequest(
    val groupId: String,
    val eventTitle: String?,
    val stage: Stage = Stage.CONFIRM,
) {
  enum class Stage {
    CONFIRM,
    LEAVING,
    OFFLINE,
    FAILED,
    LEFT,
  }
}

/**
 * Observes the student's group for the event. Profile reads are independent, so one unavailable
 * profile leaves a placeholder while the other names still show, including from the offline cache.
 * A confirmation captures its group ID, so live updates can't redirect a pending leave.
 *
 * From the moment the event's check-in window opens, it also observes each member's check-in
 * (#471): one [CheckInRepository.observeCheckIn] per member (at most the group's capacity, 4), live
 * and from the offline cache. A member who leaves the group takes their check-in with them, and a
 * check-in that can't be read leaves that member without a status instead of failing the screen. So
 * does one missing from the cache until the server confirms it: offline, "Not checked in" could be
 * wrong. While the event can't be read, its window is unknown and no check-in is shown.
 *
 * Each member's profile photo (#666) is the version the public profile it reads for the roster
 * names, so no profile is read again ([ProfilePhotoListLoader]: the device's cache first, one read
 * per member and version). A photo that couldn't be read shows the initials and is read again each
 * time the roster is read again (the group changes, Retry, the screen comes back). A member whose
 * profile shows no photo, or whose profile the server doesn't find, has any cached copy of their
 * photo forgotten; a profile that couldn't be read forgets nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class YourGroupViewModel
@Inject
constructor(
    savedStateHandle: SavedStateHandle,
    private val events: EventRepository,
    private val groups: GroupRepository,
    private val profiles: PublicProfileRepository,
    photos: ProfilePhotoRepository,
    private val checkIns: CheckInRepository,
    private val auth: AuthRepository,
    private val network: NetworkMonitor,
    private val clock: Clock,
) : ViewModel() {
  private val eventId = savedStateHandle.get<String>(EventDetailViewModel.EVENT_ID_ARG).orEmpty()
  private val reads = MutableStateFlow(0)
  private val leave = MutableStateFlow<LeaveGroupRequest?>(null)
  private val photoLoader = ProfilePhotoListLoader(photos, viewModelScope)

  internal val state =
      reads
          .flatMapLatest { observeScreen() }
          .combine(network.observeOnline()) { state, online -> state.copy(offline = !online) }
          .combine(photoLoader.photos) { state, photos -> state.copy(photos = photos) }
          .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), YourGroupScreenState())

  /**
   * The event and the roster are each listened to once, and shared with the check-ins, which follow
   * the window and the member list.
   */
  private fun observeScreen(): Flow<YourGroupScreenState> = channelFlow {
    val details =
        events.observeGroupEvent(eventId, clock.zone).stateIn(this, SharingStarted.Eagerly, null)
    val roster = observeRoster().stateIn(this, SharingStarted.Eagerly, GroupRoster.Loading)
    combine(details, roster, leave, observeCheckIns(details, roster)) {
            event,
            members,
            request,
            checkedIn ->
          YourGroupScreenState(event, members, request, checkIns = checkedIn)
        }
        .collect { send(it) }
  }

  private fun observeCheckIns(
      details: Flow<EventDetails?>,
      roster: Flow<GroupRoster>,
  ): Flow<GroupCheckIns?> {
    val windowOpen =
        details
            .map { it?.event?.let(::checkInWindow)?.opensAt }
            .distinctUntilChanged()
            .flatMapLatest(::windowOpened)
    val memberUids =
        roster
            .map { (it as? GroupRoster.Members)?.people?.map(GroupMember::uid) }
            .distinctUntilChanged()
    return combine(windowOpen, memberUids) { open, uids -> uids.takeIf { open } }
        .distinctUntilChanged()
        .flatMapLatest { uids -> if (uids == null) flowOf(null) else observeMembers(uids) }
  }

  /**
   * False until [opensAt], then true for good: the screen can stay open while the window opens. An
   * unknown window ([opensAt] null) never opens.
   */
  private fun windowOpened(opensAt: Instant?): Flow<Boolean> = flow {
    if (opensAt == null) {
      emit(false)
      return@flow
    }
    val wait = Duration.between(clock.instant(), opensAt)
    if (wait > Duration.ZERO) {
      emit(false)
      delay(wait.toMillis())
    }
    emit(true)
  }

  /**
   * The check-ins of [uids], each from its own listener, so a slow or refused one never holds back
   * the others: until a member's first status arrives, and after an error, they have none.
   */
  private fun observeMembers(uids: List<String>): Flow<GroupCheckIns> {
    if (uids.isEmpty()) return flowOf(GroupCheckIns(emptyMap()))
    val statuses = uids.map { uid ->
      checkIns
          .observeCheckIn(eventId, uid)
          .map { status -> memberCheckIn(status) }
          .onStart { emit(null) }
          .catch { failure ->
            if (failure is CancellationException) throw failure
            emit(null)
          }
    }
    return combine(statuses) { latest ->
      GroupCheckIns(
          uids
              .zip(latest.toList())
              .mapNotNull { (uid, status) -> status?.let { uid to it } }
              .toMap()
      )
    }
  }

  private fun memberCheckIn(status: CheckInStatus): MemberCheckIn? =
      when (status) {
        is CheckInStatus.CheckedIn ->
            MemberCheckIn.CheckedIn(status.checkedInAt.atZone(clock.zone).toLocalTime())
        CheckInStatus.NotCheckedIn -> MemberCheckIn.NotCheckedIn
        // Missing only from the cache: they may have checked in on another device (#638 review).
        CheckInStatus.Unknown,
        CheckInStatus.Error -> null
      }

  internal fun retry() {
    reads.value++
  }

  internal fun askToLeave() {
    val current = state.value
    val roster = current.roster as? GroupRoster.Members ?: return
    if (!current.offline) {
      leave.compareAndSet(null, LeaveGroupRequest(roster.groupId, current.event?.event?.title))
    }
  }

  internal fun stay() {
    val request = leave.value ?: return
    if (
        request.stage != LeaveGroupRequest.Stage.LEAVING &&
            request.stage != LeaveGroupRequest.Stage.LEFT
    ) {
      leave.compareAndSet(request, null)
    }
  }

  internal fun confirmLeave() {
    val request = leave.value ?: return
    val writing = request.copy(stage = LeaveGroupRequest.Stage.LEAVING)
    if (
        request == writing ||
            request.stage == LeaveGroupRequest.Stage.LEFT ||
            !leave.compareAndSet(request, writing)
    )
        return
    viewModelScope.launch {
      val stage =
          try {
            when (groups.leaveGroup(eventId, request.groupId)) {
              is GroupWriteResult.Success -> LeaveGroupRequest.Stage.LEFT
              GroupWriteResult.NetworkError -> LeaveGroupRequest.Stage.OFFLINE
              else -> LeaveGroupRequest.Stage.FAILED
            }
          } catch (cancelled: CancellationException) {
            leave.value = request
            throw cancelled
          } catch (_: Exception) {
            LeaveGroupRequest.Stage.FAILED
          }
      leave.value = request.copy(stage = stage)
    }
  }

  private fun observeRoster() =
      groups.observeMyGroup(eventId).distinctUntilChanged().transformLatest<
          MyGroupResult,
          GroupRoster,
      > { result ->
        when (result) {
          MyGroupResult.Loading -> awaitRoster()
          MyGroupResult.NetworkError -> emit(GroupRoster.Unavailable.OFFLINE)
          MyGroupResult.UnexpectedError -> emit(GroupRoster.Unavailable.FAILED)
          is MyGroupResult.Success -> {
            val group = result.group
            if (group == null) {
              when {
                !network.isOnline() -> emit(GroupRoster.Unavailable.OFFLINE)
                result.fromCache -> awaitRoster()
                else -> emit(GroupRoster.Unavailable.MISSING)
              }
            } else {
              val me = auth.currentUser()?.uid
              val ids = group.memberUids.sortedBy { it == me }
              val read = profiles.readGroupProfiles(ids)
              photoLoader.show(
                  read.mapNotNull { (_, result) -> result.foundProfile() },
                  gone = read.filter { it.second == PublicProfileResult.NotFound }.map { it.first },
                  retryFailed = true,
              )
              val members = read.map { (uid, result) -> GroupMember(uid, result.foundProfile()) }
              emit(GroupRoster.Members(group.id, group.capacity, members, me))
            }
          }
        }
      }

  /** A cache miss can precede a server answer. Keep listening after giving the student Retry. */
  private suspend fun FlowCollector<GroupRoster>.awaitRoster() {
    emit(GroupRoster.Loading)
    delay(ROSTER_TIMEOUT_MILLIS)
    emit(
        if (network.isOnline()) GroupRoster.Unavailable.FAILED else GroupRoster.Unavailable.OFFLINE
    )
  }

  private companion object {
    const val ROSTER_TIMEOUT_MILLIS = 10_000L
  }
}

/** An event summary when the current student can read it. */
internal fun EventRepository.observeGroupEvent(eventId: String, zone: ZoneId) =
    getEvent(eventId)
        .map { (it as? EventResult.Found)?.let { found -> eventDetails(found.event, zone) } }
        .onStart { emit(null) }

/** Reads members independently so an uncached or slow profile cannot hide the others. */
internal suspend fun PublicProfileRepository.readGroupMembers(uids: List<String>) =
    readGroupProfiles(uids).map { (uid, result) -> GroupMember(uid, result.foundProfile()) }

/**
 * Each of [uids] with the read of their public profile, in order, or null when it didn't answer
 * within [PROFILE_TIMEOUT_MILLIS]: each is read on its own, so an uncached or slow profile cannot
 * hide the others.
 */
internal suspend fun PublicProfileRepository.readGroupProfiles(
    uids: List<String>
): List<Pair<String, PublicProfileResult?>> = coroutineScope {
  uids
      .map { uid ->
        async { uid to withTimeoutOrNull(PROFILE_TIMEOUT_MILLIS) { getPublicProfile(uid) } }
      }
      .awaitAll()
}

/** The profile this read found, or null for any other answer or none. */
private fun PublicProfileResult?.foundProfile(): PublicProfile? =
    (this as? PublicProfileResult.Found)?.profile

private const val PROFILE_TIMEOUT_MILLIS = 10_000L
