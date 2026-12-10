// Contributors: OpenAI Codex (Firestore emulator coverage for the offline chat outbox, #641).
package com.polysocial.emulator

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Source
import com.polysocial.model.auth.FirebaseAuthSessionSource
import com.polysocial.model.chat.CHATS_COLLECTION
import com.polysocial.model.chat.ChatDestination
import com.polysocial.model.chat.ChatOutbox
import com.polysocial.model.chat.FirestoreChatOutboxBackend
import com.polysocial.model.chat.FirestoreMessageRepository
import com.polysocial.model.chat.MESSAGES_COLLECTION
import com.polysocial.model.chat.MessagesResult
import com.polysocial.model.chat.OutboxStatus
import com.polysocial.model.chat.PreferencesChatOutboxStore
import com.polysocial.model.chat.QueueMessageResult
import com.polysocial.model.chat.directChatDocument
import com.polysocial.model.chat.groupChatMessages
import com.polysocial.model.chat.newChatFirestoreMap
import com.polysocial.model.event.EVENTS_COLLECTION
import com.polysocial.model.friend.friendshipId
import com.polysocial.model.group.GROUPS_COLLECTION
import com.polysocial.model.network.FakeNetworkMonitor
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@EmulatorTest
@RunWith(AndroidJUnit4::class)
class ChatOutboxEmulatorTest {
  @get:Rule val emulator = FirebaseEmulator()

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val network = FakeNetworkMonitor()
  private val group = ChatDestination.Group("event", "group")
  private val auth by lazy { EmulatorSignedInUser(emulator) }

  @Test
  fun queuedMessageSurvivesOutboxRecreationAndReachesTheServerExactlyOnce() = runBlocking {
    withTimeout(TIMEOUT_MILLIS) {
      val uid = signIn()
      seedGroup(listOf(uid, OTHER))
      val before = PreferencesChatOutboxStore(context)
      before.clear()
      val oldScope = CoroutineScope(coroutineContext + SupervisorJob())
      val newScope = CoroutineScope(coroutineContext + SupervisorJob())
      try {
        emulator.firestore.disableNetwork().await()
        network.online = false
        val old = createOutbox(before)
        old.start(oldScope)
        assertEquals(QueueMessageResult.Queued, old.send(group, "draft", "On my way"))
        val messages = FirestoreMessageRepository(emulator.firestore, auth, network)
        val pending =
            messages.observeMessages(group.eventId, group.groupId).first {
              it is MessagesResult.Success &&
                  it.messages.any { message -> message.hasPendingWrites }
            } as MessagesResult.Success
        assertEquals(listOf("draft"), pending.messages.map { it.id })
        oldScope.cancel()

        val restored = PreferencesChatOutboxStore(context)
        restored.load()
        assertEquals(listOf("draft"), restored.snapshot.value.messages.map { it.id })
        val reopened = createOutbox(restored)
        reopened.start(newScope)
        emulator.firestore.enableNetwork().await()
        network.online = true
        reopened.observe(group).first { it.messages.isEmpty() }

        val stored =
            emulator.firestore
                .groupChatMessages(group.eventId, group.groupId)
                .get(Source.SERVER)
                .await()
                .documents
        assertEquals(listOf("draft"), stored.map { it.id })
        assertEquals("On my way", stored.single().getString("text"))
        assertFalse(stored.single().metadata.hasPendingWrites())
      } finally {
        oldScope.cancel()
        newScope.cancel()
        emulator.firestore.enableNetwork().await()
        before.clear()
      }
    }
  }

  @Test
  fun aServerRefusalAfterReconnectKeepsTheTextForDelete() = runBlocking {
    withTimeout(TIMEOUT_MILLIS) {
      val uid = signIn()
      seedGroup(listOf(uid, OTHER))
      val store = PreferencesChatOutboxStore(context)
      store.clear()
      val scope = CoroutineScope(coroutineContext + SupervisorJob())
      try {
        emulator.firestore.disableNetwork().await()
        network.online = false
        val outbox = createOutbox(store)
        outbox.start(scope)
        assertEquals(QueueMessageResult.Queued, outbox.send(group, "refused", "Text to keep"))
        // A separate administrator connection changes the membership while this device is offline.
        emulator.updateFieldAsAdmin(
            "$EVENTS_COLLECTION/${group.eventId}/$GROUPS_COLLECTION",
            group.groupId,
            "memberUids",
            listOf(OTHER),
        )
        emulator.firestore.enableNetwork().await()
        network.online = true
        val rejected =
            outbox
                .observe(group)
                .first { it.messages.any { message -> message.status == OutboxStatus.NotSent } }
                .messages
                .single()
        assertEquals("Text to keep", rejected.text)
        assertEquals(QueueMessageResult.UnexpectedError, outbox.retry(group, "refused"))
        assertTrue(outbox.delete(group, "refused"))
        assertTrue(outbox.observe(group).first().messages.isEmpty())
      } finally {
        scope.cancel()
        emulator.firestore.enableNetwork().await()
        store.clear()
      }
    }
  }

  @Test
  fun anExistingDirectChatCanQueueAndSendOnReconnect() = runBlocking {
    withTimeout(TIMEOUT_MILLIS) {
      val uid = signIn()
      val pairId = checkNotNull(friendshipId(uid, OTHER))
      val direct = ChatDestination.Direct(pairId)
      val store = PreferencesChatOutboxStore(context)
      store.clear()
      val scope = CoroutineScope(coroutineContext + SupervisorJob())
      var cachedChat: ListenerRegistration? = null
      try {
        emulator.seedFriendship(uid, OTHER, true)
        emulator.createAsAdmin(CHATS_COLLECTION, pairId, newChatFirestoreMap(listOf(uid, OTHER)))
        val chat = emulator.firestore.directChatDocument(pairId)
        // Keep the parent in the emulator SDK's in-memory cache while this chat is open.
        cachedChat = chat.addSnapshotListener { _, _ -> }
        assertTrue(chat.get(Source.SERVER).await().exists())
        emulator.firestore.disableNetwork().await()
        network.online = false
        val outbox = createOutbox(store)
        outbox.start(scope)
        assertEquals(QueueMessageResult.Queued, outbox.send(direct, "draft", "See you soon"))
        assertEquals(OutboxStatus.Pending, store.snapshot.value.messages.single().status)

        emulator.firestore.enableNetwork().await()
        network.online = true
        outbox.observe(direct).first { it.messages.isEmpty() }
        val sent = chat.collection(MESSAGES_COLLECTION).get(Source.SERVER).await().documents
        assertEquals(listOf("draft"), sent.map { it.id })
        assertEquals("See you soon", sent.single().getString("text"))
      } finally {
        cachedChat?.remove()
        scope.cancel()
        emulator.firestore.enableNetwork().await()
        store.clear()
      }
    }
  }

  @Test
  fun theFirstDirectMessageIsNeverQueuedWhileOffline() = runBlocking {
    withTimeout(TIMEOUT_MILLIS) {
      val uid = signIn()
      val store = PreferencesChatOutboxStore(context)
      store.clear()
      try {
        emulator.firestore.disableNetwork().await()
        network.online = false
        val outbox = createOutbox(store)
        val direct = ChatDestination.Direct(checkNotNull(friendshipId(uid, OTHER)))
        assertEquals(QueueMessageResult.NetworkError, outbox.send(direct, "draft", "Hello"))
        assertTrue(store.snapshot.value.messages.isEmpty())
      } finally {
        emulator.firestore.enableNetwork().await()
        store.clear()
      }
    }
  }

  private suspend fun signIn() = emulator.signInVerifiedUser("outbox.student@epfl.ch").uid

  private suspend fun seedGroup(members: List<String>) {
    emulator.seedEvent(
        group.eventId,
        emulatorPublicEvent(OTHER, Instant.parse("2030-03-02T18:00:00Z")),
    )
    emulator.seedGroup(group.eventId, group.groupId, members, 4L, Instant.EPOCH)
  }

  private fun createOutbox(store: PreferencesChatOutboxStore) =
      ChatOutbox(
          store,
          FirestoreChatOutboxBackend { emulator.firestore },
          auth,
          FirebaseAuthSessionSource { emulator.auth },
          network,
          Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      )

  private companion object {
    const val OTHER = "fictional-other"
    const val TIMEOUT_MILLIS = 45_000L
  }
}
