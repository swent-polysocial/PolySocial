// Contributors: OpenAI Codex (removed the deferred Events action for M3, #381).
// Contributors: Claude (Opus 5.5, Anthropic) (the Memories route, #394); Konstantinos Perdikeas
// (directed, reviewed and owns it).
// Contributors: OpenAI Codex (6.2 Sol, high; Friends destination, #360).
// Contributors: Claude Opus 5.5 (the Scan a friend's code route, #359); Konstantinos Perdikeas
// (directed, reviewed and owns it).
// Contributors: OpenAI Codex (account-specific tab presentation, #140).
// Contributors: Claude (tab definitions for the bottom navigation, #41; loading messages, #43;
// per-tab routes, #42; Create Event route, #110; app bar actions, #84; event detail route, #112;
// placeholder detail doc after "View event" moved to the event detail, #211; Edit event route,
// #131; the map's Details open the event detail, #112; Find a group route, #233).
// Contributors: OpenAI Codex (Profile privacy and full-notice routes, #103).
// Contributors: OpenAI Codex (added the student group roster route, #234).
// Contributors: Claude Opus 5.5 (the My friend code route, #339); Konstantinos Perdikeas
// (directed, reviewed and owns it).
// Contributors: OpenAI Codex (added the chat route beneath the roster, #238).
// Contributors: Claude Opus 5.5 (a student's public profile route, #368); Konstantinos Perdikeas
// (directed, reviewed and owns it).
// Contributors: Claude (Sonnet 5.5, Anthropic) (My profile and Edit profile routes; no Profile
// action, #495).
// Contributors: Claude (Opus 5.5, Anthropic) (the one-to-one chat route, #431).
// Contributors: Claude (Opus 5.5, Anthropic) (the organizer's way to the Entrance QR, #468);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude Opus 5.5 (your own UID opens My profile, #501); Konstantinos Perdikeas
// (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the album's route, #426); Konstantinos Perdikeas
// (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the album photo route, #426); Konstantinos Perdikeas
// (directed, reviewed and owns it).
package com.polysocial.ui.navigation

import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.polysocial.R
import com.polysocial.resources.C
import com.polysocial.ui.chat.GroupChatViewModel
import com.polysocial.ui.chat.OneToOneChatViewModel
import com.polysocial.ui.event.album.AlbumPhotoViewModel
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.ui.profile.StudentProfileViewModel

/**
 * The four top-level tabs of the app, in the order they appear in the bottom navigation bar.
 *
 * @property route Navigation route of the tab's own graph, which holds its back stack.
 * @property label Tab name, shown in the bottom bar and as the app bar title.
 * @property icon Icon shown in the bottom bar and on the tab's placeholder screen.
 * @property loadingMessage Message of the shared loading state while the tab's content loads.
 * @property navItemTag Test tag of the tab's bottom bar item.
 * @property screenTag Test tag of the tab's root screen.
 * @property action Action on the right of the tab's app bar, or null when Figma has none.
 */
enum class Tab(
    val route: String,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    @StringRes val loadingMessage: Int,
    val navItemTag: String,
    val screenTag: String,
    val action: TabAction?,
) {
  EVENTS(
      "events",
      R.string.tab_events,
      R.drawable.ic_tab_events,
      R.string.loading_events,
      C.Tag.nav_item_events,
      C.Tag.screen_events,
      null,
  ),
  MAP(
      "map",
      R.string.tab_map,
      R.drawable.ic_tab_map,
      R.string.loading_map,
      C.Tag.nav_item_map,
      C.Tag.screen_map,
      null,
  ),
  CHATS(
      "chats",
      R.string.tab_chats,
      R.drawable.ic_tab_chats,
      R.string.loading_chats,
      C.Tag.nav_item_chats,
      C.Tag.screen_chats,
      TabAction.SEARCH_CHATS,
  ),
  PROFILE(
      "profile",
      R.string.tab_profile,
      R.drawable.ic_tab_profile,
      R.string.loading_profile,
      C.Tag.nav_item_profile,
      C.Tag.screen_profile,
      null,
  );

  /** Route of the tab's root screen, the start destination of its graph. */
  val rootRoute: String
    get() = "$route/root"

  /**
   * Route of the tab's placeholder detail screen, one level below its root. Events, including the
   * map preview's "Details" (#112), open [eventDetailRoute] instead.
   */
  val detailRoute: String
    get() = "$route/detail"

  /** Route of Create Event inside the tab's graph, so Close and Back return to the tab. */
  val createEventRoute: String
    get() = "$route/create-event"

  /** Route of the screen [action] opens, one level below the tab's root. */
  fun routeOf(action: TabAction): String = "$route/${action.path}"

  /** The read-only privacy summary in the Profile graph (#103). */
  val privacyRoute: String
    get() = "$route/privacy"

  /** The bundled full notice, reached from the Profile privacy summary (#103). */
  val privacyNoticeRoute: String
    get() = "$route/privacy/notice"

  /** The student's friends and requests from Profile (#360). */
  val friendsRoute: String
    get() = "$route/friends"

  /** The student's own friend QR code in the Profile graph (#339). */
  val friendCodeRoute: String
    get() = "$route/friend-code"

  /** Scan a friend's code, opened from My friend code (#359). */
  val scanFriendRoute: String
    get() = "$route/friend-code/scan"

  /** The photos of the student's past events, from the Profile tab's Memories row (#394). */
  val memoriesRoute: String
    get() = "$route/memories"

  /** Test tag of the tab's placeholder detail screen. */
  val detailTag: String
    get() = "detail_$route"

  /**
   * Route pattern of an event's detail screen inside this tab's graph, so opening an event keeps
   * the tab selected and Back returns to where it was opened (Events list, map, "View event").
   */
  val eventDetailRoute: String
    get() = "$route/event/{${EventDetailViewModel.EVENT_ID_ARG}}"

  /** The route that opens the detail of the event [eventId] inside this tab. */
  fun eventDetailRoute(eventId: String): String = "$route/event/${Uri.encode(eventId)}"

  /**
   * Route pattern of Edit event (#131), one level below the event's detail in this tab's graph, so
   * closing or saving returns to the detail.
   */
  val editEventRoute: String
    get() = "$eventDetailRoute/edit"

  /** The route that opens Edit event for the event [eventId] inside this tab. */
  fun editEventRoute(eventId: String): String = "${eventDetailRoute(eventId)}/edit"

  /**
   * Route pattern of Find a group (#233), one level below the event's detail in this tab's graph,
   * so leaving it returns to the detail.
   */
  val findGroupRoute: String
    get() = "$eventDetailRoute/groups"

  /** The route that opens Find a group for the event [eventId] inside this tab. */
  fun findGroupRoute(eventId: String): String = "${eventDetailRoute(eventId)}/groups"

  /**
   * The organizer's Entrance QR (#468), one level below the event's detail in this tab's graph, so
   * Back returns to the detail.
   */
  val entranceQrRoute: String
    get() = "$eventDetailRoute/entrance-qr"

  /** The route that opens the Entrance QR of the event [eventId] inside this tab. */
  fun entranceQrRoute(eventId: String): String = "${eventDetailRoute(eventId)}/entrance-qr"

  /**
   * The event's album (#426), one level below its detail in this tab's graph, so Back returns to
   * the detail.
   */
  val albumRoute: String
    get() = "$eventDetailRoute/album"

  /** The route that opens the album of the event [eventId] inside this tab. */
  fun albumRoute(eventId: String): String = "${eventDetailRoute(eventId)}/album"

  /** A photo of the album, full screen (#426), one level below the album, so Back returns to it. */
  val albumPhotoRoute: String
    get() = "$albumRoute/photo/{${AlbumPhotoViewModel.PHOTO_ID_ARG}}"

  /** The route that opens the photo [photoId] of the event [eventId]'s album inside this tab. */
  fun albumPhotoRoute(eventId: String, photoId: String): String =
      "${albumRoute(eventId)}/photo/${Uri.encode(photoId)}"

  /** The student's current group, under the event detail in the same tab. */
  val yourGroupRoute: String
    get() = "$eventDetailRoute/my-group"

  fun yourGroupRoute(eventId: String): String = "${eventDetailRoute(eventId)}/my-group"

  /** A specific group's chat, one screen above the student's roster. */
  val groupChatRoute: String
    get() = "$yourGroupRoute/chat/{${GroupChatViewModel.GROUP_ID_ARG}}"

  fun groupChatRoute(eventId: String, groupId: String): String =
      "${yourGroupRoute(eventId)}/chat/${Uri.encode(groupId)}"

  /**
   * The chat with a friend (#431), by the pair's ID, in this tab's graph: opened from Friends in
   * Profile, and from the Chats list (#432), so Back returns there.
   */
  val oneToOneChatRoute: String
    get() = "$route/chat/{${OneToOneChatViewModel.PAIR_ID_ARG}}"

  fun oneToOneChatRoute(pairId: String): String = "$route/chat/${Uri.encode(pairId)}"

  /**
   * A student's public profile (#368), by UID, in this tab's graph so Back returns to the screen
   * that opened it: a group member's row or a friend's row.
   */
  val studentProfileRoute: String
    get() = "$route/student/{${StudentProfileViewModel.UID_ARG}}"

  fun studentProfileRoute(uid: String): String = "$route/student/${Uri.encode(uid)}"

  /**
   * The signed-in student's own profile as other students see it (#495), in this tab's graph like
   * [studentProfileRoute], so it can be opened from any tab and Back returns to where it came from.
   */
  val myProfileRoute: String
    get() = "$route/me"

  /**
   * The profile [uid] opens in this tab (#501): [myProfileRoute] for the signed-in student's own
   * [signedInUid], so they never see themselves as another student, and [studentProfileRoute]
   * otherwise. Every screen that opens a profile by UID goes through it, so none checks on its own.
   */
  fun profileRouteOf(uid: String, signedInUid: String?): String =
      if (uid == signedInUid) myProfileRoute else studentProfileRoute(uid)

  /** Edit profile (#235), opened from My profile: its Save and Back return there. */
  val editProfileRoute: String
    get() = "$route/me/edit"
}

/** Labels, icons and tags for a tab in the current account's shell. */
internal data class TabPresentation(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    val tag: String,
)

internal fun Tab.presentation(association: Boolean): TabPresentation =
    if (association && this == Tab.PROFILE)
        TabPresentation(
            R.string.tab_organization,
            R.drawable.ic_organization,
            C.Tag.nav_item_organization,
        )
    else TabPresentation(label, icon, navItemTag)
