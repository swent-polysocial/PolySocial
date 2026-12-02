// Contributors: OpenAI Codex (GPT-6.2 Sol, high; event identity and verification, #386).
// Contributors: Claude (association names shared by the event screens, #128).
package com.polysocial.model.association

import com.polysocial.model.event.Event
import kotlinx.coroutines.flow.Flow

/** How an event can present its association's identity to the current viewer. */
sealed interface EventAssociationIdentity {
  val name: String?

  data class Verified(override val name: String) : EventAssociationIdentity

  /** The event's stored association flag is the fallback while offline. */
  data class Offline(override val name: String? = null) : EventAssociationIdentity

  data object Unavailable : EventAssociationIdentity {
    override val name: String? = null
  }
}

/** A verified or offline association event can show its badge and optional name. */
fun EventAssociationIdentity?.badgeFor(event: Event): EventAssociationIdentity? =
    if (event.isAssociationEvent && this != EventAssociationIdentity.Unavailable) this else null

/** Observes the public identities of event organizers, shared across the list, map and detail. */
interface AssociationNames {
  /** One observation per association for the current session, while any screen needs it. */
  fun observe(uids: Set<String>): Flow<Map<String, EventAssociationIdentity>>

  /** Recheck observed publishers after a fresh server event snapshot. */
  suspend fun revalidate(uids: Set<String>)
}

/** Association publishers among these events. Student organizers are never looked up here. */
fun Iterable<Event>.associationOrganizerUids(): Set<String> =
    mapNotNullTo(mutableSetOf()) { event -> event.createdBy.takeIf { event.isAssociationEvent } }
