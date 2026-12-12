// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, #643).
package com.polysocial.ui.chat

import com.polysocial.model.chat.ChatDestination
import com.polysocial.model.chat.ChatOutbox
import com.polysocial.model.chat.ChatOutboxSnapshot
import com.polysocial.model.chat.OutboxMessage
import com.polysocial.model.chat.OutboxStatus
import com.polysocial.utils.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatSyncViewModelTest {
  @get:Rule val main = MainDispatcherRule()

  private val group = ChatDestination.Group("event", "group")
  private val direct = ChatDestination.Direct("a~b")
  private val now = Instant.parse("2030-01-01T12:00:00Z")

  private fun message(
      destination: ChatDestination,
      id: String,
      status: OutboxStatus = OutboxStatus.Pending,
  ) = OutboxMessage(destination, id, "a", "text", now, status)

  /** The outbox of every chat, as the note reads it (no destination). */
  private fun outboxOf(snapshot: MutableStateFlow<ChatOutboxSnapshot>): ChatOutbox = mockk {
    every { observe(null) } returns snapshot
  }

  @Test
  fun theNoteShowsWhileAMessageInAnyChatIsPending_andGoesOnceItIsSent() =
      runTest(main.dispatcher) {
        val snapshot = MutableStateFlow(ChatOutboxSnapshot())
        val viewModel = ChatSyncViewModel(outboxOf(snapshot))
        backgroundScope.launch { viewModel.waitingToSync.collect {} }
        runCurrent()
        assertFalse(viewModel.waitingToSync.value)

        snapshot.value = ChatOutboxSnapshot(listOf(message(group, "g"), message(direct, "d")))
        runCurrent()
        assertTrue(viewModel.waitingToSync.value)

        // One sent: the other chat's message still waits.
        snapshot.value = ChatOutboxSnapshot(listOf(message(direct, "d")))
        runCurrent()
        assertTrue(viewModel.waitingToSync.value)

        snapshot.value = ChatOutboxSnapshot()
        runCurrent()
        assertFalse(viewModel.waitingToSync.value)
      }

  @Test
  fun aNotSentMessageShowsItsOwnState_notTheNote() =
      runTest(main.dispatcher) {
        val snapshot =
            MutableStateFlow(ChatOutboxSnapshot(listOf(message(group, "g", OutboxStatus.NotSent))))
        val viewModel = ChatSyncViewModel(outboxOf(snapshot))
        backgroundScope.launch { viewModel.waitingToSync.collect {} }
        runCurrent()

        assertFalse(viewModel.waitingToSync.value)
      }

  @Test
  fun aPendingMessageKeptOnTheDevice_showsTheNoteAtStart() =
      runTest(main.dispatcher) {
        // As after a restart: the outbox loads the pending message from the device.
        val snapshot = MutableStateFlow(ChatOutboxSnapshot(listOf(message(group, "g"))))
        val viewModel = ChatSyncViewModel(outboxOf(snapshot))
        backgroundScope.launch { viewModel.waitingToSync.collect {} }
        runCurrent()

        assertTrue(viewModel.waitingToSync.value)
      }
}
