// Contributors: Claude (Opus 5.5, Anthropic) (marking a chat read while it shows, #458).
package com.polysocial.ui.chat

import com.polysocial.model.chat.MarkChatReadResult
import com.polysocial.model.chat.readUpToShown
import java.time.Instant

/**
 * Marks a chat read while its screen shows it (#458, Architecture Diagram 3.13), for the group chat
 * and the one-to-one chat: each history the screen shows ([shown]) is read up to its latest message
 * from another student ([readUpToShown]), with [mark], the repository's write.
 *
 * A time is written once: only one later than the last one written goes to [mark], so a history
 * that changes without a new message from someone else (an own message sent, an unsend, the
 * members' names) writes nothing. A failed write (nobody signed in, a database being cleared) isn't
 * kept, so the next history tries again; it has nothing to show the student, who sees the chat
 * either way. A write the server later refuses (another device read further) changes nothing. A
 * history that isn't [ChatHistory.Ready] forgets the time written: leaving a group deletes its
 * marker, so the same history shown again after rejoining (this ViewModel still alive, or the leave
 * on another device) writes it again, at the cost of one write per showing.
 *
 * Call [shown] only while the screen is on: its ViewModel's state is collected only then.
 */
internal class ChatReads(
    private val myUid: String?,
    private val mark: (upTo: Instant) -> MarkChatReadResult,
) {
  private var marked: Instant? = null

  fun shown(history: ChatHistory) {
    val ready = history as? ChatHistory.Ready
    if (ready == null) {
      marked = null
      return
    }
    val upTo = readUpToShown(ready.messages, myUid) ?: return
    val last = marked
    if (last != null && upTo <= last) return
    if (mark(upTo) == MarkChatReadResult.Marked) marked = upTo
  }
}
