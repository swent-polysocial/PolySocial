// Contributors: Claude
package com.polysocial.ui.chat

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.ui.theme.PolySocialTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Delete for me's confirmation and notice (#438, Figma section 25), drawn from their state. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ChatDeleteForMeTest {

  @get:Rule val compose = createComposeRule()

  private val calls = mutableListOf<String>()
  private val state = mutableStateOf<ChatDeleteForMe?>(null)

  private fun deleteForMe(
      stage: ChatDeleteForMe.Stage,
      firstName: String? = "Léa",
      accountDeleted: Boolean = false,
  ) =
      ChatDeleteForMe(
          DeleteForMeChat.OneToOne("lea~me", firstName, accountDeleted),
          Instant.parse("2030-01-02T11:00:00Z"),
          stage,
      )

  /** Shows [deleteForMe], with callbacks that move it on as the ViewModel does. */
  private fun show(deleteForMe: ChatDeleteForMe?) {
    state.value = deleteForMe
    compose.setContent {
      PolySocialTheme {
        DeleteForMe(
            state.value,
            onDelete = {
              calls += "delete"
              state.value = state.value?.copy(stage = ChatDeleteForMe.Stage.DELETING)
            },
            onClose = {
              calls += "close"
              state.value = null
            },
        )
      }
    }
  }

  private fun tag(tag: String) = compose.onNodeWithTag(tag)

  @Test
  fun theConfirmation_namesTheFriend_andDeleteForMeConfirmsIt() {
    show(deleteForMe(ChatDeleteForMe.Stage.CONFIRMING))

    compose.onNodeWithText("Delete this chat for you?").assertIsDisplayed()
    compose
        .onNodeWithText(
            "Léa isn’t told. The chat comes back with a new message, or once you’re friends again."
        )
        .assertIsDisplayed()
    tag(ChatsTags.DELETE_FOR_ME_CONFIRM).assertTextEquals("Delete for me")
    compose.mainClock.autoAdvance = false
    tag(ChatsTags.DELETE_FOR_ME_CONFIRM).performClick()
    // The sheet slides away first, then confirms.
    assertEquals(emptyList<String>(), calls)
    compose.mainClock.autoAdvance = true
    tag(ChatsTags.DELETE_FOR_ME_CONFIRM).assertDoesNotExist()
    assertEquals(listOf("delete"), calls)
  }

  @Test
  fun cancel_closesTheConfirmation() {
    show(deleteForMe(ChatDeleteForMe.Stage.CONFIRMING))

    tag(ChatsTags.DELETE_FOR_ME_CANCEL).assertTextEquals("Cancel").performClick()

    tag(ChatsTags.DELETE_FOR_ME_CONFIRM).assertDoesNotExist()
    assertEquals(listOf("close"), calls)
  }

  @Test
  fun aFriendWhoseNameCouldntBeRead_isTheOtherStudent() {
    show(deleteForMe(ChatDeleteForMe.Stage.CONFIRMING, firstName = null))

    compose
        .onNodeWithText(
            "The other student isn’t told. The chat comes back with a new message, or once " +
                "you’re friends again."
        )
        .assertIsDisplayed()
  }

  @Test
  fun aDeletedAccountsChat_saysItWontComeBack() {
    show(
        deleteForMe(
            ChatDeleteForMe.Stage.CONFIRMING,
            firstName = null,
            accountDeleted = true,
        )
    )

    compose
        .onNodeWithText("This account was deleted, so the chat won’t come back.")
        .assertIsDisplayed()
    compose.onNodeWithText("isn’t told", substring = true).assertDoesNotExist()
  }

  @Test
  fun offline_saysSo_andTryAgainDeletesAgain() {
    show(deleteForMe(ChatDeleteForMe.Stage.OFFLINE))

    tag(ChatsTags.DELETE_FOR_ME_NOTICE).assertIsDisplayed()
    compose.onNodeWithText("Couldn’t connect. Couldn’t delete the chat.").assertIsDisplayed()
    tag(ChatsTags.DELETE_FOR_ME_TRY_AGAIN).assertTextEquals("Try again").performClick()

    tag(ChatsTags.DELETE_FOR_ME_NOTICE).assertDoesNotExist()
    assertEquals(listOf("delete"), calls)
  }

  @Test
  fun aFailure_saysSo_tryAgainDeletesAgain_andAccessibilityCanDismissIt() {
    show(deleteForMe(ChatDeleteForMe.Stage.FAILED))

    compose.onNodeWithText("Couldn’t delete the chat").assertIsDisplayed()
    tag(ChatsTags.DELETE_FOR_ME_TRY_AGAIN).performClick()
    tag(ChatsTags.DELETE_FOR_ME_NOTICE).assertDoesNotExist()

    compose.runOnIdle { state.value = deleteForMe(ChatDeleteForMe.Stage.FAILED) }
    tag(ChatsTags.DELETE_FOR_ME_NOTICE).performSemanticsAction(SemanticsActions.Dismiss)

    tag(ChatsTags.DELETE_FOR_ME_NOTICE).assertDoesNotExist()
    assertEquals(listOf("delete", "close"), calls)
  }

  @Test
  fun whileDeleting_orWithNothingAsked_nothingShows() {
    show(deleteForMe(ChatDeleteForMe.Stage.DELETING))
    tag(ChatsTags.DELETE_FOR_ME_CONFIRM).assertDoesNotExist()
    tag(ChatsTags.DELETE_FOR_ME_NOTICE).assertDoesNotExist()

    compose.runOnIdle { state.value = null }
    tag(ChatsTags.DELETE_FOR_ME_CONFIRM).assertDoesNotExist()
    tag(ChatsTags.DELETE_FOR_ME_NOTICE).assertDoesNotExist()
    assertEquals(emptyList<String>(), calls)
  }

  @Test
  fun aGroupChatsConfirmation_saysTheGroupIsntTold_andDeleteForMeConfirmsIt() {
    show(
        ChatDeleteForMe(
            DeleteForMeChat.Group("party", "g1"),
            Instant.parse("2030-01-02T11:00:00Z"),
            ChatDeleteForMe.Stage.CONFIRMING,
        )
    )

    compose.onNodeWithText("Delete this chat for you?").assertIsDisplayed()
    compose
        .onNodeWithText("The group isn’t told. The chat comes back with a new message.")
        .assertIsDisplayed()
    compose.onNodeWithText("friends again", substring = true).assertDoesNotExist()
    tag(ChatsTags.DELETE_FOR_ME_CONFIRM).assertTextEquals("Delete for me").performClick()

    tag(ChatsTags.DELETE_FOR_ME_CONFIRM).assertDoesNotExist()
    assertEquals(listOf("delete"), calls)
  }
}
