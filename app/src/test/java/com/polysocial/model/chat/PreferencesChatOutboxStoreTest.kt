// Contributors: OpenAI Codex (restart and cache-clearing tests for unsent chat text, #641).
package com.polysocial.model.chat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PreferencesChatOutboxStoreTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()

  @Test
  fun pendingAndRefusedDraftsSurviveReopeningAndSessionCleanupErasesBoth() = runTest {
    val original = PreferencesChatOutboxStore(context)
    original.clear()
    val pending =
        OutboxMessage(
            ChatDestination.Group("event", "group"),
            "draft",
            "u1",
            "On my way",
            Instant.EPOCH,
        )
    val refused =
        OutboxMessage(
            ChatDestination.Direct("u1~u2"),
            "other",
            "u1",
            "Hello",
            Instant.EPOCH,
            OutboxStatus.NotSent,
        )
    original.update { listOf(pending, refused) }

    val reopened = PreferencesChatOutboxStore(context)
    reopened.load()
    assertEquals(listOf(pending, refused), reopened.snapshot.value.messages)
    reopened.clear()
    val afterLogout = PreferencesChatOutboxStore(context)
    afterLogout.load()
    assertTrue(afterLogout.snapshot.value.messages.isEmpty())
  }
}
