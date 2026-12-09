// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests of the full-screen photo's frames,
// #426); Konstantinos Perdikeas (directed, reviewed and owns them).
package com.polysocial.ui.event.album

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.ui.theme.PolySocialTheme
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** The full-screen photo's frames (Figma section 26, 13 to 17 and 20) and controls (#426). */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumPhotoScreenTest {
  @get:Rule val rule = createComposeRule()

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val calls = mutableListOf<String>()
  private val actions =
      AlbumPhotoActions(
          onClose = { calls += "close" },
          onSelect = { calls += "select $it" },
          onAskDelete = { calls += "ask ${it.id}/${it.uploadId}" },
          onConfirmDelete = { calls += "confirm" },
          onCloseDelete = { calls += "keep" },
      )

  private fun string(id: Int, vararg args: Any) = context.getString(id, *args)

  private fun show(state: AlbumPhotoUiState) {
    rule.setContent { PolySocialTheme { AlbumPhotoScreen(state, actions) } }
  }

  private fun absent(tag: String) = rule.onAllNodesWithTag(tag).assertCountEquals(0)

  private fun page(
      id: String,
      uploader: PhotoUploader,
      image: PhotoImage = PhotoImage.Shown(jpeg()),
      takenAt: LocalDateTime? = LocalDateTime.of(2026, 10, 3, 22, 2),
  ) =
      PhotoPage(
          Photo("event-1", id, "uid", "upload-$id", PhotoStatus.READY, null, Instant.EPOCH),
          uploader,
          takenAt,
          image,
      )

  private fun viewing(
      vararg pages: PhotoPage,
      index: Int = 0,
      offline: Boolean = false,
      deletion: PhotoDeletion? = null,
  ) = AlbumPhotoUiState.Viewing(pages.toList(), index, offline, deletion)

  private fun jpeg(): ByteArray {
    val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
    return ByteArrayOutputStream()
        .also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        .toByteArray()
  }

  @Test
  fun frame14_yourOwnPhoto_saysYou_withTheTime_thePosition_andDelete() {
    show(
        viewing(
            page("a_0", PhotoUploader.Named("Léa Martin")),
            page("b_0", PhotoUploader.You),
            page("c_0", PhotoUploader.Named("Tom")),
            index = 1,
        )
    )

    rule.waitUntilAtLeastOneExists(hasTestTag(AlbumPhotoTags.photo("b_0")), 5_000)
    rule.onNodeWithTag(AlbumPhotoTags.UPLOADER).assertTextEquals("You")
    rule.onNodeWithTag(AlbumPhotoTags.TIME).assertTextEquals("Sat 3 Oct · 22:02")
    rule.onNodeWithTag(AlbumPhotoTags.POSITION).assertTextEquals("2 of 3")
    rule.onNodeWithTag(AlbumPhotoTags.DELETE).assertIsDisplayed().performClick()
    assertEquals(listOf("select b_0", "ask b_0/upload-b_0"), calls)
  }

  @Test
  fun frame13_someoneElsesPhoto_showsTheirName_andNoDelete() {
    show(viewing(page("a_0", PhotoUploader.Named("Léa Martin"))))

    rule.onNodeWithTag(AlbumPhotoTags.UPLOADER).assertTextEquals("Léa Martin")
    rule.onNodeWithTag(AlbumPhotoTags.TIME).assertIsDisplayed()
    absent(AlbumPhotoTags.DELETE)
  }

  @Test
  fun frame20_anUnnamedUploader_showsTheTimeAlone() {
    show(viewing(page("a_0", PhotoUploader.Unnamed)))

    rule.onNodeWithTag(AlbumPhotoTags.TIME).assertTextEquals("Sat 3 Oct · 22:02")
    absent(AlbumPhotoTags.UPLOADER)
    absent(AlbumPhotoTags.DELETE)
  }

  @Test
  fun someoneElsesPhoto_withoutItsServerTimeYet_showsTheirNameAlone() {
    show(viewing(page("a_0", PhotoUploader.Named("Léa Martin"), takenAt = null)))

    rule.onNodeWithTag(AlbumPhotoTags.UPLOADER).assertTextEquals("Léa Martin")
    absent(AlbumPhotoTags.TIME)
    absent(AlbumPhotoTags.DELETE)
  }

  @Test
  fun yourOwnPhoto_withoutItsServerTimeYet_saysYou_andKeepsDelete() {
    show(viewing(page("a_0", PhotoUploader.You, takenAt = null)))

    rule.onNodeWithTag(AlbumPhotoTags.UPLOADER).assertTextEquals("You")
    absent(AlbumPhotoTags.TIME)
    rule.onNodeWithTag(AlbumPhotoTags.DELETE).assertIsDisplayed()
  }

  @Test
  fun anUnnamedUploader_withoutItsServerTimeYet_showsAnEmptyHeader_withClose() {
    show(viewing(page("a_0", PhotoUploader.Unnamed, takenAt = null)))

    absent(AlbumPhotoTags.TIME)
    absent(AlbumPhotoTags.UPLOADER)
    rule.onNodeWithTag(AlbumPhotoTags.CLOSE).assertIsDisplayed()
  }

  @Test
  fun frame17_offline_aPhotoNotSaved_saysItLoadsOnceBackOnline() {
    show(viewing(page("a_0", PhotoUploader.Unnamed, PhotoImage.Missing), offline = true))

    rule.onNodeWithTag(AlbumPhotoTags.NOT_SAVED).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.album_photo_not_saved)).assertIsDisplayed()
    absent(AlbumPhotoTags.PLACEHOLDER)
  }

  @Test
  fun online_aPhotoThatCouldntBeRead_orIsLoading_showsThePlaceholder_notNotSaved() {
    show(
        viewing(
            page("a_0", PhotoUploader.Unnamed, PhotoImage.Missing),
            page("b_0", PhotoUploader.Unnamed, PhotoImage.Loading),
        )
    )

    rule.onNodeWithTag(AlbumPhotoTags.PLACEHOLDER).assertIsDisplayed()
    absent(AlbumPhotoTags.NOT_SAVED)
  }

  @Test
  fun aPictureThatDoesntDecode_showsThePlaceholder() {
    show(viewing(page("a_0", PhotoUploader.Unnamed, PhotoImage.Shown(byteArrayOf(1, 2, 3)))))

    rule.waitUntilAtLeastOneExists(hasTestTag(AlbumPhotoTags.PLACEHOLDER), 5_000)
    absent(AlbumPhotoTags.photo("a_0"))
  }

  @Test
  fun frame15_deleteAsksFirst_confirmDeletes_cancelKeeps() {
    show(
        viewing(
            page("a_0", PhotoUploader.You),
            deletion =
                PhotoDeletion(page("a_0", PhotoUploader.You).photo, PhotoDeletion.Stage.CONFIRMING),
        )
    )

    rule.onNodeWithText(string(R.string.album_photo_delete_title)).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.album_photo_delete_body)).assertIsDisplayed()
    rule.onNodeWithTag(AlbumPhotoTags.CONFIRM_DELETE).performClick()
    rule.waitUntil(5_000) { "confirm" in calls }
  }

  @Test
  fun frame15_cancel_keepsThePhoto() {
    show(
        viewing(
            page("a_0", PhotoUploader.You),
            deletion =
                PhotoDeletion(page("a_0", PhotoUploader.You).photo, PhotoDeletion.Stage.CONFIRMING),
        )
    )

    rule.onNodeWithTag(AlbumPhotoTags.CANCEL_DELETE).performClick()
    rule.waitUntil(5_000) { "keep" in calls }
    assertEquals(false, "confirm" in calls)
  }

  @Test
  fun frame16_aFailedDelete_saysSo_withTryAgain() {
    show(
        viewing(
            page("a_0", PhotoUploader.You),
            deletion =
                PhotoDeletion(page("a_0", PhotoUploader.You).photo, PhotoDeletion.Stage.FAILED),
        )
    )

    rule.onNodeWithText(string(R.string.album_photo_delete_failed)).assertIsDisplayed()
    rule.onNodeWithTag(AlbumPhotoTags.TRY_AGAIN).performClick()
    assertEquals("confirm", calls.last())
  }

  @Test
  fun anOfflineDelete_saysNothingChanged_withTryAgain() {
    show(
        viewing(
            page("a_0", PhotoUploader.You),
            deletion =
                PhotoDeletion(page("a_0", PhotoUploader.You).photo, PhotoDeletion.Stage.OFFLINE),
        )
    )

    rule.onNodeWithText(string(R.string.album_photo_delete_offline)).assertIsDisplayed()
    rule.onAllNodesWithText(string(R.string.album_photo_delete_failed)).assertCountEquals(0)
    rule.onNodeWithTag(AlbumPhotoTags.NOTICE).assertIsDisplayed()
  }

  @Test
  fun deleting_showsNeitherTheSheetNorANotice() {
    show(
        viewing(
            page("a_0", PhotoUploader.You),
            deletion =
                PhotoDeletion(page("a_0", PhotoUploader.You).photo, PhotoDeletion.Stage.DELETING),
        )
    )

    absent(AlbumPhotoTags.CONFIRM_DELETE)
    absent(AlbumPhotoTags.NOTICE)
  }

  @Test
  fun aSwipe_selectsTheNextPhoto() {
    show(viewing(page("a_0", PhotoUploader.Unnamed), page("b_0", PhotoUploader.Unnamed)))
    rule.waitForIdle()

    rule.onNodeWithTag(AlbumPhotoTags.PAGER).performTouchInput { swipeLeft() }

    rule.waitUntil(5_000) { "select b_0" in calls }
  }

  @Test
  fun close_leaves_evenWhileLoading() {
    show(AlbumPhotoUiState.Loading)

    absent(AlbumPhotoTags.PAGER)
    rule.onNodeWithTag(AlbumPhotoTags.CLOSE).performClick()
    assertEquals(listOf("close"), calls)
  }
}
