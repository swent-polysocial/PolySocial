// Contributors: Claude
package com.polysocial.model.chat

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException.Code
import com.google.firebase.firestore.QuerySnapshot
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
 * The delete-for-me markers of [FirestoreOneToOneChatRepository] (#437), against mocked Firestore:
 * `users/{uid}/hiddenChats/{pairId}`.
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

  private companion object {
    const val ALICE = "alice"
    const val PAIR = "alice~bob"
    val AT_10: Instant = Instant.parse("2030-02-01T10:00:00.123456Z")
    val AT_11: Instant = Instant.parse("2030-02-01T11:00:00Z")
  }
}
