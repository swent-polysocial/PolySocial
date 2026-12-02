// Contributors: OpenAI Codex (GPT-6.2 Sol, high; event map behavior tests, #389).
package com.polysocial.ui.event.detail

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.Event
import com.polysocial.model.event.validEvent
import com.polysocial.resources.C
import com.polysocial.ui.map.MapRenderStatus
import com.polysocial.ui.map.MapTags
import com.polysocial.ui.theme.PolySocialTheme
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h800dp")
class EventLocationMapTest {
  @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

  private val venue = Coordinates(46.52, 6.56)
  private val event =
      validEvent(startTime = Instant.parse("2027-02-17T18:00:00Z"))
          .copy(
              id = "event-389",
              isPrivate = true,
              location = venue,
              locationName = "Satellite",
              description = "Meet at the venue. ".repeat(55),
          )
  private val loaded =
      EventDetailUiState.Loaded(eventDetails(event, ZoneId.of("Europe/Zurich")), isOffline = false)
  private val rendered = mutableListOf<Pair<Event, Boolean>>()
  private val directions = mutableListOf<Coordinates>()
  private var detailBacks = 0
  private var renderAnswer: MapRenderStatus? = MapRenderStatus.READY

  private fun show(
      state: EventDetailUiState.Loaded = loaded,
      tokenConfigured: Boolean = true,
  ) {
    val maps =
        EventLocationMaps(tokenConfigured) { event, _, status, open ->
          LaunchedEffect(Unit) {
            rendered += event to (open != null)
            renderAnswer?.let(status)
          }
          Box(Modifier.fillMaxSize().testTag(FAKE_MAP))
        }
    compose.setContent {
      PolySocialTheme {
        EventDetailScreen(
            state,
            onBack = { detailBacks++ },
            onRetry = {},
            directions = EventDirections(onOpen = { directions += it }),
            locationMaps = maps,
        )
      }
    }
  }

  @Test
  fun theStillCardAndLocationOpenTheSamePrivateEventAndBackReturnsToItsDetail() {
    show()

    val card = node(EventLocationMapTags.CARD).performScrollTo().assertIsDisplayed()
    val initialCardY = card.fetchSemanticsNode().positionInRoot.y
    compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) {
      it(0f, 120f)
    }
    val scrolledCardY = card.assertIsDisplayed().fetchSemanticsNode().positionInRoot.y
    assertTrue(scrolledCardY < initialCardY)
    card.performClick()
    node(EventLocationMapTags.SCREEN).assertIsDisplayed()
    compose.runOnIdle { assertEquals(listOf(event to true, event to false), rendered) }
    node(EventLocationMapTags.BACK).performClick()
    assertEquals(scrolledCardY, card.assertIsDisplayed().fetchSemanticsNode().positionInRoot.y)
    node(EventLocationMapTags.SCREEN).assertDoesNotExist()

    node(EventDetailTags.LOCATION)
        .performScrollTo()
        .assertTextEquals(event.locationName)
        .performClick()
    node(EventLocationMapTags.SCREEN).assertIsDisplayed()
    node(EventDetailTags.DIRECTIONS).performClick()
    compose.runOnIdle {
      assertEquals(listOf(venue), directions)
      compose.activity.onBackPressedDispatcher.onBackPressed()
    }
    node(EventDetailTags.LOCATION).assertIsDisplayed()
    compose.runOnIdle { assertEquals(0, detailBacks) }
  }

  @Test
  fun anOfflineEventKeepsTheMapWhenCachedTilesAreAvailable() {
    show(loaded.copy(isOffline = true))

    node(EventDetailTags.LOCATION).performScrollTo().performClick()

    node(EventLocationMapTags.OFFLINE).assertIsDisplayed()
    node(FAKE_MAP).assertIsDisplayed()
    node(MapTags.ERROR).assertDoesNotExist()
    compose.runOnIdle { assertEquals(event to false, rendered.last()) }
  }

  @Test
  fun missingTokenShowsTheMapTabSetupStateInBothViewsWithoutCreatingARenderer() {
    show(tokenConfigured = false)

    node(EventLocationMapTags.CARD).performScrollTo()
    compose.onNodeWithTag(MapTags.SETUP, useUnmergedTree = true).assertIsDisplayed()
    node(EventLocationMapTags.CARD).performClick()
    node(MapTags.SETUP).assertIsDisplayed()
    node(EventLocationMapTags.BACK).performClick()
    node(EventLocationMapTags.CARD).assertIsDisplayed()

    compose.runOnIdle { assertTrue(rendered.isEmpty()) }
  }

  @Test
  fun invalidCoordinatesKeepTheLocationReadableWithoutAnOpenMapAction() {
    val malformed = event.copy(location = Coordinates(Double.NaN, venue.longitude))
    show(loaded.copy(details = loaded.details.copy(event = malformed)))

    node(EventDetailTags.LOCATION).performScrollTo().assertHasNoClickAction()
    node(EventLocationMapTags.CARD).assertDoesNotExist()
    compose.runOnIdle { assertTrue(rendered.isEmpty()) }
  }

  @Test
  fun aSilentRendererStopsLoadingAndRetryCanRecover() {
    renderAnswer = null
    show(loaded.copy(hasEnded = true))
    node(EventDetailTags.LOCATION).performScrollTo().performClick()
    node(EventDetailTags.DIRECTIONS).assertDoesNotExist()
    node(C.Tag.loading_state).assertIsDisplayed()

    compose.mainClock.advanceTimeBy(12_500)
    node(MapTags.ERROR).assertIsDisplayed()
    compose.runOnIdle { renderAnswer = MapRenderStatus.READY }
    node(MapTags.RETRY).performClick()

    node(MapTags.ERROR).assertDoesNotExist()
    node(C.Tag.loading_state).assertDoesNotExist()
    compose.runOnIdle { assertEquals(2, rendered.count { !it.second }) }
  }

  private fun node(tag: String) = compose.onNodeWithTag(tag)

  private companion object {
    const val FAKE_MAP = "event_location_fake_tiles"
  }
}
