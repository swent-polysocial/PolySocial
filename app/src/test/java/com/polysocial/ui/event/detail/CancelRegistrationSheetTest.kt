// Contributors: Claude (Sonnet 5.5, Anthropic) wrote these tests of the "Cancel your registration?"
// sheet from the Figma "Event detail · cancel registration (in a group)" frame, #318.
// Contributors: Claude (Opus 5.5, Anthropic) (the sheet outside a group, Figma section 30, #390);
// Ayoub Fechtane (directed, reviewed and owns it).
package com.polysocial.ui.event.detail

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.ui.theme.PolySocialTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CancelRegistrationSheetTest {

  @get:Rule val composeTestRule = createComposeRule()

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val calls = mutableListOf<String>()

  private fun show(state: CancelRegistrationState) {
    composeTestRule.setContent {
      PolySocialTheme {
        CancelRegistrationSheet(
            title = "Balélec warm-up",
            state = state,
            onConfirm = { calls += "confirm" },
            onKeep = { calls += "keep" },
        )
      }
    }
  }

  private fun node(tag: String) = composeTestRule.onNodeWithTag(tag)

  @Test
  fun confirming_saysItAlsoLeavesTheGroup_namingTheEvent() {
    show(CancelRegistrationState.Confirming(inGroup = true))

    node(EventDetailTags.CANCEL_REGISTRATION_SHEET).assertIsDisplayed()
    composeTestRule
        .onNodeWithText(context.getString(R.string.cancel_registration_title))
        .assertIsDisplayed()
    composeTestRule
        .onNodeWithText(context.getString(R.string.cancel_registration_body, "Balélec warm-up"))
        .assertIsDisplayed()
    node(EventDetailTags.CANCEL_REGISTRATION_FAILURE).assertDoesNotExist()
  }

  @Test
  fun theRedButtonConfirms() {
    show(CancelRegistrationState.Confirming(inGroup = true))

    node(EventDetailTags.CONFIRM_CANCEL_REGISTRATION).assertIsEnabled().performClick()

    assertEquals(listOf("confirm"), calls)
  }

  @Test
  fun keepGoingKeeps() {
    show(CancelRegistrationState.Confirming(inGroup = true))

    node(EventDetailTags.KEEP_REGISTRATION).assertIsEnabled().performClick()
    // Closing slides the sheet away before it reports.
    composeTestRule.waitForIdle()

    assertEquals(listOf("keep"), calls)
  }

  @Test
  fun whileLeaving_nothingCanBeTapped() {
    show(CancelRegistrationState.Leaving)

    composeTestRule
        .onNodeWithText(context.getString(R.string.cancel_registration_leaving))
        .assertIsDisplayed()
    node(EventDetailTags.CONFIRM_CANCEL_REGISTRATION).assertIsNotEnabled()
    node(EventDetailTags.KEEP_REGISTRATION).assertIsNotEnabled()
  }

  @Test
  fun anOfflineFailure_saysOffline_andOffersTryAgain() {
    show(CancelRegistrationState.Failed(CancelRegistrationState.Failed.Reason.OFFLINE, true))

    composeTestRule
        .onNodeWithText(
            "You're offline, so you're still in your group and registered. Try again once you're back online."
        )
        .assertIsDisplayed()
    composeTestRule
        .onNodeWithText(context.getString(R.string.create_event_try_again))
        .performClick()
    assertEquals(listOf("confirm"), calls)
  }

  @Test
  fun aNetworkErrorFailure_saysCouldntConnect_andOffersTryAgain() {
    show(CancelRegistrationState.Failed(CancelRegistrationState.Failed.Reason.NETWORK_ERROR, true))

    composeTestRule
        .onNodeWithText(
            "Couldn't connect, so you're still in your group and registered. Try again."
        )
        .assertIsDisplayed()
    composeTestRule
        .onNodeWithText(context.getString(R.string.create_event_try_again))
        .performClick()
    assertEquals(listOf("confirm"), calls)
  }

  @Test
  fun anUnexpectedFailure_hasItsOwnReason() {
    show(CancelRegistrationState.Failed(CancelRegistrationState.Failed.Reason.UNEXPECTED, true))

    composeTestRule
        .onNodeWithText(context.getString(R.string.cancel_registration_unexpected))
        .assertIsDisplayed()
  }

  @Test
  fun outsideAGroup_saysTheReminderIsTurnedOff_notThatItLeavesAGroup() {
    show(CancelRegistrationState.Confirming(inGroup = false))

    composeTestRule
        .onNodeWithText(context.getString(R.string.cancel_registration_title))
        .assertIsDisplayed()
    composeTestRule
        .onNodeWithText(
            context.getString(R.string.cancel_registration_body_not_in_group, "Balélec warm-up")
        )
        .assertIsDisplayed()
    composeTestRule
        .onNodeWithText(context.getString(R.string.cancel_registration_body, "Balélec warm-up"))
        .assertDoesNotExist()
    node(EventDetailTags.CONFIRM_CANCEL_REGISTRATION).assertIsEnabled().performClick()
    assertEquals(listOf("confirm"), calls)
  }

  @Test
  fun outsideAGroup_whileCancelling_nothingCanBeTapped() {
    show(CancelRegistrationState.Cancelling)

    composeTestRule
        .onNodeWithText(context.getString(R.string.cancel_registration_cancelling))
        .assertIsDisplayed()
    node(EventDetailTags.CONFIRM_CANCEL_REGISTRATION).assertIsNotEnabled()
    node(EventDetailTags.KEEP_REGISTRATION).assertIsNotEnabled()
  }

  @Test
  fun outsideAGroup_anOfflineFailure_saysYoureStillRegistered_andOffersTryAgain() {
    show(CancelRegistrationState.Failed(CancelRegistrationState.Failed.Reason.OFFLINE, false))

    composeTestRule
        .onNodeWithText(context.getString(R.string.cancel_registration_offline_not_in_group))
        .assertIsDisplayed()
    composeTestRule
        .onNodeWithText(context.getString(R.string.create_event_try_again))
        .performClick()
    assertEquals(listOf("confirm"), calls)
  }

  @Test
  fun outsideAGroup_aNetworkError_saysCouldntConnect_andOffersTryAgain() {
    show(CancelRegistrationState.Failed(CancelRegistrationState.Failed.Reason.NETWORK_ERROR, false))

    composeTestRule
        .onNodeWithText(context.getString(R.string.cancel_registration_network_error_not_in_group))
        .assertIsDisplayed()
    composeTestRule
        .onNodeWithText(context.getString(R.string.create_event_try_again))
        .performClick()
    assertEquals(listOf("confirm"), calls)
  }

  @Test
  fun outsideAGroup_anUnexpectedFailure_hasItsOwnReason() {
    show(CancelRegistrationState.Failed(CancelRegistrationState.Failed.Reason.UNEXPECTED, false))

    composeTestRule
        .onNodeWithText(context.getString(R.string.cancel_registration_unexpected_not_in_group))
        .assertIsDisplayed()
  }
}
