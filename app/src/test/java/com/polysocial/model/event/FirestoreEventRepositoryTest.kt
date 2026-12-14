// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared connectivity test doubles, #502).
// Contributors: Claude (wrote these tests; verified association badge, #45; the upcoming-events
// listener, #49; unexpected failures and cancellation, #182; the single-event listener and its
// failures, #112; updating and deleting as an organizer, #130; editing a started event and keeping
// unknown fields, #130 review; an association's own events, #132); Franciszek Najda (reviewed
// #130).
// Contributors: OpenAI Codex (listener disposal failure and cancellation tests, #156).
// Contributors: Claude (Opus 5.5, Anthropic) tested the readable private events query, #320.
// Contributors: Claude (Opus 5.5, Anthropic) tested saving co-organizer changes, #370.
// Contributors: Claude (Opus 5.5, Anthropic) (a new event's attendee count, organizer writes with
// the SDK's default attempts, #373).
// Contributors: Claude (Opus 5.5, Anthropic) (the student's section followed live, #552).
// Contributors: Claude (Opus 5.5, Anthropic) (a timeout is offline too, #527); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.event

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Timestamp
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.Filter
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SnapshotMetadata
import com.google.firebase.firestore.Transaction
import com.google.firebase.firestore.TransactionOptions
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.network.snapshotNetworkMonitor
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.PublicProfile
import com.polysocial.model.user.PublicProfileRepository
import com.polysocial.model.user.PublicProfileResult
import com.polysocial.model.user.PublicProfilesResult
import com.polysocial.model.user.UserProfile
import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.Clock
import java.time.Duration
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreEventRepositoryTest {
  private val db = mockk<FirebaseFirestore>()
  private val collection = mockk<CollectionReference>()
  private val document = mockk<DocumentReference>()
  private val transaction = mockk<Transaction>()
  private val written = slot<Any>()
  private val options = slot<TransactionOptions>()

  private val auth = FakeAuthRepository(AuthUser("creator", "creator@epfl.ch", true))
  private var online = true
  private val network = snapshotNetworkMonitor { online }

  private val creatorProfile =
      UserProfile(
          uid = "creator",
          email = "creator@epfl.ch",
          displayName = "Test Creator",
          section = "IN",
          year = "BA3",
      )
  private val profiles = FakeUserProfileRepository(ProfileResult.Found(creatorProfile))
  private val publicProfiles =
      FakePublicProfileRepository(
          mutableMapOf(
              "creator" to
                  PublicProfile(
                      uid = "creator",
                      displayName = "Test Creator",
                      section = "IN",
                      year = "BA3",
                  )
          )
      )

  private val repository =
      FirestoreEventRepository(
          db,
          auth,
          profiles,
          publicProfiles,
          network,
          Clock.fixed(TEST_NOW, ZoneOffset.UTC),
      )

  @Before
  fun stubFirestore() {
    every { db.collection(EVENTS_COLLECTION) } returns collection
    every { collection.document() } returns document
    every { document.id } returns "event-42"
    every { transaction.set(document, capture(written)) } returns transaction
    every { db.runTransaction(capture(options), any<Transaction.Function<Transaction>>()) } answers
        {
          Tasks.forResult(secondArg<Transaction.Function<Transaction>>().apply(transaction))
        }
  }

  private fun failWith(code: FirebaseFirestoreException.Code) {
    every {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Transaction>>())
    } returns Tasks.forException(FirebaseFirestoreException("failed", code))
  }

  private fun writtenFields() = written.captured as Map<*, *>

  @Test
  fun aValidEvent_isWrittenAndGetsTheNewDocumentId() = runTest {
    assertEquals(CreateEventResult.Created("event-42"), repository.createEvent(validEvent()))

    assertEquals(
        validEvent().withCreator("creator", false).toFirestoreMap() + (ATTENDEE_COUNT_FIELD to 0),
        writtenFields(),
    )
  }

  @Test
  fun theWrite_isTriedOnlyOnce() = runTest {
    repository.createEvent(validEvent())

    assertEquals(1, options.captured.maxAttempts)
  }

  @Test
  fun theCreator_isTheOnlyOrganizerAndReaderAndGetsNoBadge() = runTest {
    val claimed =
        validEvent()
            .copy(
                createdBy = "someone-else",
                organizerIds = listOf("someone-else"),
                allowedUids = listOf("intruder"),
                attendeeCount = 12,
                isAssociationEvent = true,
            )

    repository.createEvent(claimed)

    val fields = writtenFields()
    // Nobody is registered for a new event: the rules accept only 0 (#372).
    assertEquals(0, fields[ATTENDEE_COUNT_FIELD])
    assertEquals("creator", fields["createdBy"])
    assertEquals(listOf("creator"), fields["organizerIds"])
    assertEquals(listOf("creator"), fields["allowedUids"])
    assertEquals(false, fields["isAssociationEvent"])
  }

  @Test
  fun anInvalidEvent_isRejectedBeforeFirestore() = runTest {
    val result =
        repository.createEvent(validEvent(title = " ", startTime = TEST_NOW.minusSeconds(3600)))

    assertEquals(
        CreateEventResult.Invalid(
            listOf(EventValidationError.BLANK_TITLE, EventValidationError.START_IN_PAST)
        ),
        result,
    )
    verify { db wasNot Called }
  }

  @Test
  fun nobodySignedIn_writesNothing() = runTest {
    auth.user = null

    assertEquals(CreateEventResult.NotSignedIn, repository.createEvent(validEvent()))
    verify { db wasNot Called }
  }

  @Test
  fun offline_returnsANetworkErrorWithoutStartingAWrite() = runTest {
    online = false

    assertEquals(CreateEventResult.NetworkError, repository.createEvent(validEvent()))
    verify { db wasNot Called }
  }

  @Test
  fun losingTheConnectionDuringTheWrite_isANetworkError() = runTest {
    failWith(FirebaseFirestoreException.Code.UNAVAILABLE)

    assertEquals(CreateEventResult.NetworkError, repository.createEvent(validEvent()))
  }

  @Test
  fun aWriteTheServerDoesntAnswerInTime_isANetworkError() = runTest {
    failWith(FirebaseFirestoreException.Code.DEADLINE_EXCEEDED)

    assertEquals(CreateEventResult.NetworkError, repository.createEvent(validEvent()))
  }

  @Test
  fun aWriteTheRulesDeny_isAnUnexpectedError() = runTest {
    failWith(FirebaseFirestoreException.Code.PERMISSION_DENIED)

    assertEquals(CreateEventResult.UnexpectedError, repository.createEvent(validEvent()))
  }

  @Test
  fun aVerifiedAssociation_getsTheBadge() = runTest {
    profiles.getProfileResult =
        ProfileResult.Found(
            creatorProfile.copy(accountType = AccountType.ASSOCIATION, isAssociationVerified = true)
        )

    assertEquals(CreateEventResult.Created("event-42"), repository.createEvent(validEvent()))

    assertEquals(true, writtenFields()["isAssociationEvent"])
    assertEquals("creator", profiles.lastRequestedUid)
  }

  @Test
  fun anUnverifiedAssociation_getsNoBadge() = runTest {
    profiles.getProfileResult =
        ProfileResult.Found(creatorProfile.copy(accountType = AccountType.ASSOCIATION))

    repository.createEvent(validEvent())

    assertEquals(false, writtenFields()["isAssociationEvent"])
  }

  @Test
  fun aCreatorWithoutAProfile_getsNoBadge() = runTest {
    profiles.getProfileResult = ProfileResult.NotFound

    assertEquals(CreateEventResult.Created("event-42"), repository.createEvent(validEvent()))

    assertEquals(false, writtenFields()["isAssociationEvent"])
  }

  @Test
  fun aProfileReadOffline_isANetworkErrorAndWritesNothing() = runTest {
    profiles.getProfileResult = ProfileResult.NetworkError

    assertEquals(CreateEventResult.NetworkError, repository.createEvent(validEvent()))
    verify { db wasNot Called }
  }

  @Test
  fun aFailedProfileRead_isAnUnexpectedErrorAndWritesNothing() = runTest {
    profiles.getProfileResult = ProfileResult.UnexpectedError

    assertEquals(CreateEventResult.UnexpectedError, repository.createEvent(validEvent()))
    verify { db wasNot Called }
  }

  @Test
  fun offline_doesNotReadTheProfile() = runTest {
    online = false

    repository.createEvent(validEvent())

    assertEquals(0, profiles.getProfileCalls)
  }

  /** What Firestore throws when it is used after being shut down: not a FirebaseException. */
  private fun terminated() = IllegalStateException("The client has already been terminated")

  @Test
  fun anUnexpectedExceptionBeforeTheWrite_isAnUnexpectedError() = runTest {
    every { collection.document() } throws terminated()

    assertEquals(CreateEventResult.UnexpectedError, repository.createEvent(validEvent()))
  }

  @Test
  fun anUnexpectedFailureOfTheWrite_isAnUnexpectedError() = runTest {
    every {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Transaction>>())
    } returns Tasks.forException(terminated())

    assertEquals(CreateEventResult.UnexpectedError, repository.createEvent(validEvent()))
  }

  @Test
  fun aWriteTaskCancelledWhileTheCallerRuns_isAnUnexpectedError() = runTest {
    every {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Transaction>>())
    } returns Tasks.forCanceled()

    assertEquals(CreateEventResult.UnexpectedError, repository.createEvent(validEvent()))
  }

  @Test
  fun cancellingTheCaller_stillCancelsTheWrite() = runTest {
    every {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Transaction>>())
    } returns TaskCompletionSource<Transaction>().task
    var result: CreateEventResult? = null
    val call =
        launch(start = CoroutineStart.UNDISPATCHED) {
          result = repository.createEvent(validEvent())
        }

    call.cancel()
    call.join()

    assertTrue(call.isCancelled)
    assertEquals(null, result)
  }

  // Reading the public upcoming events (#49)

  private val inWindow = mockk<Query>()
  private val filter = slot<Filter>()
  private val sorted = mockk<Query>()
  private val registration = mockk<ListenerRegistration>(relaxed = true)
  private val listener = slot<EventListener<QuerySnapshot>>()

  private val windowStart = Timestamp(TEST_NOW.epochSecond, 0)
  private val windowEnd = Timestamp(TEST_NOW.plus(Duration.ofDays(14)).epochSecond, 0)

  /**
   * Stubs the query the repository must build: one filter (public, in the window, open to the
   * student's section, see [filter]) sorted by start, so any other query fails the test.
   */
  private fun stubPublicEventsQuery() {
    every { collection.where(capture(filter)) } returns inWindow
    every { inWindow.orderBy("startTime") } returns sorted
    every { sorted.addSnapshotListener(MetadataChanges.INCLUDE, capture(listener)) } returns
        registration
  }

  private fun document(id: String, data: Map<String, Any?>) =
      mockk<DocumentSnapshot>().also {
        every { it.id } returns id
        every { it.data } returns buildMap { data.forEach { (k, v) -> if (v != null) put(k, v) } }
      }

  private fun snapshot(vararg documents: DocumentSnapshot, fromCache: Boolean = false) =
      mockk<QuerySnapshot>().also {
        every { it.documents } returns documents.toList()
        every { it.metadata } returns
            mockk<SnapshotMetadata>().also { m -> every { m.isFromCache } returns fromCache }
      }

  private val stored = validEvent().withCreator("creator", isVerifiedAssociation = false)

  @Test
  fun upcomingEvents_queriesPublicEventsInTheWindowSortedByStart() = runTest {
    stubPublicEventsQuery()

    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().collect {}
        }

    verify {
      collection.where(any<Filter>())
      inWindow.orderBy("startTime")
    }
    // One composite filter: public, in the window, and open to the student's section (the rules
    // and the emulator tests check what it returns, since a Filter can't be read back here).
    assertEquals("CompositeFilter", filter.captured.javaClass.simpleName)
    collecting.cancel()
  }

  @Test
  fun upcomingEvents_readsTheSectionFromThePublicProfile_theOneTheRulesCompareWith() = runTest {
    stubPublicEventsQuery()

    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().collect {}
        }

    assertEquals(listOf(listOf("creator")), publicProfiles.requestedUids)
    assertEquals(0, profiles.getProfileCalls)
    collecting.cancel()
  }

  @Test
  fun upcomingEvents_aStudentWhoseSectionCantBeRead_stillGetsTheEventsOpenToEverySection() =
      runTest {
        // A private profile that exists while the public copy doesn't (saved before #229).
        val withoutSection =
            FirestoreEventRepository(
                db,
                auth,
                profiles,
                FakePublicProfileRepository(),
                network,
                Clock.fixed(TEST_NOW, ZoneOffset.UTC),
            )
        stubPublicEventsQuery()
        val results = mutableListOf<PublicEventsResult>()
        val collecting =
            launch(UnconfinedTestDispatcher(testScheduler)) {
              withoutSection.getUpcomingPublicEvents().toList(results)
            }

        listener.captured.onEvent(snapshot(document("e1", stored.toFirestoreMap())), null)

        assertTrue(filter.isCaptured)
        assertEquals(1, (results.single() as PublicEventsResult.Events).events.size)
        collecting.cancel()
      }

  /** Every query built, in order, so a test can tell that it was rebuilt. */
  private val filters = mutableListOf<Filter>()

  private fun stubEveryPublicEventsQuery() {
    every { collection.where(capture(filters)) } returns inWindow
    every { inWindow.orderBy("startTime") } returns sorted
    every { sorted.addSnapshotListener(MetadataChanges.INCLUDE, capture(listener)) } returns
        registration
  }

  private fun repositoryWith(profiles: PublicProfileRepository, network: NetworkMonitor) =
      FirestoreEventRepository(
          db,
          auth,
          this.profiles,
          profiles,
          network,
          Clock.fixed(TEST_NOW, ZoneOffset.UTC),
      )

  /** A device that is offline: the server read fails, and only [cached] is saved. */
  private class OfflineProfiles(private val cached: PublicProfile?) : PublicProfileRepository {
    var serverReads = 0
      private set

    override suspend fun getPublicProfile(uid: String): PublicProfileResult {
      serverReads++
      return PublicProfileResult.NetworkError
    }

    override suspend fun getCachedPublicProfile(uid: String) =
        cached?.let { PublicProfileResult.Found(it) } ?: PublicProfileResult.NetworkError

    /** A listener offline is served from the cache. */
    override fun observePublicProfile(uid: String) = flow { emit(getCachedPublicProfile(uid)) }

    override suspend fun getPublicProfiles(uids: Collection<String>) =
        PublicProfilesResult.NetworkError
  }

  private val inSection =
      PublicProfile(uid = "creator", displayName = "Test Creator", section = "IN", year = "BA3")

  @Test
  fun upcomingEvents_openedOfflineWithoutTheSection_isRebuiltWhenItBecomesAvailable() = runTest {
    // Offline and nothing cached: the first query can only ask for the events open to every
    // section.
    val monitor = FakeNetworkMonitor(online = false)
    val students = FakePublicProfileRepository()
    stubEveryPublicEventsQuery()
    val results = mutableListOf<PublicEventsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repositoryWith(students, monitor).getUpcomingPublicEvents().toList(results)
        }
    assertEquals(1, filters.size)
    listener.captured.onEvent(snapshot(), null)

    // The device reconnects, and the profile can be read.
    students.profiles["creator"] = inSection
    monitor.online = true

    // The same collection goes on with a query that includes the student's section.
    assertEquals(2, filters.size)
    verify(exactly = 1) { registration.remove() }
    assertTrue(collecting.isActive)
    listener.captured.onEvent(snapshot(document("e1", stored.toFirestoreMap())), null)
    assertEquals(1, (results.last() as PublicEventsResult.Events).events.size)
    collecting.cancel()
  }

  @Test
  fun upcomingEvents_reconnectingWithoutTheSectionStill_keepsTheQueryAndTriesAgain() = runTest {
    val monitor = FakeNetworkMonitor(online = false)
    val students = FakePublicProfileRepository()
    stubEveryPublicEventsQuery()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repositoryWith(students, monitor).getUpcomingPublicEvents().collect {}
        }

    // Online, but the profile still can't be read: nothing to rebuild, the listener stays.
    monitor.online = true
    assertEquals(1, filters.size)
    verify(exactly = 0) { registration.remove() }

    // It can be read after the next reconnection.
    monitor.online = false
    students.profiles["creator"] = inSection
    monitor.online = true
    assertEquals(2, filters.size)
    collecting.cancel()
  }

  @Test
  fun upcomingEvents_openedOnlineWithoutTheProfile_rebuildsOnceTheStartupRepairWrites() = runTest {
    // Online but no public profile (saved before #229 and still being repaired in the background
    // by AppStartViewModel; the device never goes offline).
    val monitor = FakeNetworkMonitor(online = true)
    val students = FakePublicProfileRepository()
    stubEveryPublicEventsQuery()
    val results = mutableListOf<PublicEventsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repositoryWith(students, monitor).getUpcomingPublicEvents().toList(results)
        }
    assertEquals(1, filters.size)
    listener.captured.onEvent(snapshot(), null)

    // The background repair writes the profile; connectivity never changes.
    students.profiles["creator"] = inSection
    // Give the first retry time to run.
    advanceTimeBy(3_000L)

    assertEquals(2, filters.size)
    verify(exactly = 1) { registration.remove() }
    assertTrue(collecting.isActive)
    listener.captured.onEvent(snapshot(document("e1", stored.toFirestoreMap())), null)
    assertEquals(1, (results.last() as PublicEventsResult.Events).events.size)
    collecting.cancel()
  }

  @Test
  fun upcomingEvents_withTheSectionKnown_isNotRebuiltWhenTheConnectionChanges() = runTest {
    val monitor = FakeNetworkMonitor(online = true)
    stubEveryPublicEventsQuery()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repositoryWith(publicProfiles, monitor).getUpcomingPublicEvents().collect {}
        }

    monitor.online = false
    monitor.online = true

    assertEquals(1, filters.size)
    verify(exactly = 0) { registration.remove() }
    collecting.cancel()
  }

  // Following the section live (#552)

  /** The query filter for a student in [section]: public, in the window, open to [section]. */
  private fun upcomingFilterFor(section: String) =
      Filter.and(
          Filter.equalTo("isPrivate", false),
          Filter.greaterThanOrEqualTo("startTime", windowStart),
          Filter.lessThan("startTime", windowEnd),
          Filter.or(
              Filter.equalTo("allowedSections", emptyList<String>()),
              Filter.arrayContains("allowedSections", section),
          ),
      )

  @Test
  fun upcomingEvents_aSectionChangedWhileCollecting_rebuildsTheQueryOnTheSameFlow() = runTest {
    stubEveryPublicEventsQuery()
    val results = mutableListOf<PublicEventsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().toList(results)
        }
    listener.captured.onEvent(snapshot(), null)

    // The student moves to MA in Edit profile, which writes their public profile.
    publicProfiles.update("creator", inSection.copy(section = "MA"))

    assertEquals(listOf(upcomingFilterFor("IN"), upcomingFilterFor("MA")), filters)
    verify(exactly = 1) { registration.remove() }
    assertTrue(collecting.isActive)
    listener.captured.onEvent(snapshot(document("e1", stored.toFirestoreMap())), null)
    assertEquals(1, (results.last() as PublicEventsResult.Events).events.size)
    collecting.cancel()
  }

  @Test
  fun upcomingEvents_aProfileChangeThatKeepsTheSection_doesNotRestartTheListener() = runTest {
    stubEveryPublicEventsQuery()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().collect {}
        }

    publicProfiles.update("creator", inSection.copy(displayName = "Renamed"))

    assertEquals(1, filters.size)
    verify(exactly = 0) { registration.remove() }
    collecting.cancel()
  }

  @Test
  fun upcomingEvents_aProfileThatCantBeReadAnyMore_keepsTheLastSection() = runTest {
    stubEveryPublicEventsQuery()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().collect {}
        }

    publicProfiles.update("creator", null)

    assertEquals(1, filters.size)
    verify(exactly = 0) { registration.remove() }
    collecting.cancel()
  }

  @Test
  fun upcomingEvents_aFailedProfileListener_keepsTheEvents() = runTest {
    stubEveryPublicEventsQuery()
    val results = mutableListOf<PublicEventsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().toList(results)
        }

    // The profile listener fails and ends.
    publicProfiles.failure = FakePublicProfileRepository.Failure.Unexpected
    publicProfiles.update("creator", inSection.copy(section = "MA"))

    assertTrue(collecting.isActive)
    listener.captured.onEvent(snapshot(document("e1", stored.toFirestoreMap())), null)
    assertEquals(1, (results.last() as PublicEventsResult.Events).events.size)
    // It isn't followed any more, and the events listener stays as it was.
    publicProfiles.failure = null
    publicProfiles.update("creator", inSection.copy(section = "MA"))
    assertEquals(1, filters.size)
    verify(exactly = 0) { registration.remove() }
    collecting.cancel()
  }

  @Test
  fun upcomingEvents_aSectionFoundAfterTheStartupRepair_isFollowedToo() = runTest {
    val students = FakePublicProfileRepository()
    stubEveryPublicEventsQuery()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repositoryWith(students, FakeNetworkMonitor(online = true))
              .getUpcomingPublicEvents()
              .collect {}
        }
    students.profiles["creator"] = inSection
    advanceTimeBy(3_000L)
    assertEquals(2, filters.size)

    students.update("creator", inSection.copy(section = "MA"))

    assertEquals(3, filters.size)
    assertEquals(upcomingFilterFor("MA"), filters.last())
    collecting.cancel()
  }

  @Test
  fun upcomingEvents_offlineWithTheProfileCached_usesTheCachedSectionWithoutAskingTheServer() =
      runTest {
        val students = OfflineProfiles(cached = inSection)
        stubEveryPublicEventsQuery()
        val collecting =
            launch(UnconfinedTestDispatcher(testScheduler)) {
              repositoryWith(students, FakeNetworkMonitor(online = false))
                  .getUpcomingPublicEvents()
                  .collect {}
            }

        assertEquals(1, filters.size)
        assertEquals(0, students.serverReads)
        collecting.cancel()
      }

  @Test
  fun upcomingEvents_nobodySignedIn_isAnErrorWithoutAnyQuery() = runTest {
    val signedOut =
        FirestoreEventRepository(
            db,
            FakeAuthRepository(user = null),
            profiles,
            publicProfiles,
            network,
            Clock.fixed(TEST_NOW, ZoneOffset.UTC),
        )

    val results = signedOut.getUpcomingPublicEvents().toList()

    assertEquals(listOf<PublicEventsResult>(PublicEventsResult.Error), results)
  }

  @Test
  fun upcomingEvents_emitsTheEventsOnEveryChangeAndSaysWhenTheyAreCached() = runTest {
    stubPublicEventsQuery()
    val results = mutableListOf<PublicEventsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().toList(results)
        }

    listener.captured.onEvent(snapshot(fromCache = true), null)
    listener.captured.onEvent(snapshot(document("event-1", stored.toFirestoreMap())), null)
    collecting.cancel()

    assertEquals(
        listOf(
            PublicEventsResult.Events(emptyList(), fromCache = true),
            PublicEventsResult.Events(listOf(stored.copy(id = "event-1")), fromCache = false),
        ),
        results,
    )
  }

  @Test
  fun upcomingEvents_skipsAMalformedDocumentInsteadOfFailing() = runTest {
    stubPublicEventsQuery()
    val results = mutableListOf<PublicEventsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().toList(results)
        }

    listener.captured.onEvent(
        snapshot(
            document("broken", mapOf("title" to "No start time")),
            document("event-1", stored.toFirestoreMap()),
        ),
        null,
    )
    collecting.cancel()

    assertEquals(
        listOf(PublicEventsResult.Events(listOf(stored.copy(id = "event-1")), fromCache = false)),
        results,
    )
  }

  @Test
  fun upcomingEvents_emitsAnErrorAndEndsWhenTheQueryFails() = runTest {
    stubPublicEventsQuery()
    val results = mutableListOf<PublicEventsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().toList(results)
        }

    listener.captured.onEvent(
        null,
        FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
    )
    collecting.join()

    assertEquals(listOf(PublicEventsResult.Error), results)
    verify { registration.remove() }
  }

  /**
   * Collects the upcoming events with a collector that stays suspended on its first result until
   * [release] completes, like a slow screen. Returns everything it received.
   */
  private fun TestScope.collectSlowly(release: CompletableDeferred<Unit>) =
      mutableListOf<PublicEventsResult>().also { results ->
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().collect {
            results += it
            if (results.size == 1) release.await()
          }
        }
      }

  @Test
  fun upcomingEvents_aSlowCollectorStillGetsTheErrorAfterManySnapshots() = runTest {
    stubPublicEventsQuery()
    val release = CompletableDeferred<Unit>()
    val results = collectSlowly(release)

    listener.captured.onEvent(snapshot(), null)
    repeat(200) {
      listener.captured.onEvent(snapshot(document("event-1", stored.toFirestoreMap())), null)
    }
    listener.captured.onEvent(
        null,
        FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
    )
    release.complete(Unit)
    advanceUntilIdle()

    assertEquals(PublicEventsResult.Error, results.last())
    verify { registration.remove() }
  }

  @Test
  fun upcomingEvents_aSlowCollectorGetsOnlyTheLatestSnapshot() = runTest {
    stubPublicEventsQuery()
    val release = CompletableDeferred<Unit>()
    val results = collectSlowly(release)

    listener.captured.onEvent(snapshot(), null)
    listener.captured.onEvent(snapshot(fromCache = true), null)
    listener.captured.onEvent(snapshot(document("event-1", stored.toFirestoreMap())), null)
    release.complete(Unit)
    advanceUntilIdle()

    assertEquals(
        listOf(
            PublicEventsResult.Events(emptyList(), fromCache = false),
            PublicEventsResult.Events(listOf(stored.copy(id = "event-1")), fromCache = false),
        ),
        results,
    )
    coroutineContext.cancelChildren()
  }

  @Test
  fun upcomingEvents_stopsListeningWhenCollectionIsCancelled() = runTest {
    stubPublicEventsQuery()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().collect {}
        }

    collecting.cancel()
    collecting.join()

    verify { registration.remove() }
  }

  @Test
  fun upcomingEvents_anUnexpectedExceptionWhileStartingToListen_emitsAnErrorAndEnds() = runTest {
    stubPublicEventsQuery()
    every { sorted.addSnapshotListener(MetadataChanges.INCLUDE, any()) } throws terminated()

    assertEquals(listOf(PublicEventsResult.Error), repository.getUpcomingPublicEvents().toList())
  }

  @Test
  fun upcomingEvents_aSnapshotThatCannotBeRead_emitsAnErrorAndEnds() = runTest {
    stubPublicEventsQuery()
    val results = mutableListOf<PublicEventsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().toList(results)
        }
    val unreadable = mockk<QuerySnapshot>()
    every { unreadable.documents } throws terminated()

    listener.captured.onEvent(unreadable, null)
    collecting.join()

    assertEquals(listOf(PublicEventsResult.Error), results)
    verify { registration.remove() }
  }

  @Test
  fun upcomingEvents_cancellingTheCollector_stillCancelsItWithoutAnError() = runTest {
    stubPublicEventsQuery()
    val results = mutableListOf<PublicEventsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().toList(results)
        }

    collecting.cancel()
    collecting.join()

    assertTrue(collecting.isCancelled)
    assertEquals(emptyList<PublicEventsResult>(), results)
  }

  @Test
  fun upcomingEvents_listenerDisposalFailure_reportsAnErrorAndCompletes() = runTest {
    stubPublicEventsQuery()
    every { registration.remove() } throws terminated()
    val results = mutableListOf<PublicEventsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().toList(results)
        }

    listener.captured.onEvent(snapshot(document("event-1", stored.toFirestoreMap())), null)
    listener.captured.onEvent(
        null,
        FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
    )
    collecting.join()

    assertTrue(collecting.isCompleted)
    assertFalse(collecting.isCancelled)
    assertEquals(
        PublicEventsResult.Events(listOf(stored.copy(id = "event-1")), fromCache = false),
        results.first(),
    )
    // Both the query and disposal fail. Screens must still receive an error and finish collecting;
    // they do not depend on how many times the same terminal error is reported.
    assertEquals(setOf(PublicEventsResult.Error), results.drop(1).toSet())
    verify(exactly = 1) { registration.remove() }
  }

  @Test
  fun upcomingEvents_cancellingAfterASnapshot_removesTheListenerWithoutAnError() = runTest {
    stubPublicEventsQuery()
    val results = mutableListOf<PublicEventsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.getUpcomingPublicEvents().toList(results)
        }
    val expected = PublicEventsResult.Events(listOf(stored.copy(id = "event-1")), fromCache = true)
    listener.captured.onEvent(
        snapshot(document("event-1", stored.toFirestoreMap()), fromCache = true),
        null,
    )

    collecting.cancel()
    collecting.join()

    assertTrue(collecting.isCancelled)
    assertEquals(listOf(expected), results)
    verify(exactly = 1) { registration.remove() }
  }

  @Test
  fun upcomingEvents_rejectsAWindowThatIsNotPositive() {
    assertThrows(IllegalArgumentException::class.java) {
      repository.getUpcomingPublicEvents(windowDays = -1)
    }
  }

  // getEvent (#112)

  private val eventDocument = mockk<DocumentReference>()
  private val eventListener = slot<EventListener<DocumentSnapshot>>()

  /** Stubs exactly the listener getEvent must register, so any other listener fails the test. */
  private fun stubEventDocument(id: String = "event-1") {
    every { collection.document(id) } returns eventDocument
    every {
      eventDocument.addSnapshotListener(MetadataChanges.INCLUDE, capture(eventListener))
    } returns registration
  }

  /** A snapshot of `events/{id}`: [data] is null when the document doesn't exist. */
  private fun eventSnapshot(data: Map<String, Any?>?, fromCache: Boolean = false) =
      mockk<DocumentSnapshot>().also {
        every { it.exists() } returns (data != null)
        every { it.data } returns
            data?.let { d -> buildMap { d.forEach { (k, v) -> if (v != null) put(k, v) } } }
        every { it.metadata } returns
            mockk<SnapshotMetadata>().also { m -> every { m.isFromCache } returns fromCache }
      }

  private fun send(data: Map<String, Any?>?, fromCache: Boolean = false) =
      eventListener.captured.onEvent(eventSnapshot(data, fromCache), null)

  private fun deny() =
      eventListener.captured.onEvent(
          null,
          FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
      )

  private fun TestScope.collectEvent(results: MutableList<EventResult>, id: String = "event-1") =
      launch(UnconfinedTestDispatcher(testScheduler)) { repository.getEvent(id).toList(results) }

  @Test
  fun getEvent_listensToItsDocumentIncludingMetadataChanges() = runTest {
    stubEventDocument()
    val collecting = collectEvent(mutableListOf())

    verify {
      db.collection(EVENTS_COLLECTION)
      collection.document("event-1")
      eventDocument.addSnapshotListener(MetadataChanges.INCLUDE, any())
    }
    collecting.cancel()
  }

  @Test
  fun getEvent_emitsTheEventAndSaysWhetherItComesFromTheCache() = runTest {
    stubEventDocument()
    val results = mutableListOf<EventResult>()
    val collecting = collectEvent(results)

    send(stored.toFirestoreMap(), fromCache = true)
    send(stored.toFirestoreMap(), fromCache = false)
    collecting.cancel()

    val event = stored.copy(id = "event-1")
    assertEquals(
        listOf(
            EventResult.Found(event, fromCache = true),
            EventResult.Found(event, fromCache = false),
        ),
        results,
    )
  }

  @Test
  fun getEvent_emitsAgainWithTheNewDataWhenTheEventChanges() = runTest {
    stubEventDocument()
    val results = mutableListOf<EventResult>()
    val collecting = collectEvent(results)

    send(stored.toFirestoreMap())
    send(stored.copy(title = "Moved to Satellite").toFirestoreMap())
    collecting.cancel()

    assertEquals(
        listOf(
            EventResult.Found(stored.copy(id = "event-1"), fromCache = false),
            EventResult.Found(
                stored.copy(id = "event-1", title = "Moved to Satellite"),
                fromCache = false,
            ),
        ),
        results,
    )
  }

  @Test
  fun getEvent_emitsTheEventThenNotFoundOnceItIsDeletedAndKeepsListening() = runTest {
    stubEventDocument()
    val results = mutableListOf<EventResult>()
    val collecting = collectEvent(results)

    send(stored.toFirestoreMap())
    send(null)

    assertEquals(
        listOf(EventResult.Found(stored.copy(id = "event-1"), false), EventResult.NotFound),
        results,
    )
    assertTrue(collecting.isActive)
    verify(exactly = 0) { registration.remove() }

    send(stored.toFirestoreMap())
    assertEquals(EventResult.Found(stored.copy(id = "event-1"), false), results.last())
    collecting.cancel()
  }

  @Test
  fun getEvent_offlineAndNeverRead_isNotCachedUntilTheServerAnswers() = runTest {
    stubEventDocument()
    val results = mutableListOf<EventResult>()
    val collecting = collectEvent(results)

    send(null, fromCache = true)
    assertTrue(collecting.isActive)
    send(stored.toFirestoreMap(), fromCache = false)
    collecting.cancel()

    assertEquals(
        listOf(EventResult.NotCached, EventResult.Found(stored.copy(id = "event-1"), false)),
        results,
    )
  }

  @Test
  fun getEvent_aMalformedDocumentIsNotFoundFromTheServerOrTheCache() = runTest {
    stubEventDocument()
    val results = mutableListOf<EventResult>()
    val collecting = collectEvent(results)

    send(stored.toFirestoreMap() - "title", fromCache = false)
    send(stored.toFirestoreMap() + ("startTime" to "tomorrow"), fromCache = true)
    collecting.cancel()

    assertEquals(listOf(EventResult.NotFound, EventResult.NotFound), results)
  }

  @Test
  fun getEvent_aDeniedReadIsNotFoundAndEndsTheFlow() = runTest {
    stubEventDocument()
    val results = mutableListOf<EventResult>()
    val collecting = collectEvent(results)

    deny()
    collecting.join()

    assertEquals(listOf(EventResult.NotFound), results)
    verify { registration.remove() }
  }

  @Test
  fun getEvent_anUnexpectedExceptionWhileStartingToListen_isNotFoundAndEnds() = runTest {
    // For example a Firestore client terminated at logout (#185) while a detail screen is alive.
    every { collection.document("event-1") } returns eventDocument
    every { eventDocument.addSnapshotListener(MetadataChanges.INCLUDE, any()) } throws terminated()

    assertEquals(listOf(EventResult.NotFound), repository.getEvent("event-1").toList())
  }

  @Test
  fun getEvent_aSnapshotThatCannotBeRead_isNotFoundAndEnds() = runTest {
    stubEventDocument()
    val results = mutableListOf<EventResult>()
    val collecting = collectEvent(results)
    val unreadable = mockk<DocumentSnapshot>()
    every { unreadable.metadata } throws terminated()

    // Thrown on Firestore's callback thread, this would crash the app.
    eventListener.captured.onEvent(unreadable, null)
    collecting.join()

    assertEquals(listOf(EventResult.NotFound), results)
    verify { registration.remove() }
  }

  @Test
  fun getEvent_aDeniedReadAfterTheEventWasShownIsNotFoundAndEndsTheFlow() = runTest {
    stubEventDocument()
    val results = mutableListOf<EventResult>()
    val collecting = collectEvent(results)

    send(stored.toFirestoreMap())
    deny()
    collecting.join()

    assertEquals(
        listOf(EventResult.Found(stored.copy(id = "event-1"), false), EventResult.NotFound),
        results,
    )
  }

  @Test
  fun getEvent_aNullSnapshotWithoutAnErrorIsNotFoundAndEndsTheFlow() = runTest {
    stubEventDocument()
    val results = mutableListOf<EventResult>()
    val collecting = collectEvent(results)

    eventListener.captured.onEvent(null, null)
    collecting.join()

    assertEquals(listOf(EventResult.NotFound), results)
    verify { registration.remove() }
  }

  @Test
  fun getEvent_anIdThatCannotBeADocumentIdIsNotFoundWithoutReading() = runTest {
    for (id in listOf("", "   ", "a/b", "events/event-1", "/")) {
      assertEquals(id, listOf(EventResult.NotFound), repository.getEvent(id).toList())
    }
    verify { db wasNot Called }
  }

  @Test
  fun getEvent_stopsListeningWhenCollectionIsCancelled() = runTest {
    stubEventDocument()
    val collecting = collectEvent(mutableListOf())

    collecting.cancel()
    collecting.join()

    verify { registration.remove() }
  }

  @Test
  fun getEvent_aSlowCollectorStillGetsNotFoundAfterManySnapshotsAndADeniedRead() = runTest {
    stubEventDocument()
    val release = CompletableDeferred<Unit>()
    val results = mutableListOf<EventResult>()
    launch(UnconfinedTestDispatcher(testScheduler)) {
      repository.getEvent("event-1").collect {
        results += it
        if (results.size == 1) release.await()
      }
    }

    send(stored.toFirestoreMap())
    repeat(200) { send(stored.copy(title = "Update $it").toFirestoreMap()) }
    deny()
    release.complete(Unit)
    advanceUntilIdle()

    assertEquals(
        listOf(EventResult.Found(stored.copy(id = "event-1"), false), EventResult.NotFound),
        results,
    )
    verify { registration.remove() }
  }

  // Updating and deleting as an organizer (#130)

  private val storedDocument = mockk<DocumentReference>()
  private val updated = slot<Map<String, Any>>()

  /** An event "creator" made, now managed with "co-organizer" and readable by a member too. */
  private val managed =
      stored.copy(
          id = "event-1",
          organizerIds = listOf("creator", "co-organizer"),
          allowedUids = listOf("creator", "co-organizer", "member"),
          isAssociationEvent = true,
      )

  /** New values from the form, which also tries to take over the event. */
  private val edit =
      validEvent(title = "Exam review")
          .copy(
              id = "event-1",
              createdBy = "intruder",
              organizerIds = listOf("intruder"),
              allowedUids = emptyList(),
              isAssociationEvent = false,
          )

  /**
   * Stubs `events/event-1` as stored with [data] (missing when null), read and written through the
   * transaction the repository runs.
   */
  private fun stubStoredEvent(data: Map<String, Any?>? = managed.toFirestoreMap()) {
    every { collection.document("event-1") } returns storedDocument
    every { transaction.get(storedDocument) } returns eventSnapshot(data)
    every { transaction.update(storedDocument, capture(updated)) } returns transaction
    every { transaction.delete(storedDocument) } returns transaction
    every { db.runTransaction(capture(options), any<Transaction.Function<Any>>()) } answers
        {
          Tasks.forResult(secondArg<Transaction.Function<Any>>().apply(transaction))
        }
  }

  private fun denied() =
      FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)

  /**
   * Runs the transaction's reads, then fails its commit with [code], like a write the server
   * refuses.
   */
  private fun failTheCommitWith(code: FirebaseFirestoreException.Code) {
    every { db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Any>>()) } answers
        {
          secondArg<Transaction.Function<Any>>().apply(transaction)
          Tasks.forException(FirebaseFirestoreException("failed", code))
        }
  }

  private fun updatedFields() = updated.captured

  @Test
  fun update_byAnOrganizer_writesTheNewValuesAndKeepsWhoManagesAndReadsTheEvent() = runTest {
    stubStoredEvent()

    assertEquals(UpdateEventResult.Updated, repository.updateEvent(edit))

    assertEquals(edit.withOwnershipOf(managed).toFirestoreMap(), updatedFields())
    assertEquals("Exam review", updatedFields()["title"])
    assertEquals("creator", updatedFields()["createdBy"])
    assertEquals(listOf("creator", "co-organizer"), updatedFields()["organizerIds"])
    assertEquals(listOf("creator", "co-organizer", "member"), updatedFields()["allowedUids"])
    assertEquals(true, updatedFields()["isAssociationEvent"])
    // The count is left to registrations: the rules refuse an organizer's change to it (#372).
    assertFalse(ATTENDEE_COUNT_FIELD in updatedFields())
    // A registration that commits between the read and the commit is retried by the SDK (#373).
    assertEquals(DEFAULT_MAX_ATTEMPTS, options.captured.maxAttempts)
  }

  @Test
  fun update_fromAFormLoadedBeforeTheSectionsChanged_keepsTheStoredSections() = runTest {
    // The stored event is open to IN only, but the form was loaded when it was open to IN and MA.
    val restricted =
        managed.copy(isAssociationEvent = false, isPrivate = false, allowedSections = listOf("IN"))
    stubStoredEvent(restricted.toFirestoreMap())

    val staleEdit = edit.copy(isPrivate = false, allowedSections = listOf("IN", "MA"))
    assertEquals(UpdateEventResult.Updated, repository.updateEvent(staleEdit))

    assertEquals(listOf("IN"), updatedFields()["allowedSections"])
    assertEquals("Exam review", updatedFields()["title"])
  }

  @Test
  fun update_withSectionsEdited_writesTheNewAudience() = runTest {
    val restricted =
        managed.copy(isAssociationEvent = false, isPrivate = false, allowedSections = listOf("IN"))
    stubStoredEvent(restricted.toFirestoreMap())

    // The organizer explicitly picked [IN, MA] in the picker.
    val pickerEdit = edit.copy(isPrivate = false, allowedSections = listOf("IN", "MA"))
    assertEquals(
        UpdateEventResult.Updated,
        repository.updateEvent(pickerEdit, sectionsEdited = true),
    )

    assertEquals(listOf("IN", "MA"), updatedFields()["allowedSections"])
  }

  @Test
  fun update_byAnOrganizerWhoIsNotTheCreator_isSaved() = runTest {
    stubStoredEvent()
    auth.user = AuthUser("co-organizer", "co@epfl.ch", true)

    assertEquals(UpdateEventResult.Updated, repository.updateEvent(edit))
  }

  @Test
  fun update_bySomeoneWhoIsNotAnOrganizer_writesNothing() = runTest {
    stubStoredEvent()
    auth.user = AuthUser("member", "member@epfl.ch", true)

    assertEquals(UpdateEventResult.NotOrganizer, repository.updateEvent(edit))
    verify(exactly = 0) { transaction.update(any<DocumentReference>(), any<Map<String, Any>>()) }
  }

  @Test
  fun update_withInvalidValues_isRejectedBeforeFirestore() = runTest {
    val result =
        repository.updateEvent(edit.copy(title = " ", startTime = TEST_NOW.minusSeconds(60)))

    // The start is checked against the stored one, so only after the read.
    assertEquals(UpdateEventResult.Invalid(listOf(EventValidationError.BLANK_TITLE)), result)
    verify { db wasNot Called }
  }

  @Test
  fun update_aStartedEventWithItsStartUnchanged_isSaved() = runTest {
    val started = managed.copy(startTime = TEST_NOW.minusSeconds(3600))
    stubStoredEvent(started.toFirestoreMap())

    val result = repository.updateEvent(started.copy(title = "Exam review, room CE 1"))

    assertEquals(UpdateEventResult.Updated, result)
    assertEquals("Exam review, room CE 1", updatedFields()["title"])
  }

  @Test
  fun update_movingTheStartIntoThePast_isInvalidAndWritesNothing() = runTest {
    stubStoredEvent()

    val result = repository.updateEvent(edit.copy(startTime = TEST_NOW.minusSeconds(60)))

    assertEquals(UpdateEventResult.Invalid(listOf(EventValidationError.START_IN_PAST)), result)
    verify(exactly = 0) { transaction.update(any<DocumentReference>(), any<Map<String, Any>>()) }
  }

  @Test
  fun update_aStartedEventMovedToAnotherPastStart_isInvalid() = runTest {
    stubStoredEvent(managed.copy(startTime = TEST_NOW.minusSeconds(3600)).toFirestoreMap())

    val result = repository.updateEvent(edit.copy(startTime = TEST_NOW.minusSeconds(60)))

    assertEquals(UpdateEventResult.Invalid(listOf(EventValidationError.START_IN_PAST)), result)
  }

  @Test
  fun update_offline_returnsANetworkErrorWithoutStartingAWrite() = runTest {
    online = false

    assertEquals(UpdateEventResult.NetworkError, repository.updateEvent(edit))
    verify { db wasNot Called }
  }

  @Test
  fun update_withNobodySignedIn_isNotAnOrganizerAndReadsNothing() = runTest {
    auth.user = null

    assertEquals(UpdateEventResult.NotOrganizer, repository.updateEvent(edit))
    verify { db wasNot Called }
  }

  @Test
  fun update_anIdThatCannotBeADocumentId_isNotFoundWithoutReading() = runTest {
    assertEquals(UpdateEventResult.NotFound, repository.updateEvent(edit.copy(id = "a/b")))
    verify { db wasNot Called }
  }

  @Test
  fun update_aMissingOrMalformedEvent_isNotFoundAndWritesNothing() = runTest {
    stubStoredEvent(data = null)
    assertEquals(UpdateEventResult.NotFound, repository.updateEvent(edit))

    stubStoredEvent(data = managed.toFirestoreMap() - "title")
    assertEquals(UpdateEventResult.NotFound, repository.updateEvent(edit))

    verify(exactly = 0) { transaction.update(any<DocumentReference>(), any<Map<String, Any>>()) }
  }

  @Test
  fun update_aReadTheRulesDeny_isNotFound() = runTest {
    stubStoredEvent()
    every { transaction.get(storedDocument) } throws denied()

    assertEquals(UpdateEventResult.NotFound, repository.updateEvent(edit))
  }

  @Test
  fun update_aWriteTheRulesDeny_isNotAnOrganizer() = runTest {
    stubStoredEvent()
    failTheCommitWith(FirebaseFirestoreException.Code.PERMISSION_DENIED)

    assertEquals(UpdateEventResult.NotOrganizer, repository.updateEvent(edit))
  }

  @Test
  fun update_losingTheConnectionDuringTheWrite_isANetworkError() = runTest {
    stubStoredEvent()
    failTheCommitWith(FirebaseFirestoreException.Code.UNAVAILABLE)

    assertEquals(UpdateEventResult.NetworkError, repository.updateEvent(edit))
  }

  @Test
  fun update_aCommitTheServerDoesntAnswerInTime_isANetworkError() = runTest {
    stubStoredEvent()
    failTheCommitWith(FirebaseFirestoreException.Code.DEADLINE_EXCEEDED)

    assertEquals(UpdateEventResult.NetworkError, repository.updateEvent(edit))
  }

  @Test
  fun update_anyOtherFailure_isAnUnexpectedError() = runTest {
    stubStoredEvent()
    failTheCommitWith(FirebaseFirestoreException.Code.ABORTED)
    assertEquals(UpdateEventResult.UnexpectedError, repository.updateEvent(edit))

    every { collection.document("event-1") } throws terminated()
    assertEquals(UpdateEventResult.UnexpectedError, repository.updateEvent(edit))
  }

  @Test
  fun update_aWriteTaskCancelledWhileTheCallerRuns_isAnUnexpectedError() = runTest {
    stubStoredEvent()
    every { db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Any>>()) } returns
        Tasks.forCanceled()

    assertEquals(UpdateEventResult.UnexpectedError, repository.updateEvent(edit))
  }

  // Co-organizers (#370)

  /** [managed] as a student's event, whose organizers may change. */
  private val studentManaged = managed.copy(isAssociationEvent = false)
  private val attendees = mockk<CollectionReference>()

  /**
   * Stubs [studentManaged] as stored, with [registered] as the only students registered for it.
   * Every other registration the transaction reads is missing.
   */
  private fun stubStudentEvent(vararg registered: String) {
    stubStoredEvent(studentManaged.toFirestoreMap())
    every { storedDocument.collection("attendees") } returns attendees
    every { attendees.document(any()) } answers
        {
          val uid = firstArg<String>()
          mockk<DocumentReference>().also { registration ->
            every { transaction.get(registration) } returns
                mockk<DocumentSnapshot>().also { every { it.exists() } returns (uid in registered) }
          }
        }
  }

  @Test
  fun update_addingRegisteredStudents_savesThemAsOrganizersAndReaders() = runTest {
    stubStudentEvent("ana", "ben")

    val result =
        repository.updateEvent(edit, OrganizerChanges(added = setOf("ben", "ana", "creator")))

    assertEquals(UpdateEventResult.Updated, result)
    assertEquals(listOf("creator", "co-organizer", "ana", "ben"), updatedFields()["organizerIds"])
    assertEquals(
        listOf("creator", "co-organizer", "member", "ana", "ben"),
        updatedFields()["allowedUids"],
    )
    assertEquals("Exam review", updatedFields()["title"])
    verify(exactly = 0) { attendees.document("creator") }
  }

  @Test
  fun update_removingACoOrganizer_keepsThemAsAReader() = runTest {
    stubStudentEvent()

    val result = repository.updateEvent(edit, OrganizerChanges(removed = setOf("co-organizer")))

    assertEquals(UpdateEventResult.Updated, result)
    assertEquals(listOf("creator"), updatedFields()["organizerIds"])
    assertEquals(listOf("creator", "co-organizer", "member"), updatedFields()["allowedUids"])
  }

  @Test
  fun update_addingAStudentWhoIsNotRegistered_isRefusedAndWritesNothing() = runTest {
    stubStudentEvent("ana")

    val result = repository.updateEvent(edit, OrganizerChanges(added = setOf("ana", "member")))

    assertEquals(UpdateEventResult.InvalidOrganizers(OrganizerError.NOT_REGISTERED), result)
    verify(exactly = 0) { transaction.update(any<DocumentReference>(), any<Map<String, Any>>()) }
  }

  @Test
  fun update_organizerChangesTheRulesRefuse_areRefusedBeforeReadingRegistrations() = runTest {
    for ((stored, changes, error) in
        listOf(
            Triple(
                studentManaged,
                OrganizerChanges(removed = setOf("creator")),
                OrganizerError.CREATOR_REMOVED,
            ),
            Triple(
                studentManaged,
                OrganizerChanges(added = setOf("a", "b", "c", "d")),
                OrganizerError.TOO_MANY_ORGANIZERS,
            ),
            Triple(
                managed,
                OrganizerChanges(added = setOf("ana")),
                OrganizerError.ASSOCIATION_EVENT,
            ),
        )) {
      stubStudentEvent("ana", "a", "b", "c", "d")
      stubStoredEvent(stored.toFirestoreMap())

      assertEquals(
          UpdateEventResult.InvalidOrganizers(error),
          repository.updateEvent(edit, changes),
      )
    }
    verify(exactly = 0) { attendees.document(any()) }
    verify(exactly = 0) { transaction.update(any<DocumentReference>(), any<Map<String, Any>>()) }
  }

  @Test
  fun update_aStartMovedIntoThePast_isReportedBeforeOrganizerChanges() = runTest {
    stubStudentEvent()

    val result =
        repository.updateEvent(
            edit.copy(startTime = TEST_NOW.minusSeconds(60)),
            OrganizerChanges(removed = setOf("creator")),
        )

    assertEquals(UpdateEventResult.Invalid(listOf(EventValidationError.START_IN_PAST)), result)
  }

  @Test
  fun update_withoutOrganizerChanges_readsNoRegistration() = runTest {
    stubStudentEvent()

    assertEquals(UpdateEventResult.Updated, repository.updateEvent(edit))
    verify(exactly = 0) { attendees.document(any()) }
  }

  @Test
  fun update_losingTheConnectionWhileReadingARegistration_isANetworkError() = runTest {
    stubStudentEvent()
    every { attendees.document("ana") } returns
        mockk<DocumentReference>().also {
          every { transaction.get(it) } throws
              FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE)
        }
    every { db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Any>>()) } answers
        {
          try {
            Tasks.forResult(secondArg<Transaction.Function<Any>>().apply(transaction))
          } catch (e: FirebaseFirestoreException) {
            Tasks.forException(e)
          }
        }

    val result = repository.updateEvent(edit, OrganizerChanges(added = setOf("ana")))

    assertEquals(UpdateEventResult.NetworkError, result)
  }

  @Test
  fun delete_byAnOrganizer_deletesTheEvent_withTheSdksDefaultAttempts() = runTest {
    stubStoredEvent()
    auth.user = AuthUser("co-organizer", "co@epfl.ch", true)

    assertEquals(DeleteEventResult.Deleted, repository.deleteEvent("event-1"))

    verify { transaction.delete(storedDocument) }
    assertEquals(DEFAULT_MAX_ATTEMPTS, options.captured.maxAttempts)
  }

  @Test
  fun delete_bySomeoneWhoIsNotAnOrganizer_deletesNothing() = runTest {
    stubStoredEvent()
    auth.user = AuthUser("member", "member@epfl.ch", true)

    assertEquals(DeleteEventResult.NotOrganizer, repository.deleteEvent("event-1"))
    verify(exactly = 0) { transaction.delete(any<DocumentReference>()) }
  }

  @Test
  fun delete_anEventThatNoLongerExists_isNotFound() = runTest {
    stubStoredEvent(data = null)

    assertEquals(DeleteEventResult.NotFound, repository.deleteEvent("event-1"))
    verify(exactly = 0) { transaction.delete(any<DocumentReference>()) }
  }

  @Test
  fun delete_offlineOrSignedOutOrWithABadId_readsNothing() = runTest {
    assertEquals(DeleteEventResult.NotFound, repository.deleteEvent(" "))

    auth.user = null
    assertEquals(DeleteEventResult.NotOrganizer, repository.deleteEvent("event-1"))

    auth.user = AuthUser("creator", "creator@epfl.ch", true)
    online = false
    assertEquals(DeleteEventResult.NetworkError, repository.deleteEvent("event-1"))

    verify { db wasNot Called }
  }

  @Test
  fun delete_aWriteTheRulesDeny_isNotAnOrganizer() = runTest {
    stubStoredEvent()
    failTheCommitWith(FirebaseFirestoreException.Code.PERMISSION_DENIED)

    assertEquals(DeleteEventResult.NotOrganizer, repository.deleteEvent("event-1"))
  }

  @Test
  fun delete_losingTheConnectionOrAnyOtherFailure_isReported() = runTest {
    stubStoredEvent()
    failTheCommitWith(FirebaseFirestoreException.Code.UNAVAILABLE)
    assertEquals(DeleteEventResult.NetworkError, repository.deleteEvent("event-1"))

    failTheCommitWith(FirebaseFirestoreException.Code.ABORTED)
    assertEquals(DeleteEventResult.UnexpectedError, repository.deleteEvent("event-1"))
  }

  // An association's own events (#132)

  private val byCreator = mockk<Query>()
  private val associationEvents = mockk<Query>()
  private val ownSorted = mockk<Query>()

  /** Stubs exactly the query #52's read rule allows an association, so any other fails the test. */
  private fun stubOwnEventsQuery() {
    every { collection.whereEqualTo("createdBy", "creator") } returns byCreator
    every { byCreator.whereEqualTo("isAssociationEvent", true) } returns associationEvents
    every { associationEvents.orderBy("startTime") } returns ownSorted
    every { ownSorted.addSnapshotListener(MetadataChanges.INCLUDE, capture(listener)) } returns
        registration
  }

  private fun TestScope.collectOwnEvents(results: MutableList<OwnEventsResult>) =
      launch(UnconfinedTestDispatcher(testScheduler)) {
        repository.getOwnAssociationEvents().toList(results)
      }

  @Test
  fun ownEvents_queriesTheSignedInAssociationsEventsAndEmitsThemOnEveryChange() = runTest {
    stubOwnEventsQuery()
    val own = stored.copy(isAssociationEvent = true)
    val results = mutableListOf<OwnEventsResult>()
    val collecting = collectOwnEvents(results)

    listener.captured.onEvent(snapshot(fromCache = true), null)
    listener.captured.onEvent(
        snapshot(
            document("own", own.toFirestoreMap()),
            document("malformed", own.toFirestoreMap() - "title"),
        ),
        null,
    )
    collecting.cancel()

    assertEquals(
        listOf(
            OwnEventsResult.Events(emptyList(), fromCache = true),
            OwnEventsResult.Events(listOf(own.copy(id = "own")), fromCache = false),
        ),
        results,
    )
    verify { registration.remove() }
  }

  @Test
  fun ownEvents_aQueryTheRulesDeny_emitsAnErrorAndEnds() = runTest {
    stubOwnEventsQuery()
    val results = mutableListOf<OwnEventsResult>()
    val collecting = collectOwnEvents(results)

    listener.captured.onEvent(null, denied())
    collecting.join()

    assertEquals(listOf(OwnEventsResult.Error), results)
    verify { registration.remove() }
  }

  @Test
  fun ownEvents_withNobodySignedIn_emitsAnErrorWithoutQuerying() = runTest {
    auth.user = null

    assertEquals(listOf(OwnEventsResult.Error), repository.getOwnAssociationEvents().toList())
    verify { db wasNot Called }
  }

  @Test
  fun ownEvents_anUnexpectedExceptionWhileStartingToListen_emitsAnErrorAndEnds() = runTest {
    every { collection.whereEqualTo("createdBy", "creator") } throws terminated()

    assertEquals(listOf(OwnEventsResult.Error), repository.getOwnAssociationEvents().toList())
  }

  // The private events the student may read (#320)

  private val privateQuery = mockk<Query>()
  private val readableQuery = mockk<Query>()

  /**
   * Stubs exactly the query #52's read rule allows for private events; any other fails the test.
   */
  private fun stubPrivateEventsQuery() {
    every { collection.whereEqualTo("isPrivate", true) } returns privateQuery
    every { privateQuery.whereArrayContains("allowedUids", "creator") } returns readableQuery
    every { readableQuery.addSnapshotListener(MetadataChanges.INCLUDE, capture(listener)) } returns
        registration
  }

  private fun TestScope.collectPrivateEvents(results: MutableList<PrivateEventsResult>) =
      launch(UnconfinedTestDispatcher(testScheduler)) {
        repository.getReadablePrivateEvents().toList(results)
      }

  @Test
  fun privateEvents_queriesTheStudentsReadableOnesAndEmitsThemSortedOnEveryChange() = runTest {
    stubPrivateEventsQuery()
    val later = stored.copy(isPrivate = true, startTime = TEST_NOW.plus(Duration.ofDays(30)))
    val sooner = later.copy(startTime = TEST_NOW.minus(Duration.ofDays(2)))
    val results = mutableListOf<PrivateEventsResult>()
    val collecting = collectPrivateEvents(results)

    listener.captured.onEvent(snapshot(fromCache = true), null)
    // The query has no order: the documents come by ID, and the repository sorts them.
    listener.captured.onEvent(
        snapshot(
            document("a-later", later.toFirestoreMap()),
            document("b-malformed", later.toFirestoreMap() - "startTime"),
            document("c-sooner", sooner.toFirestoreMap()),
        ),
        null,
    )
    collecting.cancel()

    assertEquals(
        listOf(
            PrivateEventsResult.Events(emptyList(), fromCache = true),
            PrivateEventsResult.Events(
                listOf(sooner.copy(id = "c-sooner"), later.copy(id = "a-later")),
                fromCache = false,
            ),
        ),
        results,
    )
    verify { registration.remove() }
  }

  @Test
  fun privateEvents_aQueryTheRulesDeny_emitsAnErrorAndEnds() = runTest {
    stubPrivateEventsQuery()
    val results = mutableListOf<PrivateEventsResult>()
    val collecting = collectPrivateEvents(results)

    listener.captured.onEvent(null, denied())
    collecting.join()

    assertEquals(listOf(PrivateEventsResult.Error), results)
    verify { registration.remove() }
  }

  @Test
  fun privateEvents_withNobodySignedIn_emitsAnErrorWithoutQuerying() = runTest {
    auth.user = null

    assertEquals(listOf(PrivateEventsResult.Error), repository.getReadablePrivateEvents().toList())
    verify { db wasNot Called }
  }

  @Test
  fun privateEvents_theStudentIsReadWhenCollectionStarts() = runTest {
    stubPrivateEventsQuery()
    val events = repository.getReadablePrivateEvents()
    auth.user = AuthUser("next", "next@epfl.ch", true)
    every { collection.whereEqualTo("isPrivate", true) } returns privateQuery
    every { privateQuery.whereArrayContains("allowedUids", "next") } returns readableQuery

    val collecting = launch(UnconfinedTestDispatcher(testScheduler)) { events.collect {} }
    collecting.cancel()

    verify { privateQuery.whereArrayContains("allowedUids", "next") }
    verify(exactly = 0) { privateQuery.whereArrayContains("allowedUids", "creator") }
  }

  @Test
  fun privateEvents_anUnexpectedExceptionWhileStartingToListen_emitsAnErrorAndEnds() = runTest {
    every { collection.whereEqualTo("isPrivate", true) } throws terminated()

    assertEquals(listOf(PrivateEventsResult.Error), repository.getReadablePrivateEvents().toList())
  }

  private fun stubOrganizedPublicEventsQuery() {
    every { collection.whereEqualTo("isPrivate", false) } returns privateQuery
    every { privateQuery.whereArrayContains("organizerIds", "creator") } returns readableQuery
    every { readableQuery.addSnapshotListener(MetadataChanges.INCLUDE, capture(listener)) } returns
        registration
  }

  private fun TestScope.collectOrganizedPublicEvents(results: MutableList<OwnEventsResult>) =
      launch(UnconfinedTestDispatcher(testScheduler)) {
        repository.getOrganizedPublicEvents().toList(results)
      }

  @Test
  fun organizedPublicEvents_queriesStudentsOrganizedPublicOnesAndSortsThem() = runTest {
    stubOrganizedPublicEventsQuery()
    val later = stored.copy(isPrivate = false, startTime = TEST_NOW.plus(Duration.ofDays(30)))
    val sooner = later.copy(startTime = TEST_NOW.minus(Duration.ofDays(2)))
    val results = mutableListOf<OwnEventsResult>()
    val collecting = collectOrganizedPublicEvents(results)

    listener.captured.onEvent(snapshot(fromCache = true), null)
    listener.captured.onEvent(
        snapshot(
            document("a-later", later.toFirestoreMap()),
            document("b-malformed", later.toFirestoreMap() - "startTime"),
            document("c-sooner", sooner.toFirestoreMap()),
        ),
        null,
    )
    collecting.cancel()

    assertEquals(
        listOf(
            OwnEventsResult.Events(emptyList(), fromCache = true),
            OwnEventsResult.Events(
                listOf(sooner.copy(id = "c-sooner"), later.copy(id = "a-later")),
                fromCache = false,
            ),
        ),
        results,
    )
    verify { registration.remove() }
  }

  @Test
  fun organizedPublicEvents_aQueryTheRulesDeny_emitsAnErrorAndEnds() = runTest {
    stubOrganizedPublicEventsQuery()
    val results = mutableListOf<OwnEventsResult>()
    val collecting = collectOrganizedPublicEvents(results)

    listener.captured.onEvent(null, denied())
    collecting.join()

    assertEquals(listOf(OwnEventsResult.Error), results)
    verify { registration.remove() }
  }

  @Test
  fun organizedPublicEvents_withNobodySignedIn_emitsAnErrorWithoutQuerying() = runTest {
    auth.user = null

    assertEquals(listOf(OwnEventsResult.Error), repository.getOrganizedPublicEvents().toList())
    verify { db wasNot Called }
  }

  @Test
  fun organizedPublicEvents_theStudentIsReadWhenCollectionStarts() = runTest {
    stubOrganizedPublicEventsQuery()
    val events = repository.getOrganizedPublicEvents()
    auth.user = AuthUser("next", "next@epfl.ch", true)
    every { collection.whereEqualTo("isPrivate", false) } returns privateQuery
    every { privateQuery.whereArrayContains("organizerIds", "next") } returns readableQuery

    val collecting = launch(UnconfinedTestDispatcher(testScheduler)) { events.collect {} }
    collecting.cancel()

    verify { privateQuery.whereArrayContains("organizerIds", "next") }
    verify(exactly = 0) { privateQuery.whereArrayContains("organizerIds", "creator") }
  }

  @Test
  fun organizedPublicEvents_anUnexpectedExceptionWhileStartingToListen_emitsAnErrorAndEnds() =
      runTest {
        every { collection.whereEqualTo("isPrivate", false) } throws terminated()

        assertEquals(listOf(OwnEventsResult.Error), repository.getOrganizedPublicEvents().toList())
      }

  private companion object {
    /** How many times the SDK tries a transaction by default. */
    val DEFAULT_MAX_ATTEMPTS = TransactionOptions.Builder().build().maxAttempts
  }
}
