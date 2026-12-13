// Contributors: Claude (wrote these tests; opening the location picker and its result, #111; the
// ViewModel's navigation arguments, #131; the organizer's repositories, #134).
// Contributors: Claude (Opus 5.5, Anthropic) (the co-organizer repositories, #370).
// Contributors: Claude (Opus 5.5, Anthropic) (the "Couldn't connect" wording, #652); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.create

import android.app.Application
import android.os.Looper
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.association.FakeAssociationRepository
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.CreateEventResult
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.MAX_DESCRIPTION_LENGTH
import com.polysocial.model.event.MAX_TITLE_LENGTH
import com.polysocial.model.geocoding.FakeGeocodingService
import com.polysocial.model.geocoding.Place
import com.polysocial.model.geocoding.ReverseGeocodeResult
import com.polysocial.model.location.FakeLocationService
import com.polysocial.model.registration.FakeRegistrationRepository
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.resources.C
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * UI tests for the Create Event screen (#46). The date and time pickers open dialogs, so the tests
 * set those values through the ViewModel and drive everything else through the UI. The location
 * picker (#111) is the real one, with fake geocoding, location and map.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class CreateEventScreenTest {

  @get:Rule val composeTestRule = createComposeRule()

  private val repository = FakeEventRepository(now = FORM_NOW)
  private val viewModel =
      CreateEventViewModel(
          repository,
          Clock.fixed(FORM_NOW, ZURICH),
          SavedStateHandle(),
          FakeAuthRepository(),
          FakeUserProfileRepository(),
          FakeAssociationRepository(),
          FakeRegistrationRepository(),
          FakePublicProfileRepository(),
      )

  private var closed = false
  private var viewedEventId: String? = null
  private var backToMap = false
  private var leftWithBack = false
  private lateinit var backDispatcher: OnBackPressedDispatcher

  @Before
  fun showScreen() {
    composeTestRule.setContent {
      // Stands in for the navigation, which handles Back unless the screen blocks it.
      BackHandler { leftWithBack = true }
      backDispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
      CreateEventScreen(
          viewModel = viewModel,
          onClose = { closed = true },
          onViewEvent = { viewedEventId = it },
          onBackToMap = { backToMap = true },
          locationPicker = { session, initial, onBack, onPicked ->
            pickerSessions += session
            LocationPickerRoute(
                initial = initial,
                onBack = onBack,
                onPicked = onPicked,
                viewModel =
                    remember(session) { LocationPickerViewModel(geocoding, FakeLocationService()) },
                renderer = { _, onCenterSettled, _, _ -> settleMap = onCenterSettled },
            )
          },
      )
    }
  }

  private fun node(tag: String) = composeTestRule.onNodeWithTag(tag)

  private val geocoding =
      FakeGeocodingService(reverseResult = ReverseGeocodeResult.Found(LEARNING_CENTER))
  private val pickerSessions = mutableListOf<Int>()

  /** What the fake map reports when it stops moving, as a drag or a tap would. */
  private var settleMap: ((Coordinates) -> Unit)? = null

  /** Lets the picker's address lookup run: it waits for the map to settle first. */
  private fun settle() {
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SETTLE_MILLIS))
    composeTestRule.waitForIdle()
  }

  private fun error(error: CreateEventFormError) = C.Tag.createEventError(error.name)

  private fun form() = viewModel.uiState.value.form

  /** A field outlined in red, which also tells TalkBack it needs a change. */
  private val isOutlinedAsAnError = SemanticsMatcher.keyIsDefined(SemanticsProperties.Error)

  /** Picks the category, date, start time and location, which open dialogs or another screen. */
  private fun pickDateTimeAndLocation(date: LocalDate = LocalDate.of(2026, 10, 10)) {
    composeTestRule.runOnIdle {
      viewModel.onCategorySelect(EventCategory.STUDY)
      viewModel.onDatePick(date)
      viewModel.onStartTimePick(LocalTime.of(14, 0))
      viewModel.onLocationPick(ROLEX)
    }
  }

  private fun submit() {
    node(C.Tag.create_event_submit).performClick()
    composeTestRule.waitForIdle()
  }

  @Test
  fun aStudentCanCreateAPrivateEvent() {
    node(C.Tag.create_event_title).performTextInput("Study together")
    pickDateTimeAndLocation()

    node(C.Tag.create_event_submit).assertTextContains("Create private event")
    submit()

    node(C.Tag.event_created_screen).assertIsDisplayed()
    assertTrue(repository.events.single().isPrivate)
  }

  @Test
  fun aStudentCanCreateAPublicEvent() {
    node(C.Tag.create_event_title).performTextInput("Football on the lawn")
    pickDateTimeAndLocation()
    node(C.Tag.create_event_public).performScrollTo().performClick()

    node(C.Tag.create_event_submit).assertTextContains("Create public event")
    submit()

    node(C.Tag.event_created_screen).assertIsDisplayed()
    assertFalse(repository.events.single().isPrivate)
  }

  @Test
  fun aMissingTitle_blocksSubmitWithAnInlineError() {
    pickDateTimeAndLocation()

    submit()

    node(C.Tag.createEventError(CreateEventFormError.MISSING_TITLE.name))
        .performScrollTo()
        .assertIsDisplayed()
        .assertTextContains("Add a title")
    node(C.Tag.create_event_submit).assertIsNotEnabled()
    assertTrue(repository.events.isEmpty())
  }

  @Test
  fun aPastDate_blocksSubmitWithAnInlineError() {
    node(C.Tag.create_event_title).performTextInput("Study together")
    pickDateTimeAndLocation(date = LocalDate.of(2026, 10, 6))

    submit()

    node(C.Tag.createEventError(CreateEventFormError.START_IN_PAST.name))
        .performScrollTo()
        .assertIsDisplayed()
        .assertTextContains("Pick a date in the future")
    node(C.Tag.create_event_date).assert(isOutlinedAsAnError)
    node(C.Tag.create_event_start).assert(!isOutlinedAsAnError)
    assertTrue(repository.events.isEmpty())
  }

  @Test
  fun aStartTimeThatHasPassedToday_pointsAtTheStartTime() {
    node(C.Tag.create_event_title).performTextInput("Study together")
    pickDateTimeAndLocation(date = LocalDate.ofInstant(FORM_NOW, ZURICH))
    composeTestRule.runOnIdle { viewModel.onStartTimePick(LocalTime.of(9, 0)) }

    submit()

    node(error(CreateEventFormError.START_IN_PAST))
        .performScrollTo()
        .assertTextContains("Pick a start time later than now")
    node(C.Tag.create_event_start).assert(isOutlinedAsAnError)
    node(C.Tag.create_event_date).assert(!isOutlinedAsAnError)
    assertTrue(repository.events.isEmpty())
  }

  @Test
  fun aMissingStartTime_outlinesTheStartTimeOnly() {
    composeTestRule.runOnIdle { viewModel.onDatePick(LocalDate.of(2026, 10, 10)) }

    submit()

    node(error(CreateEventFormError.MISSING_DATE)).performScrollTo().assertIsDisplayed()
    node(C.Tag.create_event_start).assert(isOutlinedAsAnError)
    node(C.Tag.create_event_date).assert(!isOutlinedAsAnError)
  }

  @Test
  fun submitting_callsCreateEventWithTheMappedFields() {
    node(C.Tag.create_event_title).performTextInput("Board games night")
    node(C.Tag.create_event_description).performTextInput("Bring a game")
    node(C.Tag.createEventCategory(EventCategory.PARTY.name)).performScrollTo().performClick()
    node(C.Tag.create_event_capacity).performScrollTo().performTextInput("12")
    composeTestRule.runOnIdle {
      viewModel.onDatePick(LocalDate.of(2026, 10, 10))
      viewModel.onStartTimePick(LocalTime.of(22, 0))
      viewModel.onEndTimePick(LocalTime.of(2, 0))
      viewModel.onLocationPick(ROLEX)
    }

    submit()

    val saved = repository.events.single()
    assertEquals("Board games night", saved.title)
    assertEquals("Bring a game", saved.description)
    assertEquals(EventCategory.PARTY, saved.category)
    assertEquals(ROLEX.coordinates, saved.location)
    assertEquals(Instant.parse("2026-10-10T20:00:00Z"), saved.startTime)
    assertEquals(Instant.parse("2026-10-11T00:00:00Z"), saved.endTime)
    assertEquals(12, saved.capacity)
    assertTrue(saved.isPrivate)
    assertEquals(repository.currentUid, saved.createdBy)
  }

  @Test
  fun anEndBeforeTheStart_showsPlusOneDay() {
    composeTestRule.runOnIdle {
      viewModel.onStartTimePick(LocalTime.of(22, 0))
      viewModel.onEndTimePick(LocalTime.of(2, 0))
    }

    node(C.Tag.create_event_end_next_day).performScrollTo().assertTextContains("+1 day")
  }

  @Test
  fun offline_showsTheBannerAndTryAgainWorks() {
    node(C.Tag.create_event_title).performTextInput("Study together")
    pickDateTimeAndLocation()
    repository.failure = CreateEventResult.NetworkError

    submit()

    node(C.Tag.create_event_failure).assertIsDisplayed()
    // A network error may be a slow server, not only no connection (#652).
    composeTestRule
        .onNodeWithText("Couldn't connect. Your details are kept, so try again.")
        .assertIsDisplayed()
    node(C.Tag.create_event_submit).assertTextContains("Try again").assertIsEnabled()

    repository.failure = null
    submit()

    node(C.Tag.event_created_screen).assertIsDisplayed()
  }

  @Test
  fun whileSaving_theFormIsLockedUntilTheEventIsCreated() {
    node(C.Tag.create_event_title).performTextInput("Study together")
    pickDateTimeAndLocation()
    val save = CompletableDeferred<Unit>()
    repository.pending = save

    submit()

    node(C.Tag.create_event_submit).assertTextContains("Creating event…").assertIsNotEnabled()
    node(C.Tag.create_event_title).assertIsNotEnabled()
    node(C.Tag.create_event_public).performScrollTo().assertIsNotEnabled()
    node(C.Tag.create_event_close).assertIsNotEnabled()
    composeTestRule.runOnIdle { backDispatcher.onBackPressed() }
    assertFalse(leftWithBack)
    assertTrue(repository.events.isEmpty())

    save.complete(Unit)
    composeTestRule.waitForIdle()

    node(C.Tag.event_created_screen).assertIsDisplayed()
    assertEquals(1, repository.events.size)
  }

  @Test
  fun theConfirmation_opensTheEventOrGoesBackToTheMap() {
    node(C.Tag.create_event_title).performTextInput("Study together")
    pickDateTimeAndLocation()
    submit()

    node(C.Tag.event_created_view_event).performClick()
    node(C.Tag.event_created_back_to_map).performClick()

    assertEquals("event-1", viewedEventId)
    assertTrue(backToMap)
  }

  @Test
  fun visibility_canSwitchBackToPrivate() {
    node(C.Tag.create_event_public).performScrollTo().performClick()
    node(C.Tag.create_event_private).performScrollTo().performClick()

    node(C.Tag.create_event_submit).assertTextContains("Create private event")
  }

  @Test
  fun anUnexpectedFailure_showsTheGenericMessage() {
    node(C.Tag.create_event_title).performTextInput("Study together")
    pickDateTimeAndLocation()
    repository.failure = CreateEventResult.UnexpectedError

    submit()

    composeTestRule.onNodeWithText("Something went wrong", substring = true).assertIsDisplayed()
  }

  @Test
  fun submittingAnEmptyForm_showsTheCategoryDateAndLocationErrors() {
    submit()

    node(error(CreateEventFormError.MISSING_CATEGORY))
        .performScrollTo()
        .assertTextContains("Pick a category")

    node(error(CreateEventFormError.MISSING_DATE))
        .performScrollTo()
        .assertTextContains("Pick a date and a start time")
    node(C.Tag.create_event_date).assert(isOutlinedAsAnError)
    node(C.Tag.create_event_start).assert(isOutlinedAsAnError)
    node(error(CreateEventFormError.MISSING_LOCATION))
        .performScrollTo()
        .assertTextContains("Pick a location")
  }

  @Test
  fun tooLongTextAndASmallCapacity_showInlineErrors() {
    node(C.Tag.create_event_title).performTextInput("a".repeat(MAX_TITLE_LENGTH + 1))
    node(C.Tag.create_event_description).performTextInput("a".repeat(MAX_DESCRIPTION_LENGTH + 1))
    node(C.Tag.create_event_capacity).performScrollTo().performTextInput("1")

    node(error(CreateEventFormError.TITLE_TOO_LONG))
        .performScrollTo()
        .assertTextContains("Use at most 80 characters")
    node(error(CreateEventFormError.DESCRIPTION_TOO_LONG))
        .performScrollTo()
        .assertTextContains("Use at most 5000 characters")
    node(error(CreateEventFormError.CAPACITY_TOO_SMALL))
        .performScrollTo()
        .assertTextContains("Enter at least 2 people")
  }

  @Test
  fun aCapacityThatIsNotAWholeNumber_showsItsOwnError() {
    node(C.Tag.create_event_capacity).performScrollTo().performTextInput("2.5")

    node(error(CreateEventFormError.CAPACITY_NOT_A_NUMBER))
        .performScrollTo()
        .assertTextContains("Enter a whole number")
    node(error(CreateEventFormError.CAPACITY_TOO_SMALL)).assertDoesNotExist()
  }

  @Test
  fun anEndEqualToTheStart_showsAnInlineError() {
    pickDateTimeAndLocation()
    composeTestRule.runOnIdle { viewModel.onEndTimePick(LocalTime.of(14, 0)) }

    node(error(CreateEventFormError.END_SAME_AS_START))
        .performScrollTo()
        .assertTextContains("The end time must differ from the start time")
  }

  @Test
  fun theDateDialog_setsThePickedDate() {
    composeTestRule.runOnIdle { viewModel.onDatePick(LocalDate.of(2026, 10, 10)) }

    node(C.Tag.create_event_date).performScrollTo().performClick()
    composeTestRule
        .onAllNodes(hasText("October 15", substring = true) and hasClickAction())
        .onFirst()
        .performClick()
    node(C.Tag.create_event_dialog_confirm).performClick()

    composeTestRule.runOnIdle { assertEquals(LocalDate.of(2026, 10, 15), form().date) }
  }

  @Test
  fun theDate_showsItsYearOnlyWhenItIsNotThisYear() {
    composeTestRule.runOnIdle { viewModel.onDatePick(LocalDate.of(2026, 10, 10)) }
    node(C.Tag.create_event_date).assertTextEquals("Sat 10 Oct")

    composeTestRule.runOnIdle { viewModel.onDatePick(LocalDate.of(2027, 1, 8)) }
    node(C.Tag.create_event_date).assertTextEquals("8 Jan 2027")
  }

  @Test
  fun theDateDialog_withoutASelection_justCloses() {
    node(C.Tag.create_event_date).performScrollTo().performClick()
    node(C.Tag.create_event_dialog_confirm).performClick()

    node(C.Tag.create_event_dialog_confirm).assertDoesNotExist()
    composeTestRule.runOnIdle { assertNull(form().date) }
  }

  @Test
  fun theStartTimeDialog_setsTheStartTime() {
    node(C.Tag.create_event_start).performScrollTo().performClick()
    node(C.Tag.create_event_dialog_confirm).performClick()

    composeTestRule.runOnIdle { assertEquals(LocalTime.of(18, 0), form().startTime) }
  }

  @Test
  fun theEndTimeDialog_setsTheEndTimeAndOffersNoClearWithoutOne() {
    node(C.Tag.create_event_end).performScrollTo().performClick()
    node(C.Tag.create_event_dialog_clear).assertDoesNotExist()
    node(C.Tag.create_event_dialog_confirm).performClick()

    composeTestRule.runOnIdle { assertEquals(LocalTime.of(18, 0), form().endTime) }
  }

  @Test
  fun cancellingTheEndTimeDialog_keepsTheEndTime() {
    composeTestRule.runOnIdle { viewModel.onEndTimePick(LocalTime.of(20, 0)) }

    node(C.Tag.create_event_end).performScrollTo().performClick()
    node(C.Tag.create_event_dialog_dismiss).assertTextContains("Cancel").performClick()

    node(C.Tag.create_event_dialog_dismiss).assertDoesNotExist()
    composeTestRule.runOnIdle { assertEquals(LocalTime.of(20, 0), form().endTime) }
  }

  @Test
  fun clearingTheEndTime_removesIt() {
    composeTestRule.runOnIdle { viewModel.onEndTimePick(LocalTime.of(20, 0)) }

    node(C.Tag.create_event_end).performScrollTo().performClick()
    node(C.Tag.create_event_dialog_clear).assertTextContains("Clear end time").performClick()

    node(C.Tag.create_event_dialog_clear).assertDoesNotExist()
    composeTestRule.runOnIdle { assertNull(form().endTime) }
  }

  @Test
  fun cancellingTheDialogs_changesNothing() {
    node(C.Tag.create_event_date).performScrollTo().performClick()
    node(C.Tag.create_event_dialog_dismiss).performClick()
    node(C.Tag.create_event_start).performScrollTo().performClick()
    node(C.Tag.create_event_dialog_dismiss).assertTextContains("Cancel").performClick()

    node(C.Tag.create_event_dialog_dismiss).assertDoesNotExist()
    composeTestRule.runOnIdle {
      assertNull(form().date)
      assertNull(form().startTime)
    }
  }

  @Test
  fun back_leavesTheScreenWhenNotSaving() {
    composeTestRule.runOnIdle { backDispatcher.onBackPressed() }

    assertTrue(leftWithBack)
  }

  @Test
  fun close_callsItsCallback() {
    node(C.Tag.create_event_close).performClick()

    assertTrue(closed)
  }

  @Test
  fun closeAfterEditing_confirmsDiscard_keepEditingRetainsInput_andDiscardCloses() {
    node(C.Tag.create_event_title).performTextInput("Analysis III review")

    node(C.Tag.create_event_close).performClick()

    assertFalse(closed)
    composeTestRule.onNodeWithText("Discard this event?").assertIsDisplayed()
    composeTestRule.onNodeWithText("Your event details won't be saved.").assertIsDisplayed()
    node(C.Tag.create_event_discard_keep).assertTextEquals("Keep editing").performClick()

    composeTestRule.onNodeWithText("Discard this event?").assertDoesNotExist()
    assertFalse(closed)
    node(C.Tag.create_event_title).assertTextContains("Analysis III review")

    node(C.Tag.create_event_close).performClick()
    node(C.Tag.create_event_discard_confirm).assertTextEquals("Discard").performClick()
    node(C.Tag.create_event_discard_confirm).assertDoesNotExist()

    assertTrue(closed)
  }

  @Test
  fun backAfterEditing_confirmsDiscard_andDiscardCloses() {
    node(C.Tag.create_event_title).performTextInput("Analysis III review")

    composeTestRule.runOnIdle { backDispatcher.onBackPressed() }

    assertFalse(leftWithBack)
    assertFalse(closed)
    composeTestRule.onNodeWithText("Discard this event?").assertIsDisplayed()

    node(C.Tag.create_event_discard_confirm).performClick()
    node(C.Tag.create_event_discard_confirm).assertDoesNotExist()

    assertTrue(closed)
  }

  @Test
  fun closeAfterRevertingEdit_closesImmediatelyWithoutConfirmation() {
    node(C.Tag.create_event_title).performTextInput("Temp")
    node(C.Tag.create_event_title).performTextReplacement("")

    node(C.Tag.create_event_close).performClick()

    composeTestRule.onNodeWithText("Discard this event?").assertDoesNotExist()
    assertTrue(closed)
  }

  @Test
  fun locationField_opensThePicker_andUseThisLocationFillsTheFieldWithThePin() {
    node(C.Tag.create_event_location).performScrollTo().performClick()
    node(LocationPickerTags.SCREEN).assertIsDisplayed()

    // The student drags the map: the map reports its new center, where the pin is.
    val moved = Coordinates(46.5191, 6.5668)
    composeTestRule.runOnIdle { settleMap!!(moved) }
    settle()
    node(LocationPickerTags.CARD).assert(hasAnyDescendant(hasText(LEARNING_CENTER.name)))
    node(LocationPickerTags.USE).performClick()

    node(LocationPickerTags.SCREEN).assertDoesNotExist()
    assertEquals(
        PickedLocation(moved, LEARNING_CENTER.name, LEARNING_CENTER.address, isNamed = true),
        form().location,
    )
    node(C.Tag.create_event_location).performScrollTo().assert(hasText(LEARNING_CENTER.name))
  }

  @Test
  fun pickerBack_returnsToTheFormUnchanged() {
    node(C.Tag.create_event_location).performScrollTo().performClick()
    node(LocationPickerTags.BACK).performClick()

    node(LocationPickerTags.SCREEN).assertDoesNotExist()
    node(C.Tag.create_event_location).assertExists()
    assertNull(form().location)
    assertFalse(closed)
  }

  @Test
  fun reopeningThePicker_startsANewOneOnTheFormsPlace() {
    val picked = PickedLocation(LEARNING_CENTER.coordinates, "Satellite", "EPFL", isNamed = true)
    composeTestRule.runOnIdle { viewModel.onLocationPick(picked) }
    node(C.Tag.create_event_location).performScrollTo().performClick()
    node(LocationPickerTags.BACK).performClick()
    node(C.Tag.create_event_location).performScrollTo().performClick()

    // A named place is shown as it is, without asking the geocoding service again.
    node(LocationPickerTags.CARD).assert(hasAnyDescendant(hasText("Satellite")))
    assertTrue(geocoding.reverses.isEmpty())
    assertEquals(listOf(1, 2), pickerSessions.distinct())
  }
}

private val LEARNING_CENTER =
    Place("Rolex Learning Center", "Route Cantonale, 1015 Ecublens", Coordinates(46.5184, 6.5683))

/** A little more than the picker's settle delay. */
private val SETTLE_MILLIS = LocationPickerViewModel.SETTLE_DELAY.inWholeMilliseconds + 100
