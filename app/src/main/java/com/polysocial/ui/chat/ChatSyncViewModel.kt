// Contributors: Claude (Opus 5.5, Anthropic) (the "Changes waiting to sync" note, from #640's Figma
// section 31, #643).
package com.polysocial.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.chat.ChatOutbox
import com.polysocial.model.chat.OutboxStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Holds the "Changes waiting to sync" note of the Chats tab and both chat screens (#643, decided
 * in #546): [waitingToSync] is true while at least one of the signed-in student's messages, in any
 * chat, is still pending in the device outbox ([ChatOutbox], #641).
 *
 * A message leaves Pending only once the outbox has read it back from the server (sent) or found it
 * refused (Not sent, which its chat shows instead of the note), so the note shows online too, until
 * the server confirms. The outbox is kept on the device, so the note survives a restart.
 */
@HiltViewModel
class ChatSyncViewModel @Inject constructor(chatOutbox: ChatOutbox) : ViewModel() {
  val waitingToSync: StateFlow<Boolean> =
      chatOutbox
          .observe()
          .map { snapshot -> snapshot.messages.any { it.status == OutboxStatus.Pending } }
          .distinctUntilChanged()
          .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

  private companion object {
    const val STOP_TIMEOUT_MILLIS = 5_000L
  }
}
