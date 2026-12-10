// Contributors: OpenAI Codex (outbox dependency for chat tests that use the online composer, #641).
package com.polysocial.ui.chat

import com.polysocial.model.chat.ChatOutbox
import com.polysocial.model.chat.ChatOutboxSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf

internal fun emptyChatOutbox(): ChatOutbox = mockk {
  every { observe(any()) } returns flowOf(ChatOutboxSnapshot())
}
