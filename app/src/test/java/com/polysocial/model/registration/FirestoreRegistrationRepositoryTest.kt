// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared connectivity test doubles, #502).
// Contributors: Claude Opus 5.5 (wrote these tests, #121; the attendee count, #131).
// Contributors: Claude (Opus 5.5, Anthropic) (listing the attendees, #370; counted registrations
// and why one was refused, #373).
// Contributors: Claude (Opus 5.5, Anthropic) (cancelling deletes the check-in, #467).
// Contributors: Claude (Opus 5.5, Anthropic) (waiting out the cancel rate limit, #414); Ayoub
// Fechtane (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the group check in each cancel transaction, #390);
// Ayoub Fechtane (directed, reviewed and owns it).
package com.polysocial.model.registration

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Timestamp
import com.google.firebase.firestore.AggregateQuery
import com.google.firebase.firestore.AggregateQuerySnapshot
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreException.Code.ABORTED
import com.google.firebase.firestore.FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
import com.google.firebase.firestore.FirebaseFirestoreException.Code.FAILED_PRECONDITION
import com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
import com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SnapshotMetadata
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import com.google.firebase.firestore.TransactionOptions
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.checkin.CHECK_INS_COLLECTION
import com.polysocial.model.event.ATTENDEE_COUNT_FIELD
import com.polysocial.model.event.EVENTS_COLLECTION
import com.polysocial.model.event.toFirestoreMap
import com.polysocial.model.event.validEvent
import com.polysocial.model.group.GROUP_MEMBERS_COLLECTION
import com.polysocial.model.network.snapshotNetworkMonitor
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreRegistrationRepositoryTest {
  private val db = mockk<FirebaseFirestore>()
  private val events = mockk<CollectionReference>()
  private val event = mockk<DocumentReference>()
  private val attendees = mockk<CollectionReference>()
  private val attendee = mockk<DocumentReference>()
  private val checkIns = mockk<CollectionReference>()
  private val checkIn = mockk<DocumentReference>()
  private val transaction = mockk<Transaction>()
  private val written = slot<Map<String, Any>>()
  private val countChange = slot<Any>()

  /** The options of every transaction run, in order. */
  private val options = mutableListOf<TransactionOptions>()

  /**
   * How the next transactions end, in order, once their function has run: null commits, an
   * exception fails the commit. A transaction with nothing left here commits.
   */
  private val commits = ArrayDeque<FirebaseFirestoreException?>()

  private val auth = FakeAuthRepository(AuthUser("student", "student@epfl.ch", true))
  private var online = true
  private val network = snapshotNetworkMonitor { online }

  private val repository =
      FirestoreRegistrationRepository(db, auth, network, Clock.fixed(NOW, ZoneOffset.UTC))

  private fun snapshot(exists: Boolean, data: Map<String, Any?>? = null) =
      mockk<DocumentSnapshot>().also {
        every { it.exists() } returns exists
        every { it.data } returns data
        every { it.getTimestamp(any()) } answers { data?.get(firstArg()) as? Timestamp }
      }

  /** The student's stored registration, made [secondsAgo] before [NOW]. */
  private fun stubRegistrationMade(secondsAgo: Long) {
    every { transaction.get(attendee) } returns
        snapshot(
            exists = true,
            mapOf("uid" to "student", "registeredAt" to Timestamp(NOW.minusSeconds(secondsAgo))),
        )
  }

  /** The counted cancel and its fallback refused, as the rules do within #414's limit. */
  private fun refuseBothCancels() {
    commits += failed(PERMISSION_DENIED)
    commits += failed(PERMISSION_DENIED)
  }

  /** The stored event, with [count] students registered out of [capacity]. */
  private fun storedEvent(count: Int, capacity: Int?) =
      validEvent(capacity = capacity).toFirestoreMap() + (ATTENDEE_COUNT_FIELD to count.toLong())

  @Before
  fun stubFirestore() {
    every { db.collection(EVENTS_COLLECTION) } returns events
    every { events.document("event-1") } returns event
    every { event.collection(ATTENDEES_COLLECTION) } returns attendees
    every { attendees.document("student") } returns attendee
    every { event.collection(CHECK_INS_COLLECTION) } returns checkIns
    every { checkIns.document("student") } returns checkIn
    every { transaction.delete(checkIn) } returns transaction
    stubStored(registered = false, event = storedEvent(count = 3, capacity = 8))
    every { transaction.set(attendee, capture(written)) } returns transaction
    every { transaction.update(event, ATTENDEE_COUNT_FIELD, capture(countChange)) } returns
        transaction
    every { transaction.delete(attendee) } returns transaction
    every { db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Any>>()) } answers
        {
          options += firstArg<TransactionOptions>()
          try {
            val result = secondArg<Transaction.Function<Any>>().apply(transaction)
            commits.removeFirstOrNull()?.let { Tasks.forException(it) } ?: Tasks.forResult(result)
          } catch (e: FirebaseFirestoreException) {
            // A read that fails fails the transaction, like the SDK's.
            Tasks.forException(e)
          }
        }
  }

  /** What the transactions read: the student's registration, and the event (null: missing). */
  private fun stubStored(registered: Boolean, event: Map<String, Any?>?) {
    every { transaction.get(attendee) } returns snapshot(registered)
    every { transaction.get(this@FirestoreRegistrationRepositoryTest.event) } returns
        snapshot(event != null, event)
  }

  private fun failed(code: FirebaseFirestoreException.Code) =
      FirebaseFirestoreException("failed", code)

  /**
   * By how much the last write changed the count. The SDK's increment has no `equals`, so its
   * operand is read through its package-private getter.
   */
  private fun countIncrement(): Number {
    val increment = countChange.captured
    assertEquals(FieldValue.increment(1).javaClass, increment.javaClass)
    return increment.javaClass
        .getDeclaredMethod("getOperand")
        .apply { isAccessible = true }
        .invoke(increment) as Number
  }

  /** The first transaction's commit fails with [code], as the rules refuse a write. */
  private fun refuseTheWriteWith(code: FirebaseFirestoreException.Code = PERMISSION_DENIED) {
    commits += failed(code)
  }

  // register

  @Test
  fun register_writesTheRegistrationAndRaisesTheCount_withoutReadingAnything() = runTest {
    assertEquals(RegisterResult.Registered, repository.register("event-1"))

    assertEquals(setOf("uid", "registeredAt"), written.captured.keys)
    assertEquals("student", written.captured["uid"])
    assertSame(FieldValue.serverTimestamp(), written.captured["registeredAt"])
    assertEquals(1L, countIncrement())
    verify(exactly = 0) { transaction.get(any()) }
  }

  @Test
  fun register_runsOneTransactionWithTheSdksDefaultAttempts() = runTest {
    repository.register("event-1")

    assertEquals(listOf(DEFAULT_MAX_ATTEMPTS), options.map { it.maxAttempts })
  }

  @Test
  fun register_refused_whileAlreadyRegistered_isRegisteredAndWritesNothingMore() = runTest {
    refuseTheWriteWith()
    stubStored(registered = true, event = storedEvent(count = 8, capacity = 8))

    assertEquals(RegisterResult.Registered, repository.register("event-1"))

    // The second transaction only reads, once, and stops at the registration.
    assertEquals(listOf(DEFAULT_MAX_ATTEMPTS, 1), options.map { it.maxAttempts })
    verify(exactly = 1) { transaction.set(any(), any()) }
    verify(exactly = 0) { transaction.get(event) }
  }

  @Test
  fun register_refused_atCapacity_isFull() = runTest {
    refuseTheWriteWith()
    stubStored(registered = false, event = storedEvent(count = 8, capacity = 8))

    assertEquals(RegisterResult.Full, repository.register("event-1"))
  }

  @Test
  fun register_refused_withTheCapacityLoweredBelowTheCount_isFull() = runTest {
    refuseTheWriteWith()
    stubStored(registered = false, event = storedEvent(count = 9, capacity = 4))

    assertEquals(RegisterResult.Full, repository.register("event-1"))
  }

  @Test
  fun register_refused_withAPlaceLeft_isAnUnexpectedError() = runTest {
    // For example an event that has ended, a deleted account, or rules not deployed yet.
    refuseTheWriteWith()
    stubStored(registered = false, event = storedEvent(count = 7, capacity = 8))

    assertEquals(RegisterResult.UnexpectedError, repository.register("event-1"))
  }

  @Test
  fun register_refused_withoutACapacity_isAnUnexpectedError() = runTest {
    refuseTheWriteWith()
    stubStored(registered = false, event = storedEvent(count = 1000, capacity = null))

    assertEquals(RegisterResult.UnexpectedError, repository.register("event-1"))
  }

  @Test
  fun register_refused_forAMissingEvent_isNotFound() = runTest {
    refuseTheWriteWith()
    stubStored(registered = false, event = null)

    assertEquals(RegisterResult.NotFound, repository.register("event-1"))
  }

  @Test
  fun register_refused_forAMalformedEvent_isNotFound() = runTest {
    refuseTheWriteWith()
    stubStored(registered = false, event = mapOf("title" to 42))

    assertEquals(RegisterResult.NotFound, repository.register("event-1"))
  }

  @Test
  fun register_refused_forAnEventTheRulesDontLetTheStudentRead_isNotFound() = runTest {
    refuseTheWriteWith()
    every { transaction.get(event) } throws failed(PERMISSION_DENIED)

    assertEquals(RegisterResult.NotFound, repository.register("event-1"))
  }

  @Test
  fun register_refused_whenTheRegistrationCantBeReadEither_isNotFound() = runTest {
    // An account that isn't a student: no event is open to it.
    refuseTheWriteWith()
    every { transaction.get(attendee) } throws failed(PERMISSION_DENIED)

    assertEquals(RegisterResult.NotFound, repository.register("event-1"))
  }

  @Test
  fun register_refused_thenTheEventChangesBeforeTheReadsCommit_isAnUnexpectedError() = runTest {
    refuseTheWriteWith()
    commits += failed(FAILED_PRECONDITION)
    stubStored(registered = false, event = storedEvent(count = 8, capacity = 8))

    assertEquals(RegisterResult.UnexpectedError, repository.register("event-1"))
  }

  @Test
  fun register_refused_thenOffline_isANetworkError() = runTest {
    refuseTheWriteWith()
    every { transaction.get(attendee) } throws failed(UNAVAILABLE)

    assertEquals(RegisterResult.NetworkError, repository.register("event-1"))
  }

  @Test
  fun register_aContentionTheSdkDidntGetPast_isClassifiedToo() = runTest {
    refuseTheWriteWith(ABORTED)
    stubStored(registered = false, event = storedEvent(count = 8, capacity = 8))

    assertEquals(RegisterResult.Full, repository.register("event-1"))
  }

  @Test
  fun register_losingTheConnectionDuringTheWrite_isANetworkErrorWithoutReading() = runTest {
    for (code in listOf(UNAVAILABLE, DEADLINE_EXCEEDED)) {
      options.clear()
      refuseTheWriteWith(code)

      assertEquals(RegisterResult.NetworkError, repository.register("event-1"))
      assertEquals(1, options.size)
    }
  }

  @Test
  fun register_anIdThatCannotBeADocumentId_isNotFoundWithoutFirestore() = runTest {
    assertEquals(RegisterResult.NotFound, repository.register("events/other"))
    assertEquals(RegisterResult.NotFound, repository.register(" "))

    verify(exactly = 0) { db.collection(any()) }
  }

  @Test
  fun register_nobodySignedIn_writesNothing() = runTest {
    auth.user = null

    assertEquals(RegisterResult.NotSignedIn, repository.register("event-1"))

    assertTrue(options.isEmpty())
  }

  @Test
  fun register_offline_isANetworkErrorWithoutStartingAWrite() = runTest {
    online = false

    assertEquals(RegisterResult.NetworkError, repository.register("event-1"))

    assertTrue(options.isEmpty())
  }

  @Test
  fun register_anUnexpectedException_isAnUnexpectedError() = runTest {
    every { db.collection(EVENTS_COLLECTION) } throws IllegalStateException("terminated")

    assertEquals(RegisterResult.UnexpectedError, repository.register("event-1"))
  }

  @Test
  fun register_anUnexpectedExceptionWhileClassifying_isAnUnexpectedError() = runTest {
    refuseTheWriteWith()
    every { transaction.get(attendee) } throws IllegalStateException("terminated")

    assertEquals(RegisterResult.UnexpectedError, repository.register("event-1"))
  }

  @Test
  fun register_aTaskCancelledWhileTheCallerRuns_isAnUnexpectedError() = runTest {
    every { db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Any>>()) } returns
        Tasks.forCanceled()

    assertEquals(RegisterResult.UnexpectedError, repository.register("event-1"))
  }

  @Test
  fun register_aClassificationCancelledWhileTheCallerRuns_isAnUnexpectedError() = runTest {
    every {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Any>>())
    } returnsMany listOf(Tasks.forException(failed(PERMISSION_DENIED)), Tasks.forCanceled())

    assertEquals(RegisterResult.UnexpectedError, repository.register("event-1"))
  }

  @Test
  fun register_cancellingTheCaller_stillCancelsIt() = runTest {
    every { db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Any>>()) } returns
        TaskCompletionSource<Any>().task
    var result: RegisterResult? = null
    val call =
        launch(start = CoroutineStart.UNDISPATCHED) { result = repository.register("event-1") }

    call.cancel()
    call.join()

    assertTrue(call.isCancelled)
    assertEquals(null, result)
  }

  // cancel

  @Test
  fun cancel_deletesTheRegistrationAndLowersTheCount_withoutReadingAnything() = runTest {
    assertEquals(CancelRegistrationResult.Cancelled, repository.cancel("event-1"))

    verify(exactly = 1) { transaction.delete(attendee) }
    assertEquals(-1L, countIncrement())
    verify(exactly = 0) { transaction.get(any()) }
    assertEquals(listOf(DEFAULT_MAX_ATTEMPTS), options.map { it.maxAttempts })
  }

  @Test
  fun cancel_refused_deletesTheRegistrationAlone() = runTest {
    // Nothing to count: no registration, an event gone or unreadable, or a count at 0.
    refuseTheWriteWith()

    assertEquals(CancelRegistrationResult.Cancelled, repository.cancel("event-1"))

    verify(exactly = 2) { transaction.delete(attendee) }
    verify(exactly = 1) { transaction.update(any(), any<String>(), any()) }
    verify(exactly = 0) { transaction.get(any()) }
    assertEquals(listOf(DEFAULT_MAX_ATTEMPTS, DEFAULT_MAX_ATTEMPTS), options.map { it.maxAttempts })
  }

  @Test
  fun cancel_alsoDeletesTheStudentsCheckIn_inTheSameTransaction() = runTest {
    assertEquals(CancelRegistrationResult.Cancelled, repository.cancel("event-1"))

    verify(exactly = 1) { transaction.delete(checkIn) }
    verify(exactly = 1) {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Any>>())
    }
  }

  @Test
  fun cancel_refused_theFallbackAlsoDeletesTheCheckIn() = runTest {
    refuseTheWriteWith()

    assertEquals(CancelRegistrationResult.Cancelled, repository.cancel("event-1"))

    // Once in the refused transaction, once in the fallback that commits.
    verify(exactly = 2) { transaction.delete(checkIn) }
  }

  @Test
  fun cancel_refusedTwice_isAnUnexpectedError() = runTest {
    refuseTheWriteWith()
    commits += failed(PERMISSION_DENIED)

    assertEquals(CancelRegistrationResult.UnexpectedError, repository.cancel("event-1"))
  }

  @Test
  fun cancel_rightAfterRegistering_waitsOutTheRateLimit_thenCancelsCounted() = runTest {
    stubRegistrationMade(secondsAgo = 2)
    refuseBothCancels()

    assertEquals(CancelRegistrationResult.Cancelled, repository.cancel("event-1"))

    // The 3 seconds left of the 5, plus the half-second margin, on the test's virtual clock.
    assertEquals(3_500L, testScheduler.currentTime)
    // The counted cancel, its fallback, the registration's read, and the counted cancel again.
    assertEquals(
        listOf(DEFAULT_MAX_ATTEMPTS, DEFAULT_MAX_ATTEMPTS, 1, DEFAULT_MAX_ATTEMPTS),
        options.map { it.maxAttempts },
    )
    verify(exactly = 2) { transaction.update(event, ATTENDEE_COUNT_FIELD, any()) }
    assertEquals(-1L, countIncrement())
  }

  /** The student's `groupMembers` marker for the event, read in turn as [present] says. */
  private fun stubGroupMarker(vararg present: Boolean): DocumentReference {
    val markers = mockk<CollectionReference>()
    val marker = mockk<DocumentReference>()
    every { event.collection(GROUP_MEMBERS_COLLECTION) } returns markers
    every { markers.document("student") } returns marker
    every { transaction.get(marker) } returnsMany present.map { snapshot(it) }
    return marker
  }

  @Test
  fun cancel_unlessInAGroup_whileInAGroup_deletesNothing_andSaysSo() = runTest {
    val marker = stubGroupMarker(true)

    assertEquals(
        CancelRegistrationResult.InGroup,
        repository.cancel("event-1", unlessInAGroup = true),
    )

    verify(exactly = 1) { transaction.get(marker) }
    verify(exactly = 0) { transaction.delete(any()) }
    verify(exactly = 0) { transaction.update(any(), any<String>(), any()) }
  }

  @Test
  fun cancel_unlessInAGroup_outsideAGroup_readsTheMarkerInTheTransaction_andCancels() = runTest {
    val marker = stubGroupMarker(false)

    assertEquals(
        CancelRegistrationResult.Cancelled,
        repository.cancel("event-1", unlessInAGroup = true),
    )

    verify(exactly = 1) { transaction.get(marker) }
    verify(exactly = 1) { transaction.delete(attendee) }
    assertEquals(-1L, countIncrement())
  }

  @Test
  fun cancel_unlessInAGroup_aGroupJoinedDuringTheRateLimitWait_stopsTheRetry() = runTest {
    // Not in a group for the counted cancel and its fallback, both refused within #414's limit,
    // then joined from another device while waiting it out.
    stubRegistrationMade(secondsAgo = 2)
    refuseBothCancels()
    val marker = stubGroupMarker(false, false, true)

    assertEquals(
        CancelRegistrationResult.InGroup,
        repository.cancel("event-1", unlessInAGroup = true),
    )

    assertEquals(3_500L, testScheduler.currentTime)
    verify(exactly = 3) { transaction.get(marker) }
    // Only the two refused transactions wrote; the retry, in a group, wrote nothing.
    verify(exactly = 2) { transaction.delete(attendee) }
  }

  @Test
  fun cancel_bothRefused_forAnOlderRegistration_isAnUnexpectedError_withoutWaiting() = runTest {
    stubRegistrationMade(secondsAgo = 600)
    refuseBothCancels()

    assertEquals(CancelRegistrationResult.UnexpectedError, repository.cancel("event-1"))

    assertEquals(0L, testScheduler.currentTime)
    verify(exactly = 1) { transaction.update(any(), any<String>(), any()) }
  }

  @Test
  fun cancel_stillRefusedAfterWaiting_isAnUnexpectedError() = runTest {
    // A phone clock ahead of the server's can make the retry come too early.
    stubRegistrationMade(secondsAgo = 4)
    refuseBothCancels()
    commits += null
    commits += failed(PERMISSION_DENIED)

    assertEquals(CancelRegistrationResult.UnexpectedError, repository.cancel("event-1"))

    assertEquals(1_500L, testScheduler.currentTime)
  }

  @Test
  fun cancel_readingTheRegistrationOffline_isANetworkError() = runTest {
    stubRegistrationMade(secondsAgo = 2)
    refuseBothCancels()
    every { transaction.get(attendee) } throws failed(UNAVAILABLE)

    assertEquals(CancelRegistrationResult.NetworkError, repository.cancel("event-1"))

    assertEquals(0L, testScheduler.currentTime)
  }

  @Test
  fun cancel_bothRefusedForAnotherReason_isntRetried() = runTest {
    stubRegistrationMade(secondsAgo = 2)
    commits += failed(PERMISSION_DENIED)
    commits += failed(FAILED_PRECONDITION)

    assertEquals(CancelRegistrationResult.UnexpectedError, repository.cancel("event-1"))

    assertEquals(2, options.size)
  }

  @Test
  fun cancel_refused_thenOffline_isANetworkError() = runTest {
    refuseTheWriteWith()
    commits += failed(UNAVAILABLE)

    assertEquals(CancelRegistrationResult.NetworkError, repository.cancel("event-1"))
  }

  @Test
  fun cancel_losingTheConnectionDuringTheDelete_isANetworkErrorWithoutTheFallback() = runTest {
    for (code in listOf(UNAVAILABLE, DEADLINE_EXCEEDED)) {
      options.clear()
      refuseTheWriteWith(code)

      assertEquals(CancelRegistrationResult.NetworkError, repository.cancel("event-1"))
      assertEquals(1, options.size)
    }
  }

  @Test
  fun cancel_anIdThatCannotBeADocumentId_hasNothingToCancel() = runTest {
    assertEquals(CancelRegistrationResult.Cancelled, repository.cancel("events/other"))

    verify(exactly = 0) { db.collection(any()) }
  }

  @Test
  fun cancel_nobodySignedIn_deletesNothing() = runTest {
    auth.user = null

    assertEquals(CancelRegistrationResult.NotSignedIn, repository.cancel("event-1"))

    assertTrue(options.isEmpty())
  }

  @Test
  fun cancel_offline_isANetworkErrorWithoutStartingADelete() = runTest {
    online = false

    assertEquals(CancelRegistrationResult.NetworkError, repository.cancel("event-1"))

    assertTrue(options.isEmpty())
  }

  @Test
  fun cancel_anUnexpectedException_isAnUnexpectedError() = runTest {
    every { db.collection(EVENTS_COLLECTION) } throws IllegalStateException("terminated")

    assertEquals(CancelRegistrationResult.UnexpectedError, repository.cancel("event-1"))
  }

  @Test
  fun cancel_aTaskCancelledWhileTheCallerRuns_isAnUnexpectedError() = runTest {
    every { db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Any>>()) } returns
        Tasks.forCanceled()

    assertEquals(CancelRegistrationResult.UnexpectedError, repository.cancel("event-1"))
  }

  @Test
  fun cancel_cancellingTheCaller_stillCancelsIt() = runTest {
    every { db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Any>>()) } returns
        TaskCompletionSource<Any>().task
    var result: CancelRegistrationResult? = null
    val call = launch(start = CoroutineStart.UNDISPATCHED) { result = repository.cancel("event-1") }

    call.cancel()
    call.join()

    assertTrue(call.isCancelled)
    assertEquals(null, result)
  }

  // observeMyRegistrations

  private val group = mockk<Query>()
  private val mine = mockk<Query>()
  private val registration = mockk<ListenerRegistration>(relaxed = true)
  private val listener = slot<EventListener<QuerySnapshot>>()

  /** Stubs exactly the query the repository must build, so any other query fails the test. */
  private fun stubMyRegistrationsQuery() {
    every { db.collectionGroup(ATTENDEES_COLLECTION) } returns group
    every { group.whereEqualTo("uid", "student") } returns mine
    every { mine.addSnapshotListener(MetadataChanges.INCLUDE, capture(listener)) } returns
        registration
  }

  /** A registration of the student, stored under `events/[eventId]/attendees`. */
  private fun registrationFor(eventId: String) =
      mockk<DocumentSnapshot>().also {
        val eventDocument = mockk<DocumentReference> { every { id } returns eventId }
        val attendeesCollection =
            mockk<CollectionReference> { every { parent } returns eventDocument }
        every { it.reference } returns mockk { every { parent } returns attendeesCollection }
      }

  private fun registrations(vararg eventIds: String, fromCache: Boolean = false) =
      mockk<QuerySnapshot>().also {
        every { it.documents } returns eventIds.map(::registrationFor)
        every { it.metadata } returns
            mockk<SnapshotMetadata>().also { m -> every { m.isFromCache } returns fromCache }
      }

  @Test
  fun observe_emitsTheEventIdsOnEveryChangeAndSaysWhenTheyAreCached() = runTest {
    stubMyRegistrationsQuery()
    val results = mutableListOf<MyRegistrationsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.observeMyRegistrations().collect { results += it }
        }

    listener.captured.onEvent(registrations("event-1", "event-2", fromCache = true), null)
    listener.captured.onEvent(registrations("event-2"), null)
    collecting.cancel()

    assertEquals(
        listOf(
            MyRegistrationsResult.Registrations(setOf("event-1", "event-2"), fromCache = true),
            MyRegistrationsResult.Registrations(setOf("event-2"), fromCache = false),
        ),
        results,
    )
    verify { registration.remove() }
  }

  @Test
  fun observe_nobodySignedIn_isAnErrorWithoutAQuery() = runTest {
    auth.user = null

    assertEquals(listOf(MyRegistrationsResult.Error), repository.observeMyRegistrations().toList())

    verify(exactly = 0) { db.collectionGroup(any()) }
  }

  @Test
  fun observe_aFailedQuery_isAnErrorAndEndsTheFlow() = runTest {
    stubMyRegistrationsQuery()
    val results =
        async(UnconfinedTestDispatcher(testScheduler)) {
          repository.observeMyRegistrations().toList()
        }

    listener.captured.onEvent(
        null,
        failed(FirebaseFirestoreException.Code.PERMISSION_DENIED),
    )

    assertEquals(listOf(MyRegistrationsResult.Error), results.await())
  }

  @Test
  fun observe_aNullSnapshotWithoutAnError_isAnErrorAndEndsTheFlow() = runTest {
    stubMyRegistrationsQuery()
    val results =
        async(UnconfinedTestDispatcher(testScheduler)) {
          repository.observeMyRegistrations().toList()
        }

    listener.captured.onEvent(null, null)

    assertEquals(listOf(MyRegistrationsResult.Error), results.await())
  }

  @Test
  fun observe_aSnapshotThatCannotBeRead_isAnErrorAndEndsTheFlow() = runTest {
    stubMyRegistrationsQuery()
    val unreadable =
        mockk<QuerySnapshot>().also {
          every { it.documents } throws IllegalStateException("terminated")
        }
    val results =
        async(UnconfinedTestDispatcher(testScheduler)) {
          repository.observeMyRegistrations().toList()
        }

    listener.captured.onEvent(unreadable, null)

    assertEquals(listOf(MyRegistrationsResult.Error), results.await())
  }

  @Test
  fun observe_anUnexpectedExceptionWhileStartingToListen_isAnErrorAndEnds() = runTest {
    every { db.collectionGroup(ATTENDEES_COLLECTION) } throws IllegalStateException("terminated")

    assertEquals(listOf(MyRegistrationsResult.Error), repository.observeMyRegistrations().toList())
  }

  // countAttendees

  private val countQuery = mockk<AggregateQuery>()

  /** Makes the server count of `events/event-1/attendees` answer [task]. */
  private fun stubCount(task: com.google.android.gms.tasks.Task<AggregateQuerySnapshot>) {
    every { attendees.count() } returns countQuery
    every { countQuery.get(AggregateSource.SERVER) } returns task
  }

  @Test
  fun count_returnsTheServersCountOfTheEventsAttendees() = runTest {
    val snapshot = mockk<AggregateQuerySnapshot>().also { every { it.count } returns 86L }
    stubCount(Tasks.forResult(snapshot))

    assertEquals(AttendeeCountResult.Count(86L), repository.countAttendees("event-1"))

    verify { countQuery.get(AggregateSource.SERVER) }
  }

  @Test
  fun count_offline_isANetworkErrorWithoutAskingFirestore() = runTest {
    online = false

    assertEquals(AttendeeCountResult.NetworkError, repository.countAttendees("event-1"))

    verify(exactly = 0) { db.collection(any()) }
  }

  @Test
  fun count_anIdThatCannotBeADocumentId_isAnUnexpectedErrorWithoutFirestore() = runTest {
    assertEquals(AttendeeCountResult.UnexpectedError, repository.countAttendees("events/other"))

    verify(exactly = 0) { db.collection(any()) }
  }

  @Test
  fun count_losingTheConnection_isANetworkError() = runTest {
    stubCount(Tasks.forException(failed(FirebaseFirestoreException.Code.UNAVAILABLE)))

    assertEquals(AttendeeCountResult.NetworkError, repository.countAttendees("event-1"))
  }

  @Test
  fun count_theRulesDenyingIt_isAnUnexpectedError() = runTest {
    stubCount(Tasks.forException(failed(FirebaseFirestoreException.Code.PERMISSION_DENIED)))

    assertEquals(AttendeeCountResult.UnexpectedError, repository.countAttendees("event-1"))
  }

  @Test
  fun count_anUnexpectedException_isAnUnexpectedError() = runTest {
    every { db.collection(EVENTS_COLLECTION) } throws IllegalStateException("terminated")

    assertEquals(AttendeeCountResult.UnexpectedError, repository.countAttendees("event-1"))
  }

  @Test
  fun count_aTaskCancelledWhileTheCallerRuns_isAnUnexpectedError() = runTest {
    stubCount(Tasks.forCanceled())

    assertEquals(AttendeeCountResult.UnexpectedError, repository.countAttendees("event-1"))
  }

  @Test
  fun count_cancellingTheCaller_stillCancelsIt() = runTest {
    stubCount(TaskCompletionSource<AggregateQuerySnapshot>().task)
    var result: AttendeeCountResult? = null
    val call =
        launch(start = CoroutineStart.UNDISPATCHED) {
          result = repository.countAttendees("event-1")
        }

    call.cancel()
    call.join()

    assertTrue(call.isCancelled)
    assertEquals(null, result)
  }

  // getAttendeeUids

  /** Makes the server read of `events/event-1/attendees` answer [task]. */
  private fun stubAttendees(task: com.google.android.gms.tasks.Task<QuerySnapshot>) {
    every { attendees.get(Source.SERVER) } returns task
  }

  @Test
  fun attendees_returnsTheUidsOfTheServersRegistrations() = runTest {
    val registrations =
        listOf("ana", "ben").map { uid ->
          mockk<DocumentSnapshot>().also { every { it.id } returns uid }
        }
    stubAttendees(
        Tasks.forResult(
            mockk<QuerySnapshot>().also { every { it.documents } returns registrations }
        )
    )

    assertEquals(
        AttendeesResult.Attendees(listOf("ana", "ben")),
        repository.getAttendeeUids("event-1"),
    )
    verify { attendees.get(Source.SERVER) }
  }

  @Test
  fun attendees_offlineOrAnInvalidId_failWithoutAskingFirestore() = runTest {
    assertEquals(AttendeesResult.UnexpectedError, repository.getAttendeeUids("events/other"))
    online = false
    assertEquals(AttendeesResult.NetworkError, repository.getAttendeeUids("event-1"))

    verify(exactly = 0) { db.collection(any()) }
  }

  @Test
  fun attendees_failures_areReportedByKind() = runTest {
    stubAttendees(Tasks.forException(failed(FirebaseFirestoreException.Code.UNAVAILABLE)))
    assertEquals(AttendeesResult.NetworkError, repository.getAttendeeUids("event-1"))

    stubAttendees(Tasks.forException(failed(FirebaseFirestoreException.Code.PERMISSION_DENIED)))
    assertEquals(AttendeesResult.UnexpectedError, repository.getAttendeeUids("event-1"))

    stubAttendees(Tasks.forCanceled())
    assertEquals(AttendeesResult.UnexpectedError, repository.getAttendeeUids("event-1"))

    every { db.collection(EVENTS_COLLECTION) } throws IllegalStateException("terminated")
    assertEquals(AttendeesResult.UnexpectedError, repository.getAttendeeUids("event-1"))
  }

  @Test
  fun attendees_cancellingTheCaller_stillCancelsIt() = runTest {
    stubAttendees(TaskCompletionSource<QuerySnapshot>().task)
    var result: AttendeesResult? = null
    val call =
        launch(start = CoroutineStart.UNDISPATCHED) {
          result = repository.getAttendeeUids("event-1")
        }

    call.cancel()
    call.join()

    assertTrue(call.isCancelled)
    assertEquals(null, result)
  }

  private companion object {
    /** How many times the SDK tries a transaction by default. */
    val DEFAULT_MAX_ATTEMPTS = TransactionOptions.Builder().build().maxAttempts

    /** The phone's fixed clock in these tests. */
    val NOW: Instant = Instant.parse("2026-12-11T12:00:00Z")
  }
}
