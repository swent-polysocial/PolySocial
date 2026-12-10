// Contributors: OpenAI Codex (queued Firestore writes and server reconciliation, #641).
package com.polysocial.model.chat

import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.polysocial.model.firebase.FirestoreSession
import com.polysocial.model.firebase.isOffline
import javax.inject.Inject
import kotlinx.coroutines.tasks.await

/** Uses the current session's Firestore instance so queued writes never reopen a cleared cache. */
internal class FirestoreChatOutboxBackend(private val firestore: () -> FirebaseFirestore) :
    ChatOutboxBackend {
  @Inject constructor(session: FirestoreSession) : this({ session.database })

  override suspend fun directChat(pairId: String, online: Boolean): OutboxChatAvailability {
    val chat = firestore().directChatDocument(pairId)
    try {
      if (chat.get(Source.CACHE).await().exists()) return OutboxChatAvailability.Existing
    } catch (e: FirebaseFirestoreException) {
      if (!e.isOffline()) throw e
    }
    if (!online) return OutboxChatAvailability.Offline
    return try {
      if (chat.get(Source.SERVER).await().exists()) OutboxChatAvailability.Existing
      else OutboxChatAvailability.Missing
    } catch (e: FirebaseFirestoreException) {
      if (e.isOffline()) OutboxChatAvailability.Offline else throw e
    }
  }

  override fun queue(message: OutboxMessage, completed: () -> Unit) {
    reference(message)
        .set(newMessageFirestoreMap(message.senderId, message.text))
        .addOnCompleteListener { completed() }
  }

  override suspend fun waitForPendingWrites() {
    firestore().waitForPendingWrites().await()
  }

  override suspend fun read(message: OutboxMessage): OutboxServerMessage =
      try {
        val stored = reference(message).get(Source.SERVER).await()
        when {
          !stored.exists() -> OutboxServerMessage.Missing
          stored.data?.get("senderId") == message.senderId -> OutboxServerMessage.Own
          else -> OutboxServerMessage.Refused
        }
      } catch (e: FirebaseFirestoreException) {
        if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) OutboxServerMessage.Refused
        else throw e
      }

  private fun reference(message: OutboxMessage): DocumentReference {
    val db = firestore()
    val collection =
        when (val chat = message.destination) {
          is ChatDestination.Group -> db.groupChatMessages(chat.eventId, chat.groupId)
          is ChatDestination.Direct ->
              db.directChatDocument(chat.pairId).collection(MESSAGES_COLLECTION)
        }
    return collection.document(message.id)
  }
}
