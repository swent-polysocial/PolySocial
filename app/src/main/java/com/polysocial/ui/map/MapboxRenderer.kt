// Contributors: OpenAI Codex (GPT-6.2 Sol, high; reused map camera, pin and ornaments for an event,
// #389).
// Contributors: OpenAI Codex (Mapbox Compose renderer for #50).
package com.polysocial.ui.map

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.google.gson.JsonPrimitive
import com.mapbox.annotation.MapboxDelicateApi
import com.mapbox.annotation.MapboxExperimental
import com.mapbox.geojson.Point
import com.mapbox.maps.MapLoadingErrorType
import com.mapbox.maps.MapboxExperimental as MapboxSdkExperimental
import com.mapbox.maps.extension.compose.MapboxMap
import com.mapbox.maps.extension.compose.MapboxMapComposable
import com.mapbox.maps.extension.compose.MapboxMapScope
import com.mapbox.maps.extension.compose.animation.viewport.rememberMapViewportState
import com.mapbox.maps.extension.compose.annotation.generated.CircleAnnotationGroup
import com.mapbox.maps.extension.compose.annotation.generated.CircleAnnotationGroupState
import com.mapbox.maps.extension.compose.ornaments.attribution.MapAttributionScope
import com.mapbox.maps.extension.compose.rememberMapState
import com.mapbox.maps.plugin.annotation.generated.CircleAnnotationOptions
import com.mapbox.maps.plugin.gestures.OnMapClickListener
import com.mapbox.maps.plugin.gestures.generated.GesturesSettings
import com.polysocial.R
import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.Event

/** Whether this build supplies a public Mapbox token for the map surfaces. */
@Composable
internal fun mapboxTokenConfigured(): Boolean =
    stringResource(R.string.mapbox_access_token).startsWith("pk.")

/**
 * Renders authorized events supplied by the caller without reading data or enabling a location
 * puck. [focus] centres the camera on an individual venue. Supplying [onOpenPreview] makes the map
 * a still, tappable preview. Focused maps face north and the full map allows pan and zoom. The logo
 * and attribution stay above the caller's bottom overlay.
 */
@Composable
@OptIn(MapboxExperimental::class, MapboxDelicateApi::class, MapboxSdkExperimental::class)
internal fun MapboxRenderer(
    events: List<Event>,
    onSelectEvent: (String) -> Unit,
    onStatus: (MapRenderStatus) -> Unit,
    bottomInset: Dp,
    focus: Coordinates? = null,
    onOpenPreview: (() -> Unit)? = null,
) {
  val still = onOpenPreview != null
  val mapState = rememberMapState {
    if (focus != null || still) {
      gesturesState.gesturesSettings = GesturesSettings {
        rotateEnabled = false
        pitchEnabled = false
        if (still) {
          scrollEnabled = false
          pinchScrollEnabled = false
          pinchToZoomEnabled = false
          doubleTapToZoomInEnabled = false
          doubleTouchToZoomOutEnabled = false
          quickZoomEnabled = false
        }
      }
    }
  }
  val currentStatus = rememberUpdatedState(onStatus)
  val currentSelect = rememberUpdatedState(onSelectEvent)
  val lifecycle = remember(mapState) { MapRenderLifecycle { currentStatus.value(it) } }
  LaunchedEffect(mapState) { mapState.mapLoadingErrorEvents.collect { lifecycle.onError(it.type) } }
  LaunchedEffect(mapState) { mapState.mapLoadedEvents.collect { lifecycle.onLoaded() } }
  val annotations =
      remember(events) {
        events.map { event ->
          CircleAnnotationOptions()
              .withPoint(Point.fromLngLat(event.location.longitude, event.location.latitude))
              .withCircleColor(categoryColor(event.category).toArgb())
              .withCircleRadius(12.0)
              .withCircleStrokeColor(Color.White.toArgb())
              .withCircleStrokeWidth(3.0)
              .withData(JsonPrimitive(event.id))
        }
      }
  val groupState =
      remember(still) {
        CircleAnnotationGroupState().apply {
          if (!still) {
            interactionsState.onClicked { annotation ->
              currentSelect.value(checkNotNull(annotation.getData()).asString)
              true
            }
          }
        }
      }
  val mapContent: @Composable @MapboxMapComposable MapboxMapScope.() -> Unit = {
    CircleAnnotationGroup(annotations, circleAnnotationGroupState = groupState)
  }
  MapboxMap(
      modifier = Modifier.fillMaxSize().testTag(MapTags.CANVAS),
      mapState = mapState,
      mapViewportState =
          rememberMapViewportState {
            setCameraOptions {
              if (focus == null) {
                center(Point.fromLngLat(6.6323, 46.5197))
                zoom(12.0)
              } else {
                center(Point.fromLngLat(focus.longitude, focus.latitude))
                zoom(16.0)
              }
              pitch(0.0)
              bearing(0.0)
            }
          },
      compass = { if (focus == null) Compass() },
      scaleBar = { if (focus == null) ScaleBar() },
      logo = { Logo(Modifier.padding(bottom = bottomInset)) },
      onMapClickListener =
          onOpenPreview?.let { open ->
            OnMapClickListener {
              open()
              true
            }
          },
      attribution = {
        // Keep Mapbox's attribution/opt-out UI; initialize optional collection to disabled.
        val consent = remember {
          MapAttributionScope.UserConsentState.Builder()
              .setTelemetryEnableState(false)
              .setGeofencingUserConsentState(false)
              .build()
        }
        AttributionControl(consent, remember { MapAttributionScope.AttributionState() })
        Attribution(Modifier.padding(bottom = bottomInset))
      },
      content = mapContent,
  )
}

/** A missing resource after first load leaves the cached map usable; a style failure is fatal. */
internal class MapRenderLifecycle(private val onStatus: (MapRenderStatus) -> Unit) {
  private var hasLoaded = false

  fun onLoaded() {
    hasLoaded = true
    onStatus(MapRenderStatus.READY)
  }

  fun onError(type: MapLoadingErrorType) {
    if (!hasLoaded || type == MapLoadingErrorType.STYLE) onStatus(MapRenderStatus.ERROR)
  }
}
