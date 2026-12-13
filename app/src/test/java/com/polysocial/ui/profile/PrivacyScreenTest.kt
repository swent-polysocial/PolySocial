// Contributors: OpenAI Codex (Events has no M3 notification action, #381).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared Kotlin test setup, #502).
// Contributors: OpenAI Codex (updated profile privacy notice tests, #449); Claude (Opus 5.5,
// Anthropic) (the audience tests use the student-only ViewModel after review, #449).
// Contributors: OpenAI Codex (privacy navigation, unavailable actions, font scaling and render QA,
// #103; privacy and confirmed logout integration after rebase).
// Contributors: OpenAI Codex (group/chat notice availability and scrolling regressions, #241).
// Contributors: Claude (Opus 5.5, Anthropic) replaced the unavailable deletion with its sheet,
// #207;
// Mohamed Khellaf (reviewed and revised).
// Contributors: Claude (Fable 5.2, Anthropic) (the notice's date for the 7-day cleanup text, #226).
// Contributors: Claude (Opus 5.5, Anthropic) (the 7-day cleanup text in the deletion section, after
// review, #226).
// Contributors: Claude Fable 5.2 (the notice's new date and its sentence on who sees a student
// organizer's name, #281).
// Contributors: Claude (Opus 5.5, Anthropic) (the notice's new date, what a cancelled event and a
// group's last member leaving delete, and how long a deleted account's messages stay, #382).
// Contributors: Claude (Opus 5.5, Anthropic) (the notice's date and its one-to-one chat sentences,
// #433; unsending a one-to-one message, #436; and a group chat message, #440).
// Contributors: Claude (Opus 5.5, Anthropic) (the notice's new date and matching with friends,
// #497).
// Contributors: Claude (Opus 5.5, Anthropic) (the notice's new date, for the number going, #407).
// Contributors: Claude (Opus 5.5, Anthropic) (the notice's new date and check-in, #473);
// Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the notice's new date, for the read markers, #458).
// Contributors: Claude (Opus 5.5, Anthropic) (the Event photos entries' test, #388); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the "Couldn't connect" wording, #652); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.profile

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.MainActivity
import com.polysocial.R
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.privacy.PrivacyContactLauncher
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.ProfileVisibility
import com.polysocial.model.user.UpdateProfileResult
import com.polysocial.model.user.UserProfile
import com.polysocial.resources.C
import com.polysocial.ui.navigation.AppShell
import com.polysocial.ui.navigation.Tab
import com.polysocial.ui.theme.PolySocialTheme
import com.polysocial.utils.FirebaseStartupRule
import com.polysocial.utils.initializeSynchronousWorkManager
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@HiltAndroidTest
@Config(application = HiltTestApplication::class)
class PrivacyScreenTest {
  @get:Rule(order = 0) val hiltRule = HiltAndroidRule(this)
  @get:Rule(order = 1) val firebaseStartupRule = FirebaseStartupRule()
  @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()
  private val context = ApplicationProvider.getApplicationContext<Context>()
  private lateinit var navController: NavHostController

  private val profile =
      UserProfile(
          uid = "u1",
          email = "a@epfl.ch",
          displayName = "Test Student",
          section = "IN",
          year = "BA3",
      )

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  @Config(sdk = [35], qualifiers = "w360dp-h800dp-mdpi")
  fun defaultPrivateChoiceKeepsItsAudienceDuringAnOfflineFailure() {
    val auth = FakeAuthRepository(AuthUser(profile.uid, profile.email, isEmailVerified = true))
    val profiles = FakeUserProfileRepository(ProfileResult.Found(profile))
    profiles.updateProfileResult = UpdateProfileResult.NetworkError
    val viewModel = ProfileVisibilityViewModel(auth, profiles)
    showVisibility(viewModel)
    rule.waitForIdle()
    val private = rule.onNodeWithTag(ProfileVisibilityTags.PRIVATE)
    val public = rule.onNodeWithTag(ProfileVisibilityTags.PUBLIC)
    private.assertIsSelected()
    capture(C.Tag.privacy_screen, "profile-visibility")
    public.assertIsNotSelected().performClick()
    rule.waitForIdle()
    private.assertIsSelected()
    rule
        .onNodeWithTag(ProfileVisibilityTags.ERROR)
        .assertTextEquals("Couldn't connect. Try again to change who can see your friends list.")
    profiles.updateProfileResult = UpdateProfileResult.Updated
    rule.onNodeWithTag(ProfileVisibilityTags.RETRY).assertTextEquals("Try again").performClick()
    rule.waitForIdle()
    public.assertIsSelected()
    assertEquals(2, profiles.updatedProfiles.size)
  }

  @Test
  fun visibilityLoadFailureOffersRetryWithoutClaimingTheDefaultIsSaved() {
    val auth = FakeAuthRepository(AuthUser(profile.uid, profile.email, isEmailVerified = true))
    val profiles = FakeUserProfileRepository(ProfileResult.NetworkError)
    val viewModel = ProfileVisibilityViewModel(auth, profiles)
    showVisibility(viewModel)
    rule.waitForIdle()
    rule.onNodeWithTag(ProfileVisibilityTags.PRIVATE).assertDoesNotExist()
    rule
        .onNodeWithTag(ProfileVisibilityTags.ERROR)
        .assertTextEquals(text(R.string.edit_profile_load_failed))
    profiles.getProfileResult = ProfileResult.Found(profile)
    rule.onNodeWithTag(ProfileVisibilityTags.RETRY).assertTextEquals("Try again").performClick()
    rule.waitForIdle()
    rule.onNodeWithTag(ProfileVisibilityTags.PRIVATE).assertIsSelected()
    rule.onNodeWithTag(ProfileVisibilityTags.ERROR).assertDoesNotExist()
  }

  @Test
  fun privateChoiceIsConfirmedOnlyAfterTheFailedSaveIsRetried() {
    val auth = FakeAuthRepository(AuthUser(profile.uid, profile.email, isEmailVerified = true))
    val profiles =
        FakeUserProfileRepository(
            ProfileResult.Found(profile.copy(profileVisibility = ProfileVisibility.PUBLIC))
        )
    profiles.updateProfileResult = UpdateProfileResult.UnexpectedError
    val viewModel = ProfileVisibilityViewModel(auth, profiles)
    showVisibility(viewModel)
    rule.waitForIdle()
    val private = rule.onNodeWithTag(ProfileVisibilityTags.PRIVATE)
    val public = rule.onNodeWithTag(ProfileVisibilityTags.PUBLIC)
    public.assertIsSelected()
    private.assertIsNotSelected().performClick()
    rule.waitForIdle()
    rule
        .onNodeWithTag(ProfileVisibilityTags.ERROR)
        .assertTextEquals(text(R.string.profile_visibility_failed))
    public.assertIsSelected()
    private.assertIsNotSelected()
    profiles.updateProfileResult = UpdateProfileResult.Updated
    rule.onNodeWithTag(ProfileVisibilityTags.RETRY).assertTextEquals("Try again").performClick()
    rule.waitForIdle()
    private.assertIsSelected()
    public.assertIsNotSelected()
    assertEquals(listOf(profile, profile), profiles.updatedProfiles)
    rule.onNodeWithTag(ProfileVisibilityTags.ERROR).assertDoesNotExist()
  }

  private fun showVisibility(viewModel: ProfileVisibilityViewModel) {
    rule.activity.setContent {
      val visibility by viewModel.uiState.collectAsState()
      PolySocialTheme {
        PrivacyScreen(
            PrivacyUiState(),
            {},
            {},
            {},
            {},
            {},
            visibility = visibility,
            onVisibilityRetry = viewModel::retry,
            onVisibilityChoice = viewModel::setVisibility,
        )
      }
    }
  }

  private fun text(id: Int) = context.getString(id)

  /**
   * [ProfileViewModel] and [DeleteAccountViewModel] now depend on a
   * [com.polysocial.model.reminder.ReminderScheduler], which Hilt's real `ReminderModule` backs
   * with WorkManager; it needs test initialization, like
   * [com.polysocial.model.reminder.WorkManagerReminderScheduler]'s own tests already do.
   */
  @Before
  fun initializeTestWorkManager() {
    initializeSynchronousWorkManager()
  }

  private fun openFromProfile() {
    rule.activity.setContent {
      PolySocialTheme {
        navController = rememberNavController()
        AppShell(
            navController = navController,
            eventsContent = { Text("Events", Modifier.testTag(Tab.EVENTS.screenTag)) },
            mapContent = { _, _ -> Text("Map", Modifier.testTag(Tab.MAP.screenTag)) },
            createEventContent = {
              Text("Create event", Modifier.testTag(C.Tag.create_event_screen))
            },
        )
      }
    }
    rule.onNodeWithTag(C.Tag.nav_item_profile).performClick()
    rule.onNodeWithTag(C.Tag.profile_privacy_entry).performClick()
    // The student visibility section settles (loaded or failed) before the layout is scrolled.
    rule.waitUntil(5_000) {
      listOf(ProfileVisibilityTags.ERROR, ProfileVisibilityTags.PRIVATE).any {
        rule.onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty()
      }
    }
  }

  @Test
  fun profileOpensPrivacyAndBackReturnsToProfile() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_heading).assertTextEquals(text(R.string.privacy_title))
    rule.onNodeWithTag(C.Tag.bottom_nav).assertDoesNotExist()
    rule.onNodeWithTag(C.Tag.app_bar_title).assertDoesNotExist()
    rule.onNodeWithTag(C.Tag.privacy_back).performClick()
    rule.onNodeWithTag(C.Tag.profile_privacy_entry).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.nav_item_profile).assertIsSelected()
  }

  @Test
  fun returningFromPrivacyPreservesLogoutConfirmationAndCancel() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_back).performClick()
    rule.onNodeWithTag(ProfileTags.Logout).performClick()
    rule.onNodeWithTag(ProfileTags.Dialog).assertIsDisplayed()
    rule.onNodeWithTag(ProfileTags.Cancel).performClick()
    rule.onNodeWithTag(ProfileTags.Dialog).assertDoesNotExist()
    rule.onNodeWithTag(C.Tag.profile_privacy_entry).performClick()
    rule.onNodeWithTag(C.Tag.privacy_heading).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.privacy_back).performClick()
    rule.onNodeWithTag(ProfileTags.Logout).assertIsDisplayed()
  }

  @Test
  fun profileWithoutAPrivacyDestinationDoesNotExposeADeadAction() {
    rule.activity.setContent { PolySocialTheme { ProfileScreen(LogoutState.Idle, {}, {}, {}) } }
    rule.onNodeWithTag(C.Tag.profile_privacy_entry).assertDoesNotExist()
    rule.onNodeWithTag(ProfileTags.Logout).assertIsDisplayed()
  }

  @Test
  fun leavingPrivacyKeepsProfileActionsAndCreateEventNavigationWorking() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.profile_my_profile_entry).assertDoesNotExist()
    rule.onNodeWithTag(C.Tag.privacy_back).performClick()
    rule.onNodeWithTag(C.Tag.profile_my_profile_entry).performClick()
    rule.onNodeWithTag(C.Tag.my_profile_screen).assertIsDisplayed()
    rule.runOnIdle { navController.popBackStack() }
    rule.onNodeWithTag(C.Tag.profile_privacy_entry).assertIsDisplayed()
    rule.onNodeWithTag(Tab.EVENTS.navItemTag).performClick()
    rule.onNodeWithTag(C.Tag.create_event_button).performClick()
    rule.onNodeWithTag(C.Tag.create_event_screen).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.bottom_nav).assertDoesNotExist()
    rule.runOnIdle { navController.popBackStack() }
    rule.onNodeWithTag(C.Tag.app_bar_title).assertTextEquals(text(Tab.EVENTS.label))
    rule.onNodeWithTag(C.Tag.create_event_button).assertIsDisplayed()
  }

  @Test
  fun fullDatedNoticeOpensOfflineAndBackReturnsToSummary() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule
        .onNodeWithTag(C.Tag.privacy_notice_heading)
        .assertTextEquals(text(R.string.privacy_full_notice))
    rule.onNodeWithTag(C.Tag.privacy_notice_date).assertTextEquals(text(R.string.privacy_updated))
    rule.onNodeWithText(text(R.string.privacy_notice_deletion_body)).assertExists()
    rule
        .onNodeWithTag(C.Tag.privacy_notice_groups)
        .performScrollTo()
        .assertTextEquals(text(R.string.privacy_notice_groups_body))
    rule
        .onNodeWithTag(C.Tag.privacy_notice_chats)
        .performScrollTo()
        .assertTextEquals(text(R.string.privacy_notice_chats_body))
    rule
        .onNodeWithText(text(R.string.privacy_notice_account_body))
        .assertTextContains(
            "You can appear in a public friend’s list even if your own profile is private.",
            substring = true,
        )
        .assertTextContains(
            "Any verified EPFL student can read your public profile by your account identifier",
            substring = true,
        )
        .assertTextContains(
            "only your accepted friends can see them on a private profile",
            substring = true,
        )
    rule.onNodeWithTag(C.Tag.privacy_back).performScrollTo().performClick()
    rule.onNodeWithTag(C.Tag.privacy_screen).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.privacy_back).performScrollTo().performClick()
    rule.onNodeWithTag(C.Tag.profile_privacy_entry).assertIsDisplayed()
  }

  @Test
  fun fullNoticeStatesTheUnverifiedSignUpCleanupUnderAccountDeletion() {
    rule.activity.setContent {
      PolySocialTheme { FullPrivacyNoticeScreen({}, PrivacyUiState(), {}, {}) }
    }
    val cleanup =
        "A sign-up whose email is still unverified after 7 days is deleted automatically by a " +
            "daily cleanup, which frees the address."
    // A single node holds the sentence (two would fail the lookup): the deletion section's body.
    rule
        .onNodeWithText(cleanup, substring = true)
        .performScrollTo()
        .assertTextEquals(text(R.string.privacy_notice_deletion_body))
    rule.onNodeWithText(text(R.string.privacy_notice_device_body)).assertExists()
    org.junit.Assert.assertFalse(text(R.string.privacy_notice_device_body).contains(cleanup))
  }

  @Test
  fun summaryExplainsGroupsAndChatRetentionAfterDeletion() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_groups).performScrollTo().assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_groups_body)).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.privacy_chats).performScrollTo().assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_chats_body)).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule.onNodeWithTag(C.Tag.privacy_notice_date).assertTextEquals("Updated 10 December 2026")
  }

  @Test
  fun fullNoticeSaysWhatCancellingAnEventAndAGroupsLastMemberLeavingDelete() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule
        .onNodeWithTag(C.Tag.privacy_notice_groups)
        .performScrollTo()
        .assertTextContains(
            "Cancelling an event deletes its groups, their per-event membership records and " +
                "their chat messages.",
            substring = true,
        )
        .assertTextContains(
            "the last member leaving removes the group, and its chat messages are then deleted.",
            substring = true,
        )
    rule
        .onNodeWithTag(C.Tag.privacy_notice_chats)
        .performScrollTo()
        .assertTextContains(
            "deleted once its last member has left or its event is cancelled.",
            substring = true,
        )
  }

  @Test
  fun summaryAndNoticeKeepADeletedAccountsMessagesOnlyUntilTheirChatIsDeleted() {
    openFromProfile()
    // A single node holds each sentence (two would fail the lookup).
    rule
        .onNodeWithText("deleted-account label until the chat is deleted.", substring = true)
        .performScrollTo()
        .assertTextEquals(text(R.string.privacy_chats_body))
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule
        .onNodeWithText(
            "labelled as a deleted account, until their chat is deleted.",
            substring = true,
        )
        .performScrollTo()
        .assertTextEquals(text(R.string.privacy_notice_deletion_body))
  }

  @Test
  fun summarySaysCheckInReadsTheLocationOnce_andWhatItKeepsForHowLong() {
    openFromProfile()
    rule
        .onNodeWithText(text(R.string.privacy_location_body))
        .performScrollTo()
        .says(
            "Check my location reads one precise fix",
            "compares it with the venue on your phone",
            "never stores or sends it",
        )
    rule
        .onNodeWithText(text(R.string.privacy_attendance_body))
        .performScrollTo()
        .says(
            "A check-in records its time and how you checked in, linked to your account",
            "your group for that event sees it",
            "deleted 30 days after the event, or sooner with your registration, the event or " +
                "your account",
        )
  }

  @Test
  fun fullNoticeExplainsCheckIn_andDeletesItWithTheAccount() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule
        .onNodeWithTag(C.Tag.privacy_notice_check_in)
        .performScrollTo()
        .assertTextEquals(text(R.string.privacy_notice_check_in_body))
        .says(
            "Check-in is never automatic.",
            "reads one precise location fix",
            "For check-in, PolySocial reads one precise location fix when you tap Check my location",
            "That tap is when it asks for precise location",
            "Android can then also give precise fixes to the app's other foreground features",
            "compares the fix with the venue on your phone",
            "never stored or sent to PolySocial",
            "only your account identifier, the time and how you checked in",
            "the members of your group for that event",
            "deleted 30 days after the event",
            "when you cancel your registration, when the event is deleted or when you delete " +
                "your account",
        )
    rule.onNodeWithText(text(R.string.privacy_notice_check_in_title)).assertExists()
    // The entrance code isn't described until students can check in with it (#470, review).
    org.junit.Assert.assertFalse(
        text(R.string.privacy_notice_check_in_body).contains("entrance code", ignoreCase = true)
    )
    rule
        .onNodeWithText(text(R.string.privacy_notice_deletion_body))
        .says("your event registrations, your check-ins,")
  }

  /** Asserts that this node's text contains each of [parts]. */
  private fun SemanticsNodeInteraction.says(vararg parts: String) = parts.forEach {
    assertTextContains(it, substring = true)
  }

  @Test
  fun summaryAndNoticeDescribeOneToOneChatsAndWhatDeletionKeeps() {
    openFromProfile()
    rule
        .onNodeWithText(text(R.string.privacy_chats_body))
        .performScrollTo()
        .says(
            "or the friend you chat with one-to-one",
            "associations can't",
            "your account identifier and your friend's",
            "the chat stays readable by both, but neither can send",
            "A one-to-one chat is deleted once both accounts are deleted",
        )
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule
        .onNodeWithTag(C.Tag.privacy_notice_chats)
        .performScrollTo()
        .says(
            "A one-to-one chat with a friend stores both students' account identifiers",
            "for each message, its text, sender account identifier and server send time",
            "Only the two students can read it; associations cannot.",
            "the conversation stays readable by both, and neither can send",
            "removes your account identifier from the participant list of your one-to-one chats",
            "the sender account link from your messages there",
            "stay in the other student's conversation, labelled as a deleted account",
            "The conversation keeps its internal identifier, made from both account identifiers",
            "the kept text is not redacted",
            "copies already cached on the other student's device are not wiped",
            "Once both accounts are deleted, the conversation is deleted.",
        )
    rule
        .onNodeWithText(text(R.string.privacy_notice_deletion_body))
        .says(
            "removes your account identifier from the participant list of your one-to-one chats",
            "(each chat's internal identifier still contains it)",
            "deletes those whose other account is already deleted",
            "your retained messages in group and one-to-one chats",
        )
  }

  @Test
  fun summaryAndNoticeSayWhatUnsendingErases_andWhatItCantTakeBack() {
    openFromProfile()
    rule
        .onNodeWithText(text(R.string.privacy_chats_body))
        .performScrollTo()
        .says(
            "While you're friends, you can unsend your own message",
            "its text is erased for both of you",
            "\"This message was deleted\", at the same time and place",
            "your friend may already have read or copied it",
            "but neither can send or unsend",
        )
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule
        .onNodeWithTag(C.Tag.privacy_notice_chats)
        .performScrollTo()
        .says(
            "They can send, and unsend their own messages, only while they are friends",
            "neither can send or unsend",
            "Unsending a message erases its text for both students",
            "with its sender and send time",
            "is replaced the next time that device loads the conversation online",
            "until then it can still show the text offline",
            "What the other student already read or copied can't be taken back.",
            "Once you are no longer friends, or the other account is deleted, you can no longer " +
                "unsend.",
            "Deleting your account doesn't erase their text; only unsending does.",
        )
  }

  @Test
  fun theAlwaysVisibleList_namesTheProfilePhoto() {
    val auth = FakeAuthRepository(AuthUser(profile.uid, profile.email, isEmailVerified = true))
    showVisibility(
        ProfileVisibilityViewModel(auth, FakeUserProfileRepository(ProfileResult.Found(profile)))
    )

    rule.onNodeWithText(text(R.string.profile_visibility_always)).assertIsDisplayed()
    rule
        .onNodeWithText(text(R.string.profile_visibility_fields))
        .says("Your username, bio and profile photo are also visible if you add them.")
  }

  @Test
  fun summaryAndNoticeSayWhatTheProfilePhotoKeeps_whoSeesIt_andWhenItIsDeleted() {
    openFromProfile()
    rule
        .onNodeWithText(text(R.string.privacy_profile_body))
        .performScrollTo()
        .says(
            "your optional profile photo, even on a private profile",
            "A profile photo is resized on your phone, without its location or other details, " +
                "before it is uploaded.",
        )
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule.onNodeWithTag(C.Tag.privacy_notice_date).assertTextEquals("Updated 10 December 2026")
    rule
        .onNodeWithText(text(R.string.privacy_notice_account_body))
        .says(
            "resized on your phone to at most 512 × 512 pixels and saved again as a JPEG of at " +
                "most 500 KB, which drops its location, camera details and time taken",
            "only that copy is uploaded, to Firebase Cloud Storage in the United States",
            "Any verified EPFL student can view it, even on a private profile; associations " +
                "cannot.",
            "Removing it in Edit profile deletes it, and deleting your account deletes it too.",
        )
    rule
        .onNodeWithText(text(R.string.privacy_notice_device_body))
        .says(
            "Profile photos you have viewed are cached on this device, so they show offline, but " +
                "only the photos of the 100 students shown most recently.",
            "A photo is deleted from it when the app next shows that profile without the photo or " +
                "finds the account deleted",
            "logging out, deleting your account or signing in with another account clears them all",
            "kept in the app's cache until it is resized, then deleted; if the app closes first, " +
                "it is deleted the next time you take one, or when you log out or delete your " +
                "account",
        )
    rule
        .onNodeWithText(text(R.string.privacy_notice_deletion_body))
        .says("your private and public profiles, your profile photo,")
    rule
        .onNodeWithText(text(R.string.privacy_notice_services_body))
        .says("Google Firebase processes account, profile, profile photo,")
  }

  @Test
  fun summaryAndNoticeSayWhatUnsendingAGroupMessageErases_andWhileWhoCan() {
    openFromProfile()
    rule
        .onNodeWithText(text(R.string.privacy_chats_body))
        .performScrollTo()
        .says(
            "In your group's chat, you can unsend your own message while you're a member, again " +
                "if you rejoin",
            "its text is erased for every member",
            "copies on other devices, including those of members who have left, may persist " +
                "until refreshed or cleared",
        )
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule
        .onNodeWithTag(C.Tag.privacy_notice_chats)
        .performScrollTo()
        .says(
            "While you are a member of a group, you can unsend your own messages in its chat, " +
                "also earlier ones after you rejoin",
            "unsending erases the text for every member",
            "the message stays in the chat as \"This message was deleted\", with its sender " +
                "and send time",
            "Copies on other devices, including those of members who have left, may persist " +
                "until refreshed or cleared",
            "what others already read or copied can't be taken back",
            "While you are out of the group, or once it is deleted, you can no longer unsend " +
                "there.",
            "Deleting your account doesn't erase a group message's text; only unsending does.",
        )
    rule.onNodeWithTag(C.Tag.privacy_notice_date).assertTextEquals("Updated 10 December 2026")
  }

  @Test
  fun summaryAndNoticeSayWhatDeletingAChatForYourselfKeeps_andWhenItComesBack() {
    openFromProfile()
    rule
        .onNodeWithText(text(R.string.privacy_chats_body))
        .performScrollTo()
        .says(
            "Deleting a one-to-one chat for yourself stores a record, for your account only",
            "of that chat and the time of its latest message (or of your friendship, if later)",
            "nothing changes for your friend, who isn't told",
            "The chat comes back with a new message or once you're friends again",
            "the record stays until you delete the chat again or delete your account",
        )
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule
        .onNodeWithTag(C.Tag.privacy_notice_chats)
        .performScrollTo()
        .says(
            "Deleting a one-to-one chat for yourself deletes no message",
            "it stores, for your account only, that chat and the time of its latest message, or " +
                "of your friendship if that is later",
            "changes nothing for the other student, who isn't told",
            "The chat leaves your list until a new message arrives or you become friends again " +
                "after unfriending.",
            "The record stays after the chat comes back, until you delete the chat again or " +
                "delete your account, which removes it.",
        )
    rule
        .onNodeWithText(text(R.string.privacy_notice_deletion_body))
        .says(
            "your friend requests and friendships, the records of chats you deleted for yourself,"
        )
  }

  @Test
  fun summaryAndNoticeSayWhatDeletingAGroupChatForYourselfKeeps_andThatLeavingRemovesIt() {
    openFromProfile()
    rule
        .onNodeWithText(text(R.string.privacy_chats_body))
        .performScrollTo()
        .says(
            "Deleting a group chat for yourself stores a record, for your account only",
            "of that chat and the time of its latest message (or of the group's creation, if it " +
                "has no message yet)",
            "the other members aren't told",
            "It comes back with a new message, and leaving the group removes the record, so the " +
                "chat is back on your list if you rejoin.",
        )
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule
        .onNodeWithTag(C.Tag.privacy_notice_chats)
        .performScrollTo()
        .says(
            "Deleting a group chat for yourself deletes no message",
            "it stores, for your account only, that chat and the time of its latest message, or " +
                "of the group's creation if it has no message yet",
            "changes nothing for the other members, who aren't told",
            "The chat leaves your list until a new message arrives.",
            "until you delete the chat again or delete your account, which removes it; leaving " +
                "the group removes it too, so the chat is back on your list if you rejoin.",
        )
    rule.onNodeWithTag(C.Tag.privacy_notice_date).assertTextEquals("Updated 10 December 2026")
  }

  @Test
  fun fullNoticeSaysWhoSeesAStudentOrganizersName_andThatItIsOnlyADisplayLimit() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    val events = rule.onNodeWithText(text(R.string.privacy_notice_events_body))
    events.assertTextContains(
        "only to the event's organizers and to students who are going",
        substring = true,
    )
    events.assertTextContains(
        "any verified EPFL student can read a public profile by its identifier",
        substring = true,
    )
  }

  @Test
  fun fullNoticeSaysMatchingUsesFriendsOnTheDevice_andStoresNothingNew() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    val groups = rule.onNodeWithTag(C.Tag.privacy_notice_groups).performScrollTo()
    groups.assertTextContains("and your accepted friends: on your device", substring = true)
    groups.assertTextContains("Nothing new is stored for this", substring = true)
    org.junit.Assert.assertFalse(text(R.string.privacy_notice_groups_body).contains("or friends"))
  }

  private fun checkUnavailable(tag: String) {
    openFromProfile()
    rule.onNodeWithTag(tag).performScrollTo().performClick()
    rule.onNodeWithText(text(R.string.privacy_unavailable)).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.privacy_screen).assertIsDisplayed()
    rule
        .onNodeWithTag(C.Tag.privacy_matching)
        .assertIsOff()
        .assertContentDescriptionEquals(text(R.string.privacy_matching))
  }

  @Test
  fun draftContactExplainsTheMissingAddressWithoutLeavingTheNotice() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule.onNodeWithText(text(R.string.privacy_notice_draft_body)).assertExists()
    rule.onNodeWithTag(C.Tag.privacy_contact).performScrollTo().performClick()
    rule.onNodeWithText(text(R.string.privacy_contact_pending)).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.privacy_notice_screen).assertIsDisplayed()
  }

  @Test
  fun emailAppFailureIsExplainedInTheFullNotice() {
    rule.activity.setContent {
      PolySocialTheme {
        FullPrivacyNoticeScreen(
            {},
            PrivacyUiState(contactMessage = PrivacyContactMessage.NoEmailApp),
            {},
            {},
        )
      }
    }
    rule.onNodeWithText(text(R.string.privacy_contact_no_app)).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.privacy_contact).performScrollTo().assertIsDisplayed()
  }

  @Test
  fun unavailableFeedbackCanBeDismissedAndAnotherActionExplained() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_download).performScrollTo().performClick()
    rule.onNodeWithText(text(R.string.privacy_unavailable)).assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_dismiss)).performClick()
    rule.onNodeWithText(text(R.string.privacy_unavailable)).assertDoesNotExist()
    rule.onNodeWithTag(C.Tag.privacy_matching).performScrollTo().performClick()
    rule.onNodeWithText(text(R.string.privacy_unavailable)).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.privacy_matching).assertIsOff()
  }

  @Test
  fun openingTheFullNoticeClearsFeedbackOnTheSummaryBackStack() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_download).performScrollTo().performClick()
    // Scroll the final row into view so the notice above it clears the transient snackbar.
    rule.onNodeWithTag(C.Tag.privacy_delete).performScrollTo()
    rule.onNodeWithTag(C.Tag.privacy_full_notice).assertIsDisplayed().performClick()
    rule.onNodeWithTag(C.Tag.privacy_notice_heading).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.privacy_back).performClick()
    rule.onNodeWithTag(C.Tag.privacy_heading).performScrollTo().assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_unavailable)).assertDoesNotExist()
  }

  @Test
  fun configuredContactOpensADraftAndKeepsTheNoticeAvailable() {
    var draft: Pair<String, String>? = null
    val model =
        PrivacyViewModel(
            "team@example.invalid",
            PrivacyContactLauncher { to, subject ->
              draft = to to subject
              true
            },
        )
    rule.activity.setContent { PolySocialTheme { FullPrivacyNoticeRoute({}, model) } }
    rule.onNodeWithTag(C.Tag.privacy_contact).performScrollTo().performClick()
    assertEquals(
        "team@example.invalid" to text(R.string.privacy_contact_subject),
        draft,
    )
    rule.onNodeWithTag(C.Tag.privacy_notice_screen).assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_contact_pending)).assertDoesNotExist()
    rule.onNodeWithText(text(R.string.privacy_contact_no_app)).assertDoesNotExist()
  }

  @Test
  fun emailFailureCanBeDismissedAndRetriedAfterAClientIsAvailable() {
    var canOpen = false
    var attempts = 0
    val model =
        PrivacyViewModel(
            "team@example.invalid",
            PrivacyContactLauncher { _, _ ->
              attempts++
              canOpen
            },
        )
    rule.activity.setContent { PolySocialTheme { FullPrivacyNoticeRoute({}, model) } }
    rule.onNodeWithTag(C.Tag.privacy_contact).performScrollTo().performClick()
    rule.onNodeWithText(text(R.string.privacy_contact_no_app)).assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_dismiss)).performClick()
    rule.onNodeWithText(text(R.string.privacy_contact_no_app)).assertDoesNotExist()
    canOpen = true
    rule.onNodeWithTag(C.Tag.privacy_contact).performClick()
    assertEquals(2, attempts)
    rule.onNodeWithTag(C.Tag.privacy_notice_screen).assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_contact_no_app)).assertDoesNotExist()
  }

  @Test
  fun backFromContactFailureClearsFeedbackWithoutSendingAnything() {
    val showNotice = mutableStateOf(true)
    var opened = 0
    val model =
        PrivacyViewModel(
            "team@example.invalid",
            PrivacyContactLauncher { _, _ ->
              opened++
              false
            },
        )
    rule.activity.setContent {
      PolySocialTheme {
        if (showNotice.value) FullPrivacyNoticeRoute({ showNotice.value = false }, model)
        else Text("Returned")
      }
    }
    rule.onNodeWithTag(C.Tag.privacy_contact).performScrollTo().performClick()
    rule.onNodeWithText(text(R.string.privacy_contact_no_app)).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.privacy_back).performScrollTo().performClick()
    rule.onNodeWithText("Returned").assertIsDisplayed()
    org.junit.Assert.assertNull(model.uiState.value.contactMessage)
    assertEquals(1, opened)
  }

  @Test
  fun replacingTheViewModelClearsOldFeedbackAndUsesTheNewActions() {
    val first = PrivacyViewModel("", PrivacyContactLauncher { _, _ -> false })
    val second = PrivacyViewModel("", PrivacyContactLauncher { _, _ -> false })
    first.onUnavailableAction()
    second.onUnavailableAction()
    val current = mutableStateOf(first)
    rule.activity.setContent {
      PolySocialTheme { PrivacyRoute({}, {}, {}, viewModel = current.value) }
    }
    rule.onNodeWithText(text(R.string.privacy_unavailable)).assertIsDisplayed()
    rule.runOnIdle { current.value = second }
    rule.onNodeWithText(text(R.string.privacy_unavailable)).assertIsDisplayed()
    org.junit.Assert.assertFalse(first.uiState.value.showUnavailable)
    org.junit.Assert.assertTrue(second.uiState.value.showUnavailable)
    rule.onNodeWithText(text(R.string.privacy_dismiss)).performClick()
    org.junit.Assert.assertFalse(second.uiState.value.showUnavailable)
    rule.onNodeWithTag(C.Tag.privacy_download).performScrollTo().performClick()
    rule.onNodeWithText(text(R.string.privacy_unavailable)).assertIsDisplayed()
    org.junit.Assert.assertFalse(first.uiState.value.showUnavailable)
    org.junit.Assert.assertTrue(second.uiState.value.showUnavailable)
    rule.onNodeWithText(text(R.string.privacy_dismiss)).performClick()
    org.junit.Assert.assertFalse(second.uiState.value.showUnavailable)
  }

  @Test fun downloadExplainsThatExportIsUnavailable() = checkUnavailable(C.Tag.privacy_download)

  @Test
  fun deletionOpensItsConfirmationAndCancelReturnsToPrivacy() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_delete).performScrollTo().performClick()
    rule.onNodeWithTag(DeleteAccountTags.Sheet).assertIsDisplayed()
    rule.onNodeWithText(text(R.string.delete_account_body)).assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_unavailable)).assertDoesNotExist()
    rule.onNodeWithTag(DeleteAccountTags.Cancel).performClick()
    rule.onNodeWithTag(DeleteAccountTags.Sheet).assertDoesNotExist()
    rule.onNodeWithTag(C.Tag.privacy_screen).assertIsDisplayed()
  }

  @Test
  fun matchingStaysOffAndExplainsThatItIsUnavailable() = checkUnavailable(C.Tag.privacy_matching)

  @Test
  fun largeFontsKeepPrivacyActionsReachable() {
    var backCalls = 0
    var noticeCalls = 0
    var deleteCalls = 0
    rule.activity.setContent {
      CompositionLocalProvider(LocalDensity provides Density(1f, 1.8f)) {
        PolySocialTheme {
          PrivacyScreen(
              PrivacyUiState(),
              { backCalls++ },
              { noticeCalls++ },
              {},
              {},
              { deleteCalls++ },
              modifier = Modifier.requiredSize(360.dp, 800.dp),
          )
        }
      }
    }
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    assertEquals(1, noticeCalls)
    rule.onNodeWithTag(C.Tag.privacy_delete).performScrollTo().performClick()
    assertEquals(1, deleteCalls)
    rule.onNodeWithTag(C.Tag.privacy_back).performScrollTo().performClick()
    assertEquals(1, backCalls)
  }

  @Test
  @Config(sdk = [35], qualifiers = "w360dp-h800dp-mdpi")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun summaryRenderContainsItsCurrentDataAndAvailableNotice() {
    rule.activity.setContent {
      PolySocialTheme {
        Box(Modifier.requiredSize(360.dp, 800.dp)) {
          PrivacyScreen(PrivacyUiState(), {}, {}, {}, {}, {})
        }
      }
    }
    rule.onNodeWithTag(C.Tag.privacy_heading).assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_profile_title)).assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_location_title)).assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_reminders_title)).assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_attendance_title)).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.privacy_matching).assertIsOff()
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().assertIsDisplayed()
    capture(C.Tag.privacy_screen, "privacy-summary")
  }

  private fun capture(tag: String, name: String) {
    val image = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
    val output = File("build/reports/privacy/$name.png")
    output.parentFile?.mkdirs()
    output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }

  @Test
  fun summaryAndNoticeSayWhatAnAlbumPhotoStores_whoSeesIt_andWhenItsDeleted() {
    openFromProfile()
    rule.onNodeWithTag(C.Tag.privacy_photos).performScrollTo().assertIsDisplayed()
    rule.onNodeWithText(text(R.string.privacy_photos_body)).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    rule
        .onNodeWithTag(C.Tag.privacy_notice_photos)
        .says(
            "up to 10 photos each",
            "needs no permission: the app reads only the photos you pick",
            "keeps no location, camera or time data",
            "sent to Firebase Cloud Storage in the United States",
            "a small thumbnail, your account identifier, the time it was added",
            "logging out removes them",
            "Deleting a photo, your account or the event deletes it",
            "every photo is deleted 30 days after the event",
        )
    org.junit.Assert.assertFalse(
        text(R.string.privacy_notice_attendance_body).contains("photo albums")
    )
  }
}
