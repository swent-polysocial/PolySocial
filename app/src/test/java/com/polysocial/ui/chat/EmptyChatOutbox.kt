// Contributors: OpenAI Codex (outbox dependency for chat tests that use the online composer, #641).
// Contributors: Claude (Opus 5.5, Anthropic) (its send falls back to the online send, #642).
// Contributors: Claude (Opus 5.5, Anthropic) (the sync note's outbox, #643 review).
package com.polysocial.ui.chat

import com.polysocial.model.chat.ChatOutbox
import com.polysocial.model.chat.ChatOutboxSnapshot
import com.polysocial.model.chat.QueueMessageResult
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * An outbox with nothing in it that can't queue: every send goes through the chat's online send, as
 * when the device store can't be read ([QueueMessageResult.StoreUnavailable]).
 */
internal fun emptyChatOutbox(): ChatOutbox = mockk {
  every { observe(any()) } returns flowOf(ChatOutboxSnapshot())
  coEvery { send(any(), any(), any()) } returns QueueMessageResult.StoreUnavailable
}

/** The outbox of every chat, as the sync note reads it (no destination, #643): [snapshot]. */
internal fun syncOutboxOf(snapshot: Flow<ChatOutboxSnapshot>): ChatOutbox = mockk {
  every { observe(null) } returns snapshot
}
