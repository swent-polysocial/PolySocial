// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests of the album's row, #426);
// Konstantinos Perdikeas (directed, reviewed and owns them).
package com.polysocial.ui.event.detail

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.event.validEvent
import com.polysocial.ui.event.album.AlbumEntry
import com.polysocial.ui.event.album.AlbumEntryTags
import com.polysocial.ui.theme.PolySocialTheme
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The album's row (#426, Figma section 26) on a student's event detail (frames 01, 19 and 22) and
 * on an association's manage event (frame 18).
 */
@RunWith(AndroidJUnit4::class)
class EventDetailAlbumRowTest {
  @get:Rule val rule = createComposeRule()

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private var opens = 0

  private fun string(id: Int) = context.getString(id)

  private fun state(associationEvent: Boolean = false, isOrganizer: Boolean = false) =
      EventDetailUiState.Loaded(
          EventDetails(
              event =
                  validEvent(title = "Balélec warm-up")
                      .copy(id = "party", isAssociationEvent = associationEvent),
              date = LocalDate.of(2026, 10, 3),
              startTime = LocalTime.of(20, 0),
              endTime = null,
              endDayOffset = 0,
          ),
          isOffline = false,
          isOrganizer = isOrganizer,
      )

  private fun show(state: EventDetailUiState.Loaded, entry: AlbumEntry?) {
    rule.setContent {
      PolySocialTheme {
        EventDetailScreen(
            state,
            onBack = {},
            onRetry = {},
            album = EventAlbumEntry(entry) { opens++ },
        )
      }
    }
  }

  private fun assertRow(title: String, subtitle: Int) {
    rule.onNodeWithTag(AlbumEntryTags.TITLE, useUnmergedTree = true).assertTextEquals(title)
    rule
        .onNodeWithTag(AlbumEntryTags.SUBTITLE, useUnmergedTree = true)
        .assertTextEquals(string(subtitle))
  }

  @Test
  fun frame01_aStudentWhoCheckedIn_seesTheCountAndWereThere_andOpensTheAlbum() {
    show(state(), AlbumEntry.Open(photoCount = 23, wereThere = true))

    assertRow("Event album · 23 photos", R.string.album_entry_were_there)
    rule.onNodeWithTag(AlbumEntryTags.ROW).performScrollTo().performClick()

    assertEquals(1, opens)
  }

  @Test
  fun frame22_aStudentOrganizer_seesThePhotosFromTheStudentsWhoCheckedIn() {
    show(state(isOrganizer = true), AlbumEntry.Open(photoCount = 1, wereThere = false))

    assertRow("Event album · 1 photo", R.string.album_entry_organizer)
  }

  @Test
  fun frame19_aStudentNotCheckedIn_seesItLocked_andTapsThrough() {
    show(state(), AlbumEntry.Locked)

    assertRow(string(R.string.album_title), R.string.album_entry_locked)
    rule.onNodeWithTag(AlbumEntryTags.ROW).performScrollTo().performClick()

    assertEquals(1, opens)
  }

  @Test
  fun aCountThatCantBeRead_leavesTheTitleAlone() {
    show(state(), AlbumEntry.Open(photoCount = null, wereThere = true))

    assertRow(string(R.string.album_title), R.string.album_entry_were_there)
  }

  @Test
  fun withoutAnEntry_thereIsNoRow() {
    show(state(), null)

    rule.onAllNodesWithTag(AlbumEntryTags.ROW).assertCountEquals(0)
  }

  @Test
  fun frame18_manageEvent_countsThePhotos_andOpensTheAlbum_notAnUnavailableMessage() {
    show(
        state(associationEvent = true, isOrganizer = true),
        AlbumEntry.Open(photoCount = 23, wereThere = false),
    )

    assertRow("Event album · 23 photos", R.string.album_entry_organizer)
    rule.onNodeWithTag(ManageEventTags.ALBUM).performScrollTo().performClick()

    assertEquals(1, opens)
    rule.onAllNodesWithText(string(R.string.manage_event_not_available)).assertCountEquals(0)
  }

  @Test
  fun manageEvent_keepsTheRow_whileItsCountIsRead() {
    show(state(associationEvent = true, isOrganizer = true), null)

    assertRow(string(R.string.album_title), R.string.album_entry_organizer)
  }
}
