// Contributors: OpenAI Codex (offline outbox behavior and replay tests, #641).
package com.polysocial.model.chat

import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.auth.FakeAuthSessionSource
import com.polysocial.model.network.FakeNetworkMonitor
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatOutboxTest {
  private val uid = "u1"
  private val group = ChatDestination.Group("event", "group")
  private val direct = ChatDestination.Direct("u1~u2")
  private val auth = FakeAuthRepository(AuthUser(uid, "student@epfl.ch", true))
  private val sessions = FakeAuthSessionSource(uid)
  private val network = FakeNetworkMonitor(online = false)
  private val store = MemoryStore()
  private val backend = Backend(store)
  private val clock = Clock.fixed(Instant.parse("2026-12-10T16:30:00Z"), ZoneOffset.UTC)

  private fun outbox() = ChatOutbox(store, backend, auth, sessions, network, clock)

  private fun TestScope.started(outbox: ChatOutbox) {
    outbox.start(backgroundScope)
    runCurrent()
  }

  @Test
  fun anOfflineMessageIsPersistedBeforeQueueingAndShowsUntilConfirmed() = runTest {
    val outbox = outbox()
    started(outbox)
    assertEquals(QueueMessageResult.Queued, outbox.send(group, "draft", "  On my way!  "))
    assertEquals(QueueMessageResult.Queued, outbox.send(group, "draft", "On my way!"))
    assertEquals(listOf("draft"), backend.writes.map { it.id })
    assertEquals("On my way!", outbox.observe(group).first().messages.single().text)

    network.online = true
    runCurrent()
    assertEquals(OutboxStatus.Pending, outbox.observe(group).first().messages.single().status)
    backend.server = OutboxServerMessage.Own
    backend.flush.complete(Unit)
    runCurrent()

    assertTrue(outbox.observe(group).first().messages.isEmpty())
    assertEquals(1, backend.writes.size)
  }

  @Test
  fun aRestartFindsARemotelyRefusedMessageAndRetryReusesTheIdOnlyIfMissing() = runTest {
    val beforeRestart = outbox()
    assertEquals(QueueMessageResult.Queued, beforeRestart.send(direct, "draft", "See you soon"))
    val afterRestart = outbox()
    backend.server = OutboxServerMessage.Refused
    backend.flush.complete(Unit)
    network.online = true
    started(afterRestart)

    val refused = afterRestart.observe(direct).first().messages.single()
    assertEquals(OutboxStatus.NotSent, refused.status)
    assertEquals("See you soon", refused.text)
    assertEquals(QueueMessageResult.UnexpectedError, afterRestart.retry(direct, "draft"))
    assertEquals(1, backend.writes.size)

    backend.server = OutboxServerMessage.Missing
    assertEquals(QueueMessageResult.Queued, afterRestart.retry(direct, "draft"))
    assertEquals(listOf("draft", "draft"), backend.writes.map { it.id })
    backend.server = OutboxServerMessage.Own
    runCurrent()
    assertTrue(afterRestart.observe(direct).first().messages.isEmpty())
  }

  @Test
  fun aNotSentMessageCanBeDeletedLocallyAndOtherAccountsCannotReadOrDeleteIt() = runTest {
    val outbox = outbox()
    outbox.send(group, "draft", "Text to keep")
    assertFalse(outbox.delete(group, "draft"))
    backend.server = OutboxServerMessage.Refused
    backend.flush.complete(Unit)
    network.online = true
    started(outbox)

    auth.user = AuthUser("u2", "other@epfl.ch", true)
    sessions.uid = "u2"
    assertTrue(outbox.observe().first().messages.isEmpty())
    assertFalse(outbox.delete(group, "draft"))

    auth.user = AuthUser(uid, "student@epfl.ch", true)
    sessions.uid = uid
    assertTrue(outbox.delete(group, "draft"))
    assertTrue(outbox.observe(group).first().messages.isEmpty())
    assertEquals(1, backend.writes.size)
  }

  @Test
  fun aNewDirectChatIsRefusedOfflineAndFallsBackToTheFirstMessageTransactionOnline() = runTest {
    val outbox = outbox()
    backend.availability = OutboxChatAvailability.Offline
    assertEquals(QueueMessageResult.NetworkError, outbox.send(direct, "draft", "Hello"))
    network.online = true
    backend.availability = OutboxChatAvailability.Missing
    assertEquals(QueueMessageResult.DirectChatMissing, outbox.send(direct, "draft", "Hello"))
    assertTrue(backend.writes.isEmpty())
    assertTrue(outbox.observe().first().messages.isEmpty())
  }

  @Test
  fun aDiskFailureDoesNotEnqueueAndAnImmediateFirestoreFailureKeepsTheText() = runTest {
    val outbox = outbox()
    store.failWrite = true
    assertEquals(QueueMessageResult.UnexpectedError, outbox.send(group, "draft", "Hello"))
    assertTrue(backend.writes.isEmpty())

    store.failWrite = false
    backend.failQueue = true
    assertEquals(QueueMessageResult.Queued, outbox.send(group, "draft", "Hello"))
    assertEquals(OutboxStatus.NotSent, outbox.observe(group).first().messages.single().status)
  }

  @Test
  fun aTransientServerReadCannotClassifyAPendingWriteAsRefused() = runTest {
    val outbox = outbox()
    outbox.send(group, "draft", "Hello")
    backend.failRead = true
    backend.flush.complete(Unit)
    network.online = true
    started(outbox)
    assertEquals(OutboxStatus.Pending, outbox.observe(group).first().messages.single().status)
    backend.failRead = false
    backend.server = OutboxServerMessage.Own
    advanceTimeBy(3_001)
    runCurrent()
    assertTrue(outbox.observe(group).first().messages.isEmpty())
  }

  @Test
  fun invalidOrConflictingDraftsCannotReplaceTheOriginalText() = runTest {
    val outbox = outbox()
    assertEquals(
        QueueMessageResult.Invalid(MessageTextError.BLANK),
        outbox.send(group, "draft", " "),
    )
    assertEquals(QueueMessageResult.UnexpectedError, outbox.send(group, "not/an/id", "Hello"))
    assertEquals(
        QueueMessageResult.UnexpectedError,
        outbox.send(ChatDestination.Direct("u2~u3"), "draft", "Hello"),
    )
    assertEquals(QueueMessageResult.Queued, outbox.send(group, "draft", "Hello"))
    assertEquals(QueueMessageResult.UnexpectedError, outbox.send(group, "draft", "Different text"))
    auth.user = null
    sessions.uid = null
    assertEquals(QueueMessageResult.UnexpectedError, outbox.send(group, "another", "Hello"))
    assertTrue(outbox.observe(group).first().messages.isEmpty())
    assertEquals(listOf("Hello"), backend.writes.map { it.text })
  }

  @Test
  fun draftsWaitingForTheOutboxLockCannotBeSentByTheNextAccount() = runTest {
    val outbox = outbox()
    val lookup = CompletableDeferred<Unit>()
    backend.directLookup = lookup
    backend.availability = OutboxChatAvailability.Missing
    val first = async { outbox.send(direct, "first", "First draft") }
    runCurrent()
    val second = async { outbox.send(group, "second", "Second draft") }
    runCurrent()

    auth.user = AuthUser("u2", "other@epfl.ch", true)
    sessions.uid = "u2"
    lookup.complete(Unit)

    assertEquals(QueueMessageResult.UnexpectedError, first.await())
    assertEquals(QueueMessageResult.UnexpectedError, second.await())
    assertTrue(backend.writes.isEmpty())
    assertTrue(store.snapshot.value.messages.isEmpty())
  }

  @Test
  fun anUnreadableOutboxDoesNotPollOrQueueAndAllowsAnOnlineFallback() = runTest {
    store.failLoad = true
    network.online = true
    val outbox = outbox()
    started(outbox)
    advanceTimeBy(12_000)
    runCurrent()
    assertEquals(1, store.loads)
    assertTrue(outbox.observe(group).first().unavailable)
    assertEquals(QueueMessageResult.StoreUnavailable, outbox.send(group, "draft", "Hello"))

    network.online = false
    assertEquals(QueueMessageResult.NetworkError, outbox.send(group, "draft", "Hello"))
    assertTrue(backend.writes.isEmpty())
  }

  @Test
  fun retryOfAMessageAlreadyReceivedRemovesItWithoutAnotherWrite() = runTest {
    val outbox = outbox()
    outbox.send(group, "draft", "Hello")
    backend.flush.complete(Unit)
    network.online = true
    started(outbox)
    assertEquals(OutboxStatus.NotSent, outbox.observe(group).first().messages.single().status)

    network.online = false
    assertEquals(QueueMessageResult.NetworkError, outbox.retry(group, "draft"))
    network.online = true
    backend.server = OutboxServerMessage.Own
    assertEquals(QueueMessageResult.Sent, outbox.retry(group, "draft"))
    assertTrue(outbox.observe(group).first().messages.isEmpty())
    assertEquals(1, backend.writes.size)
  }

  private class MemoryStore : ChatOutboxStore {
    override val snapshot = MutableStateFlow(ChatOutboxSnapshot())
    var failWrite = false
    var failLoad = false
    var loads = 0

    override suspend fun load() {
      loads++
      if (failLoad) {
        snapshot.value = ChatOutboxSnapshot(unavailable = true)
        throw ChatOutboxReadException(IllegalArgumentException())
      }
    }

    override suspend fun update(change: (List<OutboxMessage>) -> List<OutboxMessage>) {
      if (failWrite) throw IOException()
      snapshot.value = ChatOutboxSnapshot(change(snapshot.value.messages))
    }
  }

  private class Backend(private val store: ChatOutboxStore) : ChatOutboxBackend {
    val writes = mutableListOf<OutboxMessage>()
    var availability = OutboxChatAvailability.Existing
    var directLookup: CompletableDeferred<Unit>? = null
    var server = OutboxServerMessage.Missing
    var failQueue = false
    var failRead = false
    val flush = CompletableDeferred<Unit>()

    override suspend fun directChat(pairId: String, online: Boolean): OutboxChatAvailability {
      directLookup?.await()
      return availability
    }

    override fun queue(message: OutboxMessage, completed: () -> Unit) {
      assertTrue(message in store.snapshot.value.messages)
      if (failQueue) throw IllegalStateException()
      writes += message
    }

    override suspend fun waitForPendingWrites() = flush.await()

    override suspend fun read(message: OutboxMessage): OutboxServerMessage {
      if (failRead) throw IOException()
      return server
    }
  }
}
