// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, from Mohamed Khellaf's review of
// #519, #431).
// Contributors: OpenAI Codex (outbox result mapping tests, #641).
// Contributors: Claude (Opus 5.5, Anthropic) (the outbox messages a chat shows, #642).
package com.polysocial.ui.chat

import com.polysocial.model.chat.ChatDestination
import com.polysocial.model.chat.ChatOutboxSnapshot
import com.polysocial.model.chat.MAX_MESSAGE_LENGTH
import com.polysocial.model.chat.Message
import com.polysocial.model.chat.MessageTextError
import com.polysocial.model.chat.OutboxMessage
import com.polysocial.model.chat.OutboxStatus
import com.polysocial.model.chat.QueueMessageResult
import com.polysocial.model.chat.SendMessageResult
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [ChatDrafts], shared by the group chat (#238) and the one-to-one chat (#431): a failed draft is
 * retried under its own message ID while it is the same message, and gets a new one once edited.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatDraftsTest {

  @Test
  fun queuedSendsUseTheMatchingComposerResultOrTheOnlineTransaction() {
    assertEquals(SendMessageResult.Queued, QueueMessageResult.Queued.asDraftResult())
    assertEquals(SendMessageResult.Sent, QueueMessageResult.Sent.asDraftResult())
    assertEquals(SendMessageResult.NetworkError, QueueMessageResult.NetworkError.asDraftResult())
    assertEquals(
        SendMessageResult.UnexpectedError,
        QueueMessageResult.UnexpectedError.asDraftResult(),
    )
    assertEquals(
        SendMessageResult.Invalid(MessageTextError.BLANK),
        QueueMessageResult.Invalid(MessageTextError.BLANK).asDraftResult(),
    )
    assertNull(QueueMessageResult.DirectChatMissing.asDraftResult())
    assertNull(QueueMessageResult.StoreUnavailable.asDraftResult())
  }

  /** The IDs [ChatDrafts.send] delivered, in order. */
  private val sentIds = mutableListOf<String>()

  private fun TestScope.drafts() = ChatDrafts(this)

  /** Sends the draft, answering [result]. */
  private fun ChatDrafts.sendAnswering(result: SendMessageResult) = send { _, id ->
    sentIds += id
    result
  }

  @Test
  fun aFailedDraftEditedToAnotherMessage_getsANewId() =
      runTest(UnconfinedTestDispatcher()) {
        val drafts = drafts()
        drafts.edit("Meet at six")
        drafts.sendAnswering(SendMessageResult.UnexpectedError)
        val failed = drafts.draft.value
        assertEquals(ChatDraft.Stage.FAILED, failed.stage)
        assertNotNull(failed.id)

        drafts.edit("Meet at seven")
        assertNull(drafts.draft.value.id)
        drafts.sendAnswering(SendMessageResult.Sent)

        assertEquals(2, sentIds.size)
        assertNotEquals(sentIds[0], sentIds[1])
      }

  @Test
  fun aFailedDraftEditedBackToTheSameTrimmedText_keepsItsId() =
      runTest(UnconfinedTestDispatcher()) {
        val drafts = drafts()
        drafts.edit("Meet at six")
        drafts.sendAnswering(SendMessageResult.NetworkError)
        val id = drafts.draft.value.id

        drafts.edit("  Meet at six ")
        assertEquals(id, drafts.draft.value.id)
        drafts.sendAnswering(SendMessageResult.Sent)

        assertEquals(listOf(id, id), sentIds)
        assertEquals(ChatDraft(), drafts.draft.value)
      }

  @Test
  fun aSentDraft_isCleared_andTheNextMessageGetsANewId() =
      runTest(UnconfinedTestDispatcher()) {
        val drafts = drafts()
        drafts.edit("Hi")
        drafts.sendAnswering(SendMessageResult.Sent)
        assertEquals(ChatDraft(), drafts.draft.value)

        drafts.edit("Hi")
        drafts.sendAnswering(SendMessageResult.Sent)

        assertNotEquals(sentIds[0], sentIds[1])
      }

  @Test
  fun aDraftThatCantBeSent_isntDelivered() =
      runTest(UnconfinedTestDispatcher()) {
        val drafts = drafts()
        drafts.edit("   ")
        drafts.sendAnswering(SendMessageResult.Sent)

        assertEquals(emptyList<String>(), sentIds)
      }

  @Test
  fun whileSending_editsAndASecondSendAreIgnored() =
      runTest(UnconfinedTestDispatcher()) {
        val drafts = drafts()
        val answer = CompletableDeferred<SendMessageResult>()
        drafts.edit("Hi")
        drafts.send { _, id ->
          sentIds += id
          answer.await()
        }
        assertEquals(ChatDraft.Stage.SENDING, drafts.draft.value.stage)

        drafts.edit("Something else")
        drafts.sendAnswering(SendMessageResult.Sent)
        assertEquals("Hi", drafts.draft.value.text)
        assertEquals(1, sentIds.size)

        answer.complete(SendMessageResult.Sent)
        assertEquals(ChatDraft(), drafts.draft.value)
      }

  @Test
  fun anOverlongText_isCutWithoutSplittingAnEmoji() =
      runTest(UnconfinedTestDispatcher()) {
        val drafts = drafts()
        val emoji = "😀"

        drafts.edit("a".repeat(MAX_MESSAGE_LENGTH - 1) + emoji)

        assertEquals("a".repeat(MAX_MESSAGE_LENGTH - 1), drafts.draft.value.text)
      }

  @Test
  fun clear_dropsTheDraft() =
      runTest(UnconfinedTestDispatcher()) {
        val drafts = drafts()
        drafts.edit("Hi")

        drafts.clear()

        assertEquals(ChatDraft(), drafts.draft.value)
      }

  // ---- The outbox messages a chat shows (#642) ----

  private val destination = ChatDestination.Direct("a~b")
  private val start = Instant.parse("2030-01-01T12:00:00Z")

  private fun queued(id: String, seconds: Long, status: OutboxStatus = OutboxStatus.Pending) =
      OutboxMessage(destination, id, "a", "text $id", start.plusSeconds(seconds), status)

  @Test
  fun aChatShowsTheOutboxMessagesItsHistoryDoesntHave_oldestFirst() {
    val listed = queued("listed", 0)
    val later = queued("later", 30, OutboxStatus.NotSent)
    val earlier = queued("earlier", 10)
    val history =
        ChatHistory.Ready(listOf(Message(listed.id, "a", listed.text, start)), emptyList())

    val shown = ChatOutboxSnapshot(listOf(listed, later, earlier)).notInHistory(history)

    assertEquals(listOf(earlier, later), shown)
  }

  @Test
  fun aChatThatDoesntShowItsMessages_showsNoOutboxMessage() {
    val snapshot = ChatOutboxSnapshot(listOf(queued("q", 0, OutboxStatus.NotSent)))

    for (history in listOf(ChatHistory.Loading, ChatHistory.Failed, ChatHistory.Left)) {
      assertEquals(emptyList<OutboxMessage>(), snapshot.notInHistory(history))
    }
  }
}
