// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests of the Memories screen's Figma M3
// section 33 frames, #394); Konstantinos Perdikeas (directed, reviewed and owns them).
package com.polysocial.ui.memories

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.ui.event.album.AlbumTags
import com.polysocial.ui.event.album.AlbumThumbnail
import com.polysocial.ui.event.album.AlbumTile
import com.polysocial.ui.friend.FriendsTags
import com.polysocial.ui.profile.LogoutState
import com.polysocial.ui.profile.ProfileScreen
import com.polysocial.ui.theme.PolySocialTheme
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Memories (#394) in each of its Figma M3 section 33 frames. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp")
class MemoriesScreenTest {
  @get:Rule val rule = createComposeRule()

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private var backs = 0
  private var retries = 0
  private val albums = mutableListOf<String>()
  private val photos = mutableListOf<Pair<String, String>>()

  private fun string(id: Int) = context.getString(id)

  private fun meta(day: String, count: Int) =
      context.resources.getQuantityString(R.plurals.memories_meta, count, day, count)

  private fun show(state: MemoriesUiState) {
    rule.setContent {
      PolySocialTheme {
        MemoriesScreen(
            state,
            { backs++ },
            { retries++ },
            { albums += it },
            { event, photo -> photos += event to photo },
        )
      }
    }
  }

  private fun absent(tag: String) = rule.onAllNodesWithTag(tag).assertCountEquals(0)

  private fun absentText(text: String) = rule.onAllNodesWithText(text).assertCountEquals(0)

  /** Waits for [count] nodes tagged [tag]: thumbnails are decoded off the main thread. */
  @OptIn(ExperimentalTestApi::class)
  private fun awaitTag(tag: String, count: Int = 1) =
      rule.waitUntilNodeCount(hasTestTag(tag), count, timeoutMillis = 5_000)

  private fun tile(event: String, id: String, thumbnail: AlbumThumbnail = AlbumThumbnail.Missing) =
      AlbumTile(
          Photo(event, id, "someone", "upload", PhotoStatus.READY, Instant.EPOCH, Instant.MAX),
          thumbnail,
      )

  private val climbing =
      MemoriesEvent(
          "climbing",
          "Climbing night",
          LocalDate.of(2026, 12, 12),
          listOf(tile("climbing", "c1"), tile("climbing", "c2")),
      )

  private val quiz =
      MemoriesEvent("quiz", "Quiz night", LocalDate.of(2026, 12, 4), listOf(tile("quiz", "q1")))

  /** A real 2 × 2 JPEG, as a thumbnail's bytes. */
  private fun jpeg(): ByteArray {
    val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
    return ByteArrayOutputStream()
        .also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        .toByteArray()
  }

  @Test
  fun photos_showTheIntro_andEachEventsTitleDayCountAndPhotos_latestFirst() {
    show(MemoriesUiState.Loaded(listOf(climbing, quiz), offline = false))

    rule.onNodeWithTag(MemoriesTags.INTRO).assertIsDisplayed()
    rule.onNodeWithText("Climbing night").assertIsDisplayed()
    rule.onNodeWithText(meta("Sat 12 Dec", 2)).assertIsDisplayed()
    rule.onNodeWithText("Quiz night").assertIsDisplayed()
    // One photo: the singular.
    rule.onNodeWithText(meta("Fri 4 Dec", 1)).assertIsDisplayed()
    assertEquals("Fri 4 Dec · 1 photo", meta("Fri 4 Dec", 1))
    // Online, a thumbnail that couldn't be read is the placeholder, as in the album.
    rule.onAllNodesWithTag(AlbumTags.PLACEHOLDER_TILE).assertCountEquals(3)
    absent(AlbumTags.OFFLINE_BANNER)
    absent(MemoriesTags.PARTLY_FAILED)
    val titles = rule.onAllNodesWithText("night", substring = true).fetchSemanticsNodes()
    assertEquals(
        listOf("Climbing night", "Quiz night"),
        titles.map { it.config[SemanticsProperties.Text][0].text },
    )
  }

  @Test
  fun aReadThumbnail_isShown() {
    val event = climbing.copy(tiles = listOf(tile("climbing", "c1", AlbumThumbnail.Shown(jpeg()))))
    show(MemoriesUiState.Loaded(listOf(event), offline = false))

    awaitTag(AlbumTags.photo("c1"))
    rule.onNodeWithTag(AlbumTags.photo("c1")).assertIsDisplayed()
  }

  @Test
  fun anEventsHeading_opensItsAlbum_andAPhoto_opensItInItsEvent() {
    show(MemoriesUiState.Loaded(listOf(climbing, quiz), offline = false))

    rule.onNodeWithTag(MemoriesTags.event("quiz")).performClick()
    rule.onAllNodesWithTag(AlbumTags.PLACEHOLDER_TILE)[1].performClick()

    assertEquals(listOf("quiz"), albums)
    assertEquals(listOf("climbing" to "c2"), photos)
  }

  @Test
  fun offline_showsTheBanner_andNotSavedTiles() {
    show(MemoriesUiState.Loaded(listOf(climbing), offline = true))

    rule.onNodeWithTag(MemoriesTags.INTRO).assertIsDisplayed()
    rule.onNodeWithTag(AlbumTags.OFFLINE_BANNER).assertIsDisplayed()
    rule.onAllNodesWithTag(AlbumTags.NOT_SAVED_TILE).assertCountEquals(2)
    absent(AlbumTags.PLACEHOLDER_TILE)
  }

  @Test
  fun loading_showsLoadingPhotos_andGreyTiles_only() {
    show(MemoriesUiState.Loading)

    rule.onNodeWithTag(MemoriesTags.LOADING).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.album_loading)).assertIsDisplayed()
    absent(MemoriesTags.INTRO)
    absent(MemoriesTags.GRID)
    absent(MemoriesTags.EMPTY)
  }

  @Test
  fun empty_saysNoMemoriesYet_andHowLongTheyStay_withoutTheIntro() {
    show(MemoriesUiState.Loaded(emptyList(), offline = false))

    rule.onNodeWithTag(MemoriesTags.EMPTY).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.memories_empty_title)).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.memories_empty_body)).assertIsDisplayed()
    absent(MemoriesTags.INTRO)
    absent(AlbumTags.OFFLINE_BANNER)
  }

  @Test
  fun emptyOffline_saysNoneIsSavedHere_belowTheBanner_notNoMemoriesYet() {
    show(MemoriesUiState.Loaded(emptyList(), offline = true))

    rule.onNodeWithTag(AlbumTags.OFFLINE_BANNER).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.memories_empty_offline_title)).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.memories_empty_offline_body)).assertIsDisplayed()
    absentText(string(R.string.memories_empty_title))
  }

  @Test
  fun someAlbumsFailing_showsTheOthers_belowARetryNote() {
    show(MemoriesUiState.Loaded(listOf(climbing), offline = false, partlyFailed = true))

    rule.onNodeWithTag(MemoriesTags.PARTLY_FAILED).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.memories_partly_failed)).assertIsDisplayed()
    rule.onNodeWithText("Climbing night").assertIsDisplayed()
    // The note comes before the first event, as in Figma.
    assertTrue(
        rule.onNodeWithTag(MemoriesTags.PARTLY_FAILED).fetchSemanticsNode().boundsInRoot.bottom <=
            rule.onNodeWithText("Climbing night").fetchSemanticsNode().boundsInRoot.top
    )
    rule.onNodeWithTag(MemoriesTags.PARTLY_FAILED_RETRY).assertTextEquals(string(R.string.retry))
    rule.onNodeWithTag(MemoriesTags.PARTLY_FAILED_RETRY).performClick()

    assertEquals(1, retries)
  }

  @Test
  fun someAlbumsFailing_offline_showsBothNotes() {
    show(MemoriesUiState.Loaded(listOf(climbing), offline = true, partlyFailed = true))

    rule.onNodeWithTag(AlbumTags.OFFLINE_BANNER).assertIsDisplayed()
    rule.onNodeWithTag(MemoriesTags.PARTLY_FAILED).assertIsDisplayed()
  }

  @Test
  fun couldntLoad_explains_andTryAgainRetries() {
    show(MemoriesUiState.Failed)

    rule.onNodeWithText(string(R.string.memories_error_title)).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.memories_error_body)).assertIsDisplayed()
    rule.onNodeWithText(string(R.string.memories_try_again)).performClick()

    assertEquals(1, retries)
    absent(MemoriesTags.GRID)
  }

  @Test
  fun theProfileTab_hasAMemoriesRow_afterFriends_thatOpensMemories() {
    var opened = 0
    rule.setContent {
      PolySocialTheme {
        ProfileScreen(
            LogoutState.Idle,
            {},
            {},
            {},
            onOpenFriends = {},
            onOpenMemories = { opened++ },
        )
      }
    }

    val friends = rule.onNodeWithTag(FriendsTags.ENTRY).getUnclippedBoundsInRoot()
    val memories = rule.onNodeWithTag(MemoriesTags.ENTRY).getUnclippedBoundsInRoot()
    assertTrue(memories.top >= friends.bottom)
    rule.onNodeWithTag(MemoriesTags.ENTRY).assertTextContains(string(R.string.memories_title))
    rule.onNodeWithTag(MemoriesTags.ENTRY).performClick()
    assertEquals(1, opened)
  }

  @Test
  fun withoutMemories_theProfileScreenHasNoRow_asOnAnAssociationsOrganizationTab() {
    rule.setContent { PolySocialTheme { ProfileScreen(LogoutState.Idle, {}, {}, {}, {}) } }

    absent(MemoriesTags.ENTRY)
  }

  @Test
  fun theHeader_saysMemories_andBackLeaves() {
    show(MemoriesUiState.Loading)

    rule.onNodeWithText(string(R.string.memories_title)).assertIsDisplayed()
    rule.onNodeWithTag(MemoriesTags.BACK).performClick()

    assertEquals(1, backs)
  }
}
