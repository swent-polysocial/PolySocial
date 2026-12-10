// Contributors: OpenAI Codex (restart and cache-clearing tests for unsent chat text, #641).
package com.polysocial.model.chat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PreferencesChatOutboxStoreTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()

  @Test
  fun anUnreadableValueStaysOnDiskUntilSessionCleanup() = runTest {
    val preferences = context.getSharedPreferences("chat_outbox", Context.MODE_PRIVATE)
    val corrupted = "invalid JSON"
    assertTrue(preferences.edit().putString("entries", corrupted).commit())

    val store = PreferencesChatOutboxStore(context)
    try {
      store.load()
      fail("Unreadable draft data should be reported")
    } catch (_: ChatOutboxReadException) {
      assertTrue(store.snapshot.value.unavailable)
      assertEquals(corrupted, preferences.getString("entries", null))
    }

    store.clear()
    PreferencesChatOutboxStore(context).apply {
      load()
      assertEquals(ChatOutboxSnapshot(), snapshot.value)
    }
  }

  @Test
  fun anUnfamiliarStatusPreservesTextForServerReconciliation() = runTest {
    val preferences = context.getSharedPreferences("chat_outbox", Context.MODE_PRIVATE)
    val data =
        """[{"eventId":"event","groupId":"group","id":"draft","senderId":"u1",
            "text":"Keep this text","queuedAt":0,"status":"FutureStatus"}]"""
    assertTrue(preferences.edit().putString("entries", data).commit())

    val store = PreferencesChatOutboxStore(context)
    store.load()
    val message = store.snapshot.value.messages.single()
    assertEquals("draft", message.id)
    assertEquals("Keep this text", message.text)
    assertEquals(OutboxStatus.Pending, message.status)
    store.clear()
  }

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
