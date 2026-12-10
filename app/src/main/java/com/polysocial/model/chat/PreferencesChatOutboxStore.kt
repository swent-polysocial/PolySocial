// Contributors: OpenAI Codex (on-device-only persistence for unsent chat text, #641).
package com.polysocial.model.chat

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The on-device draft data could not be decoded. Leave it intact for recovery or logout. */
internal class ChatOutboxReadException(cause: Exception) :
    IOException("The chat outbox could not be read", cause)

/** Private preferences excluded from device backup. Edits and session cleanup use one lock. */
@Singleton
internal class PreferencesChatOutboxStore
@Inject
constructor(@ApplicationContext context: Context) : ChatOutboxStore {
  private val preferences = context.getSharedPreferences("chat_outbox", Context.MODE_PRIVATE)
  private val lock = Mutex()
  private val current = MutableStateFlow(ChatOutboxSnapshot())
  private var loaded = false

  override val snapshot: StateFlow<ChatOutboxSnapshot> = current

  override suspend fun load() = withContext(Dispatchers.IO) { lock.withLock { loadLocked() } }

  override suspend fun update(change: (List<OutboxMessage>) -> List<OutboxMessage>) =
      withContext(Dispatchers.IO) {
        lock.withLock {
          loadLocked()
          val next = change(current.value.messages)
          if (next != current.value.messages || current.value.unavailable) {
            persist {
              if (next.isEmpty()) remove(ENTRIES)
              else putString(ENTRIES, JSONArray(next.map(::encode)).toString())
            }
            current.value = ChatOutboxSnapshot(next)
          }
        }
      }

  /** Erases every outbox record, including one written by a former account. */
  suspend fun clear() =
      withContext(Dispatchers.IO) {
        lock.withLock {
          persist { clear() }
          current.value = ChatOutboxSnapshot()
          loaded = true
        }
      }

  private fun loadLocked() {
    if (loaded) return
    try {
      val stored = JSONArray(preferences.getString(ENTRIES, "[]"))
      current.value = ChatOutboxSnapshot(List(stored.length()) { decode(stored.getJSONObject(it)) })
      loaded = true
    } catch (e: Exception) {
      current.value = ChatOutboxSnapshot(unavailable = true)
      throw ChatOutboxReadException(e)
    }
  }

  // KTX discards the commit result required before handing text to Firestore or finishing logout.
  @SuppressLint("UseKtx")
  private fun persist(edit: SharedPreferences.Editor.() -> Unit) {
    if (!preferences.edit().apply(edit).commit()) {
      current.value = current.value.copy(unavailable = true)
      throw IOException("The chat outbox could not be saved")
    }
  }

  private fun encode(message: OutboxMessage): JSONObject =
      JSONObject()
          .put("id", message.id)
          .put("senderId", message.senderId)
          .put("text", message.text)
          .put("queuedAt", message.queuedAt.toEpochMilli())
          .put("status", message.status.name)
          .apply {
            when (val chat = message.destination) {
              is ChatDestination.Group -> put("eventId", chat.eventId).put("groupId", chat.groupId)
              is ChatDestination.Direct -> put("pairId", chat.pairId)
            }
          }

  private fun decode(value: JSONObject): OutboxMessage =
      OutboxMessage(
          destination =
              if (value.has("pairId")) ChatDestination.Direct(value.getString("pairId"))
              else ChatDestination.Group(value.getString("eventId"), value.getString("groupId")),
          id = value.getString("id"),
          senderId = value.getString("senderId"),
          text = value.getString("text"),
          queuedAt = Instant.ofEpochMilli(value.getLong("queuedAt")),
          // Reconcile unfamiliar states by ID before deciding whether retry is safe.
          status =
              value.getString("status").let { name ->
                OutboxStatus.entries.find { it.name == name } ?: OutboxStatus.Pending
              },
      )

  private companion object {
    const val ENTRIES = "entries"
  }
}
