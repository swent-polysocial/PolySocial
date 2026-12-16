// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared coordinate validation, #389).
// Contributors: Claude (drafted the Event model and withCreator; the place name, #112); Mohamed
// Khellaf (reviewed). Claude (keeping the stored organizers on update, #130); Franciszek Najda
// (reviewed).
// Contributors: Claude (Opus 5.5, Anthropic) (the attendee count and when an event is full, #373).
// Contributors: Claude (Sonnet 5.5, Anthropic) (the sections an event is open to, #369).
// Contributors: OpenAI Codex (merged restored event form edits with the latest event, #691).
package com.polysocial.model.event

import com.polysocial.model.user.orderedSections
import java.time.Instant

/** A point on the map in degrees (WGS 84), independent of the map SDK. */
data class Coordinates(val latitude: Double, val longitude: Double)

/** Rejects non-finite and out-of-range values before displaying or sharing a stored place. */
internal fun Coordinates.isGeographic(): Boolean =
    latitude in -90.0..90.0 && longitude in -180.0..180.0

/**
 * The kind of event, picked from the chips on the Create Event form. [OTHER] is for events that fit
 * none of the others, and it is also how the app shows a stored category it doesn't know.
 */
enum class EventCategory {
  STUDY,
  SPORTS,
  CULTURE,
  PARTY,
  OTHER,
}

/**
 * An event, stored as `events/{id}`.
 *
 * Anyone can create an event and becomes its organizer. [organizerIds] lists who can manage the
 * event and always contains [createdBy]. A private event is readable only by [allowedUids]: its
 * organizers, members and approved match requesters. [isAssociationEvent] is true only for an event
 * published by a verified association account, and shows a verified badge.
 *
 * [EventRepository.createEvent] sets [id], [createdBy], [organizerIds], [allowedUids],
 * [attendeeCount] and [isAssociationEvent] (see [withCreator]), so a new event from the form leaves
 * them at their defaults.
 *
 * @property endTime when the event ends, or null if the organizer didn't say. Always after
 *   [startTime]: the form treats an end time earlier than the start time as the next day.
 * @property capacity the maximum number of attendees, or null for no limit.
 * @property attendeeCount how many students are registered (#372, decision 21). Only a registration
 *   or a cancellation changes it, in the same write as the registration; the app never sends it
 *   with the rest of the event. 0 for an event stored before the counter existed.
 * @property locationName the name of the place picked on the map ("Rolex Learning Center"), shown
 *   with the location. Blank for events created before it was stored.
 * @property allowedSections the EPFL sections (codes of [com.polysocial.model.user.SECTIONS]) whose
 *   students can read this public event, or empty for every section (#369). Always stored, so the
 *   Security Rules and the list queries can rely on it; only a student's public event has any.
 *   Organizers read the event whatever their section.
 */
data class Event(
    val id: String = "",
    val title: String,
    val description: String,
    val category: EventCategory,
    val location: Coordinates,
    val locationName: String = "",
    val startTime: Instant,
    val endTime: Instant? = null,
    val capacity: Int? = null,
    val attendeeCount: Int = 0,
    val isPrivate: Boolean,
    val createdBy: String = "",
    val organizerIds: List<String> = emptyList(),
    val allowedUids: List<String> = emptyList(),
    val isAssociationEvent: Boolean = false,
    val allowedSections: List<String> = emptyList(),
)

/**
 * Whether the event is open to every section: it has no [Event.allowedSections] restriction. Only a
 * public event of a student can be restricted (#369).
 */
fun Event.isOpenToAllSections(): Boolean = allowedSections.isEmpty()

/**
 * Whether the event has no place left: it has a [Event.capacity] and [Event.attendeeCount] has
 * reached it. A capacity lowered below the count is full too. It agrees with the Security Rules,
 * which accept a registration only while the count stays within the capacity, also for a capacity
 * stored as a decimal, since [Event.capacity] is read truncated.
 */
fun Event.isFull(): Boolean = capacity != null && attendeeCount >= capacity

/**
 * Returns this event as newly created by [uid]: [uid] becomes [Event.createdBy], the only organizer
 * and the only allowed reader, [Event.attendeeCount] is 0, and [Event.isAssociationEvent] is true
 * only if the creator [isVerifiedAssociation]. The caller's values for these fields are replaced,
 * so the form can't add organizers or readers, or give itself the verified badge. The sections are
 * kept only for a public event of a student (see [withSectionRestriction]).
 *
 * Repositories call this with the signed-in user's UID and the creator's profile.
 */
fun Event.withCreator(uid: String, isVerifiedAssociation: Boolean): Event =
    copy(
            createdBy = uid,
            organizerIds = listOf(uid),
            allowedUids = listOf(uid),
            attendeeCount = 0,
            isAssociationEvent = isVerifiedAssociation,
        )
        .withSectionRestriction()

/**
 * Returns this event as an update of [stored]: it keeps [stored]'s [Event.id], [Event.createdBy],
 * [Event.organizerIds], [Event.allowedUids], [Event.attendeeCount] and [Event.isAssociationEvent],
 * replacing the caller's values, so editing an event can't change who manages or reads it, how many
 * are going, or its verified badge. [Event.allowedSections] is kept from [stored] unless
 * [sectionsEdited] is true (the organizer changed them in the picker, #369 and #524); so a
 * co-organizer's narrowing made while another organizer's form was open isn't undone by an
 * unrelated edit, but an explicit section change does land.
 *
 * Repositories call this with the event as it is stored now.
 */
fun Event.withOwnershipOf(stored: Event, sectionsEdited: Boolean = false): Event =
    copy(
            id = stored.id,
            createdBy = stored.createdBy,
            organizerIds = stored.organizerIds,
            allowedUids = stored.allowedUids,
            attendeeCount = stored.attendeeCount,
            isAssociationEvent = stored.isAssociationEvent,
            allowedSections = if (sectionsEdited) allowedSections else stored.allowedSections,
        )
        .withSectionRestriction()

/** Keeps fields that changed on the server unless the restored form also edited them. */
internal fun Event.applyDraftEdits(edited: Event, original: Event): Event {
  val placeEdited =
      edited.location != original.location || edited.locationName != original.locationName
  return copy(
      title = if (edited.title != original.title) edited.title else title,
      description =
          if (edited.description != original.description) edited.description else description,
      category = if (edited.category != original.category) edited.category else category,
      location = if (placeEdited) edited.location else location,
      locationName = if (placeEdited) edited.locationName else locationName,
      startTime = if (edited.startTime != original.startTime) edited.startTime else startTime,
      endTime = if (edited.endTime != original.endTime) edited.endTime else endTime,
      capacity = if (edited.capacity != original.capacity) edited.capacity else capacity,
      isPrivate = if (edited.isPrivate != original.isPrivate) edited.isPrivate else isPrivate,
      allowedSections = edited.allowedSections,
  )
}

/**
 * Returns this event with its [Event.allowedSections] in the order of
 * [com.polysocial.model.user.SECTIONS], without duplicates or unknown codes, and none at all for a
 * private event or an association's: the restriction is for a student's public event (#369), which
 * the Security Rules also enforce.
 */
fun Event.withSectionRestriction(): Event =
    copy(
        allowedSections =
            if (isPrivate || isAssociationEvent) emptyList() else orderedSections(allowedSections)
    )
