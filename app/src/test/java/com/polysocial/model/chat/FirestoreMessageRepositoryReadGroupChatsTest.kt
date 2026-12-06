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
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The group chats' read markers of [FirestoreMessageRepository] (#458), against mocked Firestore:
 * `users/{uid}/readGroupChats/{eventId}~{groupId}`, with the one-to-one read markers' listener and
 * write, which `FirestoreOneToOneChatRepositoryReadChatsTest` covers case by case. These check that
 * the group methods reach them with their own collection, ID and checks.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreMessageRepositoryReadGroupChatsTest {
  private val db = mockk<FirebaseFirestore>()
  private val users = mockk<CollectionReference>()
  private val me = mockk<DocumentReference>()
  private val readGroupChats = mockk<CollectionReference>()
  private val marker = mockk<DocumentReference>()

  private val auth = FakeAuthRepository(AuthUser(ALICE, "alice@epfl.ch", true))
  private val network = FakeNetworkMonitor()

  private val repository = FirestoreMessageRepository(db, auth, network)

  private val writes = mutableListOf<Any>()

  @Before
  fun stubFirestore() {
    every { db.collection(USERS_COLLECTION) } returns users
    every { users.document(ALICE) } returns me
    every { me.collection(READ_GROUP_CHATS_COLLECTION) } returns readGroupChats
    every { readGroupChats.document(CHAT) } returns marker
    every { marker.set(any()) } answers
        {
          writes += firstArg<Any>()
          TaskCompletionSource<Void>().task
        }
  }

  private val listeners = MockedChatListeners()

  @Test
  fun observeReadGroupChats_listsTheStudentsReadableMarkers_byChatId() = runTest {
    listeners.on(readGroupChats)
    val results = collectAll(repository.observeReadGroupChats())
    listeners.last.onEvent(
        querySnapshot(
            markerDocument(CHAT, mapOf(READ_UP_TO to AT_10.toTimestamp())),
            markerDocument("e1~g2", mapOf(READ_UP_TO to "yesterday")),
        ),
        null,
    )
    listeners.last.onEvent(null, firestoreFailure(Code.UNAVAILABLE))

    assertEquals(
        listOf(
            ReadChatsResult.Loading,
            ReadChatsResult.Success(mapOf(CHAT to AT_10), fromCache = false),
            ReadChatsResult.NetworkError,
        ),
        results.await(),
    )
    verify { listeners.registration.remove() }
  }

  @Test
  fun observeReadGroupChats_withoutAUser_isUnexpected() = runTest {
    auth.user = null
    assertEquals(
        listOf(ReadChatsResult.Loading, ReadChatsResult.UnexpectedError),
        repository.observeReadGroupChats().toList(),
    )
  }

  @Test
  fun markGroupChatRead_setsExactlyReadUpTo_underTheChatsId_alsoOffline() {
    network.online = false

    assertEquals(MarkChatReadResult.Marked, repository.markGroupChatRead(EVENT, GROUP, AT_10))

    assertEquals(listOf<Any>(mapOf(READ_UP_TO to AT_10.toTimestamp())), writes)
    assertEquals(0, network.checks)
  }

  @Test
  fun markGroupChatRead_withIdsThatGiveNoMarkerId_orWithoutAUser_writesNothing() {
    for ((eventId, groupId) in
        listOf("e~1" to GROUP, EVENT to "", "__a" to "b__", "e/1" to GROUP)) {
      assertEquals(
          "$eventId, $groupId",
          MarkChatReadResult.UnexpectedError,
          repository.markGroupChatRead(eventId, groupId, AT_10),
      )
    }
    auth.user = null
    assertEquals(
        MarkChatReadResult.UnexpectedError,
        repository.markGroupChatRead(EVENT, GROUP, AT_10),
    )

    assertEquals(emptyList<Any>(), writes)
  }

  @Test
  fun markGroupChatRead_whenFirestoreRefusesTheWriteAtOnce_isUnexpected() {
    every { marker.set(any()) } throws IllegalStateException("terminated")
    assertEquals(
        MarkChatReadResult.UnexpectedError,
        repository.markGroupChatRead(EVENT, GROUP, AT_10),
    )
  }

  private companion object {
    const val ALICE = "alice"
    const val EVENT = "e1"
    const val GROUP = "g1"
    const val CHAT = "e1~g1"
    val AT_10: Instant = Instant.parse("2030-02-01T10:00:00.123456Z")
  }
}
