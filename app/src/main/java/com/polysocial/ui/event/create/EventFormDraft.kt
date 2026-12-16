// Contributors: OpenAI Codex (saved-state encoding and field-level draft restoration, #691).
package com.polysocial.ui.event.create

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.OrganizerChanges
import java.io.Serializable
import java.time.LocalDate
import java.time.LocalTime

/**
 * Unsaved modifications for one account and navigation entry. Only changed values are saved so the
 * restored form can use the latest event for fields this organizer did not edit.
 */
internal class EventFormDraft private constructor(private val values: Map<*, *>) {
  val organizers =
      OrganizerChanges(
          added = values.strings("addedOrganizers"),
          removed = values.strings("removedOrganizers"),
      )

  fun applyTo(form: CreateEventForm): CreateEventForm =
      form.copy(
          title = values["title"] as? String ?: form.title,
          description = values["description"] as? String ?: form.description,
          category =
              if ("category" in values) EventCategory.entries.find { it.name == values["category"] }
              else form.category,
          date = values.optional<LocalDate>("date", form.date),
          startTime = values.optional<LocalTime>("startTime", form.startTime),
          endTime = values.optional<LocalTime>("endTime", form.endTime),
          location =
              if ("location" in values) (values["location"] as? Map<*, *>)?.toPickedLocation()
              else form.location,
          capacityText = values["capacity"] as? String ?: form.capacityText,
          isPrivate = values["private"] as? Boolean ?: form.isPrivate,
          allowedSections =
              if ("sections" in values) values.strings("sections") else form.allowedSections,
      )

  companion object {
    private const val KEY = "eventForm.draft"

    fun restore(state: SavedStateHandle, uid: String?, eventId: String?): EventFormDraft? {
      val values = state.get<Any>(KEY) as? Map<*, *>
      if (uid == null || values == null || values["uid"] != uid || values["eventId"] != eventId) {
        clear(state)
        return null
      }
      return EventFormDraft(values)
    }

    fun save(
        state: SavedStateHandle,
        uid: String?,
        eventId: String?,
        baseline: CreateEventForm,
        form: CreateEventForm,
        organizers: OrganizerChanges,
    ) {
      if (uid == null || (form == baseline && organizers == OrganizerChanges.NONE)) {
        clear(state)
        return
      }
      // A HashMap of platform-serializable values is supported by SavedStateHandle. It avoids
      // storing an Event, repository result, or other application class in Android's saved state.
      val values = hashMapOf<String, Serializable?>("uid" to uid, "eventId" to eventId)
      if (form.title != baseline.title) values["title"] = form.title
      if (form.description != baseline.description) values["description"] = form.description
      if (form.category != baseline.category) values["category"] = form.category?.name
      if (form.date != baseline.date) values["date"] = form.date
      if (form.startTime != baseline.startTime) values["startTime"] = form.startTime
      if (form.endTime != baseline.endTime) values["endTime"] = form.endTime
      if (form.location != baseline.location) values["location"] = form.location?.toSavedValues()
      if (form.capacityText != baseline.capacityText) values["capacity"] = form.capacityText
      if (form.isPrivate != baseline.isPrivate) values["private"] = form.isPrivate
      if (form.allowedSections != baseline.allowedSections) {
        values["sections"] = ArrayList(form.allowedSections)
      }
      if (organizers.added.isNotEmpty()) values["addedOrganizers"] = ArrayList(organizers.added)
      if (organizers.removed.isNotEmpty())
          values["removedOrganizers"] = ArrayList(organizers.removed)
      state[KEY] = values
    }

    fun clear(state: SavedStateHandle) {
      state.remove<Any>(KEY)
    }
  }
}

private inline fun <reified T> Map<*, *>.optional(key: String, baseline: T?): T? =
    if (key in this) this[key] as? T else baseline

private fun Map<*, *>.strings(key: String): Set<String> =
    (this[key] as? List<*>)?.filterIsInstance<String>()?.toSet().orEmpty()

private fun PickedLocation.toSavedValues() =
    hashMapOf<String, Serializable>(
        "latitude" to coordinates.latitude,
        "longitude" to coordinates.longitude,
        "name" to name,
        "address" to address,
        "named" to isNamed,
    )

private fun Map<*, *>.toPickedLocation(): PickedLocation? {
  val latitude = this["latitude"] as? Double ?: return null
  val longitude = this["longitude"] as? Double ?: return null
  return PickedLocation(
      coordinates = Coordinates(latitude, longitude),
      name = (this["name"] as? String).orEmpty(),
      address = (this["address"] as? String).orEmpty(),
      isNamed = this["named"] as? Boolean ?: true,
  )
}
