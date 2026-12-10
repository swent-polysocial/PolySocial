// Contributors: OpenAI Codex (durable chat outbox and reconciliation, #641).
package com.polysocial.model.chat

import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.auth.AuthSessionSource
import com.polysocial.model.event.isReadableEventId
import com.polysocial.model.friend.isFriendshipIdOf
import com.polysocial.model.network.NetworkMonitor
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** A chat that can receive queued messages. A direct chat must already exist. */
sealed interface ChatDestination {
  data class Group(val eventId: String, val groupId: String) : ChatDestination

  data class Direct(val pairId: String) : ChatDestination
}

enum class OutboxStatus {
  Pending,
  NotSent,
}

/** Unsent text stored on this device only. The caller supplies the same ID when retrying. */
data class OutboxMessage(
    val destination: ChatDestination,
    val id: String,
    val senderId: String,
    val text: String,
    val queuedAt: Instant,
    val status: OutboxStatus = OutboxStatus.Pending,
)

data class ChatOutboxSnapshot(
    val messages: List<OutboxMessage> = emptyList(),
    val unavailable: Boolean = false,
)

sealed interface QueueMessageResult {
  data object Queued : QueueMessageResult

  /** The server already has this student's message. */
  data object Sent : QueueMessageResult

  /** No direct chat exists yet. Only the online first-message transaction can create it. */
  data object DirectChatMissing : QueueMessageResult

  /** The store could not be read. No write was queued for this call. */
  data object StoreUnavailable : QueueMessageResult

  data class Invalid(val error: MessageTextError) : QueueMessageResult

  data object NetworkError : QueueMessageResult

  data object UnexpectedError : QueueMessageResult
}

internal enum class OutboxServerMessage {
  Own,
  Missing,
  Refused,
}

internal enum class OutboxChatAvailability {
  Existing,
  Missing,
  Offline,
}

/** Firestore operations needed by the outbox, kept behind this boundary for local tests. */
internal interface ChatOutboxBackend {
  suspend fun directChat(pairId: String, online: Boolean): OutboxChatAvailability

  fun queue(message: OutboxMessage, completed: () -> Unit)

  suspend fun waitForPendingWrites()

  suspend fun read(message: OutboxMessage): OutboxServerMessage
}

/** Device storage publishes changes only after committing them to disk. */
internal interface ChatOutboxStore {
  val snapshot: StateFlow<ChatOutboxSnapshot>

  suspend fun load()

  suspend fun update(change: (List<OutboxMessage>) -> List<OutboxMessage>)
}

/**
 * Persists an existing chat's message before handing it to Firestore. The same document ID survives
 * a restart. Reconciliation after pending writes settle distinguishes a delivered message from a
 * refusal, keeping refused text for an explicit retry or deletion.
 */
@Singleton
class ChatOutbox
internal constructor(
    private val store: ChatOutboxStore,
    private val backend: ChatOutboxBackend,
    private val auth: AuthRepository,
    private val sessions: AuthSessionSource,
    private val network: NetworkMonitor,
    private val clock: Clock,
) {
  @Inject
  internal constructor(
      store: PreferencesChatOutboxStore,
      backend: FirestoreChatOutboxBackend,
      auth: AuthRepository,
      sessions: AuthSessionSource,
      network: NetworkMonitor,
      clock: Clock,
  ) : this(store as ChatOutboxStore, backend, auth, sessions, network, clock)

  private val operations = Mutex()
  private val changes = MutableStateFlow(0L)

  /** Called once for the app process. Works on startup and reconnect without an open chat. */
  fun start(scope: CoroutineScope) {
    scope.launch {
      sessions.uidChanges().collectLatest { uid ->
        if (uid != null) {
          combine(network.observeOnline(), changes) { online, _ -> online }
              .collectLatest { online -> reconcileUntilSettled(uid, online) }
        }
      }
    }
  }

  private suspend fun reconcileUntilSettled(uid: String, online: Boolean) {
    do {
      val settled =
          withTimeoutOrNull(RECONCILE_TIMEOUT_MILLIS) {
            try {
              operations.withLock { store.load() }
              !online || reconcile(uid)
            } catch (e: CancellationException) {
              throw e
            } catch (_: ChatOutboxReadException) {
              // Wait for the next session or network change instead of polling unreadable data.
              true
            } catch (_: Exception) {
              false
            }
          } == true
      if (!settled) delay(RECONCILE_RETRY_MILLIS)
    } while (!settled && auth.currentUser()?.uid == uid)
  }

  /** The signed-in student's pending and refused messages, optionally for one specific chat. */
  fun observe(destination: ChatDestination? = null): Flow<ChatOutboxSnapshot> =
      combine(sessions.uidChanges(), store.snapshot) { uid, snapshot ->
        if (uid == null || auth.currentUser()?.uid != uid) ChatOutboxSnapshot()
        else
            snapshot.copy(
                messages =
                    snapshot.messages.filter {
                      it.senderId == uid && (destination == null || it.destination == destination)
                    }
            )
      }

  /** Queues a validated draft if its destination is eligible for offline sending. */
  suspend fun send(destination: ChatDestination, id: String, text: String): QueueMessageResult {
    validateMessageText(text)?.let {
      return QueueMessageResult.Invalid(it)
    }
    return withOperation<QueueMessageResult>(QueueMessageResult.UnexpectedError) { uid ->
      if (!isReadableEventId(id) || !destination.isValidFor(uid)) {
        return@withOperation QueueMessageResult.UnexpectedError
      }
      try {
        store.load()
      } catch (_: ChatOutboxReadException) {
        return@withOperation if (network.isOnline()) QueueMessageResult.StoreUnavailable
        else QueueMessageResult.NetworkError
      }
      val previous = find(uid, destination, id)
      if (previous != null) {
        return@withOperation if (
            previous.status == OutboxStatus.Pending && previous.text == text.trim()
        ) {
          QueueMessageResult.Queued
        } else QueueMessageResult.UnexpectedError
      }
      if (destination is ChatDestination.Direct) {
        val availability = backend.directChat(destination.pairId, network.isOnline())
        if (auth.currentUser()?.uid != uid) return@withOperation QueueMessageResult.UnexpectedError
        when (availability) {
          OutboxChatAvailability.Existing -> Unit
          OutboxChatAvailability.Missing ->
              return@withOperation QueueMessageResult.DirectChatMissing
          OutboxChatAvailability.Offline -> return@withOperation QueueMessageResult.NetworkError
        }
      }
      enqueue(OutboxMessage(destination, id, uid, text.trim(), clock.instant()))
    }
  }

  /** A retry writes only after a server read confirms the original ID is missing. */
  suspend fun retry(destination: ChatDestination, id: String): QueueMessageResult =
      withOperation<QueueMessageResult>(QueueMessageResult.UnexpectedError) { uid ->
        store.load()
        val message = find(uid, destination, id)
        if (message?.status != OutboxStatus.NotSent)
            return@withOperation QueueMessageResult.UnexpectedError
        if (!network.isOnline()) return@withOperation QueueMessageResult.NetworkError
        when (backend.read(message)) {
          OutboxServerMessage.Own -> {
            replace(message, null)
            QueueMessageResult.Sent
          }
          OutboxServerMessage.Missing -> enqueue(message.copy(status = OutboxStatus.Pending))
          OutboxServerMessage.Refused -> QueueMessageResult.UnexpectedError
        }
      }

  /** Discards a refused draft locally. A queued Firestore operation cannot be withdrawn. */
  suspend fun delete(destination: ChatDestination, id: String): Boolean =
      withOperation(false) { uid ->
        store.load()
        val message = find(uid, destination, id)
        if (message?.status != OutboxStatus.NotSent) false
        else {
          replace(message, null)
          true
        }
      }

  private suspend fun enqueue(message: OutboxMessage): QueueMessageResult {
    if (auth.currentUser()?.uid != message.senderId) return QueueMessageResult.UnexpectedError
    try {
      store.update { entries ->
        entries.filterNot { it.matches(message.senderId, message.destination, message.id) } +
            message
      }
      if (auth.currentUser()?.uid != message.senderId) return QueueMessageResult.UnexpectedError
      try {
        backend.queue(message, ::wake)
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        replace(message, message.copy(status = OutboxStatus.NotSent))
      }
    } finally {
      wake()
    }
    // The durable entry is now the owner of this draft, even if the SDK refused it immediately.
    return QueueMessageResult.Queued
  }

  private fun wake() = changes.update { it + 1 }

  private suspend fun reconcile(uid: String): Boolean {
    val pending = operations.withLock {
      store.snapshot.value.messages.filter {
        it.senderId == uid && it.status == OutboxStatus.Pending
      }
    }
    if (pending.isEmpty()) return true
    backend.waitForPendingWrites()
    for (message in pending) {
      if (auth.currentUser()?.uid != uid) return true
      val server = backend.read(message)
      operations.withLock {
        if (auth.currentUser()?.uid == uid) {
          replace(
              message,
              if (server == OutboxServerMessage.Own) null
              else message.copy(status = OutboxStatus.NotSent),
          )
        }
      }
    }
    return true
  }

  private fun find(uid: String, destination: ChatDestination, id: String) =
      store.snapshot.value.messages.find { it.matches(uid, destination, id) }

  private suspend fun replace(old: OutboxMessage, replacement: OutboxMessage?) {
    store.update { entries ->
      entries.flatMap { if (it == old) listOfNotNull(replacement) else listOf(it) }
    }
  }

  private suspend fun <T> withOperation(failure: T, operation: suspend (String) -> T): T =
      try {
        val uid = auth.currentUser()?.uid
        if (uid == null) failure
        else operations.withLock { if (auth.currentUser()?.uid == uid) operation(uid) else failure }
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        failure
      }

  private fun OutboxMessage.matches(uid: String, destination: ChatDestination, id: String) =
      senderId == uid && this.destination == destination && this.id == id

  private fun ChatDestination.isValidFor(uid: String): Boolean =
      when (this) {
        is ChatDestination.Group -> isReadableEventId(eventId) && isReadableEventId(groupId)
        is ChatDestination.Direct -> isFriendshipIdOf(pairId, uid)
      }

  private companion object {
    const val RECONCILE_TIMEOUT_MILLIS = 15_000L
    const val RECONCILE_RETRY_MILLIS = 3_000L
  }
}
