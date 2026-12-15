// Contributors: OpenAI Codex (tested selective dismissal of the join confirmation, #408).
// Contributors: Claude (wrote these tests of opening an event's detail from a tab, #112; double
// taps during the transition, after review; Edit event above the detail, #131; Edit event closing
// during its enter transition, #131 review; the detail's Edit and Cancel event, #131); Claude Opus
// 5.5
// (a member's profile and its double taps, #368).
// Contributors: Claude (Opus 5.5, Anthropic) tested opening and leaving Find a group, #233.
// Contributors: Claude Opus 5.5 (tested opening a group member's profile, #368); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude Opus 5.5 (tested your own row opening My profile, #501); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: OpenAI Codex (tested the group roster route and return after leaving, #234).
// Contributors: OpenAI Codex (updated the roster navigation seam for chat, #238).
// Contributors: Claude (Opus 5.5, Anthropic) (tested opening and leaving the Entrance QR, #468);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Gemini 4 Neon (high), under @LucasPintoRicardo's supervision and approval
// (tested popping back to existing Event detail from group chat header, #689).
package com.polysocial.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.validEvent
import com.polysocial.resources.C
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.ui.event.list.EventDaySection
import com.polysocial.ui.event.list.EventsListState
import com.polysocial.ui.event.list.EventsScreen
import com.polysocial.ui.event.list.EventsTags
import com.polysocial.ui.event.list.EventsUiState
import com.polysocial.ui.group.FindGroupDone
import com.polysocial.ui.profile.StudentProfileViewModel
import com.polysocial.ui.theme.PolySocialTheme
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opening an event's detail inside a tab's graph: the real Events list opens it, the detail hides
 * the app shell's bars, and Back returns to the tab it was opened from. The detail itself is a
 * stand-in that shows the event ID it received, since the real one needs Hilt.
 */
@RunWith(AndroidJUnit4::class)
class EventDetailNavigationTest {

  @get:Rule val composeTestRule = createAndroidComposeRule<ComponentActivity>()

  private lateinit var navController: NavHostController

  /** Whether the fake Edit event closes as soon as it opens, like one whose event can't be read. */
  private var editClosesAtOnce = false

  private val zone = ZoneId.of("Europe/Zurich")

  /**
   * An ID with a space and a slash, which only reach the screen intact if the route encodes them.
   */
  private val trickyId = "party 1/2"

  private val events =
      EventsListState.Events(
          listOf(
              EventDaySection(
                  TODAY,
                  listOf(
                      validEvent(title = "Party")
                          .copy(id = trickyId, category = EventCategory.PARTY),
                      validEvent(title = "Climbing")
                          .copy(id = "climbing", category = EventCategory.SPORTS),
                  ),
              )
          ),
          today = TODAY,
          isOffline = false,
      )

  @Before
  fun setUp() {
    composeTestRule.setContent {
      navController = rememberNavController()
      PolySocialTheme {
        AppShell(
            navController = navController,
            signedInUid = { ME },
            eventsContent = { onEventClick ->
              EventsScreen(
                  EventsUiState(events),
                  zone = zone,
                  today = TODAY,
                  onRetry = {},
                  onClearFilters = {},
                  onSearchChange = {},
                  onSelectDate = {},
                  onToggleCategory = {},
                  onClearSheetFilters = {},
                  onSelectDistance = {},
                  onTurnOnLocation = {},
                  onEventClick = onEventClick,
              )
            },
            // The real map needs Hilt and the native renderer; the detail route is what's tested.
            mapContent = { _, _ -> TabRootScreen(Tab.MAP) },
            eventDetailContent = { navigation ->
              val id =
                  navController.currentBackStackEntry
                      ?.arguments
                      ?.getString(EventDetailViewModel.EVENT_ID_ARG)
              Column {
                Button(onClick = navigation.onBack, modifier = Modifier.testTag(DETAIL)) {
                  Text(id.orEmpty(), Modifier.testTag(DETAIL_ID))
                }
                Button(onClick = navigation.onEdit, modifier = Modifier.testTag(DETAIL_EDIT)) {}
                Button(
                    onClick = navigation.onFindGroup,
                    modifier = Modifier.testTag(DETAIL_FIND_GROUP),
                ) {}
                Button(
                    onClick = navigation.onOpenGroup,
                    modifier = Modifier.testTag("open_group_roster"),
                ) {}
                Button(
                    onClick = navigation.onShowEntranceQr,
                    modifier = Modifier.testTag(DETAIL_ENTRANCE_QR),
                ) {}
                Button(
                    onClick = navigation.onCancelled,
                    modifier = Modifier.testTag(DETAIL_CANCELLED),
                ) {}
              }
            },
            editEventContent = { onClose ->
              val id =
                  navController.currentBackStackEntry
                      ?.arguments
                      ?.getString(EventDetailViewModel.EVENT_ID_ARG)
              LaunchedEffect(Unit) { if (editClosesAtOnce) onClose() }
              Button(onClick = onClose, modifier = Modifier.testTag(EDIT)) {
                Text(id.orEmpty(), Modifier.testTag(EDIT_ID))
              }
            },
            entranceQrContent = { onBack ->
              val id =
                  navController.currentBackStackEntry
                      ?.arguments
                      ?.getString(EventDetailViewModel.EVENT_ID_ARG)
              Button(onClick = onBack, modifier = Modifier.testTag(ENTRANCE_QR)) {
                Text(id.orEmpty(), Modifier.testTag(ENTRANCE_QR_ID))
              }
            },
            findGroupContent = { onBack, onDone ->
              val id =
                  navController.currentBackStackEntry
                      ?.arguments
                      ?.getString(EventDetailViewModel.EVENT_ID_ARG)
              Column {
                Button(onClick = onBack, modifier = Modifier.testTag(FIND_GROUP)) {
                  Text(id.orEmpty(), Modifier.testTag(FIND_GROUP_ID))
                }
                Button(
                    onClick = { onDone(FindGroupDone.JOINED) },
                    modifier = Modifier.testTag(FIND_GROUP_JOINED),
                ) {}
                Button(
                    onClick = { onDone(FindGroupDone.STARTED) },
                    modifier = Modifier.testTag(FIND_GROUP_STARTED),
                ) {}
              }
            },
            yourGroupContent = { _, onLeft, openChat, openMember ->
              Column {
                Button(onClick = onLeft, modifier = Modifier.testTag("finish_leave_group")) {
                  Text(
                      navController.currentBackStackEntry
                          ?.arguments
                          ?.getString(EventDetailViewModel.EVENT_ID_ARG)
                          .orEmpty()
                  )
                }
                Button(
                    onClick = { openChat("group 1/2") },
                    modifier = Modifier.testTag("open_chat"),
                ) {}
                Button(
                    onClick = { openMember("student 1/2") },
                    modifier = Modifier.testTag("open_member"),
                ) {}
                Button(onClick = { openMember(ME) }, modifier = Modifier.testTag("open_own_row")) {}
                // Two taps that land before the next frame.
                Button(
                    onClick = {
                      openMember("student 1/2")
                      openMember("student 1/2")
                    },
                    modifier = Modifier.testTag("open_member_twice"),
                ) {}
              }
            },
            studentProfileContent = { onBack ->
              Column {
                Button(onClick = onBack, modifier = Modifier.testTag("student_back")) {
                  Text(
                      navController.currentBackStackEntry
                          ?.arguments
                          ?.getString(StudentProfileViewModel.UID_ARG)
                          .orEmpty()
                  )
                }
                Button(
                    onClick = {
                      onBack()
                      onBack()
                    },
                    modifier = Modifier.testTag("student_back_twice"),
                ) {}
              }
            },
            myProfileContent = { onBack, _ ->
              Button(onClick = onBack, modifier = Modifier.testTag("my_profile_back")) {}
            },
            groupChatContent = { onBack, onOpenEvent ->
              Column {
                Button(onClick = onBack, modifier = Modifier.testTag("chat_back")) {
                  Text(
                      navController.currentBackStackEntry?.arguments?.getString("groupId").orEmpty()
                  )
                }
                Button(onClick = onOpenEvent, modifier = Modifier.testTag("chat_open_event")) {}
              }
            },
        )
      }
    }
  }

  @Test
  fun rosterAndChatOpenFullScreenAndReturnToTheSameEvent() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    composeTestRule.onNodeWithTag("open_group_roster").performClick()
    composeTestRule.onNodeWithTag("finish_leave_group").assertTextEquals(trickyId)
    assertBarsHidden()

    composeTestRule.onNodeWithTag("open_chat").performClick()
    composeTestRule.onNodeWithTag("chat_back").assertTextEquals("group 1/2")
    assertBarsHidden()
    composeTestRule.onNodeWithTag("chat_back").performClick()
    composeTestRule.onNodeWithTag("finish_leave_group").assertTextEquals(trickyId)
    composeTestRule.onNodeWithTag("finish_leave_group").performClick()

    composeTestRule.onNodeWithTag(DETAIL_ID, useUnmergedTree = true).assertTextEquals(trickyId)
  }

  @Test
  fun tappingEventHeaderFromRosterChat_returnsToExistingEventDetail() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    composeTestRule.onNodeWithTag("open_group_roster").performClick()
    composeTestRule.onNodeWithTag("open_chat").performClick()

    composeTestRule.onNodeWithTag("chat_open_event").performClick()

    composeTestRule.onNodeWithTag(DETAIL_ID, useUnmergedTree = true).assertTextEquals(trickyId)
    composeTestRule.onNodeWithTag(DETAIL).performClick()
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).assertIsDisplayed()
  }

  @Test
  fun aMembersProfileOpensFullScreenWithTheirUid_andBackReturnsToTheRoster() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    composeTestRule.onNodeWithTag("open_group_roster").performClick()

    composeTestRule.onNodeWithTag("open_member").performClick()
    composeTestRule.onNodeWithTag("student_back").assertTextEquals("student 1/2")
    assertBarsHidden()
    composeTestRule.onNodeWithTag("student_back").performClick()

    composeTestRule.onNodeWithTag("finish_leave_group").assertTextEquals(trickyId)
    composeTestRule.onNodeWithTag("open_member").performClick()
    pressBack()
    composeTestRule.onNodeWithTag("finish_leave_group").assertTextEquals(trickyId)
  }

  @Test
  fun yourOwnRow_opensMyProfileInTheSameTab_notYourPublicProfile_andBackReturnsToTheRoster() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    composeTestRule.onNodeWithTag("open_group_roster").performClick()

    composeTestRule.onNodeWithTag("open_own_row").performClick()
    composeTestRule.onNodeWithTag("my_profile_back").assertIsDisplayed()
    composeTestRule.onNodeWithTag("student_back").assertDoesNotExist()
    assertEquals(Tab.EVENTS.myProfileRoute, navController.currentDestination?.route)
    assertBarsHidden()

    composeTestRule.onNodeWithTag("my_profile_back").performClick()
    composeTestRule.onNodeWithTag("finish_leave_group").assertTextEquals(trickyId)
    composeTestRule.onNodeWithTag("open_own_row").performClick()
    pressBack()
    composeTestRule.onNodeWithTag("finish_leave_group").assertTextEquals(trickyId)
  }

  @Test
  fun aDoubleTapOnAMember_opensTheirProfileOnce() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    composeTestRule.onNodeWithTag("open_group_roster").performClick()

    composeTestRule.onNodeWithTag("open_member_twice").performClick()
    composeTestRule.onNodeWithTag("student_back").assertTextEquals("student 1/2")

    // One Back is enough: only one profile was opened.
    pressBack()
    composeTestRule.onNodeWithTag("finish_leave_group").assertTextEquals(trickyId)
  }

  @Test
  fun aDoubleTapOnTheProfilesBack_returnsOnlyToTheRoster() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    composeTestRule.onNodeWithTag("open_group_roster").performClick()
    composeTestRule.onNodeWithTag("open_member").performClick()

    composeTestRule.onNodeWithTag("student_back_twice").performClick()

    composeTestRule.onNodeWithTag("finish_leave_group").assertTextEquals(trickyId)
  }

  private fun pressBack() {
    composeTestRule.runOnIdle { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
    composeTestRule.waitForIdle()
  }

  private fun assertBarsHidden() {
    composeTestRule.onAllNodesWithTag(C.Tag.app_bar_title).assertCountEquals(0)
    composeTestRule.onAllNodesWithTag(C.Tag.bottom_nav).assertCountEquals(0)
  }

  private fun assertOnRootOf(tab: Tab) {
    composeTestRule.onAllNodesWithTag(DETAIL).assertCountEquals(0)
    // The map draws floating overlays instead of the app bar (#94).
    if (tab == Tab.MAP) {
      composeTestRule.onAllNodesWithTag(C.Tag.app_bar_title).assertCountEquals(0)
    } else {
      composeTestRule.onNodeWithTag(C.Tag.app_bar_title).assertIsDisplayed()
    }
    composeTestRule.onNodeWithTag(C.Tag.bottom_nav).assertIsDisplayed()
    composeTestRule.onNodeWithTag(tab.navItemTag).assertIsSelected()
  }

  @Test
  fun eventDetailRoutes_areInsideEachTabsGraph_andEncodeTheId() {
    Tab.entries.forEach { tab ->
      assertEquals("${tab.route}/event/{eventId}", tab.eventDetailRoute)
      assertEquals("${tab.route}/event/party%201%2F2", tab.eventDetailRoute(trickyId))
    }
  }

  @Test
  fun tappingAnEventsCard_opensItsDetail_withTheIdIntact_andHidesTheBars() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()

    composeTestRule.onNodeWithTag(DETAIL).assertIsDisplayed()
    composeTestRule.onNodeWithTag(DETAIL_ID, useUnmergedTree = true).assertTextEquals(trickyId)
    assertBarsHidden()
    composeTestRule.runOnIdle {
      assertEquals(Tab.EVENTS.eventDetailRoute, navController.currentDestination?.route)
    }
  }

  @Test
  fun anotherCard_opensTheDetailOfItsOwnEvent() {
    composeTestRule.onNodeWithTag(EventsTags.card("climbing")).performClick()

    composeTestRule.onNodeWithTag(DETAIL_ID, useUnmergedTree = true).assertTextEquals("climbing")
  }

  @Test
  fun systemBack_fromTheDetail_returnsToTheEventsList_withTheBarsBack() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    composeTestRule.onNodeWithTag(DETAIL).assertIsDisplayed()

    pressBack()

    assertOnRootOf(Tab.EVENTS)
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).assertIsDisplayed()
    composeTestRule
        .onNodeWithTag(C.Tag.app_bar_title)
        .assertTextEquals(composeTestRule.activity.getString(Tab.EVENTS.label))
  }

  @Test
  fun theDetailsBackAction_returnsToTheEventsList() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()

    composeTestRule.onNodeWithTag(DETAIL).performClick()

    assertOnRootOf(Tab.EVENTS)
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).assertIsDisplayed()
  }

  @Test
  fun theDetailRoute_worksInsideTheMapTab_andBackReturnsToTheMap() {
    composeTestRule.onNodeWithTag(Tab.MAP.navItemTag).performClick()
    composeTestRule.onNodeWithTag(Tab.MAP.screenTag).assertIsDisplayed()

    composeTestRule.runOnIdle { navController.navigate(Tab.MAP.eventDetailRoute("x")) }

    composeTestRule.onNodeWithTag(DETAIL_ID, useUnmergedTree = true).assertTextEquals("x")
    assertBarsHidden()
    composeTestRule.runOnIdle {
      val entry = navController.currentBackStackEntry!!
      assertEquals(Tab.MAP.eventDetailRoute, entry.destination.route)
      assertEquals(Tab.MAP.route, entry.destination.parent?.route)
      // The Map tab's graph holds the detail above its root, so Back stays in the Map tab.
      navController.getBackStackEntry(Tab.MAP.rootRoute)
    }

    pressBack()

    assertOnRootOf(Tab.MAP)
    composeTestRule.onNodeWithTag(Tab.MAP.screenTag).assertIsDisplayed()
  }

  @Test
  fun aDoubleTapOnTheDetailsBack_returnsOnlyOnce_andNeverEmptiesTheStack() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    composeTestRule.onNodeWithTag(DETAIL).assertIsDisplayed()

    // The second tap lands during the exit transition, before the detail is gone.
    composeTestRule.mainClock.autoAdvance = false
    try {
      composeTestRule.onNodeWithTag(DETAIL).performClick()
      composeTestRule.mainClock.advanceTimeBy(50)
      composeTestRule.onNodeWithTag(DETAIL).performClick()
    } finally {
      composeTestRule.mainClock.autoAdvance = true
    }
    composeTestRule.waitForIdle()

    assertOnRootOf(Tab.EVENTS)
    composeTestRule.runOnIdle {
      assertEquals(Tab.EVENTS.rootRoute, navController.currentDestination?.route)
    }
  }

  @Test
  fun aDoubleTapOnACard_opensTheDetailOnce() {
    composeTestRule.mainClock.autoAdvance = false
    try {
      composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
      composeTestRule.mainClock.advanceTimeBy(50)
      composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    } finally {
      composeTestRule.mainClock.autoAdvance = true
    }
    composeTestRule.waitForIdle()

    pressBack()

    // One Back is enough: only one detail was opened.
    assertOnRootOf(Tab.EVENTS)
  }

  @Test
  fun editEvent_opensAboveTheDetail_fullScreen_andClosingReturnsToTheDetail() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    composeTestRule.onNodeWithTag(DETAIL).assertIsDisplayed()

    composeTestRule.runOnIdle { navController.navigate(Tab.EVENTS.editEventRoute(trickyId)) }

    composeTestRule.onNodeWithTag(EDIT_ID, useUnmergedTree = true).assertTextEquals(trickyId)
    assertBarsHidden()
    composeTestRule.runOnIdle {
      assertEquals(Tab.EVENTS.editEventRoute, navController.currentDestination?.route)
    }

    composeTestRule.onNodeWithTag(EDIT).performClick()

    composeTestRule.onNodeWithTag(DETAIL_ID, useUnmergedTree = true).assertTextEquals(trickyId)
    pressBack()
    assertOnRootOf(Tab.EVENTS)
  }

  @Test
  fun editEvent_closingDuringItsEnterTransition_stillReturnsToTheDetail() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    composeTestRule.onNodeWithTag(DETAIL).assertIsDisplayed()
    editClosesAtOnce = true

    composeTestRule.mainClock.autoAdvance = false
    try {
      composeTestRule.runOnIdle { navController.navigate(Tab.EVENTS.editEventRoute(trickyId)) }
      // Edit event closes in its first frames, long before its enter transition ends.
      composeTestRule.mainClock.advanceTimeByFrame()
      composeTestRule.mainClock.advanceTimeByFrame()
    } finally {
      composeTestRule.mainClock.autoAdvance = true
    }
    composeTestRule.waitForIdle()

    composeTestRule.runOnIdle {
      assertEquals(Tab.EVENTS.eventDetailRoute, navController.currentDestination?.route)
    }
    composeTestRule.onNodeWithTag(DETAIL_ID, useUnmergedTree = true).assertTextEquals(trickyId)
  }

  @Test
  fun theDetailsEdit_opensEditEventForThatEvent() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()

    composeTestRule.onNodeWithTag(DETAIL_EDIT).performClick()

    composeTestRule.onNodeWithTag(EDIT_ID, useUnmergedTree = true).assertTextEquals(trickyId)
    composeTestRule.runOnIdle {
      assertEquals(Tab.EVENTS.editEventRoute, navController.currentDestination?.route)
    }
  }

  @Test
  fun aCancelledEvent_returnsToTheListAndSaysSo() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()

    composeTestRule.onNodeWithTag(DETAIL_CANCELLED).performClick()

    assertOnRootOf(Tab.EVENTS)
    composeTestRule
        .onNodeWithText(composeTestRule.activity.getString(R.string.event_cancelled))
        .assertIsDisplayed()
  }

  @Test
  fun findAGroup_opensAboveTheDetail_fullScreen_forThatEvent_andBackReturnsToTheDetail() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()

    composeTestRule.onNodeWithTag(DETAIL_FIND_GROUP).performClick()

    composeTestRule.onNodeWithTag(FIND_GROUP_ID, useUnmergedTree = true).assertTextEquals(trickyId)
    assertBarsHidden()
    composeTestRule.runOnIdle {
      assertEquals(Tab.EVENTS.findGroupRoute, navController.currentDestination?.route)
    }
    composeTestRule.onNodeWithTag(FIND_GROUP).performClick()
    composeTestRule.onNodeWithTag(DETAIL_ID, useUnmergedTree = true).assertTextEquals(trickyId)
  }

  @Test
  fun theEntranceQr_opensAboveTheDetail_fullScreen_forThatEvent_andBackReturnsToTheDetail() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()

    composeTestRule.onNodeWithTag(DETAIL_ENTRANCE_QR).performClick()

    composeTestRule.onNodeWithTag(ENTRANCE_QR_ID, useUnmergedTree = true).assertTextEquals(trickyId)
    assertBarsHidden()
    composeTestRule.runOnIdle {
      assertEquals(Tab.EVENTS.entranceQrRoute, navController.currentDestination?.route)
    }
    composeTestRule.onNodeWithTag(ENTRANCE_QR).performClick()
    composeTestRule.onNodeWithTag(DETAIL_ID, useUnmergedTree = true).assertTextEquals(trickyId)
  }

  @Test
  fun openingChat_clearsTheJoinConfirmation() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    composeTestRule.onNodeWithTag(DETAIL_FIND_GROUP).performClick()
    composeTestRule.onNodeWithTag(FIND_GROUP_JOINED).performClick()
    val joined = composeTestRule.activity.getString(R.string.find_group_joined)
    composeTestRule.onNodeWithText(joined).assertIsDisplayed()

    composeTestRule.onNodeWithTag("open_group_roster").performClick()
    composeTestRule.onNodeWithTag("open_chat").performClick()

    composeTestRule.onNodeWithTag("chat_back").assertIsDisplayed()
    composeTestRule.onNodeWithText(joined).assertDoesNotExist()
  }

  @Test
  fun openingChat_keepsTheGroupStartedConfirmation() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    composeTestRule.onNodeWithTag(DETAIL_FIND_GROUP).performClick()
    composeTestRule.onNodeWithTag(FIND_GROUP_STARTED).performClick()
    val started = composeTestRule.activity.getString(R.string.find_group_started)
    composeTestRule.onNodeWithText(started).assertIsDisplayed()

    composeTestRule.onNodeWithTag("open_group_roster").performClick()
    composeTestRule.onNodeWithTag("open_chat").performClick()

    composeTestRule.onNodeWithTag("chat_back").assertIsDisplayed()
    composeTestRule.onNodeWithText(started).assertIsDisplayed()
  }

  @Test
  fun joiningOrStartingAGroup_returnsToTheDetailAndSaysSo() {
    composeTestRule.onNodeWithTag(EventsTags.card(trickyId)).performClick()
    for ((button, text) in
        listOf(
            FIND_GROUP_JOINED to R.string.find_group_joined,
            FIND_GROUP_STARTED to R.string.find_group_started,
        )) {
      composeTestRule.onNodeWithTag(DETAIL_FIND_GROUP).performClick()

      composeTestRule.onNodeWithTag(button).performClick()

      composeTestRule.onNodeWithTag(DETAIL_ID, useUnmergedTree = true).assertTextEquals(trickyId)
      composeTestRule.onNodeWithText(composeTestRule.activity.getString(text)).assertIsDisplayed()
    }
  }

  private companion object {
    /** The signed-in student's UID, with a slash so its route must encode it. */
    const val ME = "me 1/2"
    const val DETAIL = "fake_event_detail"
    const val DETAIL_ID = "fake_event_detail_id"
    const val EDIT = "fake_edit_event"
    const val EDIT_ID = "fake_edit_event_id"
    const val DETAIL_EDIT = "fake_event_detail_edit"
    const val DETAIL_CANCELLED = "fake_event_detail_cancelled"
    const val DETAIL_FIND_GROUP = "fake_event_detail_find_group"
    const val DETAIL_ENTRANCE_QR = "fake_event_detail_entrance_qr"
    const val ENTRANCE_QR = "fake_entrance_qr"
    const val ENTRANCE_QR_ID = "fake_entrance_qr_id"
    const val FIND_GROUP = "fake_find_group"
    const val FIND_GROUP_ID = "fake_find_group_id"
    const val FIND_GROUP_JOINED = "fake_find_group_joined"
    const val FIND_GROUP_STARTED = "fake_find_group_started"
  }
}

private val TODAY = LocalDate.of(2026, 10, 11)
