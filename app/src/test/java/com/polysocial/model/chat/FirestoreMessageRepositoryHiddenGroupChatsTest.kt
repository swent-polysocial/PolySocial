// Contributors: Claude
package com.polysocial.model.chat

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException.Code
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
 * The group chats' delete-for-me markers of [FirestoreMessageRepository] (#441), against mocked
 * Firestore: `users/{uid}/hiddenGroupChats/{eventId}~{groupId}`, with the one-to-one markers'
 * listener and hide transaction, which `FirestoreOneToOneChatRepositoryHiddenChatsTest` covers case
 * by case. These check that the group methods reach them with their own collection, ID and checks,
 * and each failure path once.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreMessageRepositoryHiddenGroupChatsTest {
  private val db = mockk<FirebaseFirestore>()
  private val users = mockk<CollectionReference>()
  private val me = mockk<DocumentReference>()
  private val hiddenGroupChats = mockk<CollectionReference>()

  private val auth = FakeAuthRepository(AuthUser(ALICE, "alice@epfl.ch", true))
  private val network = FakeNetworkMonitor()

  private val repository = FirestoreMessageRepository(db, auth, network)

  @Before
  fun stubFirestore() {
    every { db.collection(USERS_COLLECTION) } returns users
    every { users.document(ALICE) } returns me
    every { me.collection(HIDDEN_GROUP_CHATS_COLLECTION) } returns hiddenGroupChats
  }

  // observeHiddenGroupChats

  private val listeners = MockedChatListeners()

  @Test
  fun observeHiddenGroupChats_listsTheStudentsReadableMarkers_byChatId() = runTest {
    listeners.on(hiddenGroupChats)
    val results = mutableListOf<HiddenChatsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.observeHiddenGroupChats().collect { results += it }
        }

    listeners.all
        .single()
        .onEvent(
            querySnapshot(
                markerDocument(CHAT, mapOf(HIDDEN_UP_TO to AT_10.toTimestamp())),
                markerDocument("e2~g7", mapOf(HIDDEN_UP_TO to AT_11.toTimestamp())),
                markerDocument("e3~g1", mapOf(HIDDEN_UP_TO to "yesterday")),
                markerDocument("e4~g1", null),
                fromCache = true,
            ),
            null,
        )
    listeners.all.single().onEvent(querySnapshot(), null)
    collecting.cancel()

    assertEquals(
        listOf(
            HiddenChatsResult.Loading,
            HiddenChatsResult.Success(mapOf(CHAT to AT_10, "e2~g7" to AT_11), fromCache = true),
            HiddenChatsResult.Success(emptyMap(), fromCache = false),
        ),
        results,
    )
    verify { listeners.registration.remove() }
  }

  @Test
  fun observeHiddenGroupChats_failures_endTheFlow_andANewCollectionReadsAgain() = runTest {
    listeners.on(hiddenGroupChats)
    val offline = collectAll(repository.observeHiddenGroupChats())
    listeners.last.onEvent(null, firestoreFailure(Code.UNAVAILABLE))
    val denied = collectAll(repository.observeHiddenGroupChats())
    listeners.last.onEvent(null, firestoreFailure(Code.PERMISSION_DENIED))
    // Retry: a new listener reads every marker again.
    val retried = collectAll(repository.observeHiddenGroupChats())
    listeners.last.onEvent(
        querySnapshot(markerDocument(CHAT, mapOf(HIDDEN_UP_TO to AT_10.toTimestamp()))),
        null,
    )
    listeners.last.onEvent(null, firestoreFailure(Code.DEADLINE_EXCEEDED))

    assertEquals(
        listOf(HiddenChatsResult.Loading, HiddenChatsResult.NetworkError),
        offline.await(),
    )
    assertEquals(
        listOf(HiddenChatsResult.Loading, HiddenChatsResult.UnexpectedError),
        denied.await(),
    )
    assertEquals(
        listOf(
            HiddenChatsResult.Loading,
            HiddenChatsResult.Success(mapOf(CHAT to AT_10), fromCache = false),
            HiddenChatsResult.NetworkError,
        ),
        retried.await(),
    )
    verify(exactly = 3) { listeners.registration.remove() }
  }

  @Test
  fun observeHiddenGroupChats_withoutAUserOrWhenListeningThrows_isUnexpected() = runTest {
    val unexpected = listOf(HiddenChatsResult.Loading, HiddenChatsResult.UnexpectedError)
    val flow = repository.observeHiddenGroupChats()
    auth.user = null
    assertEquals(unexpected, flow.toList())
    verify(exactly = 0) { db.collection(any()) }

    auth.user = AuthUser(ALICE, "alice@epfl.ch", true)
    every { db.collection(USERS_COLLECTION) } throws IllegalStateException("terminated")
    assertEquals(unexpected, repository.observeHiddenGroupChats().toList())
  }

  // hideGroupChat

  private val marker = mockk<DocumentReference>()
  private val transaction = mockk<Transaction>()
  private val transactions = MockedChatTransactions(db, transaction)
  private val attempts = transactions.attempts
  private val writes = transactions.writes
  private val commitFailures = transactions.commitFailures
  private val markerReads = MockedMarkerReads(transaction, marker)
  private val storedMarkers = markerReads.stored

  @Before
  fun stubMarker() {
    every { hiddenGroupChats.document(CHAT) } returns marker
    markerReads.stub()
    transactions.stub()
  }

  private fun verifyNoFirestore() {
    verify(exactly = 0) { db.collection(any()) }
    verify(exactly = 0) {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<HideChatResult>>())
    }
  }

  @Test
  fun hideGroupChat_setsExactlyHiddenUpTo_underEventTildeGroup_inOneTransactionTriedOnce() =
      runTest {
        storedMarkers += null

        assertEquals(HideChatResult.Hidden, repository.hideGroupChat(EVENT, GROUP, AT_10))

        assertEquals(listOf(marker to mapOf(HIDDEN_UP_TO to AT_10.toTimestamp())), writes)
        assertEquals(listOf(marker), markerReads.reads)
        assertEquals(listOf(1), attempts.map { it.maxAttempts })
      }

  @Test
  fun hideGroupChat_onlyMovesTheMarkerForward() = runTest {
    // An older marker moves; one already that far or further, from another device's newer row or
    // a retry after a lost answer, is Hidden without a write.
    storedMarkers += listOf(AT_10, AT_11, AT_11)

    assertEquals(HideChatResult.Hidden, repository.hideGroupChat(EVENT, GROUP, AT_11))
    assertEquals(HideChatResult.Hidden, repository.hideGroupChat(EVENT, GROUP, AT_11))
    assertEquals(HideChatResult.Hidden, repository.hideGroupChat(EVENT, GROUP, AT_10))

    assertEquals(listOf(marker to hiddenChatFirestoreMap(AT_11)), writes)
    assertEquals(3, attempts.size)
  }

  @Test
  fun hideGroupChat_idsThatGiveNoMarkerId_orNobodySignedIn_areUnexpected_beforeAnythingElse() =
      runTest {
        network.online = false

        for ((eventId, groupId) in
            listOf(
                "e~1" to GROUP,
                EVENT to "g1~",
                "__a" to "b__",
                "a".repeat(1499) to "g",
                "" to GROUP,
                EVENT to "g/1",
            )) {
          assertEquals(
              "$eventId and $groupId",
              HideChatResult.UnexpectedError,
              repository.hideGroupChat(eventId, groupId, AT_10),
          )
        }
        auth.user = null
        assertEquals(HideChatResult.UnexpectedError, repository.hideGroupChat(EVENT, GROUP, AT_10))

        verifyNoFirestore()
      }

  @Test
  fun hideGroupChat_offline_isANetworkError_withoutStartingAWrite() = runTest {
    network.online = false

    assertEquals(HideChatResult.NetworkError, repository.hideGroupChat(EVENT, GROUP, AT_10))

    verifyNoFirestore()
  }

  @Test
  fun aCommitRefusedAfterTheRead_runsOnceMore_andTheRerunFindsTheNewerMarker() = runTest {
    // The student's other device moved the marker forward between this read and the commit.
    storedMarkers += listOf(AT_10, AT_11)
    commitFailures += firestoreFailure(Code.PERMISSION_DENIED)

    assertEquals(
        HideChatResult.Hidden,
        repository.hideGroupChat(EVENT, GROUP, AT_10.plusSeconds(1)),
    )

    assertEquals(listOf(1, 1), attempts.map { it.maxAttempts })
    assertEquals(listOf(marker, marker), markerReads.reads)
    assertTrue("Nothing may be written: $writes", writes.isEmpty())
  }

  @Test
  fun aRefusedWriteThatIsRefusedAgain_isUnexpected_andNothingIsWritten() = runTest {
    // A group the student left, for example: the rules refuse both attempts.
    storedMarkers += listOf(null, null)
    commitFailures +=
        listOf(firestoreFailure(Code.PERMISSION_DENIED), firestoreFailure(Code.PERMISSION_DENIED))

    assertEquals(HideChatResult.UnexpectedError, repository.hideGroupChat(EVENT, GROUP, AT_10))

    assertEquals(2, attempts.size)
    assertTrue("Nothing may be written: $writes", writes.isEmpty())
  }

  @Test
  fun aCommitThatLostTheConnection_isANetworkError_andNotRunAgain() = runTest {
    storedMarkers += null
    commitFailures += firestoreFailure(Code.UNAVAILABLE)

    assertEquals(HideChatResult.NetworkError, repository.hideGroupChat(EVENT, GROUP, AT_10))

    assertEquals(1, attempts.size)
  }

  @Test
  fun aMarkerReadThatFails_isUnexpected_andNotRunAgain() = runTest {
    // For example under a deletion marker, whose reads the rules refuse.
    every { transaction.get(marker) } throws firestoreFailure(Code.PERMISSION_DENIED)

    assertEquals(HideChatResult.UnexpectedError, repository.hideGroupChat(EVENT, GROUP, AT_10))

    assertEquals(1, attempts.size)
    assertTrue("Nothing may be written: $writes", writes.isEmpty())
  }

  @Test
  fun anUnexpectedException_orATaskCancelledWhileTheCallerRuns_isAnUnexpectedError() = runTest {
    every {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<HideChatResult>>())
    } returns Tasks.forCanceled()
    assertEquals(HideChatResult.UnexpectedError, repository.hideGroupChat(EVENT, GROUP, AT_10))

    // For example a database blocked while the session's cache is cleared (#198).
    every { db.collection(USERS_COLLECTION) } throws IllegalStateException("terminated")
    assertEquals(HideChatResult.UnexpectedError, repository.hideGroupChat(EVENT, GROUP, AT_10))
  }

  @Test
  fun cancellingTheCallerWhileTheCommitIsPending_cancelsIt_andStartsNoRerun() = runTest {
    every {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<HideChatResult>>())
    } answers
        {
          attempts += firstArg<TransactionOptions>()
          secondArg<Transaction.Function<HideChatResult>>().apply(transaction)
          TaskCompletionSource<HideChatResult>().task
        }
    var result: HideChatResult? = null
    val call =
        launch(start = CoroutineStart.UNDISPATCHED) {
          result = repository.hideGroupChat(EVENT, GROUP, AT_10)
        }

    call.cancel()
    call.join()

    assertTrue(call.isCancelled)
    assertEquals(null, result)
    assertEquals(1, attempts.size)
  }

  private companion object {
    const val ALICE = "alice"
    const val EVENT = "e1"
    const val GROUP = "g1"
    const val CHAT = "e1~g1"
    val AT_10: Instant = Instant.parse("2030-02-01T10:00:00.123456Z")
    val AT_11: Instant = Instant.parse("2030-02-01T11:00:00Z")
  }
}
