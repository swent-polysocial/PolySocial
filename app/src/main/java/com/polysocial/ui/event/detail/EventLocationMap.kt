// Contributors: OpenAI Codex (GPT-6.2 Sol, high; still and full-screen event maps, #389).
package com.polysocial.ui.event.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.polysocial.R
import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.Event
import com.polysocial.ui.common.LoadingState
import com.polysocial.ui.common.OfflineBanner
import com.polysocial.ui.common.SubpageHeader
import com.polysocial.ui.map.MapError
import com.polysocial.ui.map.MapRenderStatus
import com.polysocial.ui.map.MapSetupNotice
import com.polysocial.ui.map.MapboxRenderer
import com.polysocial.ui.map.mapboxTokenConfigured
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.MapLand
import kotlinx.coroutines.delay

internal object EventLocationMapTags {
  const val CARD = "event_location_map_card"
  const val SCREEN = "event_location_full_map"
  const val BACK = "event_location_map_back"
  const val OFFLINE = "event_location_map_offline"
}

/** Draws one event. A non-null open action means a still map. */
typealias EventLocationMapRenderer =
    @Composable (Event, Dp, (MapRenderStatus) -> Unit, (() -> Unit)?) -> Unit

/** Supplies the SDK-backed renderer or a test renderer for both surfaces. */
class EventLocationMaps(
    internal val tokenConfigured: Boolean,
    internal val render: EventLocationMapRenderer,
)

@Composable
internal fun eventLocationMaps(tokenConfigured: Boolean = mapboxTokenConfigured()) =
    remember(tokenConfigured) {
      EventLocationMaps(tokenConfigured) { event, bottomInset, status, open ->
        MapboxRenderer(
            listOf(event),
            {},
            status,
            bottomInset,
            focus = event.location,
            onOpenPreview = open,
        )
      }
    }

private val previewHeight = 148.dp
private val mapOverlayMargin = 12.dp
private const val mapLoadDeadlineMillis = 12_000L

@Composable
internal fun EventLocationCard(event: Event, maps: EventLocationMaps, onOpen: () -> Unit) {
  val openLabel = stringResource(R.string.event_detail_open_map)
  Box(
      Modifier.fillMaxWidth()
          .heightIn(min = previewHeight)
          .clip(RoundedCornerShape(16.dp))
          .background(MapLand)
          .clickable(onClickLabel = openLabel, role = Role.Button, onClick = onOpen)
          .testTag(EventLocationMapTags.CARD),
      contentAlignment = Alignment.Center,
  ) {
    if (maps.tokenConfigured) {
      Box(Modifier.fillMaxWidth().height(previewHeight)) {
        EventMapCanvas(event, maps, mapOverlayMargin, onOpen)
      }
    } else {
      MapSetupNotice(Modifier.fillMaxWidth())
    }
  }
}

@Composable
internal fun FullEventLocationMap(
    state: EventDetailUiState.Loaded,
    maps: EventLocationMaps,
    snackbarHostState: SnackbarHostState,
    onDirections: (Coordinates) -> Unit,
    onBack: () -> Unit,
) {
  BackHandler(onBack = onBack)
  val event = state.details.event
  val density = LocalDensity.current
  val navigationBar = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
  var footerHeight by remember { mutableIntStateOf(0) }
  val footerInset = if (state.hasEnded) 0.dp else with(density) { footerHeight.toDp() }
  val mapBottomInset = footerInset + mapOverlayMargin
  Box(
      Modifier.fillMaxSize()
          .background(MaterialTheme.colorScheme.surface)
          .testTag(EventLocationMapTags.SCREEN)
  ) {
    if (maps.tokenConfigured) {
      Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).background(MapLand)) {
        EventMapCanvas(event, maps, mapBottomInset)
      }
    } else {
      MapSetupNotice(Modifier.align(Alignment.Center).padding(24.dp))
    }
    Column(
        Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(mapOverlayMargin),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      EventLocationHeader(event, onBack)
      if (maps.tokenConfigured && state.isOffline) {
        OfflineBanner(
            stringResource(R.string.event_detail_map_offline),
            EventLocationMapTags.OFFLINE,
        )
      }
    }
    if (!state.hasEnded) {
      Box(
          Modifier.align(Alignment.BottomCenter)
              .padding(start = mapOverlayMargin, end = mapOverlayMargin, bottom = navigationBar)
              .onSizeChanged { footerHeight = it.height }
              .padding(bottom = mapOverlayMargin)
      ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          DirectionsButton(
              { onDirections(event.location) },
              Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
          )
        }
      }
    }
    SnackbarHost(
        snackbarHostState,
        Modifier.align(Alignment.BottomCenter).padding(bottom = navigationBar + mapBottomInset),
    )
  }
}

@Composable
private fun EventLocationHeader(event: Event, onBack: () -> Unit) {
  Card(
      Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(24.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
  ) {
    SubpageHeader(EventLocationMapTags.BACK, onBack) {
      Column(
          Modifier.heightIn(min = 72.dp).padding(start = 14.dp, top = 12.dp, bottom = 12.dp),
          verticalArrangement = Arrangement.Center,
      ) {
        Text(
            event.title,
            modifier = Modifier.semantics { heading() },
            color = Ink,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            event.locationName.ifBlank { stringResource(R.string.event_detail_unnamed_location) },
            color = Ink2,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

/** Bounds the wait for the initial SDK callback and recreates the renderer on Retry. */
@Composable
private fun EventMapCanvas(
    event: Event,
    maps: EventLocationMaps,
    bottomInset: Dp,
    onOpenPreview: (() -> Unit)? = null,
) {
  var generation by remember { mutableIntStateOf(0) }
  key(event.location, generation) {
    var status by remember { mutableStateOf(MapRenderStatus.LOADING) }
    LaunchedEffect(status) {
      if (status == MapRenderStatus.LOADING) {
        delay(mapLoadDeadlineMillis)
        status = MapRenderStatus.ERROR
      }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      maps.render(event, bottomInset, { status = it }, onOpenPreview)
      when (status) {
        MapRenderStatus.LOADING -> LoadingState(stringResource(R.string.map_render_loading))
        MapRenderStatus.ERROR ->
            MapError(R.string.map_tiles_error, { generation++ }, Modifier.padding(16.dp))
        MapRenderStatus.READY -> Unit
      }
    }
  }
}
