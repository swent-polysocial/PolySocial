// Contributors: Claude (Opus 5.5, Anthropic) (the outbox over the chat fakes, for end-to-end tests,
// #642; its store's failure switches, shared with ChatOutboxTest, from #670's review).
package com.polysocial.model.chat

import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.auth.AuthSessionSource
import com.polysocial.model.network.NetworkMonitor
import java.io.IOException
import java.time.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking

/**
 * A real [ChatOutbox] whose queued messages land in the chat fakes, for tests that run the whole
 * app on fakes (the end-to-end tests): with the Firestore backend, a sent message would never reach
 * the fake the chat reads, since every send goes through the outbox (#642). Its store is in memory.
 */
internal fun fakeChatOutbox(
    groupChats: FakeMessageRepository,
    directChats: FakeOneToOneChatRepository,
    auth: AuthRepository,
    sessions: AuthSessionSource,
    network: NetworkMonitor,
    clock: Clock,
): ChatOutbox =
    ChatOutbox(
        MemoryChatOutboxStore(),
        FakeChatOutboxBackend(groupChats, directChats),
        auth,
        sessions,
        network,
        clock,
    )

/**
 * Keeps the outbox in memory, as the device store would keep it on disk. [failLoad] makes [load]
 * fail as an unreadable file does, and [failWrite] makes [update] fail as a full disk does; [loads]
 * counts the loads.
 */
internal class MemoryChatOutboxStore : ChatOutboxStore {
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

/**
 * Writes each queued message with the fakes' own send, so their checks (membership, friendship,
 * connectivity) decide, as the Security Rules do once a queued write reaches the server. The fakes
 * never suspend, so the write is done when [queue] returns.
 */
internal class FakeChatOutboxBackend(
    private val groupChats: FakeMessageRepository,
    private val directChats: FakeOneToOneChatRepository,
) : ChatOutboxBackend {
  override suspend fun directChat(pairId: String, online: Boolean): OutboxChatAvailability =
      when {
        directChats.uidsOf(pairId) != null -> OutboxChatAvailability.Existing
        online -> OutboxChatAvailability.Missing
        else -> OutboxChatAvailability.Offline
      }

  override fun queue(message: OutboxMessage, completed: () -> Unit) {
    runBlocking {
      when (val chat = message.destination) {
        is ChatDestination.Group ->
            groupChats.sendMessage(chat.eventId, chat.groupId, message.text, message.id)
        is ChatDestination.Direct -> directChats.sendMessage(chat.pairId, message.text, message.id)
      }
    }
    completed()
  }

  override suspend fun waitForPendingWrites() = Unit

  /** The student's message under its ID, or Refused when the fake's send didn't store it. */
  override suspend fun read(message: OutboxMessage): OutboxServerMessage {
    val stored =
        when (val chat = message.destination) {
          is ChatDestination.Group -> groupChats.messagesOf(chat.eventId, chat.groupId)
          is ChatDestination.Direct -> directChats.messagesOf(chat.pairId)
        }
    return if (stored.any { it.id == message.id && it.senderId == message.senderId })
        OutboxServerMessage.Own
    else OutboxServerMessage.Refused
  }
}
