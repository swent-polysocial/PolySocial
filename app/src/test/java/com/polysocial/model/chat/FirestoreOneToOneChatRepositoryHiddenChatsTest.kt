// Contributors: Claude
package com.polysocial.model.chat

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException.Code
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Transaction
import com.google.firebase.firestore.TransactionOptions
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.event.toTimestamp
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.user.USERS_COLLECTION
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Instant
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The delete-for-me markers of [FirestoreOneToOneChatRepository] (#437), against mocked Firestore:
 * `users/{uid}/hiddenChats/{pairId}`, with [MockedChatTransactions].
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreOneToOneChatRepositoryHiddenChatsTest {
  private val db = mockk<FirebaseFirestore>()
  private val users = mockk<CollectionReference>()
  private val me = mockk<DocumentReference>()
  private val hiddenChats = mockk<CollectionReference>()

  private val auth = FakeAuthRepository(AuthUser(ALICE, "alice@epfl.ch", true))
  private val network = FakeNetworkMonitor()

  private val repository = FirestoreOneToOneChatRepository(db, auth, network)

  @Before
  fun stubFirestore() {
    every { db.collection(USERS_COLLECTION) } returns users
    every { users.document(ALICE) } returns me
    every { me.collection(HIDDEN_CHATS_COLLECTION) } returns hiddenChats
  }

  // observeHiddenChats

  private val listeners = MockedChatListeners()

  private fun markerDocument(id: String, data: Map<String, Any?>?) =
      mockk<DocumentSnapshot>().also {
        every { it.id } returns id
        every { it.data } returns data
      }

  @Test
  fun observeHiddenChats_listsTheStudentsReadableMarkers_byPairId() = runTest {
    listeners.on(hiddenChats)
    val results = mutableListOf<HiddenChatsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.observeHiddenChats().collect { results += it }
        }

    listeners.all
        .single()
        .onEvent(
            querySnapshot(
                markerDocument(PAIR, mapOf(HIDDEN_UP_TO to AT_10.toTimestamp())),
                markerDocument("alice~dave", mapOf(HIDDEN_UP_TO to AT_11.toTimestamp())),
                markerDocument("alice~carol", mapOf(HIDDEN_UP_TO to "yesterday")),
                markerDocument("alice~erin", mapOf("other" to AT_10.toTimestamp())),
                fromCache = true,
            ),
            null,
        )
    listeners.all.single().onEvent(querySnapshot(), null)
    collecting.cancel()

    assertEquals(
        listOf(
            HiddenChatsResult.Loading,
            HiddenChatsResult.Success(
                mapOf(PAIR to AT_10, "alice~dave" to AT_11),
                fromCache = true,
            ),
            HiddenChatsResult.Success(emptyMap(), fromCache = false),
        ),
        results,
    )
    verify { listeners.registration.remove() }
  }

  @Test
  fun observeHiddenChats_failures_endTheFlowWithTheirOwnError_andRemoveTheListener() = runTest {
    listeners.on(hiddenChats)
    val offline = collectAll(repository.observeHiddenChats())
    listeners.last.onEvent(null, firestoreFailure(Code.UNAVAILABLE))
    val denied = collectAll(repository.observeHiddenChats())
    listeners.last.onEvent(null, firestoreFailure(Code.PERMISSION_DENIED))
    val unreadable = collectAll(repository.observeHiddenChats())
    listeners.last.onEvent(
        mockk<QuerySnapshot>().also {
          every { it.documents } throws IllegalStateException("terminated")
        },
        null,
    )

    assertEquals(
        listOf(HiddenChatsResult.Loading, HiddenChatsResult.NetworkError),
        offline.await(),
    )
    val unexpected = listOf(HiddenChatsResult.Loading, HiddenChatsResult.UnexpectedError)
    assertEquals(unexpected, denied.await())
    assertEquals(unexpected, unreadable.await())
    verify(exactly = 3) { listeners.registration.remove() }
  }

  @Test
  fun observeHiddenChats_afterAFailure_aNewCollectionReadsEveryMarkerAgain() = runTest {
    listeners.on(hiddenChats)
    val failed = collectAll(repository.observeHiddenChats())
    listeners.last.onEvent(null, firestoreFailure(Code.DEADLINE_EXCEEDED))
    assertEquals(HiddenChatsResult.NetworkError, failed.await().last())

    // Retry: the new listener gets every marker, one written while the first was down included.
    val retried = collectAll(repository.observeHiddenChats())
    listeners.last.onEvent(
        querySnapshot(
            markerDocument(PAIR, mapOf(HIDDEN_UP_TO to AT_10.toTimestamp())),
            markerDocument("alice~dave", mapOf(HIDDEN_UP_TO to AT_11.toTimestamp())),
        ),
        null,
    )
    listeners.last.onEvent(null, firestoreFailure(Code.UNAVAILABLE))

    assertEquals(
        listOf(
            HiddenChatsResult.Loading,
            HiddenChatsResult.Success(
                mapOf(PAIR to AT_10, "alice~dave" to AT_11),
                fromCache = false,
            ),
            HiddenChatsResult.NetworkError,
        ),
        retried.await(),
    )
    assertEquals(2, listeners.all.size)
  }

  @Test
  fun observeHiddenChats_withoutAUserOrWhenListeningThrows_isUnexpected() = runTest {
    val unexpected = listOf(HiddenChatsResult.Loading, HiddenChatsResult.UnexpectedError)
    val flow = repository.observeHiddenChats()
    auth.user = null
    assertEquals(unexpected, flow.toList())
    verify(exactly = 0) { db.collection(any()) }

    auth.user = AuthUser(ALICE, "alice@epfl.ch", true)
    every { db.collection(USERS_COLLECTION) } throws IllegalStateException("terminated")
    assertEquals(unexpected, repository.observeHiddenChats().toList())
  }

  // hideChat

  private val marker = mockk<DocumentReference>()
  private val transaction = mockk<Transaction>()
  private val transactions = MockedChatTransactions(db, transaction)
  private val attempts = transactions.attempts
  private val writes = transactions.writes
  private val commitFailures = transactions.commitFailures

  /** The marker's stored hiddenUpTo when each attempt reads it, null for none. */
  private val storedMarkers = ArrayDeque<Instant?>()

  /** Every attempt's read, in order. */
  private val reads = mutableListOf<DocumentReference>()

  @Before
  fun stubMarker() {
    every { hiddenChats.document(PAIR) } returns marker
    every { transaction.get(marker) } answers
        {
          reads += marker
          val stored = storedMarkers.removeFirstOrNull()
          mockk<DocumentSnapshot>().also {
            every { it.data } returns stored?.let { at -> mapOf(HIDDEN_UP_TO to at.toTimestamp()) }
          }
        }
    transactions.stub()
  }

  private fun verifyNoFirestore() {
    verify(exactly = 0) { db.collection(any()) }
    verify(exactly = 0) {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<HideChatResult>>())
    }
  }

  @Test
  fun hideChat_withoutAMarker_setsExactlyHiddenUpTo_inOneTransactionTriedOnce() = runTest {
    storedMarkers += null

    assertEquals(HideChatResult.Hidden, repository.hideChat(PAIR, AT_10))

    assertEquals(listOf(marker to mapOf(HIDDEN_UP_TO to AT_10.toTimestamp())), writes)
    assertEquals(listOf(marker), reads)
    assertEquals(listOf(1), attempts.map { it.maxAttempts })
  }

  @Test
  fun hideChat_movesAnOlderMarkerForward() = runTest {
    storedMarkers += AT_10

    assertEquals(HideChatResult.Hidden, repository.hideChat(PAIR, AT_11))

    assertEquals(listOf(marker to hiddenChatFirestoreMap(AT_11)), writes)
  }

  @Test
  fun hideChat_aMarkerAlreadyThatFarOrFurther_isHidden_withoutAWrite() = runTest {
    // A retry after a lost answer, or the student's other device hid it from a newer row.
    storedMarkers += listOf(AT_10, AT_11)

    assertEquals(HideChatResult.Hidden, repository.hideChat(PAIR, AT_10))
    assertEquals(HideChatResult.Hidden, repository.hideChat(PAIR, AT_10))

    assertEquals(2, attempts.size)
    assertTrue("Nothing may be written: $writes", writes.isEmpty())
  }

  @Test
  fun hideChat_badIdsOrNobodySignedIn_areUnexpected_beforeTheConnectionAndFirestore() = runTest {
    network.online = false

    for (pairId in listOf("bob~carol", "bob~alice", "alice~bob~", "alice", "alice~alice", "")) {
      assertEquals(pairId, HideChatResult.UnexpectedError, repository.hideChat(pairId, AT_10))
    }
    auth.user = null
    assertEquals(HideChatResult.UnexpectedError, repository.hideChat(PAIR, AT_10))

    verifyNoFirestore()
  }

  @Test
  fun hideChat_offline_isANetworkError_withoutStartingAWrite() = runTest {
    network.online = false

    assertEquals(HideChatResult.NetworkError, repository.hideChat(PAIR, AT_10))

    verifyNoFirestore()
  }

  @Test
  fun aCommitRefusedAfterTheRead_runsOnceMore_andTheRerunFindsTheNewerMarker() = runTest {
    for (code in listOf(Code.PERMISSION_DENIED, Code.ABORTED, Code.FAILED_PRECONDITION)) {
      attempts.clear()
      reads.clear()
      // The other device moved the marker forward between this read and the commit.
      storedMarkers += listOf(AT_10, AT_11)
      commitFailures += firestoreFailure(code)

      assertEquals(
          code.name,
          HideChatResult.Hidden,
          repository.hideChat(PAIR, AT_10.plusSeconds(1)),
      )

      assertEquals(code.name, listOf(1, 1), attempts.map { it.maxAttempts })
      assertEquals(code.name, listOf(marker, marker), reads)
      assertTrue("${code.name}: nothing may be written: $writes", writes.isEmpty())
    }
  }

  @Test
  fun aRerunThatStillFindsTheOlderMarker_writesOnce() = runTest {
    // The first commit failed for another reason: the rerun reads the same marker and writes.
    storedMarkers += listOf(AT_10, AT_10)
    commitFailures += firestoreFailure(Code.INTERNAL)

    assertEquals(HideChatResult.Hidden, repository.hideChat(PAIR, AT_11))

    assertEquals(2, attempts.size)
    assertEquals(listOf(marker to hiddenChatFirestoreMap(AT_11)), writes)
  }

  @Test
  fun aSecondAttemptThatFailsToo_isReported_andIsTheLast() = runTest {
    // For example a chat that doesn't exist: the rules refuse both attempts.
    storedMarkers += listOf(null, null)
    commitFailures +=
        listOf(firestoreFailure(Code.PERMISSION_DENIED), firestoreFailure(Code.PERMISSION_DENIED))
    assertEquals(HideChatResult.UnexpectedError, repository.hideChat(PAIR, AT_10))
    assertEquals(2, attempts.size)

    storedMarkers += listOf(null, null)
    commitFailures +=
        listOf(firestoreFailure(Code.PERMISSION_DENIED), firestoreFailure(Code.UNAVAILABLE))
    assertEquals(HideChatResult.NetworkError, repository.hideChat(PAIR, AT_10))
    assertEquals(4, attempts.size)
    assertTrue("Nothing may be written: $writes", writes.isEmpty())
  }

  @Test
  fun aCommitThatLostTheConnection_isANetworkError_andNotRunAgain() = runTest {
    for (code in listOf(Code.UNAVAILABLE, Code.DEADLINE_EXCEEDED)) {
      attempts.clear()
      storedMarkers += null
      commitFailures += firestoreFailure(code)

      assertEquals(code.name, HideChatResult.NetworkError, repository.hideChat(PAIR, AT_10))
      assertEquals(code.name, 1, attempts.size)
    }
  }

  @Test
  fun aReadThatFails_isNotRunAgain() = runTest {
    // For example under a deletion marker, whose reads the rules refuse.
    every {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<HideChatResult>>())
    } returns Tasks.forException(firestoreFailure(Code.PERMISSION_DENIED))

    assertEquals(HideChatResult.UnexpectedError, repository.hideChat(PAIR, AT_10))

    verify(exactly = 1) {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<HideChatResult>>())
    }
  }

  @Test
  fun aMarkerReadThatFailsInTheTransaction_isNotRunAgain() = runTest {
    // The attempt read nothing, so no other device can have moved the marker since its read.
    every { transaction.get(marker) } throws firestoreFailure(Code.PERMISSION_DENIED)

    assertEquals(HideChatResult.UnexpectedError, repository.hideChat(PAIR, AT_10))

    assertEquals(1, attempts.size)
    assertTrue("Nothing may be written: $writes", writes.isEmpty())
  }

  @Test
  fun aFailureAfterTheReadThatIsNotFirestores_isUnexpected_andNotRunAgain() = runTest {
    // Only a Firestore failure can be the student's other device's write: nothing else is rerun.
    storedMarkers += null
    commitFailures += IllegalStateException("terminated")

    assertEquals(HideChatResult.UnexpectedError, repository.hideChat(PAIR, AT_10))

    assertEquals(1, attempts.size)
    assertTrue("Nothing may be written: $writes", writes.isEmpty())
  }

  @Test
  fun anUnexpectedException_orATaskCancelledWhileTheCallerRuns_isAnUnexpectedError() = runTest {
    every {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<HideChatResult>>())
    } returns Tasks.forCanceled()
    assertEquals(HideChatResult.UnexpectedError, repository.hideChat(PAIR, AT_10))

    // For example a database blocked while the session's cache is cleared (#198).
    every { db.collection(USERS_COLLECTION) } throws IllegalStateException("terminated")
    assertEquals(HideChatResult.UnexpectedError, repository.hideChat(PAIR, AT_10))
  }

  @Test
  fun cancellingTheCallerWhileTheCommitIsPending_cancelsIt_andStartsNoRerun() = runTest {
    every {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<HideChatResult>>())
    } answers
        {
          attempts += firstArg<TransactionOptions>()
          // The attempt reads the marker and sets it, then waits for its commit.
          secondArg<Transaction.Function<HideChatResult>>().apply(transaction)
          TaskCompletionSource<HideChatResult>().task
        }
    var result: HideChatResult? = null
    val call =
        launch(start = CoroutineStart.UNDISPATCHED) { result = repository.hideChat(PAIR, AT_10) }

    call.cancel()
    call.join()

    assertTrue(call.isCancelled)
    assertEquals(null, result)
    assertEquals(1, attempts.size)
  }

  private companion object {
    const val ALICE = "alice"
    const val PAIR = "alice~bob"
    val AT_10: Instant = Instant.parse("2030-02-01T10:00:00.123456Z")
    val AT_11: Instant = Instant.parse("2030-02-01T11:00:00Z")
  }
}
