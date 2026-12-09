// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, #458).
package com.polysocial.ui.chat

import com.polysocial.model.chat.MarkChatReadResult
import com.polysocial.model.chat.Message
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/** [ChatReads] marks a shown chat read up to another student's latest message, once per time. */
class ChatReadsTest {
  private val written = mutableListOf<Instant>()
  private var result: MarkChatReadResult = MarkChatReadResult.Marked
  private val reads =
      ChatReads(ME) { upTo ->
        written += upTo
        result
      }

  private fun ready(vararg messages: Message) = ChatHistory.Ready(messages.toList(), emptyList())

  private fun message(id: String, senderId: String, at: Instant) = Message(id, senderId, "Hi", at)

  @Test
  fun aShownHistory_isReadUpToAnotherStudentsLatestMessage() {
    reads.shown(
        ready(message("m1", LEA, AT_10), message("m2", TOM, AT_11), message("m3", ME, AT_12))
    )

    // Not the student's own, later message: its time may still be the device's estimate.
    assertEquals(listOf(AT_11), written)
  }

  @Test
  fun aHistoryWithoutAnothersMessage_orNotReady_writesNothing() {
    reads.shown(ready())
    reads.shown(ready(message("m1", ME, AT_10)))
    reads.shown(ChatHistory.Loading)
    reads.shown(ChatHistory.Failed)
    reads.shown(ChatHistory.Left)

    assertEquals(emptyList<Instant>(), written)
  }

  @Test
  fun aTimeIsWrittenOnce_andOnlyALaterOneAgain() {
    reads.shown(ready(message("m1", LEA, AT_10)))
    // The same history again, the student's own message, or the names filling in.
    reads.shown(ready(message("m1", LEA, AT_10)))
    reads.shown(ready(message("m1", LEA, AT_10), message("m2", ME, AT_12)))
    reads.shown(ready(message("m2", LEA, AT_11)))

    assertEquals(listOf(AT_10, AT_11), written)
  }

  @Test
  fun aHistoryThatIsntReady_forgetsTheTimeWritten_soRejoiningWritesItAgain() {
    reads.shown(ready(message("m1", LEA, AT_10)))
    // Left the group, whose leave deleted the marker, then rejoined: the same history shows again.
    reads.shown(ChatHistory.Left)
    reads.shown(ready(message("m1", LEA, AT_10)))
    reads.shown(ChatHistory.Loading)
    reads.shown(ready(message("m1", LEA, AT_10)))

    assertEquals(listOf(AT_10, AT_10, AT_10), written)
  }

  @Test
  fun aFailedWrite_isTriedAgainWithTheNextHistory() {
    result = MarkChatReadResult.UnexpectedError
    reads.shown(ready(message("m1", LEA, AT_10)))
    result = MarkChatReadResult.Marked
    reads.shown(ready(message("m1", LEA, AT_10)))
    reads.shown(ready(message("m1", LEA, AT_10)))

    assertEquals(listOf(AT_10, AT_10), written)
  }

  private companion object {
    const val ME = "me"
    const val LEA = "lea"
    const val TOM = "tom"
    val AT_10: Instant = Instant.parse("2030-02-01T10:00:00Z")
    val AT_11: Instant = Instant.parse("2030-02-01T11:00:00Z")
    val AT_12: Instant = Instant.parse("2030-02-01T12:00:00Z")
  }
}
