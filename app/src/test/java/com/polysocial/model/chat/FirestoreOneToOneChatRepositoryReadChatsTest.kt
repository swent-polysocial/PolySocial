// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, #458).
package com.polysocial.model.chat

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException.Code
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.event.toTimestamp
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.user.USERS_COLLECTION
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The read markers of [FirestoreOneToOneChatRepository] (#458), against mocked Firestore:
 * `users/{uid}/readChats/{pairId}`, read with the delete-for-me markers' listener and written with
 * a plain `set` that isn't awaited.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreOneToOneChatRepositoryReadChatsTest {
  private val db = mockk<FirebaseFirestore>()
  private val users = mockk<CollectionReference>()
  private val me = mockk<DocumentReference>()
  private val readChats = mockk<CollectionReference>()
  private val marker = mockk<DocumentReference>()

  private val auth = FakeAuthRepository(AuthUser(ALICE, "alice@epfl.ch", true))
  private val network = FakeNetworkMonitor()

  private val repository = FirestoreOneToOneChatRepository(db, auth, network)

  /** Every write of the marker, in order: its data. */
  private val writes = mutableListOf<Any>()

  @Before
  fun stubFirestore() {
    every { db.collection(USERS_COLLECTION) } returns users
    every { users.document(ALICE) } returns me
    every { me.collection(READ_CHATS_COLLECTION) } returns readChats
    every { readChats.document(PAIR) } returns marker
    // The server never answers: the repository doesn't wait for it.
    every { marker.set(any()) } answers
        {
          writes += firstArg<Any>()
          TaskCompletionSource<Void>().task
        }
  }

  // observeReadChats

  private val listeners = MockedChatListeners()

  @Test
  fun observeReadChats_listsTheStudentsReadableMarkers_byPairId() = runTest {
    listeners.on(readChats)
    val results = mutableListOf<ReadChatsResult>()
    val collecting =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.observeReadChats().collect { results += it }
        }

    listeners.all
        .single()
        .onEvent(
            querySnapshot(
                markerDocument(PAIR, mapOf(READ_UP_TO to AT_10.toTimestamp())),
                markerDocument("alice~dave", mapOf(READ_UP_TO to AT_11.toTimestamp())),
                markerDocument("alice~carol", mapOf(READ_UP_TO to "yesterday")),
                markerDocument("alice~erin", mapOf(HIDDEN_UP_TO to AT_10.toTimestamp())),
                markerDocument("alice~frank", null),
                fromCache = true,
            ),
            null,
        )
    listeners.all.single().onEvent(querySnapshot(), null)
    collecting.cancel()

    assertEquals(
        listOf(
            ReadChatsResult.Loading,
            ReadChatsResult.Success(mapOf(PAIR to AT_10, "alice~dave" to AT_11), fromCache = true),
            ReadChatsResult.Success(emptyMap(), fromCache = false),
        ),
        results,
    )
    verify { listeners.registration.remove() }
  }

  @Test
  fun observeReadChats_failures_endTheFlowWithTheirOwnError_andRemoveTheListener() = runTest {
    listeners.on(readChats)
    val offline = collectAll(repository.observeReadChats())
    listeners.last.onEvent(null, firestoreFailure(Code.UNAVAILABLE))
    val denied = collectAll(repository.observeReadChats())
    listeners.last.onEvent(null, firestoreFailure(Code.PERMISSION_DENIED))

    assertEquals(listOf(ReadChatsResult.Loading, ReadChatsResult.NetworkError), offline.await())
    assertEquals(listOf(ReadChatsResult.Loading, ReadChatsResult.UnexpectedError), denied.await())
    verify(exactly = 2) { listeners.registration.remove() }
  }

  @Test
  fun observeReadChats_withoutAUserOrWhenListeningThrows_isUnexpected() = runTest {
    val unexpected = listOf(ReadChatsResult.Loading, ReadChatsResult.UnexpectedError)
    val flow = repository.observeReadChats()
    auth.user = null
    assertEquals(unexpected, flow.toList())
    verify(exactly = 0) { db.collection(any()) }

    auth.user = AuthUser(ALICE, "alice@epfl.ch", true)
    every { db.collection(USERS_COLLECTION) } throws IllegalStateException("terminated")
    assertEquals(unexpected, repository.observeReadChats().toList())
  }

  // markChatRead

  @Test
  fun markChatRead_setsExactlyReadUpTo_withoutWaitingForTheServer() {
    assertEquals(MarkChatReadResult.Marked, repository.markChatRead(PAIR, AT_10))

    // A plain set, not a transaction: the strict mock of the database would refuse one.
    assertEquals(listOf<Any>(mapOf(READ_UP_TO to AT_10.toTimestamp())), writes)
  }

  @Test
  fun markChatRead_offline_isQueued_notRefused() {
    network.online = false

    assertEquals(MarkChatReadResult.Marked, repository.markChatRead(PAIR, AT_10))

    assertEquals(1, writes.size)
    assertEquals(0, network.checks)
  }

  @Test
  fun markChatRead_withoutAUser_orAnotherPairsId_writesNothing() {
    for (pairId in listOf("bob~carol", "alice", "bob~alice", "")) {
      assertEquals(
          pairId,
          MarkChatReadResult.UnexpectedError,
          repository.markChatRead(pairId, AT_10),
      )
    }
    auth.user = null
    assertEquals(MarkChatReadResult.UnexpectedError, repository.markChatRead(PAIR, AT_10))

    assertEquals(emptyList<Any>(), writes)
    verify(exactly = 0) { db.collection(any()) }
  }

  @Test
  fun markChatRead_whenFirestoreRefusesTheWriteAtOnce_isUnexpected() {
    // For example a database terminated while the session's cache is cleared (#198).
    every { marker.set(any()) } throws IllegalStateException("terminated")
    assertEquals(MarkChatReadResult.UnexpectedError, repository.markChatRead(PAIR, AT_10))

    every { db.collection(USERS_COLLECTION) } throws IllegalStateException("terminated")
    assertEquals(MarkChatReadResult.UnexpectedError, repository.markChatRead(PAIR, AT_10))
  }

  private companion object {
    const val ALICE = "alice"
    const val PAIR = "alice~bob"
    val AT_10: Instant = Instant.parse("2030-02-01T10:00:00.123456Z")
    val AT_11: Instant = Instant.parse("2030-02-01T11:00:00Z")
  }
}
