// Contributors: OpenAI Codex (refresh Firestore and handle blocked cache access, #156).
// Contributors: Claude (drafted the Firestore event repository; verified association badge, #45;
// the public upcoming-events listener, #49; unexpected failures reported as errors, #182; the
// single-event listener and its failures, #112; updating and deleting as an organizer, #130; an
// association's own events, #132); Franciszek Najda (reviewed #130).
// Contributors: Claude (Opus 5.5, Anthropic) added the readable private events query, #320.
// Contributors: Claude (Opus 5.5, Anthropic) saved co-organizer changes with an update, #370.
// Contributors: Claude (Opus 5.5, Anthropic) (a new event's attendee count, and organizer writes
// with the SDK's default attempts, #373).
// Contributors: Claude (Sonnet 5.5, Anthropic) (the upcoming events open to the student's section,
// #369).
// Contributors: Claude (Opus 5.5, Anthropic) (the student's section followed live, #552).
// Contributors: Claude (Opus 5.5, Anthropic) (the shared offline check, #527); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Gemini 4 Neon (high; added getOrganizedPublicEvents query, #678, under Lucas Pinto
// Ricardo's supervision and approval).
// Contributors: OpenAI Codex (merged restored draft edits within the organizer transaction, #691).
package com.polysocial.model.event

import com.google.firebase.FirebaseException
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.Filter
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Transaction
import com.google.firebase.firestore.TransactionOptions
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.firebase.isOffline
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.registration.ATTENDEES_COLLECTION
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.PublicProfileRepository
import com.polysocial.model.user.PublicProfileResult
import com.polysocial.model.user.UserProfileRepository
import com.polysocial.model.user.getPublicProfileWithCache
import java.time.Clock
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.tasks.await

/** Firestore collection holding the events, one document per event. */
const val EVENTS_COLLECTION = "events"

/**
 * [EventRepository] backed by Firestore, following the [EventRepository.createEvent] contract: the
 * event is validated, then the signed-in user and the connection are checked, then the creator's
 * profile is read for the association badge, and only then is the event written.
 *
 * The write runs in a transaction. Firestore only runs transactions against the server, so if the
 * connection drops after the [NetworkMonitor] check, the write fails with a network error instead
 * of being queued and finished later. The transaction is tried only once: it only creates a new
 * document, so it can't conflict with another write, and retries would just delay the offline
 * error.
 *
 * Updates and deletes follow the same pattern: after the same offline check, one transaction reads
 * the stored event, checks that the user is one of its organizers, and writes. That one runs with
 * the SDK's default attempts, since every registration also writes the event (#373).
 *
 * @param clock the current time, used to reject events that start in the past and to place the
 *   upcoming-events window.
 */
class FirestoreEventRepository(
    private val database: () -> FirebaseFirestore,
    private val auth: AuthRepository,
    private val profiles: UserProfileRepository,
    private val publicProfiles: PublicProfileRepository,
    private val network: NetworkMonitor,
    private val clock: Clock,
) : EventRepository {
  constructor(
      db: FirebaseFirestore,
      auth: AuthRepository,
      profiles: UserProfileRepository,
      publicProfiles: PublicProfileRepository,
      network: NetworkMonitor,
      clock: Clock,
  ) : this({ db }, auth, profiles, publicProfiles, network, clock)

  private val db: FirebaseFirestore
    get() = database()

  override suspend fun createEvent(event: Event): CreateEventResult {
    val errors = validateNewEvent(event, clock.instant())
    if (errors.isNotEmpty()) return CreateEventResult.Invalid(errors)
    val user = auth.currentUser() ?: return CreateEventResult.NotSignedIn
    if (!network.isOnline()) return CreateEventResult.NetworkError
    val isVerifiedAssociation =
        when (val profile = profiles.getProfile(user.uid)) {
          is ProfileResult.Found -> profile.profile.isVerifiedAssociation
          ProfileResult.NotFound -> false
          ProfileResult.NetworkError -> return CreateEventResult.NetworkError
          ProfileResult.UnexpectedError -> return CreateEventResult.UnexpectedError
        }

    return try {
      val document = db.collection(EVENTS_COLLECTION).document()
      val created = event.withCreator(user.uid, isVerifiedAssociation)
      // Nobody is registered yet: the rules accept 0 or no count, and the app writes 0 (#372).
      val fields = created.toFirestoreMap() + (ATTENDEE_COUNT_FIELD to created.attendeeCount)
      db.runTransaction(SINGLE_ATTEMPT) { it.set(document, fields) }.await()
      CreateEventResult.Created(document.id)
    } catch (e: FirebaseException) {
      if (e.isOffline()) CreateEventResult.NetworkError else CreateEventResult.UnexpectedError
    } catch (e: CancellationException) {
      // A task cancelled while the caller still runs is a failure; a cancelled caller rethrows.
      currentCoroutineContext().ensureActive()
      CreateEventResult.UnexpectedError
    } catch (e: Exception) {
      CreateEventResult.UnexpectedError
    }
  }

  override suspend fun updateEvent(
      event: Event,
      organizers: OrganizerChanges,
      sectionsEdited: Boolean,
      draftBaseline: Event?,
  ): UpdateEventResult {
    val now = clock.instant()
    // A start in the past depends on the stored start, so it is checked after the read.
    val errors = validateNewEvent(event, now) - EventValidationError.START_IN_PAST
    if (errors.isNotEmpty()) return UpdateEventResult.Invalid(errors)
    if (!isReadableEventId(event.id)) return UpdateEventResult.NotFound
    val user = auth.currentUser() ?: return UpdateEventResult.NotOrganizer
    if (!network.isOnline()) return UpdateEventResult.NetworkError
    // Set on Firestore's transaction thread, read here once the transaction has ended.
    val refusal = AtomicReference<UpdateEventResult>()
    val outcome =
        writeAsOrganizer(event.id, user.uid) { transaction, document, stored ->
          val requested = draftBaseline?.let { stored.applyDraftEdits(event, it) } ?: event
          refusal.set(
              writeUpdate(transaction, document, stored, requested, organizers, sectionsEdited, now)
          )
          refusal.get() == null
        }
    return when (outcome) {
      OrganizerWrite.DONE -> UpdateEventResult.Updated
      // The merged form and organizers can be refused after the read.
      OrganizerWrite.REFUSED -> refusal.get() ?: UpdateEventResult.UnexpectedError
      OrganizerWrite.NOT_FOUND -> UpdateEventResult.NotFound
      OrganizerWrite.NOT_ORGANIZER -> UpdateEventResult.NotOrganizer
      OrganizerWrite.NETWORK_ERROR -> UpdateEventResult.NetworkError
      OrganizerWrite.UNEXPECTED_ERROR -> UpdateEventResult.UnexpectedError
    }
  }

  /**
   * Writes [event] over [stored] with the [organizers] changes, or returns why it can't without
   * writing: a new start in the past, or organizer changes [applyOrganizerChanges] refuses or that
   * add a student who isn't registered for the event. Their registrations are read in the same
   * transaction, so a student who cancels meanwhile isn't added.
   */
  private fun writeUpdate(
      transaction: Transaction,
      document: DocumentReference,
      stored: Event,
      event: Event,
      organizers: OrganizerChanges,
      sectionsEdited: Boolean,
      now: Instant,
  ): UpdateEventResult? {
    val errors = validateEventUpdate(event, stored, now)
    if (errors.isNotEmpty()) return UpdateEventResult.Invalid(errors)
    val update =
        when (val changes = applyOrganizerChanges(stored, organizers)) {
          is OrganizersUpdate.Refused -> return UpdateEventResult.InvalidOrganizers(changes.error)
          is OrganizersUpdate.Valid -> changes
        }
    if (!update.newOrganizers.all { transaction.get(attendee(document, it)).exists() }) {
      return UpdateEventResult.InvalidOrganizers(OrganizerError.NOT_REGISTERED)
    }
    val edited =
        event
            .withOwnershipOf(stored, sectionsEdited)
            .copy(organizerIds = update.organizerIds, allowedUids = update.allowedUids)
    // `update`, not `set`, so fields this app version doesn't write are kept.
    transaction.update(document, edited.toFirestoreMap())
    return null
  }

  override suspend fun deleteEvent(id: String): DeleteEventResult {
    if (!isReadableEventId(id)) return DeleteEventResult.NotFound
    val user = auth.currentUser() ?: return DeleteEventResult.NotOrganizer
    if (!network.isOnline()) return DeleteEventResult.NetworkError
    val outcome =
        writeAsOrganizer(id, user.uid) { transaction, document, _ ->
          transaction.delete(document)
          true
        }
    return when (outcome) {
      OrganizerWrite.DONE -> DeleteEventResult.Deleted
      // Deleting never refuses the stored event.
      OrganizerWrite.REFUSED -> DeleteEventResult.UnexpectedError
      OrganizerWrite.NOT_FOUND -> DeleteEventResult.NotFound
      OrganizerWrite.NOT_ORGANIZER -> DeleteEventResult.NotOrganizer
      OrganizerWrite.NETWORK_ERROR -> DeleteEventResult.NetworkError
      OrganizerWrite.UNEXPECTED_ERROR -> DeleteEventResult.UnexpectedError
    }
  }

  /** The registration of [uid] for the event [event]. */
  private fun attendee(event: DocumentReference, uid: String) =
      event.collection(ATTENDEES_COLLECTION).document(uid)

  /** How [writeAsOrganizer] ended. */
  private enum class OrganizerWrite {
    DONE,
    REFUSED,
    NOT_FOUND,
    NOT_ORGANIZER,
    NETWORK_ERROR,
    UNEXPECTED_ERROR,
  }

  /**
   * In one transaction, reads `events/[id]` and, if [uid] is one of its organizers, runs [write]
   * with the stored event. [write] returns false, without writing, to refuse the stored event
   * ([OrganizerWrite.REFUSED]). Like [createEvent]'s, the transaction runs only against the server,
   * so it fails offline instead of being queued.
   *
   * Unlike [createEvent]'s, it runs with the SDK's default attempts: every registration and
   * cancellation also writes the event (its `attendeeCount`, #372), and one that commits between
   * this transaction's read and its commit fails the commit. The SDK then reads and writes again,
   * which a transaction tried once couldn't (decision 21, "Known limits"). It never writes the
   * count, which the rules keep for registrations. [write] runs again on each attempt, so what it
   * records must be set anew each time.
   *
   * A missing or malformed document is [OrganizerWrite.NOT_FOUND], like in [getEvent]. A read the
   * Security Rules deny is also [OrganizerWrite.NOT_FOUND]: #52's read rule checks the document's
   * fields, so a document that doesn't exist reaches the app as a denied read, and a private event
   * the user can't read must look missing too. A write the rules deny after the read succeeded is
   * [OrganizerWrite.NOT_ORGANIZER].
   */
  private suspend fun writeAsOrganizer(
      id: String,
      uid: String,
      write: (Transaction, DocumentReference, Event) -> Boolean,
  ): OrganizerWrite {
    // Set on Firestore's transaction thread, read here once the transaction has ended.
    val wasRead = AtomicBoolean(false)
    return try {
      val document = db.collection(EVENTS_COLLECTION).document(id)
      db.runTransaction(DEFAULT_ATTEMPTS) { transaction ->
            val snapshot = transaction.get(document)
            wasRead.set(true)
            val stored =
                if (snapshot.exists()) eventFromFirestore(id, snapshot.data.orEmpty()) else null
            when {
              stored == null -> OrganizerWrite.NOT_FOUND
              uid !in stored.organizerIds -> OrganizerWrite.NOT_ORGANIZER
              write(transaction, document, stored) -> OrganizerWrite.DONE
              else -> OrganizerWrite.REFUSED
            }
          }
          .await()
    } catch (e: FirebaseException) {
      when {
        e.isOffline() -> OrganizerWrite.NETWORK_ERROR
        e.isDenied() && wasRead.get() -> OrganizerWrite.NOT_ORGANIZER
        e.isDenied() -> OrganizerWrite.NOT_FOUND
        else -> OrganizerWrite.UNEXPECTED_ERROR
      }
    } catch (e: CancellationException) {
      // Like createEvent: a task cancelled while the caller still runs is a failure.
      currentCoroutineContext().ensureActive()
      OrganizerWrite.UNEXPECTED_ERROR
    } catch (e: Exception) {
      OrganizerWrite.UNEXPECTED_ERROR
    }
  }

  /**
   * Listens to the query Firestore needs for [isUpcomingPublicEvent]: `isPrivate == false` (the
   * Security Rules reject a query that could return a private event), a `startTime` range, and the
   * events open to the student's section (#369): `allowedSections == []` (every section) or
   * `allowedSections` array-contains their section. The rules accept a list only if its constraints
   * prove each result readable, so a query without that part is denied. The section is read from
   * the public profile, the one the rules compare with, with a bounded wait and the cache as a
   * fallback (see [viewerSections]). A student who has none yet (saved before #229, repaired at app
   * start), or who is offline without a cached one, gets only the events open to every section,
   * which the rules accept without it; when the section becomes available later (the device comes
   * back online), the query is rebuilt with it and the same flow goes on, so the events open to
   * that section appear instead of staying missing behind a successful result. Once known, the
   * section is followed live (#552): when the student changes it, the query is rebuilt the same
   * way, so the map and the Events list don't keep the old section's events until a restart. The
   * window is read once when collection starts. This needs the composite indexes in
   * `firebase/firestore/firestore.indexes.json`. See [listenToEvents] for how it emits and fails.
   */
  @OptIn(ExperimentalCoroutinesApi::class)
  override fun getUpcomingPublicEvents(windowDays: Int): Flow<PublicEventsResult> {
    require(windowDays > 0) { "windowDays must be positive, was $windowDays" }
    return viewerSectionsFlow()
        .flatMapLatest { viewer ->
          if (viewer !is Viewer.SignedIn) flowOf(PublicEventsResult.Error)
          else upcomingListener(viewer.section, windowDays)
        }
        // The listener emits [PublicEventsResult.Error] as a terminal result: stop here, so the
        // retry loop in [viewerSectionsFlow] is cancelled and the flow ends.
        .transformWhile { result ->
          emit(result)
          result !is PublicEventsResult.Error
        }
        .buffer(Channel.CONFLATED)
  }

  /** Who is listening to the upcoming events, as emitted by [viewerSectionsFlow]. */
  private sealed interface Viewer {
    data object SignedOut : Viewer

    data class SignedIn(val section: String?) : Viewer
  }

  /**
   * The signed-in student's viewer state, which drives the query the listener builds: the initial
   * section lookup, then, if the section was still unknown, the lookup again at each reconnection
   * and at a short backoff ([PROFILE_RETRY_DELAYS]) while the device stays online. The latter
   * catches an [UserProfileRepository.ensurePublicProfile] repair started in the background at app
   * start (a profile saved before #229). The lookup is bounded with a cache fallback (see
   * [viewerSection]). A student with no public profile at all costs a few reads at startup and one
   * per reconnection, which is cheap.
   *
   * Once the section is known, it follows [PublicProfileRepository.observePublicProfile] (#552), so
   * a change of section rebuilds the query; each distinct section is emitted once, so the listener
   * isn't restarted when the profile changes otherwise. That costs one read when it starts and one
   * per change of the student's own public profile. Only a profile it reads changes the section: a
   * missing or unreadable one keeps the last known section, and a failed listener ends only the
   * following, not the events.
   */
  private fun viewerSectionsFlow(): Flow<Viewer> = flow {
    val user = auth.currentUser()
    if (user == null) {
      emit(Viewer.SignedOut)
      return@flow
    }
    val initial = viewerSection(user.uid)
    emit(Viewer.SignedIn(initial))
    if (initial == null) {
      val reconnections = network.observeOnline().filter { it }
      val onlineRetries = flow {
        for (delayMs in PROFILE_RETRY_DELAYS) {
          delay(delayMs)
          if (network.isOnline()) emit(Unit)
        }
      }
      merge(reconnections, onlineRetries)
          .map { viewerSection(user.uid) }
          .firstOrNull { it != null }
          ?.let { emit(Viewer.SignedIn(it)) }
    }
    emitAll(
        publicProfiles.observePublicProfile(user.uid).mapNotNull { result ->
          (result as? PublicProfileResult.Found)?.let { Viewer.SignedIn(it.profile.section) }
        }
    )
  }
      .distinctUntilChanged()

  /** The upcoming events query for [section] (null is the open-to-all query). */
  private fun upcomingListener(section: String?, windowDays: Int): Flow<PublicEventsResult> =
      listenToEvents(
          query = {
            val now = clock.instant()
            db.collection(EVENTS_COLLECTION)
                .where(
                    Filter.and(
                        Filter.equalTo("isPrivate", false),
                        Filter.greaterThanOrEqualTo("startTime", now.toTimestamp()),
                        Filter.lessThan(
                            "startTime",
                            upcomingWindowEnd(now, windowDays).toTimestamp(),
                        ),
                        openToSection(section),
                    )
                )
                .orderBy("startTime")
          },
          events = PublicEventsResult::Events,
          error = PublicEventsResult.Error,
      )

  private suspend fun viewerSection(uid: String): String? =
      (publicProfiles.getPublicProfileWithCache(uid, PROFILE_TIMEOUT_MILLIS, network.isOnline())
              as? PublicProfileResult.Found)
          ?.profile
          ?.section

  /**
   * The part of a list query that makes every result readable under the rules: events open to every
   * section, and, when [section] is known, those open to it.
   */
  private fun openToSection(section: String?): Filter {
    val everyone = Filter.equalTo("allowedSections", emptyList<String>())
    return if (section == null) everyone
    else Filter.or(everyone, Filter.arrayContains("allowedSections", section))
  }

  /**
   * Listens to `createdBy == uid` and `isAssociationEvent == true`, sorted by `startTime`: the
   * owner-constrained shape #52's read rule requires of an association, which needs the second
   * composite index in `firebase/firestore/firestore.indexes.json`. Nobody signed in is an
   * [OwnEventsResult.Error] without a query. See [listenToEvents] for how it emits and fails.
   */
  override fun getOwnAssociationEvents(): Flow<OwnEventsResult> =
      listenToEvents(
          query = {
            auth.currentUser()?.let { user ->
              db.collection(EVENTS_COLLECTION)
                  .whereEqualTo("createdBy", user.uid)
                  .whereEqualTo("isAssociationEvent", true)
                  .orderBy("startTime")
            }
          },
          events = OwnEventsResult::Events,
          error = OwnEventsResult.Error,
      )

  /**
   * Listens to `isPrivate == true` and `allowedUids` array-contains the signed-in UID: the only
   * shape #52's read rule accepts for private events (rules aren't filters). It has no order, so it
   * needs only the `isPrivate` + `allowedUids` composite index in
   * `firebase/firestore/firestore.indexes.json`; the events are sorted here. Nobody signed in is a
   * [PrivateEventsResult.Error] without a query. See [listenToEvents] for how it emits and fails.
   */
  override fun getReadablePrivateEvents(): Flow<PrivateEventsResult> =
      listenToEvents(
          query = {
            auth.currentUser()?.let { user ->
              db.collection(EVENTS_COLLECTION)
                  .whereEqualTo("isPrivate", true)
                  .whereArrayContains("allowedUids", user.uid)
            }
          },
          events = { events, fromCache ->
            PrivateEventsResult.Events(
                events.sortedWith(compareBy({ it.startTime }, { it.id })),
                fromCache,
            )
          },
          error = PrivateEventsResult.Error,
      )

  /**
   * Listens to `isPrivate == false` and `organizerIds` array-contains the signed-in UID (#678):
   * every public event the signed-in student creates or co-organizes, past, live, or far ahead,
   * regardless of section restrictions. It has no order, so it needs only the `isPrivate` +
   * `organizerIds` composite index in `firebase/firestore/firestore.indexes.json`; the events are
   * sorted here. Nobody signed in is an [OwnEventsResult.Error] without a query. See
   * [listenToEvents] for how it emits and fails.
   */
  override fun getOrganizedPublicEvents(): Flow<OwnEventsResult> =
      listenToEvents(
          query = {
            auth.currentUser()?.let { user ->
              db.collection(EVENTS_COLLECTION)
                  .whereEqualTo("isPrivate", false)
                  .whereArrayContains("organizerIds", user.uid)
            }
          },
          events = { events, fromCache ->
            OwnEventsResult.Events(
                events.sortedWith(compareBy({ it.startTime }, { it.id })),
                fromCache,
            )
          },
          error = OwnEventsResult.Error,
      )

  /**
   * Listens to the events [query] returns, built when collection starts, and emits them through
   * [events] with whether they come from the offline cache. Metadata changes are included, so the
   * flow also emits when only `fromCache` changes, for example when the device comes back online. A
   * document that can't be read as an [Event] is skipped.
   *
   * The flow is conflated: a slow collector gets only the latest result, never a backlog of
   * outdated snapshots. Sending never fails or blocks the listener's callback, so the terminal
   * [error] replaces any result still waiting and always reaches the collector before the flow
   * ends. Any failure, including a null [query] (nobody signed in) or an unexpected exception while
   * building the query or reading a snapshot, ends the flow with [error] instead of throwing.
   */
  private fun <R : Any> listenToEvents(
      query: () -> Query?,
      events: (List<Event>, Boolean) -> R,
      error: R,
  ): Flow<R> = callbackFlow {
    fun fail() {
      trySend(error)
      close()
    }
    // Nothing in this try suspends, so it can't catch the collector's cancellation, and
    // awaitClose still ends a cancelled collection.
    val registration =
        try {
          val listened = query()
          if (listened == null) fail()
          listened?.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, failure ->
            if (failure != null || snapshot == null) fail()
            else
                try {
                  val read =
                      snapshot.documents.mapNotNull { eventFromFirestore(it.id, it.data.orEmpty()) }
                  trySend(events(read, snapshot.metadata.isFromCache))
                } catch (e: Exception) {
                  // Thrown here, it would crash the app on Firestore's callback thread.
                  fail()
                }
          }
        } catch (e: Exception) {
          fail()
          null
        }
    awaitClose { registration?.remove() }
  }
      .buffer(Channel.CONFLATED)
      .catch { failure ->
        if (failure is CancellationException) throw failure
        emit(error)
      }

  /**
   * Listens to `events/[id]`. Metadata changes are included, so the flow also emits when only
   * [EventResult.Found]'s `fromCache` changes, for example when the device comes back online.
   *
   * A missing document is [EventResult.NotCached] when the snapshot comes from the cache (offline,
   * and never read before) and [EventResult.NotFound] when it comes from the server. Any listener
   * error, in practice a read the Security Rules deny, is [EventResult.NotFound]: Firestore stops a
   * listener after an error, so the flow ends. #52's read rule checks the document's fields, so a
   * document that doesn't exist may also reach the app as a denied read, with the same result. Like
   * [getUpcomingPublicEvents], the flow is conflated and the final result is never dropped, and an
   * unexpected failure while registering the listener or reading a snapshot (#182) is also
   * [EventResult.NotFound] and ends the flow, instead of crashing the app.
   */
  override fun getEvent(id: String): Flow<EventResult> {
    if (!isReadableEventId(id)) return flowOf(EventResult.NotFound)
    return callbackFlow {
          fun notFound() {
            trySend(EventResult.NotFound)
            close()
          }
          // Like getUpcomingPublicEvents (#182): nothing in this try suspends, so it can't catch
          // the
          // collector's cancellation, and awaitClose still ends a cancelled collection.
          val registration =
              try {
                db.collection(EVENTS_COLLECTION).document(id).addSnapshotListener(
                    MetadataChanges.INCLUDE
                ) { snapshot, error ->
                  if (error != null || snapshot == null) notFound()
                  else
                      try {
                        val fromCache = snapshot.metadata.isFromCache
                        val event =
                            if (snapshot.exists()) eventFromFirestore(id, snapshot.data.orEmpty())
                            else null
                        trySend(
                            when {
                              event != null -> EventResult.Found(event, fromCache)
                              !snapshot.exists() && fromCache -> EventResult.NotCached
                              else -> EventResult.NotFound
                            }
                        )
                      } catch (e: Exception) {
                        // Thrown here, it would crash the app on Firestore's callback thread.
                        notFound()
                      }
                }
              } catch (e: Exception) {
                // For example a client terminated at logout (#185): ending beats crashing.
                notFound()
                null
              }
          awaitClose { registration?.remove() }
        }
        .buffer(Channel.CONFLATED)
  }

  private fun FirebaseException.isDenied() =
      this is FirebaseFirestoreException &&
          code == FirebaseFirestoreException.Code.PERMISSION_DENIED

  private companion object {
    val SINGLE_ATTEMPT: TransactionOptions = TransactionOptions.Builder().setMaxAttempts(1).build()

    /** The SDK's own number of attempts, which retries a commit another write overtook. */
    val DEFAULT_ATTEMPTS: TransactionOptions = TransactionOptions.Builder().build()

    /** How long the viewer's public profile is waited for before the cache is read instead. */
    const val PROFILE_TIMEOUT_MILLIS = 10_000L

    /**
     * Delays between the retries of the public profile lookup while the device stays online and the
     * section is still unknown, in milliseconds. Covers an
     * [UserProfileRepository.ensurePublicProfile] repair started in the background at app start.
     */
    val PROFILE_RETRY_DELAYS = longArrayOf(2_000L, 5_000L, 10_000L, 20_000L)
  }
}
