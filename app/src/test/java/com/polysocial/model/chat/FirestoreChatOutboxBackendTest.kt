// Contributors: OpenAI Codex (server and cache failure coverage for the Firestore chat outbox,
// #641).
package com.polysocial.model.chat

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.OnCompleteListener
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreException.Code
import com.google.firebase.firestore.Source
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FirestoreChatOutboxBackendTest {
  private val firestore = mockk<FirebaseFirestore>()
  private val chat = mockk<DocumentReference>()
  private val messageRef = mockk<DocumentReference>()
  private val backend = FirestoreChatOutboxBackend { firestore }
  private val message =
      OutboxMessage(ChatDestination.Direct(PAIR), "draft", "u1", "Hello", Instant.EPOCH)

  init {
    every { firestore.collection(CHATS_COLLECTION).document(PAIR) } returns chat
    every { chat.collection(MESSAGES_COLLECTION).document(message.id) } returns messageRef
  }

  @Test
  fun anUncachedDirectChatIsUnknownOfflineAndCheckedOnTheServerOnline() = runTest {
    every { chat.get(Source.CACHE) } returns Tasks.forException(firestoreFailure(Code.UNAVAILABLE))
    assertEquals(OutboxChatAvailability.Offline, backend.directChat(PAIR, online = false))
    verify(exactly = 0) { chat.get(Source.SERVER) }

    val absent = mockk<DocumentSnapshot>()
    every { absent.exists() } returns false
    every { chat.get(Source.SERVER) } returns Tasks.forResult(absent)
    assertEquals(OutboxChatAvailability.Missing, backend.directChat(PAIR, online = true))

    every { chat.get(Source.SERVER) } returns
        Tasks.forException(firestoreFailure(Code.DEADLINE_EXCEEDED))
    assertEquals(OutboxChatAvailability.Offline, backend.directChat(PAIR, online = true))
  }

  @Test
  fun reconciliationDistinguishesDeniedAccessFromATransientServerFailure() = runTest {
    every { messageRef.get(Source.SERVER) } returns
        Tasks.forException(firestoreFailure(Code.PERMISSION_DENIED))
    assertEquals(OutboxServerMessage.Refused, backend.read(message))

    val timeout = firestoreFailure(Code.DEADLINE_EXCEEDED)
    every { messageRef.get(Source.SERVER) } returns Tasks.forException(timeout)
    try {
      backend.read(message)
      fail("A transient failure should leave the draft pending")
    } catch (e: FirebaseFirestoreException) {
      assertSame(timeout, e)
    }
  }

  @Test
  fun reconciliationChecksTheStoredSenderInsteadOfJustTheDocumentId() = runTest {
    val stored = mockk<DocumentSnapshot>()
    every { messageRef.get(Source.SERVER) } returns Tasks.forResult(stored)

    every { stored.exists() } returns false
    assertEquals(OutboxServerMessage.Missing, backend.read(message))

    every { stored.exists() } returns true
    every { stored.data } returns mapOf("senderId" to "u2")
    assertEquals(OutboxServerMessage.Refused, backend.read(message))

    every { stored.data } returns mapOf("senderId" to message.senderId)
    assertEquals(OutboxServerMessage.Own, backend.read(message))
  }

  @Test
  fun aQueuedWriteNotifiesTheOutboxWhenTheSdkCompletesIt() = runTest {
    val write = mockk<Task<Void>>()
    val listener = slot<OnCompleteListener<Void>>()
    val data = slot<Any>()
    every { messageRef.set(capture(data)) } returns write
    every { write.addOnCompleteListener(capture(listener)) } returns write
    var notified = false

    backend.queue(message) { notified = true }

    assertFalse(notified)
    val fields = data.captured as Map<*, *>
    assertEquals(message.senderId, fields["senderId"])
    assertEquals(message.text, fields["text"])
    listener.captured.onComplete(write)
    assertTrue(notified)
  }

  private companion object {
    const val PAIR = "u1~u2"
  }
}
