// Contributors: OpenAI Codex (stub per-message write metadata, #641).
// Contributors: Claude (Opus 5.5, Anthropic) (Firestore mocks of the group chat repository's
// tests, #237); Claude (Fable 5.2, Anthropic) (the latest message's query, #363).
// Contributors: Claude (Opus 5.5, Anthropic) (moved them here, so the one-to-one chat
// repository's tests share them, #428).
// Contributors: Claude (Opus 5.5, Anthropic) (the transactions' mock, shared by both chats' unsend
// tests, #439 review).
package com.polysocial.model.chat

import com.google.android.gms.tasks.Tasks
import com.google.firebase.Timestamp
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.DocumentSnapshot.ServerTimestampBehavior
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SnapshotMetadata
import com.google.firebase.firestore.Transaction
import com.google.firebase.firestore.TransactionOptions
import com.polysocial.model.event.toTimestamp
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher

/** A Firestore failure with [code], as a failed task or listener reports it. */
fun firestoreFailure(code: FirebaseFirestoreException.Code) =
    FirebaseFirestoreException("failed", code)

/** A stored message's fields: [senderId], [text] and [createdAt] (null while it's pending). */
fun storedMessage(
    senderId: String,
    text: String,
    createdAt: Any? = Timestamp(1_900_000_000L, 0),
): Map<String, Any?> = mapOf("senderId" to senderId, "text" to text, "createdAt" to createdAt)

/**
 * A message document that answers only a read with [ServerTimestampBehavior.ESTIMATE], so a test
 * fails if the repository reads it any other way.
 */
fun messageDocument(id: String, data: Map<String, Any?>): DocumentSnapshot =
    mockk<DocumentSnapshot>().also {
      every { it.id } returns id
      every { it.getData(ServerTimestampBehavior.ESTIMATE) } returns data
      every { it.metadata.hasPendingWrites() } returns false
    }

/** A query's snapshot of [documents], in that order, from the cache if [fromCache]. */
fun querySnapshot(vararg documents: DocumentSnapshot, fromCache: Boolean = false): QuerySnapshot =
    mockk<QuerySnapshot>().also {
      every { it.documents } returns documents.toList()
      every { it.metadata } returns
          mockk<SnapshotMetadata>().also { m -> every { m.isFromCache } returns fromCache }
    }

/**
 * Collects [flow] to its end, starting at once, so its listener is registered when this returns.
 */
fun <T> TestScope.collectAll(flow: Flow<T>): Deferred<List<T>> =
    async(UnconfinedTestDispatcher(testScheduler)) { flow.toList() }

/**
 * The snapshot listeners a chat repository registers on mocked queries: each stub accepts exactly
 * the query a test expects, so any other query fails it, and every listener returns the same
 * relaxed [registration].
 */
class MockedChatListeners {
  val registration = mockk<ListenerRegistration>(relaxed = true)

  /** Every listener registered, oldest first. */
  val all = mutableListOf<EventListener<QuerySnapshot>>()

  /** The listener registered last. */
  val last: EventListener<QuerySnapshot>
    get() = all.last()

  /** Records each listener added to [query], metadata changes included. */
  fun on(query: Query) {
    every { query.addSnapshotListener(MetadataChanges.INCLUDE, any()) } answers
        {
          all += secondArg<EventListener<QuerySnapshot>>()
          registration
        }
  }

  /** Expects the listener of a chat's messages on [messages], in the server's order. */
  fun onMessagesInServerOrder(messages: CollectionReference) {
    val ordered = mockk<Query>()
    every { messages.orderBy(MESSAGE_CREATED_AT) } returns ordered
    on(ordered)
  }

  /** Expects the listener of a chat's newest message only on [messages]. */
  fun onNewestMessage(messages: CollectionReference) {
    val newestFirst = mockk<Query>()
    val newestOnly = mockk<Query>()
    every { messages.orderBy(MESSAGE_CREATED_AT, Query.Direction.DESCENDING) } returns newestFirst
    every { newestFirst.limit(1) } returns newestOnly
    on(newestOnly)
  }
}

/**
 * The transactions a chat repository runs on a mocked [db], each attempt applied to [transaction]
 * once [stub] is called: every attempt's options and the committed sets and updates are recorded,
 * and a commit can fail, which writes nothing, as in Firestore. Reads stay each test's own: it
 * stubs [Transaction.get] on [transaction]. A function that throws, for example on a failed read,
 * fails its attempt's task with that exception without a commit, as Firestore's does.
 */
class MockedChatTransactions(
    private val db: FirebaseFirestore,
    private val transaction: Transaction,
) {
  /** How each attempt's commit fails, in order; an attempt beyond them commits. */
  val commitFailures = ArrayDeque<Exception>()

  /** Runs after a commit failed, before the next attempt: another device's write in between. */
  var afterFailedCommit: () -> Unit = {}

  /** Every attempt's options, in order. */
  val attempts = mutableListOf<TransactionOptions>()

  /** The committed writes, in order: a set's data, or an update's field and value as a map. */
  val writes = mutableListOf<Pair<DocumentReference, Any>>()

  fun stub() {
    every { transaction.set(any<DocumentReference>(), any()) } answers
        {
          writes += firstArg<DocumentReference>() to secondArg<Any>()
          transaction
        }
    every {
      transaction.update(any<DocumentReference>(), any<String>(), any(), *anyVararg())
    } answers
        {
          writes += firstArg<DocumentReference>() to mapOf(secondArg<String>() to thirdArg<Any?>())
          transaction
        }
    // Typed on Any? so that it answers a send's, an unsend's and a hide's attempts alike.
    every {
      db.runTransaction(any<TransactionOptions>(), any<Transaction.Function<Any?>>())
    } answers
        {
          attempts += firstArg<TransactionOptions>()
          val written = writes.size
          val result =
              try {
                secondArg<Transaction.Function<Any?>>().apply(transaction)
              } catch (e: Exception) {
                while (writes.size > written) writes.removeAt(writes.lastIndex)
                return@answers Tasks.forException(e)
              }
          val failure = commitFailures.removeFirstOrNull()
          if (failure == null) Tasks.forResult(result)
          else {
            // A failed commit writes nothing.
            while (writes.size > written) writes.removeAt(writes.lastIndex)
            afterFailedCommit()
            Tasks.forException(failure)
          }
        }
  }
}

/**
 * A delete-for-me marker [id] holding [data] (null without data), as a marker listener reads it.
 */
fun markerDocument(id: String, data: Map<String, Any?>?): DocumentSnapshot =
    mockk<DocumentSnapshot>().also {
      every { it.id } returns id
      every { it.data } returns data
    }

/**
 * The reads of the delete-for-me marker [marker] by hide transactions on [transaction], once [stub]
 * is called: each read answers the next `hiddenUpTo` of [stored], null for no marker (also once
 * [stored] is empty), and is recorded in [reads].
 */
class MockedMarkerReads(
    private val transaction: Transaction,
    private val marker: DocumentReference,
) {
  /** The marker's stored `hiddenUpTo` when each read happens, in order; null for none. */
  val stored = ArrayDeque<Instant?>()

  /** Every read of the marker, in order. */
  val reads = mutableListOf<DocumentReference>()

  fun stub() {
    every { transaction.get(marker) } answers
        {
          reads += marker
          val upTo = stored.removeFirstOrNull()
          mockk<DocumentSnapshot>().also {
            every { it.data } returns upTo?.let { at -> mapOf(HIDDEN_UP_TO to at.toTimestamp()) }
          }
        }
  }
}
