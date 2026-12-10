// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests of the album's frames, #426; frame
// 23, from Lucas Pinto Ricardo's #618 review; a tile opens its photo, part 3); Konstantinos
// Perdikeas (directed, reviewed and owns them).
// Contributors: Claude (Opus 5.5, Anthropic) (the tests of adding photos' bar, tiles and notices,
// #388); Konstantinos Perdikeas (directed, reviewed and owns them).
// Contributors: Claude (Opus 5.5, Anthropic) (the spoken percentage in the phone's language, after
// Lucas's #637 review); Konstantinos Perdikeas (directed, reviewed and owns them).
package com.polysocial.ui.event.album

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.resources.C
import com.polysocial.ui.theme.PolySocialTheme
import java.io.ByteArrayOutputStream
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The album (#426) in each of its Figma section 26 frames: 02, 03, 04, 05 and 06. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumScreenTest {
  @get:Rule val rule = createComposeRule()

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private var backs = 0
  private var retries = 0
  private val opened = mutableListOf<String>()
  private val date = LocalDate.of(2026, 10, 2)

  private fun string(id: Int, vararg args: Any) = context.getString(id, *args)

  private fun show(state: AlbumUiState) {
    rule.setContent {
      PolySocialTheme { AlbumScreen(state, { backs++ }, { retries++ }, { opened += it }) }
    }
  }

  private fun absent(tag: String) = rule.onAllNodesWithTag(tag).assertCountEquals(0)

  /** Waits for [count] nodes tagged [tag]: thumbnails are decoded off the main thread. */
  @OptIn(ExperimentalTestApi::class)
  private fun awaitTag(tag: String, count: Int = 1) =
      rule.waitUntilNodeCount(hasTestTag(tag), count, timeoutMillis = 5_000)

  private fun tile(id: String, thumbnail: AlbumThumbnail) =
      AlbumTile(
          Photo("event", id, "someone", "upload", PhotoStatus.READY, Instant.EPOCH, Instant.MAX),
          thumbnail,
      )

  private fun loaded(
      tiles: List<AlbumTile>,
      wereThere: Boolean = false,
      offline: Boolean = false,
      title: String? = "Balélec warm-up",
      date: LocalDate? = this.date,
  ) = AlbumUiState.Loaded(title, date, wereThere, tiles, offline)

  /** A real 2 × 2 JPEG, as a thumbnail's bytes. */
  private fun jpeg(): ByteArray {
    val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
    return ByteArrayOutputStream()
        .also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        .toByteArray()
  }

  @Test
  fun frame02_showsTheEventTheCountTheDate_andEachThumbnail() {
    show(
        loaded(
            listOf(
                tile("a_0", AlbumThumbnail.Shown(jpeg())),
                tile("b_0", AlbumThumbnail.Loading),
            )
        )
    )

    awaitTag(AlbumTags.photo("a_0"))
    rule.onNodeWithTag(AlbumTags.TITLE).assertTextEquals("Balélec warm-up")
    rule.onNodeWithTag(AlbumTags.META).assertTextEquals("2 photos · Fri 2 Oct")
    rule.onNodeWithTag(AlbumTags.photo("a_0")).assertIsDisplayed()
    rule.onNodeWithContentDescription(string(R.string.album_photo, 1, 2)).assertIsDisplayed()
    rule.onAllNodesWithTag(AlbumTags.LOADING_TILE).assertCountEquals(1)
    absent(AlbumTags.OFFLINE_BANNER)
    absent(AlbumTags.WERE_THERE)
    absent(AlbumTags.EMPTY)
  }

  @Test
  fun frame02_aStudentWhoWasThere_seesThePill() {
    show(loaded(listOf(tile("a_0", AlbumThumbnail.Loading)), wereThere = true))

    rule.onNodeWithTag(AlbumTags.WERE_THERE).assertTextEquals(string(R.string.album_were_there))
  }

  @Test
  fun oneOnlyPhoto_isCountedInTheSingular() {
    show(loaded(listOf(tile("a_0", AlbumThumbnail.Loading))))

    rule.onNodeWithTag(AlbumTags.META).assertTextEquals("1 photo · Fri 2 Oct")
  }

  @Test
  fun anEventThatCantBeRead_showsTheCountAlone_andNoTitle() {
    show(loaded(listOf(tile("a_0", AlbumThumbnail.Loading)), title = null, date = null))

    rule.onNodeWithTag(AlbumTags.META).assertTextEquals("1 photo")
    absent(AlbumTags.TITLE)
  }

  @Test
  fun online_aThumbnailThatCantBeDecodedOrDownloaded_showsThePlaceholder_notNotSaved() {
    show(
        loaded(
            listOf(
                tile("a_0", AlbumThumbnail.Shown(byteArrayOf(1, 2, 3))),
                tile("b_0", AlbumThumbnail.Missing),
            ),
            offline = false,
        )
    )

    awaitTag(AlbumTags.PLACEHOLDER_TILE, count = 2)
    absent(AlbumTags.NOT_SAVED_TILE)
    absent(AlbumTags.photo("a_0"))
  }

  @Test
  fun aTile_opensItsPhoto_whateverItsThumbnailsState() {
    show(
        loaded(
            listOf(
                tile("a_0", AlbumThumbnail.Shown(jpeg())),
                tile("b_0", AlbumThumbnail.Missing),
                tile("c_0", AlbumThumbnail.Loading),
            ),
            offline = true,
        )
    )
    awaitTag(AlbumTags.photo("a_0"))

    rule.onNodeWithTag(AlbumTags.photo("a_0")).performClick()
    // A thumbnail not saved offline still opens: full screen says why (frame 17).
    rule.onNodeWithTag(AlbumTags.NOT_SAVED_TILE).performClick()
    rule.onNodeWithTag(AlbumTags.LOADING_TILE).performClick()

    assertEquals(listOf("a_0", "b_0", "c_0"), opened)
  }

  @Test
  fun frame05_offline_showsTheBanner_andNotSavedTiles() {
    show(
        loaded(
            listOf(tile("a_0", AlbumThumbnail.Shown(jpeg())), tile("b_0", AlbumThumbnail.Missing)),
            offline = true,
        )
    )

    awaitTag(AlbumTags.photo("a_0"))
    rule.onNodeWithText(string(R.string.album_offline)).assertIsDisplayed()
    rule.onNodeWithTag(AlbumTags.NOT_SAVED_TILE).assertIsDisplayed()
    absent(AlbumTags.PLACEHOLDER_TILE)
    rule.onNodeWithText("Not saved on\nthis device").assertIsDisplayed()
    rule.onNodeWithTag(AlbumTags.photo("a_0")).assertIsDisplayed()
  }

  @Test
  fun frame03_loading_showsTheTitle_andGreyTiles() {
    show(AlbumUiState.Loading("Balélec warm-up"))

    rule.onNodeWithTag(AlbumTags.TITLE).assertTextEquals("Balélec warm-up")
    rule.onNodeWithTag(AlbumTags.META).assertTextEquals(string(R.string.album_loading))
    assertTrue(rule.onAllNodesWithTag(AlbumTags.LOADING_TILE).fetchSemanticsNodes().isNotEmpty())
    absent(AlbumTags.GRID)
  }

  @Test
  fun frame04_empty_saysSo_underTheEvent() {
    show(loaded(emptyList(), wereThere = true))

    rule.onNodeWithTag(AlbumTags.EMPTY).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.album_empty_title)).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.album_empty_body)).assertIsDisplayed()
    rule.onNodeWithTag(AlbumTags.META).assertTextEquals("0 photos · Fri 2 Oct")
    rule.onNodeWithTag(AlbumTags.WERE_THERE).assertIsDisplayed()
    absent(AlbumTags.GRID)
    absent(AlbumTags.OFFLINE_BANNER)
  }

  @Test
  fun frame23_emptyOffline_saysNothingIsSavedHere_notNoPhotosYet() {
    show(loaded(emptyList(), offline = true))

    rule.onNodeWithTag(AlbumTags.EMPTY).assertIsDisplayed()
    rule.onNodeWithTag(AlbumTags.OFFLINE_BANNER).assertIsDisplayed()
    // Only the server can say the album is empty (#618 review).
    rule.onNodeWithText(string(R.string.album_empty_offline_title)).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.album_empty_offline_body)).assertIsDisplayed()
    rule.onAllNodesWithText(string(R.string.album_empty_title)).assertCountEquals(0)
  }

  @Test
  fun frame06_couldntLoad_retries() {
    show(AlbumUiState.Failed)

    rule.onNodeWithText(string(R.string.album_error_title)).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.album_error_body)).assertIsDisplayed()
    rule.onNodeWithTag(C.Tag.error_retry).performClick()

    assertEquals(1, retries)
  }

  @Test
  fun back_leaves() {
    show(AlbumUiState.Loading(null))

    rule.onNodeWithTag(AlbumTags.BACK).performClick()

    assertEquals(1, backs)
    rule.onNodeWithText(string(R.string.album_title)).assertIsDisplayed()
  }

  // Adding photos (#388): frames 02, 04, 07 to 10, 21 and 24.

  private var adds = 0
  private val retriedUploads = mutableListOf<UploadTile>()
  private var tryAgains = 0
  private var dismissals = 0
  private val lastDay = LocalDate.of(2026, 10, 11)

  private fun showAdding(state: AlbumUiState, notice: AlbumNotice? = null) {
    rule.setContent {
      PolySocialTheme {
        AlbumScreen(
            state,
            { backs++ },
            { retries++ },
            { opened += it },
            adding =
                AlbumAdding(
                    notice,
                    onAdd = { adds++ },
                    onRetryUpload = { retriedUploads += it },
                    onTryAgain = { tryAgains++ },
                    onDismissNotice = { dismissals++ },
                ),
        )
      }
    }
  }

  private fun note() = rule.onNodeWithTag(AlbumAddTags.NOTE)

  @Test
  fun noBar_forSomeoneWhoDoesntAdd() {
    show(loaded(listOf(tile("a_0", AlbumThumbnail.Loading))))
    absent(AlbumAddTags.BAR)
  }

  @Test
  fun frame21_upTo10_andFrame02_theNumberLeft_andTheButtonAddsPhotos() {
    val emptyAlbum = loaded(emptyList()).copy(adding = AddPhotos.Open(10, lastDay, 0))
    showAdding(emptyAlbum)

    note().assertTextEquals("You can add up to 10 photos until Sun 11 Oct.")
    rule.onNodeWithText(string(R.string.album_empty_add_body)).assertIsDisplayed()
    rule.onNodeWithTag(AlbumAddTags.BUTTON).assertTextEquals("Add photos").performClick()
    assertEquals(1, adds)
  }

  @Test
  fun frame02_aFewLeft() {
    showAdding(
        loaded(listOf(tile("a_0", AlbumThumbnail.Loading)))
            .copy(adding = AddPhotos.Open(4, lastDay, 0))
    )
    note().assertTextEquals("You can add 4 more photos until Sun 11 Oct.")
  }

  @Test
  fun frame09_atTheLimit_theButtonIsGreyed_andDoesNothing() {
    showAdding(loaded(emptyList()).copy(adding = AddPhotos.Open(0, lastDay, 0)))

    note()
        .assertTextEquals(
            "You’ve added 10 photos, the most for one event. Delete one of yours to add another."
        )
    rule.onNodeWithTag(AlbumAddTags.BUTTON).assertIsNotEnabled().performClick()
    assertEquals(0, adds)
  }

  @Test
  fun closed_onlyTheNote_saysWhenAddingClosed_andWhenTheAlbumIsDeleted() {
    showAdding(
        loaded(emptyList()).copy(adding = AddPhotos.Closed(lastDay, LocalDate.of(2026, 11, 3)))
    )

    absent(AlbumAddTags.BUTTON)
    note()
        .assertTextEquals(
            "Adding photos closed on Sun 11 Oct, 7 days after the event. The album is deleted on Tue 3 Nov."
        )
  }

  @Test
  fun frame25_beforeAddingOpens_onlyTheNote_saysWhen() {
    showAdding(
        loaded(emptyList())
            .copy(adding = AddPhotos.NotYet(java.time.LocalDateTime.of(2026, 10, 3, 18, 30)))
    )

    absent(AlbumAddTags.BUTTON)
    note()
        .assertTextEquals(
            "You can add photos from Sat 3 Oct at 18:30, 30 minutes before the event."
        )
    rule.onNodeWithText(string(R.string.album_empty_body)).assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "fr-rFR")
  fun aSendingTile_saysItsPercentage_inThePhonesLanguage() {
    showAdding(
        loaded(listOf(tile("a_0", AlbumThumbnail.Loading)))
            .copy(uploads = listOf(UploadTile.Sending(1, 0.62f))),
    )

    // French spaces the sign ("62 %"), unlike the English "62%".
    val french = NumberFormat.getPercentInstance(Locale.FRANCE).format(0.62)
    assertNotEquals("62%", french)
    rule.onNodeWithContentDescription("Uploading photo, $french").assertIsDisplayed()
  }

  @Test
  fun frames07And08_whileSending_theButtonCountsThem_andTheTilesComeFirst() {
    val state =
        loaded(listOf(tile("a_0", AlbumThumbnail.Loading)))
            .copy(
                adding = AddPhotos.Open(7, lastDay, 2),
                uploads = listOf(UploadTile.Sending(1, 0.62f), UploadTile.Failed(2)),
            )
    showAdding(state)

    rule
        .onNodeWithTag(AlbumAddTags.BUTTON)
        .assertTextEquals("Uploading 2 photos…")
        .assertIsNotEnabled()
    rule.onNodeWithContentDescription("Uploading photo, 62%").assertIsDisplayed()
    // The meta counts only the ready photos.
    rule
        .onNodeWithTag(AlbumTags.META)
        .assertTextEquals(
            context.resources.getQuantityString(R.plurals.album_meta, 1, 1, "Fri 2 Oct")
        )

    rule.onNodeWithTag(AlbumAddTags.FAILED_TILE).performClick()
    assertEquals(listOf<UploadTile>(UploadTile.Failed(2)), retriedUploads)
  }

  @Test
  fun aPhotoLeftUploading_showsRetry_evenWithNoReadyPhoto() {
    val left = Photo("event", "me_3", "me", "up", PhotoStatus.UPLOADING, null, Instant.MAX)
    showAdding(
        loaded(emptyList())
            .copy(adding = AddPhotos.Open(9, lastDay, 0), uploads = listOf(UploadTile.Lost(left)))
    )

    absent(AlbumTags.EMPTY)
    rule.onNodeWithTag(AlbumAddTags.FAILED_TILE).performClick()
    assertEquals(listOf<UploadTile>(UploadTile.Lost(left)), retriedUploads)
  }

  @Test
  fun aFailedPhoto_offersRetry_toTalkBack_byName() {
    showAdding(
        loaded(emptyList())
            .copy(adding = AddPhotos.Open(9, lastDay, 0), uploads = listOf(UploadTile.Failed(2)))
    )

    val retry = context.getString(R.string.album_upload_retry)
    rule
        .onNodeWithTag(AlbumAddTags.FAILED_TILE)
        .assert(
            SemanticsMatcher("its click is named $retry") {
              it.config.getOrNull(SemanticsActions.OnClick)?.label == retry
            }
        )
        .performSemanticsAction(SemanticsActions.OnClick)
    assertEquals(listOf<UploadTile>(UploadTile.Failed(2)), retriedUploads)
  }

  @Test
  fun frame10_offline_tryAgain() {
    showAdding(
        loaded(emptyList()).copy(adding = AddPhotos.Open(10, lastDay, 0)),
        AlbumNotice.Offline,
    )

    rule.onNodeWithText("You’re offline. No photos were added.").assertIsDisplayed()
    rule.onNodeWithTag(AlbumAddTags.NOTICE_ACTION).performClick()
    assertEquals(1, tryAgains)
  }

  @Test
  fun frame24_photosNotAdded_hasNoButton() {
    showAdding(
        loaded(emptyList()).copy(adding = AddPhotos.Open(10, lastDay, 0)),
        AlbumNotice.NotAdded(1),
    )

    rule.onNodeWithText("1 photo couldn’t be added.").assertIsDisplayed()
    absent(AlbumAddTags.NOTICE_ACTION)
  }
}
