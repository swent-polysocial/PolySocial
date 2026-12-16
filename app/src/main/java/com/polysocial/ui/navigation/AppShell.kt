// Contributors: OpenAI Codex (GPT-6.2 Sol, high; wired the event location map into the tab detail,
// #389).
// Contributors: OpenAI Codex (dismissed the join confirmation when group chat opens, #408).
// Contributors: OpenAI Codex (student-only profile visibility setting, #449).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; venue check-in for #469 under Lucas Pinto
// Ricardo’s supervision and approval).
// Contributors: OpenAI Codex (6.2 Sol, high; student Friends navigation, #360).
// Contributors: Claude Opus 5.5 (your own UID opens My profile from Your group and Friends,
// through Tab.profileRouteOf, and the Friends seam, #501); Konstantinos Perdikeas (directed,
// reviewed and owns it).
// Contributors: Claude Opus 5.5 (a group member's public profile opened from Your group, #368);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude Opus 5.5 (Scan a friend's code opened from My friend code, #359);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude Opus 5.5 (opened a pending reminder notification's event, #123's second PR
// review).
// Contributors: OpenAI Codex (preserved navigation, logout and pending edits on rebase, #140).
// Contributors: OpenAI Codex (association tabs, Organization and account-specific stack cleanup,
// #140).
// Contributors: OpenAI Codex (Profile logout route and clear tab stacks, #109).
// Contributors: Claude (app shell with bottom navigation and app bar, #41; theme title style after
// review; bottom bar matched to the Figma; loading state, #43; per-tab back stacks, #42; Events
// list, #105; "+" button and Create Event navigation from the Events and Map tabs, #110; app bar
// actions, #84; event detail route, #112; "View event" opens the event detail, #211; the
// association's Events tab, #132; Edit event route, #131; closing it during its
// enter transition, #131 review; Edit and Cancel event from the detail, #131; the map's Details
// open the event detail, #112, after the M1 coach review).
// Contributors: OpenAI Codex (map route and detail placeholder, #50).
// Contributors: OpenAI Codex (Profile privacy navigation and full-screen notices, #103).
// Contributors: Claude (Opus 5.5, Anthropic) left the app through logout's reset after account
// deletion, #207; Mohamed Khellaf (reviewed and revised).
// Contributors: Claude (Opus 5.5, Anthropic) opened Find a group from the detail, #233.
// Contributors: Claude (Opus 5.5, Anthropic) showed an association's own events on its Map tab,
// #133; its header on the Events and Map tabs, #322, scoped to the Events graph after review.
// Contributors: OpenAI Codex (wired the group roster below the student event detail, #234).
// Contributors: Claude Opus 5.5 (the My friend code route, students only after review, #339);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: OpenAI Codex (wired group chat above the roster in the student graph, #238).
// Contributors: Claude (Opus 5.5, Anthropic) (the Chats tab's list, opening each group chat, #364).
// Contributors: Claude (Sonnet 5.5, Anthropic) (My profile row and routes replace the Profile
// tab's pencil, #495).
// Contributors: Claude (Opus 5.5, Anthropic) (the one-to-one chat route, from Friends, #431, and
// from the Chats list, #432).
// Contributors: Claude (Opus 5.5, Anthropic) (the organizer's way to the Entrance QR, #468);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Sonnet 5.5, Anthropic) (a second quick Back no longer leaves Privacy or the
// full notice and pops the Profile root too, #381).
// Contributors: Claude (Opus 5.5, Anthropic) (the album's route below the event detail and its
// row, #426);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the album photo route, #426); Konstantinos Perdikeas
// (directed, reviewed and owns it).
// Contributors: Gemini 4 Neon (high) (wired Search chats on TabAction.SEARCH_CHATS and shared the
// Chats graph ViewModel owner, #646), under Lucas Pinto Ricardo's supervision and approval.
// Contributors: Claude (Opus 5.5, Anthropic) (the dot on the Chats icon, from #586's Figma
// section 28, #458).
// Contributors: Claude (Opus 5.5, Anthropic) (the Memories route below the Profile tab, #394);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Gemini 4 Neon (high), under @LucasPintoRicardo's supervision and approval
// (opening Event detail from the group chat event header, #689).
package com.polysocial.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.polysocial.R
import com.polysocial.model.user.AccountType
import com.polysocial.resources.C
import com.polysocial.ui.association.AssociationShell
import com.polysocial.ui.association.AssociationTab
import com.polysocial.ui.association.AssociationTabHeader
import com.polysocial.ui.association.OrganizationRoute
import com.polysocial.ui.chat.ChatsRoute
import com.polysocial.ui.chat.GroupChatRoute
import com.polysocial.ui.chat.GroupChatViewModel
import com.polysocial.ui.chat.OneToOneChatRoute
import com.polysocial.ui.chat.OneToOneChatViewModel
import com.polysocial.ui.chat.SearchChatsRoute
import com.polysocial.ui.event.album.AlbumPhotoRoute
import com.polysocial.ui.event.album.AlbumPhotoViewModel
import com.polysocial.ui.event.album.AlbumRoute
import com.polysocial.ui.event.create.CreateEventButton
import com.polysocial.ui.event.create.CreateEventScreen
import com.polysocial.ui.event.create.EditEventScreen
import com.polysocial.ui.event.detail.EventDetailRoute
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.ui.event.detail.eventLocationMaps
import com.polysocial.ui.event.entrance.EntranceQrRoute
import com.polysocial.ui.event.list.EventsTabRoute
import com.polysocial.ui.friend.FriendsRoute
import com.polysocial.ui.friend.ScanFriendRoute
import com.polysocial.ui.group.FindGroupDone
import com.polysocial.ui.group.FindGroupRoute
import com.polysocial.ui.group.YourGroupRoute
import com.polysocial.ui.map.MapRoute
import com.polysocial.ui.map.mapViewModel
import com.polysocial.ui.memories.MemoriesRoute
import com.polysocial.ui.profile.EditProfileRoute
import com.polysocial.ui.profile.FriendCodeRoute
import com.polysocial.ui.profile.FullPrivacyNoticeRoute
import com.polysocial.ui.profile.MyProfileRoute
import com.polysocial.ui.profile.PrivacyRoute
import com.polysocial.ui.profile.ProfileRoute
import com.polysocial.ui.profile.StudentProfileRoute
import com.polysocial.ui.profile.StudentProfileViewModel
import com.polysocial.ui.theme.Accent
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink3
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Navigation callbacks for Search chats (#646): [chatsViewModelStoreOwner] shares the Chats tab's
 * loaded [com.polysocial.ui.chat.ChatsViewModel], [onBack] returns to Chats, and [onOpenChat] /
 * [onOpenOneToOneChat] open the selected conversation.
 */
data class SearchChatsNavigation(
    val chatsViewModelStoreOwner: ViewModelStoreOwner,
    val onBack: () -> Unit,
    val onOpenChat: (eventId: String, groupId: String) -> Unit,
    val onOpenOneToOneChat: (pairId: String) -> Unit,
)

/**
 * Tabs that open Create Event from a "+" button: over the Events list, and among the map's overlays
 * (the map screen places it next to its own buttons).
 */
private val createEventTabs = setOf(Tab.EVENTS, Tab.MAP)

/**
 * Where Create Event leaves to: [onClose] back to the tab it was opened from, [onViewEvent] to the
 * new event, [onBackToMap] to the Map tab.
 */
data class CreateEventNavigation(
    val onClose: () -> Unit,
    val onViewEvent: (eventId: String) -> Unit,
    val onBackToMap: () -> Unit,
)

/**
 * Where the event detail leaves to: [onBack] to the screen it was opened from, [onEdit] to Edit
 * event, [onCancelled] back to that screen once the event is cancelled, which then says so, and
 * [onFindGroup] to Find a group (#233), [onOpenGroup] to the group roster (#234),
 * [onShowEntranceQr] to an organizer's Entrance QR (#468), and [onOpenAlbum] to the event's album
 * (#426).
 */
data class EventDetailNavigation(
    val onBack: () -> Unit,
    val onEdit: () -> Unit,
    val onCancelled: () -> Unit,
    val onFindGroup: () -> Unit = {},
    val onOpenGroup: () -> Unit = {},
    val onShowEntranceQr: () -> Unit = {},
    val onOpenAlbum: () -> Unit = {},
)

/**
 * Where Friends leaves to (#360): [onBack] to the Profile tab, [onOpenProfile] to a student's
 * profile by UID (My profile for your own, #501), [onScan] to Scan a friend's code, and
 * [onOpenChat] to a one-to-one chat by pair ID (#431).
 */
data class FriendsNavigation(
    val onBack: () -> Unit,
    val onOpenProfile: (uid: String) -> Unit,
    val onScan: () -> Unit,
    val onOpenChat: (pairId: String) -> Unit,
)

/**
 * Where Memories leaves to (#394): [onBack] to the Profile tab, [onOpenAlbum] to an event's album
 * and [onOpenPhoto] to one of its photos, full screen.
 */
data class MemoriesNavigation(
    val onBack: () -> Unit,
    val onOpenAlbum: (eventId: String) -> Unit,
    val onOpenPhoto: (eventId: String, photoId: String) -> Unit,
)

/**
 * Approved associations use Events, Map and Organization; students retain their four tabs.
 * Organization reuses the Profile graph for its own identity, privacy and cache-first logout. The
 * association's Map shows its own upcoming events (#133) under the app bar, which the students' map
 * leaves out. On the association's Events and Map tabs, the app bar shows its header (initials,
 * name with the Verified tick, and the tab's title, #322) instead of the title alone.
 *
 * Root of the signed-in app: an app bar with the current tab's title and, at the tab's root, its
 * action (see [TabAction]), the current tab's screen, and the bottom navigation bar. The Events tab
 * shows the upcoming events (a verified association's own events instead, #132) and the Map tab the
 * event map, both with the "+" button that opens Create Event inside the tab, full screen; the
 * Profile provides logout, and Chats lists the student's group chats (#364), each opening its group
 * chat inside the tab. The map uses floating overlays instead of the app bar.
 *
 * Each tab's graph also holds the event detail ([Tab.eventDetailRoute]), so an event opened from a
 * tab keeps that tab selected and Back returns to it. The detail has its own header and action bar
 * (Figma "Event detail"), so the app bar and the bottom bar are hidden there. Edit event
 * ([Tab.editEventRoute], #131) opens one level below the detail, full screen like Create Event.
 *
 * @param eventsContent the Events tab's root screen; it opens an event's detail with the callback
 *   it gets. Tests replace it, because the real one needs Hilt.
 * @param mapContent the Map tab root, given what opens an event's details and what the "+" opens.
 *   Tests replace its Hilt and native renderer boundary.
 * @param createEventContent the Create Event screen. Tests replace it, because the real one needs
 *   Hilt.
 * @param eventDetailContent the event detail screen, given where it leaves to. Tests replace it
 *   too.
 * @param editEventContent the Edit event screen, given what leaves it (back to the detail). Tests
 *   replace it, because the real one needs Hilt.
 * @param associationHeader the verified association's header on its Events and Map tabs, given the
 *   tab's title (#322). Its ViewModels belong to the Events graph, so logout clears them. Tests
 *   replace it, because the real one needs Hilt.
 * @param chatsContent the Chats tab's root, given what opens a group chat (its event and group) and
 *   what opens a one-to-one chat (its pair ID, #432). Tests replace it, because the real one needs
 *   Hilt.
 * @param chatsUnread whether one of the student's chats is unread, for the dot on the Chats icon
 *   (#458), read while the tab bar shows. It runs with the Events graph's entry as its
 *   `ViewModelStoreOwner`, like the association's header, so a ViewModel it takes is cleared on
 *   logout. No dot by default: the signed-in app passes [chatsUnreadDot], and tests that don't look
 *   at the dot keep the default, since the real one needs Hilt.
 * @param pendingEventId an event to open on top of the start destination, once the graph is ready
 *   (a reminder notification tap, second PR of #123's review). Consumed once through
 *   [onPendingEventIdConsumed], so it is not applied again on recomposition or rotation; null for
 *   an ordinary open.
 */
@Composable
fun AppShell(
    modifier: Modifier = Modifier,
    accountType: AccountType = AccountType.STUDENT,
    navController: NavHostController = rememberNavController(),
    pendingEventId: String? = null,
    onPendingEventIdConsumed: () -> Unit = {},
    eventsContent: @Composable (onEventClick: (String) -> Unit) -> Unit = { onEventClick ->
      EventsTabRoute(onEventClick = onEventClick)
    },
    mapContent: @Composable (onViewDetails: (String) -> Unit, onCreateEvent: () -> Unit) -> Unit =
        { onDetails, onCreateEvent ->
          MapRoute(onDetails, onCreateEvent = onCreateEvent, viewModel = mapViewModel(accountType))
        },
    createEventContent: @Composable (CreateEventNavigation) -> Unit = { navigation ->
      CreateEventScreen(
          onClose = navigation.onClose,
          onViewEvent = navigation.onViewEvent,
          onBackToMap = navigation.onBackToMap,
      )
    },
    eventDetailContent: @Composable (EventDetailNavigation) -> Unit = { navigation ->
      EventDetailRoute(
          onBack = navigation.onBack,
          onEdit = navigation.onEdit,
          onCancelled = navigation.onCancelled,
          onFindGroup = navigation.onFindGroup,
          onOpenGroup = navigation.onOpenGroup,
          onShowEntranceQr = navigation.onShowEntranceQr,
          isStudent = accountType == AccountType.STUDENT,
          locationMaps = eventLocationMaps(),
          onOpenAlbum = navigation.onOpenAlbum,
          albumEntryViewModel = hiltViewModel(),
      )
    },
    entranceQrContent: @Composable (onBack: () -> Unit) -> Unit = { EntranceQrRoute(it) },
    albumContent: @Composable (onBack: () -> Unit, onOpenPhoto: (photoId: String) -> Unit) -> Unit =
        { back, open ->
          AlbumRoute(back, open)
        },
    albumPhotoContent: @Composable (onBack: () -> Unit) -> Unit = { AlbumPhotoRoute(it) },
    editEventContent: @Composable (onClose: () -> Unit) -> Unit = { onClose ->
      EditEventScreen(onClose = onClose)
    },
    findGroupContent: @Composable (onBack: () -> Unit, onDone: (FindGroupDone) -> Unit) -> Unit =
        { onBack, onDone ->
          FindGroupRoute(onBack = onBack, onDone = onDone)
        },
    associationHeader: @Composable (title: Int) -> Unit = { title -> AssociationTabHeader(title) },
    onLoggedOut: () -> Unit = {},
    onAccountDeleted: () -> Unit = onLoggedOut,
    // The signed-in student's UID, read when a profile is opened, so your own opens My profile
    // (#501). Null opens every UID as a public profile.
    signedInUid: () -> String? = { null },
    organizationContent: @Composable (() -> Unit, () -> Unit) -> Unit = { done, privacy ->
      OrganizationRoute(done, privacy)
    },
    profileContent: @Composable (() -> Unit) -> Unit = { done ->
      ProfileRoute(
          onLoggedOut = done,
          onOpenPrivacy = dropUnlessResumed { navController.navigate(Tab.PROFILE.privacyRoute) },
          onOpenFriends = dropUnlessResumed { navController.navigate(Tab.PROFILE.friendsRoute) },
          onOpenFriendCode =
              dropUnlessResumed { navController.navigate(Tab.PROFILE.friendCodeRoute) },
          onOpenMyProfile =
              dropUnlessResumed { navController.navigate(Tab.PROFILE.myProfileRoute) },
          onOpenMemories = dropUnlessResumed { navController.navigate(Tab.PROFILE.memoriesRoute) },
      )
    },
    yourGroupContent:
        @Composable
        (() -> Unit, () -> Unit, (String) -> Unit, (String) -> Unit) -> Unit =
        { onBack, onLeft, onOpenChat, onOpenMember ->
          YourGroupRoute(onBack, onLeft, onOpenChat = onOpenChat, onOpenMember = onOpenMember)
        },
    groupChatContent: @Composable (onBack: () -> Unit, onOpenEvent: () -> Unit) -> Unit =
        { onBack, onOpenEvent ->
          GroupChatRoute(onBack, onOpenEvent)
        },
    oneToOneChatContent: @Composable (() -> Unit) -> Unit = { OneToOneChatRoute(it) },
    chatsContent:
        @Composable
        (
            onOpenChat: (eventId: String, groupId: String) -> Unit,
            onOpenOneToOneChat: (pairId: String) -> Unit,
        ) -> Unit =
        { onOpenChat, onOpenOneToOneChat ->
          ChatsRoute(onOpenChat, onOpenOneToOneChat = onOpenOneToOneChat)
        },
    searchChatsContent: @Composable (SearchChatsNavigation) -> Unit = { navigation ->
      SearchChatsRoute(
          onBack = navigation.onBack,
          onOpenChat = navigation.onOpenChat,
          onOpenOneToOneChat = navigation.onOpenOneToOneChat,
          chatsViewModel = hiltViewModel(navigation.chatsViewModelStoreOwner),
      )
    },
    friendsContent: @Composable (FriendsNavigation) -> Unit = { navigation ->
      FriendsRoute(
          onBack = navigation.onBack,
          onOpenProfile = navigation.onOpenProfile,
          onScan = navigation.onScan,
          onOpenChat = navigation.onOpenChat,
      )
    },
    studentProfileContent: @Composable (() -> Unit) -> Unit = { StudentProfileRoute(it) },
    myProfileContent: @Composable (onBack: () -> Unit, onEdit: () -> Unit) -> Unit =
        { onBack, onEdit ->
          MyProfileRoute(onBack, onEdit)
        },
    editProfileContent: @Composable (onBack: () -> Unit) -> Unit = { EditProfileRoute(it) },
    memoriesContent: @Composable (MemoriesNavigation) -> Unit = { navigation ->
      MemoriesRoute(navigation.onBack, navigation.onOpenAlbum, navigation.onOpenPhoto)
    },
    chatsUnread: @Composable () -> Boolean = { false },
) {
  val association = accountType == AccountType.ASSOCIATION
  val tabs = if (association) listOf(Tab.EVENTS, Tab.MAP, Tab.PROFILE) else Tab.entries
  val backStackEntry by navController.currentBackStackEntryAsState()
  val destination = backStackEntry?.destination
  val currentTab =
      tabs.firstOrNull { tab -> destination?.hierarchy?.any { it.route == tab.route } == true }
          ?: Tab.EVENTS
  // Figma shows Create Event full screen, without the app bar and the bottom bar.
  // The Profile screens opened from its rows (Privacy & data, its notice, My friend code) are full
  // screen too.
  val profileRowScreen =
      destination?.route == Tab.PROFILE.privacyRoute ||
          destination?.route == Tab.PROFILE.privacyNoticeRoute ||
          destination?.route == Tab.PROFILE.friendsRoute ||
          destination?.route == Tab.PROFILE.friendCodeRoute ||
          destination?.route == Tab.PROFILE.scanFriendRoute ||
          destination?.route == Tab.PROFILE.memoriesRoute
  val onGroupChat = destination?.route == currentTab.groupChatRoute
  val showBars =
      destination?.route != currentTab.createEventRoute &&
          destination?.route != currentTab.editEventRoute &&
          destination?.route != currentTab.findGroupRoute &&
          destination?.route != currentTab.entranceQrRoute &&
          destination?.route != currentTab.albumRoute &&
          destination?.route != currentTab.albumPhotoRoute &&
          destination?.route != currentTab.yourGroupRoute &&
          !onGroupChat &&
          destination?.route != currentTab.oneToOneChatRoute &&
          destination?.route != currentTab.studentProfileRoute &&
          destination?.route != currentTab.myProfileRoute &&
          destination?.route != currentTab.editProfileRoute &&
          destination?.route != Tab.CHATS.routeOf(TabAction.SEARCH_CHATS) &&
          !profileRowScreen
  // The app bar action (TabAction, set per tab in Tab.action) shows only on the current tab's root
  // screen: it is hidden on the screens opened from there, including the one the action opens.
  val action =
      currentTab.action.takeIf {
        destination?.route == currentTab.rootRoute && !(association && currentTab == Tab.PROFILE)
      }

  val onEventDetail = destination?.route == currentTab.eventDetailRoute
  // A reminder notification's event (second PR of #123's review): reminders are student-only, so
  // this never opens for an association; it waits for the graph to attach (destination != null)
  // and fires once per id, since onPendingEventIdConsumed sets it back to null.
  LaunchedEffect(pendingEventId, destination) {
    if (pendingEventId != null && destination != null && !association) {
      navController.navigate(Tab.EVENTS.eventDetailRoute(pendingEventId))
      onPendingEventIdConsumed()
    }
  }
  // Shown on the screen the detail returns to once its event is cancelled (Figma "Cancel event ·
  // cancelled").
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val eventCancelled = stringResource(R.string.event_cancelled)
  val groupJoined = stringResource(R.string.find_group_joined)
  val groupStarted = stringResource(R.string.find_group_started)
  var groupJoinedSnackbarJob by remember { mutableStateOf<Job?>(null) }
  LaunchedEffect(onGroupChat) {
    // The shell's Snackbar sits over the chat composer. Cancel only the join confirmation.
    if (onGroupChat) {
      groupJoinedSnackbarJob?.cancel()
      groupJoinedSnackbarJob = null
    }
  }

  val leaveApp = { then: () -> Unit ->
    tabs.forEach { navController.clearBackStack(it.route) }
    navController.popBackStack(Tab.EVENTS.route, inclusive = true)
    then()
  }

  val tabGraphs: NavGraphBuilder.() -> Unit = {
    // One nested graph per tab, so each tab keeps its own back stack.
    tabs.forEach { tab ->
      navigation(startDestination = tab.rootRoute, route = tab.route) {
        composable(tab.rootRoute) { entry ->
          // dropUnlessResumed: a second quick tap doesn't open a second Create Event.
          val openCreateEvent = dropUnlessResumed { navController.navigate(tab.createEventRoute) }
          Box(Modifier.fillMaxSize()) {
            when (tab) {
              Tab.MAP ->
                  mapContent(
                      { id ->
                        if (entry.isResumed) navController.navigate(tab.eventDetailRoute(id))
                      },
                      openCreateEvent,
                  )
              Tab.EVENTS -> {
                eventsContent { eventId ->
                  if (entry.isResumed) navController.navigate(tab.eventDetailRoute(eventId))
                }
                // Figma: 16 dp from the screen edge and 20 dp above the bottom bar.
                CreateEventButton(
                    onClick = openCreateEvent,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp, 20.dp),
                )
              }
              Tab.PROFILE -> {
                val loggedOut = { leaveApp(onLoggedOut) }
                if (association)
                    organizationContent(
                        loggedOut,
                        dropUnlessResumed {
                          navController.navigate(tab.privacyRoute) { launchSingleTop = true }
                        },
                    )
                else profileContent(loggedOut)
              }
              Tab.CHATS -> {
                val chatsGraphEntry =
                    remember(entry) { navController.getBackStackEntry(Tab.CHATS.route) }
                CompositionLocalProvider(LocalViewModelStoreOwner provides chatsGraphEntry) {
                  chatsContent(
                      { eventId, groupId ->
                        if (entry.isResumed)
                            navController.navigate(tab.groupChatRoute(eventId, groupId))
                      },
                      // A friend's chat (#432), in the Chats tab's graph like a group's.
                      { pairId ->
                        if (entry.isResumed) navController.navigate(tab.oneToOneChatRoute(pairId))
                      },
                  )
                }
              }
            }
          }
        }
        composable(tab.detailRoute) { PlaceholderDetailScreen(tab) }
        if (tab in createEventTabs) {
          composable(tab.createEventRoute) {
            // Each action runs once: a second tap while leaving would pop the screen below.
            // onViewEvent takes the event id, so it checks the lifecycle like dropUnlessResumed.
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            createEventContent(
                CreateEventNavigation(
                    onClose = dropUnlessResumed { navController.popBackStack() },
                    onViewEvent = { eventId ->
                      if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        navController.openCreatedEvent(tab, eventId)
                      }
                    },
                    onBackToMap =
                        dropUnlessResumed {
                          // Leave Create Event first, so the tab doesn't come back on the
                          // confirmation when the student returns to it.
                          navController.popBackStack()
                          navController.navigateToTab(Tab.MAP)
                        },
                )
            )
          }
        }
        if (tab == Tab.PROFILE) {
          composable(tab.privacyRoute) { entry ->
            PrivacyRoute(
                student = !association,
                onBack = { if (entry.isResumed) navController.popBackStack() },
                onFullNotice = {
                  if (entry.isResumed) navController.navigate(tab.privacyNoticeRoute)
                },
                onSessionEnded = { deleted ->
                  leaveApp(if (deleted) onAccountDeleted else onLoggedOut)
                },
            )
          }
          composable(tab.privacyNoticeRoute) { entry ->
            FullPrivacyNoticeRoute(onBack = { if (entry.isResumed) navController.popBackStack() })
          }
          // Friends and QR codes are student-only destinations.
          if (!association) {
            composable(tab.friendsRoute) { entry ->
              friendsContent(
                  FriendsNavigation(
                      onBack = { if (entry.isResumed) navController.popBackStack() },
                      onOpenProfile = { uid ->
                        if (entry.isResumed)
                            navController.navigate(tab.profileRouteOf(uid, signedInUid()))
                      },
                      onScan = { if (entry.isResumed) navController.navigate(tab.scanFriendRoute) },
                      onOpenChat = { pairId ->
                        if (entry.isResumed) navController.navigate(tab.oneToOneChatRoute(pairId))
                      },
                  )
              )
            }
            composable(tab.friendCodeRoute) { entry ->
              FriendCodeRoute(
                  onBack = { if (entry.isResumed) navController.popBackStack() },
                  onScan = { if (entry.isResumed) navController.navigate(tab.scanFriendRoute) },
              )
            }
            composable(tab.scanFriendRoute) { entry ->
              ScanFriendRoute(onBack = { if (entry.isResumed) navController.popBackStack() })
            }
            // Its ViewModel belongs to this entry, so logging out (which clears the tab's back
            // stack) never shows the next account the last one's memories.
            composable(tab.memoriesRoute) { entry ->
              memoriesContent(
                  MemoriesNavigation(
                      onBack = { if (entry.isResumed) navController.popBackStack() },
                      onOpenAlbum = { eventId ->
                        if (entry.isResumed) navController.navigate(tab.albumRoute(eventId))
                      },
                      // Straight to the photo: Back returns to Memories, not to the album.
                      onOpenPhoto = { eventId, photoId ->
                        if (entry.isResumed) {
                          navController.navigate(tab.albumPhotoRoute(eventId, photoId))
                        }
                      },
                  )
              )
            }
          }
        }
        if (tab == Tab.CHATS) {
          composable(tab.routeOf(TabAction.SEARCH_CHATS)) { entry ->
            val chatsGraphEntry =
                remember(entry) { navController.getBackStackEntry(Tab.CHATS.route) }
            searchChatsContent(
                SearchChatsNavigation(
                    chatsViewModelStoreOwner = chatsGraphEntry,
                    onBack = { if (entry.isResumed) navController.popBackStack() },
                    onOpenChat = { eventId, groupId ->
                      if (entry.isResumed) {
                        navController.navigate(tab.groupChatRoute(eventId, groupId))
                      }
                    },
                    onOpenOneToOneChat = { pairId ->
                      if (entry.isResumed) navController.navigate(tab.oneToOneChatRoute(pairId))
                    },
                )
            )
          }
        }
        composable(
            tab.eventDetailRoute,
            arguments =
                listOf(
                    navArgument(EventDetailViewModel.EVENT_ID_ARG) { type = NavType.StringType }
                ),
        ) { entry ->
          val id = entry.arguments?.getString(EventDetailViewModel.EVENT_ID_ARG)
          eventDetailContent(
              EventDetailNavigation(
                  onBack = { if (entry.isResumed) navController.popBackStack() },
                  onEdit = {
                    if (entry.isResumed && id != null) {
                      navController.navigate(tab.editEventRoute(id))
                    }
                  },
                  onFindGroup = {
                    if (entry.isResumed && id != null) {
                      navController.navigate(tab.findGroupRoute(id))
                    }
                  },
                  onOpenGroup = {
                    if (!association && entry.isResumed && id != null) {
                      navController.navigate(tab.yourGroupRoute(id))
                    }
                  },
                  onShowEntranceQr = {
                    if (entry.isResumed && id != null) {
                      navController.navigate(tab.entranceQrRoute(id))
                    }
                  },
                  onOpenAlbum = {
                    if (entry.isResumed && id != null) navController.navigate(tab.albumRoute(id))
                  },
                  // Not isResumed: the event may be deleted while a transition runs.
                  onCancelled = {
                    if (navController.currentBackStackEntry == entry) {
                      navController.popBackStack()
                      snackbarHostState.currentSnackbarData?.dismiss()
                      scope.launch { snackbarHostState.showSnackbar(eventCancelled) }
                    }
                  },
              )
          )
        }
        composable(
            tab.entranceQrRoute,
            arguments =
                listOf(
                    navArgument(EventDetailViewModel.EVENT_ID_ARG) { type = NavType.StringType }
                ),
        ) { entry ->
          entranceQrContent { if (entry.isResumed) navController.popBackStack() }
        }
        composable(
            tab.albumRoute,
            arguments =
                listOf(
                    navArgument(EventDetailViewModel.EVENT_ID_ARG) { type = NavType.StringType }
                ),
        ) { entry ->
          val id = entry.arguments?.getString(EventDetailViewModel.EVENT_ID_ARG)
          albumContent(
              { if (entry.isResumed) navController.popBackStack() },
              { photoId ->
                if (entry.isResumed && id != null) {
                  navController.navigate(tab.albumPhotoRoute(id, photoId))
                }
              },
          )
        }
        composable(
            tab.albumPhotoRoute,
            arguments =
                listOf(
                    navArgument(EventDetailViewModel.EVENT_ID_ARG) { type = NavType.StringType },
                    navArgument(AlbumPhotoViewModel.PHOTO_ID_ARG) { type = NavType.StringType },
                ),
        ) { entry ->
          // Not isResumed: a photo with nothing left to show closes itself, maybe while it opens.
          albumPhotoContent {
            if (navController.currentBackStackEntry == entry) navController.popBackStack()
          }
        }
        composable(
            tab.editEventRoute,
            arguments =
                listOf(
                    navArgument(EventDetailViewModel.EVENT_ID_ARG) { type = NavType.StringType }
                ),
        ) { entry ->
          // Not isResumed: Edit event can close itself during its enter transition (an event
          // that can't be read), and must not stay open on a blank screen then.
          editEventContent {
            if (navController.currentBackStackEntry == entry) navController.popBackStack()
          }
        }
        if (!association) {
          composable(
              tab.yourGroupRoute,
              arguments =
                  listOf(
                      navArgument(EventDetailViewModel.EVENT_ID_ARG) { type = NavType.StringType }
                  ),
          ) { entry ->
            yourGroupContent(
                { if (entry.isResumed) navController.popBackStack() },
                { if (navController.currentBackStackEntry == entry) navController.popBackStack() },
                { groupId ->
                  val eventId = entry.arguments?.getString(EventDetailViewModel.EVENT_ID_ARG)
                  if (entry.isResumed && eventId != null) {
                    navController.navigate(tab.groupChatRoute(eventId, groupId))
                  }
                },
                { uid ->
                  if (entry.isResumed)
                      navController.navigate(tab.profileRouteOf(uid, signedInUid()))
                },
            )
          }
          composable(
              tab.studentProfileRoute,
              arguments =
                  listOf(
                      navArgument(StudentProfileViewModel.UID_ARG) { type = NavType.StringType }
                  ),
          ) { entry ->
            studentProfileContent { if (entry.isResumed) navController.popBackStack() }
          }
          composable(tab.myProfileRoute) { entry ->
            myProfileContent(
                { if (entry.isResumed) navController.popBackStack() },
                { if (entry.isResumed) navController.navigate(tab.editProfileRoute) },
            )
          }
          composable(tab.editProfileRoute) { entry ->
            // Only while this screen is the current one, so Back and the save closing it can't both
            // pop (a second pop would leave My profile too).
            editProfileContent {
              if (navController.currentBackStackEntry == entry) navController.popBackStack()
            }
          }
          composable(
              tab.groupChatRoute,
              arguments =
                  listOf(
                      navArgument(EventDetailViewModel.EVENT_ID_ARG) { type = NavType.StringType },
                      navArgument(GroupChatViewModel.GROUP_ID_ARG) { type = NavType.StringType },
                  ),
          ) { entry ->
            groupChatContent(
                { if (entry.isResumed) navController.popBackStack() },
                {
                  val eventId = entry.arguments?.getString(EventDetailViewModel.EVENT_ID_ARG)
                  if (entry.isResumed && eventId != null) {
                    val existing =
                        try {
                          navController.getBackStackEntry(tab.eventDetailRoute)
                        } catch (_: IllegalArgumentException) {
                          null // opened from Chats: no Event detail below this chat
                        }
                    if (
                        existing?.arguments?.getString(EventDetailViewModel.EVENT_ID_ARG) == eventId
                    ) {
                      navController.popBackStack(tab.eventDetailRoute, inclusive = false)
                    } else {
                      navController.navigate(tab.eventDetailRoute(eventId)) {
                        launchSingleTop = true
                      }
                    }
                  }
                },
            )
          }
          // Students only: an association's graph has no one-to-one chat (#365).
          composable(
              tab.oneToOneChatRoute,
              arguments =
                  listOf(
                      navArgument(OneToOneChatViewModel.PAIR_ID_ARG) { type = NavType.StringType }
                  ),
          ) { entry ->
            oneToOneChatContent { if (entry.isResumed) navController.popBackStack() }
          }
        }
        composable(
            tab.findGroupRoute,
            arguments =
                listOf(
                    navArgument(EventDetailViewModel.EVENT_ID_ARG) { type = NavType.StringType }
                ),
        ) { entry ->
          findGroupContent(
              { if (entry.isResumed) navController.popBackStack() },
              { done ->
                // Back on the detail, which then shows the group (#233), say what happened.
                if (navController.currentBackStackEntry == entry) {
                  navController.popBackStack()
                  snackbarHostState.currentSnackbarData?.dismiss()
                  when (done) {
                    FindGroupDone.JOINED -> groupJoinedSnackbarJob = scope.launch {
                          snackbarHostState.showSnackbar(groupJoined)
                        }
                    FindGroupDone.STARTED ->
                        scope.launch { snackbarHostState.showSnackbar(groupStarted) }
                  }
                }
              },
          )
        }
      }
    }
  }
  val topBar: @Composable () -> Unit = {
    // The students' map draws its search where the app bar would be; the association's keeps the
    // bar for its header, like its Events tab.
    if (showBars && !onEventDetail && (association || destination?.route != Tab.MAP.rootRoute)) {
      val label = currentTab.presentation(association).label
      val withHeader =
          association &&
              (destination?.route == Tab.EVENTS.rootRoute ||
                  destination?.route == Tab.MAP.rootRoute)
      AppBar(
          title = stringResource(label),
          action = action,
          onAction = { navController.navigate(currentTab.routeOf(it)) { launchSingleTop = true } },
          header =
              if (withHeader)
                  ({
                    // The top bar is outside the NavHost, where ViewModels would belong to the
                    // Activity and outlive a logout. The Events graph is the start destination, so
                    // it is under the Map tab too, and logout pops it: the next account reads its
                    // own identity.
                    CompositionLocalProvider(
                        LocalViewModelStoreOwner provides
                            navController.getBackStackEntry(Tab.EVENTS.route)
                    ) {
                      associationHeader(label)
                    }
                  })
              else null,
      )
    }
  }
  if (association) {
    AssociationShell(
        navController = navController,
        snackbarHostState = snackbarHostState,
        modifier = modifier,
        routes =
            mapOf(
                AssociationTab.EVENTS to (Tab.EVENTS.route to Tab.EVENTS.rootRoute),
                AssociationTab.MAP to (Tab.MAP.route to Tab.MAP.rootRoute),
                AssociationTab.ORGANIZATION to (Tab.PROFILE.route to Tab.PROFILE.rootRoute),
            ),
        showBottomBar = showBars && !onEventDetail,
        topBar = topBar,
        contentWindowInsets =
            if (onEventDetail) WindowInsets(0) else ScaffoldDefaults.contentWindowInsets,
        useAppTags = true,
        dismissSnackbarOnNavigation = false,
        tabGraphs = tabGraphs,
    )
  } else {
    Scaffold(
        modifier = modifier.testTag(C.Tag.app_shell),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets =
            if (onEventDetail) WindowInsets(0) else ScaffoldDefaults.contentWindowInsets,
        topBar = topBar,
        bottomBar = {
          if (showBars && !onEventDetail) {
            val onTabSelected: (Tab) -> Unit = { navController.navigateToTab(it) }
            // Outside the NavHost, the dot's ViewModel would belong to the Activity and outlive a
            // logout: it belongs to the Events graph, the start destination, which logout pops.
            // Before the graph has an entry, the bar shows without the dot.
            val entry = backStackEntry
            if (entry == null) BottomNavBar(currentTab, tabs, association, false, onTabSelected)
            else {
              val eventsEntry =
                  remember(entry) { navController.getBackStackEntry(Tab.EVENTS.route) }
              CompositionLocalProvider(LocalViewModelStoreOwner provides eventsEntry) {
                BottomNavBar(currentTab, tabs, association, chatsUnread(), onTabSelected)
              }
            }
          }
        },
    ) { padding ->
      NavHost(
          navController = navController,
          startDestination = Tab.EVENTS.route,
          modifier = Modifier.padding(padding).consumeWindowInsets(padding),
          builder = tabGraphs,
      )
    }
  }
}

/**
 * Replaces Create Event with the new event's detail screen, so Back from it returns to [tab] and
 * never to the confirmation or the filled form.
 */
private fun NavHostController.openCreatedEvent(tab: Tab, eventId: String) {
  navigate(tab.eventDetailRoute(eventId)) { popUpTo(tab.createEventRoute) { inclusive = true } }
}

/**
 * True while this destination is the one on screen. A second tap during the transition, when the
 * entry is no longer resumed, must be ignored: a second Back would pop the tab's root too and leave
 * a blank screen, and a second tap on a card would open the detail twice.
 */
private val NavBackStackEntry.isResumed: Boolean
  get() = lifecycle.currentState == Lifecycle.State.RESUMED

/**
 * Shows [tab] with the screen it was on. The other tabs' stacks are saved and removed, so the back
 * stack holds the Events tab (the start destination) and at most one other tab: back from another
 * tab's root goes to Events, and back from the Events root exits. [tab]'s saved stack (or its root)
 * is restored, and selecting the current tab again does not stack a second copy of it.
 */
private fun NavHostController.navigateToTab(tab: Tab) {
  navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
  }
}

/** The tab's app bar: its [title], or [header] in its place when given, and its [action]. */
@Composable
private fun AppBar(
    title: String,
    action: TabAction?,
    onAction: (TabAction) -> Unit,
    header: (@Composable () -> Unit)? = null,
) {
  // Figma: the title starts 20 dp from the left; the action's 22 dp icon ends 31 dp from the right,
  // centred on the title, inside a 48 dp touch target. The bar keeps that height with or without an
  // action, so the content below doesn't move.
  Box(
      modifier =
          Modifier.fillMaxWidth()
              .windowInsetsPadding(WindowInsets.statusBars)
              .padding(start = 20.dp, end = 18.dp, top = 8.dp, bottom = 8.dp)
              .heightIn(min = 48.dp)
  ) {
    if (header != null) {
      // Leaves room for the action, so a long name is cut before it.
      Box(
          Modifier.align(Alignment.CenterStart).padding(end = if (action != null) 56.dp else 0.dp)
      ) {
        header()
      }
    } else {
      Text(
          text = title,
          style = MaterialTheme.typography.headlineMedium,
          modifier = Modifier.align(Alignment.CenterStart).testTag(C.Tag.app_bar_title),
      )
    }
    if (action != null) {
      IconButton(
          onClick = { onAction(action) },
          modifier = Modifier.align(Alignment.CenterEnd).testTag(action.tag),
      ) {
        Icon(
            painter = painterResource(action.icon),
            contentDescription = stringResource(action.label),
            tint = Ink,
        )
      }
    }
  }
}

@Composable
private fun BottomNavBar(
    currentTab: Tab,
    tabs: List<Tab>,
    association: Boolean,
    chatsUnread: Boolean,
    onTabSelected: (Tab) -> Unit,
) {
  val unread = stringResource(R.string.chats_unread_dot)
  // Figma "09 · App shell": a thin border above the bar, dark labels (bold when selected) and Ink3
  // for unselected tabs. The light-red pill and the red selected icon come from the theme.
  Column {
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    NavigationBar(modifier = Modifier.testTag(C.Tag.bottom_nav)) {
      tabs.forEach { tab ->
        val selected = tab == currentTab
        val presentation = tab.presentation(association)
        val dot = tab == Tab.CHATS && chatsUnread
        NavigationBarItem(
            selected = selected,
            onClick = { onTabSelected(tab) },
            icon = {
              Box {
                Icon(
                    painter = painterResource(presentation.icon),
                    contentDescription = null,
                )
                if (dot) UnreadDot(Modifier.align(Alignment.TopEnd))
              }
            },
            label = {
              Text(
                  text = stringResource(presentation.label),
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
              )
            },
            colors =
                NavigationBarItemDefaults.colors(
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    unselectedIconColor = Ink3,
                    unselectedTextColor = Ink3,
                ),
            modifier =
                Modifier.testTag(presentation.tag).semantics { if (dot) stateDescription = unread },
        )
      }
    }
  }
}

/**
 * The Chats icon's dot while a chat is unread (#458, Figma section 28): 10 dp of Accent in a 2 dp
 * ring of the bar's colour, over the icon's top right corner, with no count.
 */
@Composable
private fun UnreadDot(modifier: Modifier = Modifier) {
  Box(
      modifier
          .offset(x = 6.dp, y = (-5).dp)
          .size(14.dp)
          .clip(CircleShape)
          .background(Bg)
          .padding(2.dp)
          .clip(CircleShape)
          .background(Accent)
          .testTag(C.Tag.nav_chats_unread_dot)
  )
}
