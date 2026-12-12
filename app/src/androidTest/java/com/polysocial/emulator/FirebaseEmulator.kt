// Contributors: OpenAI Codex (GPT-6.2 Sol, high; emulator admin field update for #386).
// Contributors: Claude (Firestore emulator test setup, #117; timeouts and the port in the error
// after an adversarial test review; geopoints and nulls in admin writes after review; admin
// existence check, #126); Claude Opus 5.5 (subcollection paths, #121; the emulator's error in a
// failed request and the wipe's retry, #309).
// Contributors: Claude (Opus 5.5, Anthropic) let a test sign in on its own Firebase app, #198;
// Mohamed Khellaf (reviewed and revised).
// Contributors: Claude (Opus 5.5, Anthropic) (the wipe also retries a cancelled answer, #363).
// Contributors: Claude (Opus 5.5, Anthropic) (Cloud Storage for the album's tests, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.emulator

import android.net.Uri
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.GeoPoint
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.memoryCacheSettings
import com.google.firebase.storage.FirebaseStorage
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.rules.ExternalResource

/**
 * Connects Firestore and Auth to the Firebase Local Emulator Suite and clears both before each
 * test, so every test starts from an empty database with no signed-in user. [withStorage] also
 * clears Cloud Storage's emulator (#424), which only those tests need running, so the others still
 * run with `--only firestore,auth`.
 *
 * It uses its own [FirebaseApp] for the `demo-polysocial` project, never the app's default one: a
 * `demo-` project exists only on the emulator, so a test can't reach the real backend even if the
 * emulators aren't running (it fails instead). The emulator loads
 * firebase/firestore/firestore.rules (see firebase.json), so every read and write also goes through
 * the Security Rules.
 *
 * The Firestore instance is shared by all the tests of a run. Its in-memory cache drops documents
 * nobody listens to, but a snapshot listener left open would keep receiving the next test's data,
 * so a test removes every listener it adds.
 */
class FirebaseEmulator(private val withStorage: Boolean = false) : ExternalResource() {

  val firestore: FirebaseFirestore
    get() = Connection.firestore

  val auth: FirebaseAuth
    get() = Connection.auth

  /** Cloud Storage on its emulator, through the Storage rules. Needs `withStorage = true`. */
  val storage: FirebaseStorage
    get() {
      requireStorage()
      return Connection.storage
    }

  private fun requireStorage() =
      check(withStorage) { "Create this rule with FirebaseEmulator(withStorage = true)." }

  override fun before() = runBlocking {
    allowLocalNetwork()
    auth.signOut()
    wipe("$FIRESTORE_URL/emulator/v1/projects/$PROJECT_ID/databases/(default)/documents")
    wipe("$AUTH_URL/emulator/v1/projects/$PROJECT_ID/accounts")
    if (withStorage) wipeStorage()
  }

  override fun after() {
    auth.signOut()
  }

  /**
   * Creates an account for [email], marks its email as verified (as clicking the link in the
   * verification email would) and signs it in. The ID token is refreshed, so the Security Rules see
   * `email_verified == true`. A test with its own [FirebaseApp] (connected to the same emulators)
   * passes that app's [auth].
   */
  suspend fun signInVerifiedUser(
      email: String,
      password: String = TEST_PASSWORD,
      auth: FirebaseAuth = this.auth,
  ): FirebaseUser {
    val uid = auth.createUserWithEmailAndPassword(email, password).await().user!!.uid
    request(
        "POST",
        "$AUTH_URL/identitytoolkit.googleapis.com/v1/projects/$PROJECT_ID/accounts:update",
        body = JSONObject().put("localId", uid).put("emailVerified", true).toString(),
    )
    val user = auth.currentUser!!
    user.reload().await()
    user.getIdToken(true).await()
    return user
  }

  /**
   * Creates the document [id] in [collection] (a top-level collection or a subcollection path such
   * as `events/{id}/attendees`) with [data] as an administrator would, bypassing the Security Rules
   * (for example to set `isAssociationVerified`, which only an admin may set). Values keep their
   * type: a [String], [Boolean], [Int] or [Long], [Double], [Timestamp] or [Instant], a [GeoPoint],
   * `null`, or a [List] of these, so an event's map from `Event.toFirestoreMap()` (with its
   * `location` and an optional `endTime`) can be stored as is.
   */
  suspend fun createAsAdmin(collection: String, id: String, data: Map<String, Any?>) {
    val fields = JSONObject()
    data.forEach { (key, value) -> fields.put(key, firestoreValue(value)) }
    request(
        "POST",
        "$FIRESTORE_URL/v1/projects/$PROJECT_ID/databases/(default)/documents/" +
            "${collectionPath(collection)}?documentId=${Uri.encode(id)}",
        body = JSONObject().put("fields", fields).toString(),
    )
  }

  /** Updates one field on an existing document using the emulator's administrator identity. */
  suspend fun updateFieldAsAdmin(collection: String, id: String, field: String, value: Any?) {
    val document = "projects/$PROJECT_ID/databases/(default)/documents/$collection/$id"
    val update =
        JSONObject()
            .put("name", document)
            .put("fields", JSONObject().put(field, firestoreValue(value)))
    val write =
        JSONObject()
            .put("update", update)
            .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put(field)))
            .put("currentDocument", JSONObject().put("exists", true))
    request(
        "POST",
        "$FIRESTORE_URL/v1/projects/$PROJECT_ID/databases/(default)/documents:commit",
        body = JSONObject().put("writes", JSONArray().put(write)).toString(),
    )
  }

  /**
   * Deletes the document [id] in [collection] as an administrator would, bypassing the Security
   * Rules (for example a friendship, so two students are no longer friends). A missing document
   * isn't an error.
   */
  suspend fun deleteAsAdmin(collection: String, id: String) {
    request(
        "DELETE",
        "$FIRESTORE_URL/v1/projects/$PROJECT_ID/databases/(default)/documents/" +
            "${collectionPath(collection)}/${Uri.encode(id)}",
    )
  }

  /**
   * Whether the document [id] exists in [collection], read as an administrator would, bypassing the
   * Security Rules (for example to check that a denied write stored nothing).
   */
  suspend fun existsAsAdmin(collection: String, id: String): Boolean =
      request(
          "GET",
          "$FIRESTORE_URL/v1/projects/$PROJECT_ID/databases/(default)/documents/" +
              "${collectionPath(collection)}/${Uri.encode(id)}",
          missingAllowed = true,
      ) != HTTP_NOT_FOUND

  /**
   * Stores [bytes] as a JPEG at [path] in Cloud Storage as an administrator would, bypassing the
   * Storage rules (for example another student's photo). Needs `withStorage = true`.
   */
  suspend fun uploadAsAdmin(path: String, bytes: ByteArray) {
    requireStorage()
    request(
        "POST",
        "$STORAGE_URL/v0/b/$BUCKET/o?name=${Uri.encode(path)}",
        bytes = bytes,
        contentType = "image/jpeg",
    )
  }

  /**
   * Whether a file exists at [path] in Cloud Storage, read as an administrator would, bypassing the
   * Storage rules (for example to check that a refused upload stored nothing).
   */
  suspend fun existsInStorageAsAdmin(path: String): Boolean {
    requireStorage()
    return request(
        "GET",
        "$STORAGE_URL/v0/b/$BUCKET/o/${Uri.encode(path)}",
        missingAllowed = true,
    ) != HTTP_NOT_FOUND
  }

  /** Deletes every file of the Storage emulator's bucket, listed as an administrator. */
  private suspend fun wipeStorage() {
    val listing = JSONObject(requestText("GET", "$STORAGE_URL/v0/b/$BUCKET/o"))
    val items = listing.optJSONArray("items") ?: JSONArray()
    for (i in 0 until items.length()) {
      val name = items.getJSONObject(i).getString("name")
      request("DELETE", "$STORAGE_URL/v0/b/$BUCKET/o/${Uri.encode(name)}", missingAllowed = true)
    }
  }

  /**
   * [collection] for a REST URL, each segment encoded, so a subcollection such as
   * `events/{id}/attendees` keeps its slashes.
   */
  private fun collectionPath(collection: String): String =
      collection.split('/').joinToString("/") { Uri.encode(it) }

  /** [value] in the Firestore REST API's typed form, for example `{"booleanValue": true}`. */
  private fun firestoreValue(value: Any?): JSONObject =
      when (value) {
        null -> JSONObject().put("nullValue", JSONObject.NULL)
        is String -> JSONObject().put("stringValue", value)
        is Boolean -> JSONObject().put("booleanValue", value)
        // The REST API takes 64-bit integers as strings.
        is Int,
        is Long -> JSONObject().put("integerValue", value.toString())
        is Double -> JSONObject().put("doubleValue", value)
        is Timestamp -> firestoreValue(value.toInstant())
        // Instant.toString() is the RFC 3339 form the REST API expects.
        is Instant -> JSONObject().put("timestampValue", value.toString())
        is GeoPoint ->
            JSONObject()
                .put(
                    "geoPointValue",
                    JSONObject().put("latitude", value.latitude).put("longitude", value.longitude),
                )
        is List<*> -> {
          val values = JSONArray()
          value.forEach { values.put(firestoreValue(it)) }
          JSONObject().put("arrayValue", JSONObject().put("values", values))
        }
        else -> throw IllegalArgumentException("Unsupported field type: ${value::class.simpleName}")
      }

  /**
   * Android 17 (API 37) blocks apps from local network addresses such as 10.0.2.2 until they're
   * granted ACCESS_LOCAL_NETWORK, which the debug manifest declares. Older versions don't have it.
   */
  private fun allowLocalNetwork() {
    if (Build.VERSION.SDK_INT < API_WITH_LOCAL_NETWORK_PERMISSION) return
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    instrumentation.uiAutomation.grantRuntimePermission(
        instrumentation.targetContext.packageName,
        "android.permission.ACCESS_LOCAL_NETWORK",
    )
  }

  /**
   * Deletes everything at [url]. The Firestore emulator sometimes fails a wipe when it can't notify
   * a listener whose stream has already closed: with HTTP 500, or with 499 (`CANCELLED`, "call
   * already cancelled") after a test that kept its listeners open while the device went offline.
   * The next try succeeds (see CONTEXT.md, Traps, #309, #363). So a server error or a 499 is
   * retried a few times; any other failure fails at once.
   */
  private suspend fun wipe(url: String) {
    repeat(WIPE_ATTEMPTS - 1) {
      try {
        request("DELETE", url)
        return
      } catch (e: RequestFailed) {
        if (e.code < HTTP_SERVER_ERROR && e.code != HTTP_CANCELLED) throw e
        delay(WIPE_RETRY_DELAY_MS)
      }
    }
    request("DELETE", url)
  }

  /**
   * Sends one request to an emulator's REST API. `Bearer owner` is the emulators' admin token: it
   * bypasses the Security Rules and works only on the emulators. Returns the HTTP status; with
   * [missingAllowed], a 404 is returned instead of failing.
   */
  private suspend fun request(
      method: String,
      url: String,
      body: String? = null,
      missingAllowed: Boolean = false,
      bytes: ByteArray? = body?.toByteArray(),
      contentType: String = "application/json",
  ): Int = exchange(method, url, bytes, contentType, missingAllowed) { code, _ -> code }

  /** Sends one request like [request] and returns the body of its successful answer. */
  private suspend fun requestText(method: String, url: String): String =
      exchange(method, url, null, "application/json", missingAllowed = false) { _, connection ->
        connection.inputStream.bufferedReader().use { it.readText() }
      }

  private suspend fun <T> exchange(
      method: String,
      url: String,
      bytes: ByteArray?,
      contentType: String,
      missingAllowed: Boolean,
      answer: (Int, HttpURLConnection) -> T,
  ): T =
      withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
          connection.requestMethod = method
          // A host that drops packets would otherwise block the test forever.
          connection.connectTimeout = TIMEOUT_MS
          connection.readTimeout = TIMEOUT_MS
          connection.setRequestProperty("Authorization", "Bearer owner")
          if (bytes != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", contentType)
            connection.outputStream.use { it.write(bytes) }
          }
          val code =
              try {
                connection.responseCode
              } catch (e: IOException) {
                throw IllegalStateException(
                    "Can't reach the Firebase emulator at $HOST:${connection.url.port}. Run " +
                        "these tests with the firebase emulators:exec command in " +
                        "docs/Operations.md.",
                    e,
                )
              }
          if (code !in 200..299 && !(missingAllowed && code == HTTP_NOT_FOUND)) {
            throw RequestFailed(
                code,
                "$method $url failed with HTTP $code: ${connection.errorBody()}",
            )
          }
          answer(code, connection)
        } finally {
          connection.disconnect()
        }
      }

  /** An emulator request answered with the HTTP error [code]. */
  private class RequestFailed(val code: Int, message: String) : IllegalStateException(message)

  /** The start of a failed request's body, where the emulator says why it failed. */
  private fun HttpURLConnection.errorBody(): String =
      try {
        errorStream?.bufferedReader()?.use { it.readText() }?.take(MAX_ERROR_BODY_CHARS)
            ?: "no body"
      } catch (e: IOException) {
        "body unreadable ($e)"
      }

  /** One connection per test process: Firebase lets an app connect to the emulators only once. */
  private object Connection {
    private val app: FirebaseApp =
        FirebaseApp.initializeApp(
            InstrumentationRegistry.getInstrumentation().targetContext,
            FirebaseOptions.Builder()
                .setProjectId(PROJECT_ID)
                .setApplicationId("1:000000000000:android:0000000000000000")
                .setApiKey("demo-api-key")
                .setStorageBucket(BUCKET)
                .build(),
            "emulator",
        )

    val firestore: FirebaseFirestore =
        FirebaseFirestore.getInstance(app).apply {
          useEmulator(HOST, FIRESTORE_PORT)
          // No disk cache, so nothing from a previous test or run is read back.
          firestoreSettings = firestoreSettings { setLocalCacheSettings(memoryCacheSettings {}) }
        }

    val auth: FirebaseAuth = FirebaseAuth.getInstance(app).apply { useEmulator(HOST, AUTH_PORT) }

    /** Built on first use, so tests that don't need Storage never touch it. */
    val storage: FirebaseStorage by lazy {
      FirebaseStorage.getInstance(app).apply {
        useEmulator(HOST, STORAGE_PORT)
        // A refused or failed request fails within seconds rather than after the default retries.
        maxUploadRetryTimeMillis = STORAGE_RETRY_MS
        maxDownloadRetryTimeMillis = STORAGE_RETRY_MS
        maxOperationRetryTimeMillis = STORAGE_RETRY_MS
      }
    }
  }

  companion object {
    /** The emulators' project, the same one as the rules tests (see docs/Operations.md). */
    const val PROJECT_ID = "demo-polysocial"

    /** The host machine, as seen from an Android emulator. */
    const val HOST = "10.0.2.2"
    const val FIRESTORE_PORT = 8080
    const val AUTH_PORT = 9099
    const val STORAGE_PORT = 9199

    /** The Storage emulator's bucket for [PROJECT_ID]. */
    const val BUCKET = "$PROJECT_ID.appspot.com"
    private const val STORAGE_URL = "http://$HOST:$STORAGE_PORT"
    private const val STORAGE_RETRY_MS = 5_000L
    private const val FIRESTORE_URL = "http://$HOST:$FIRESTORE_PORT"
    private const val AUTH_URL = "http://$HOST:$AUTH_PORT"
    const val TEST_PASSWORD = "fictional-password-1"
    private const val API_WITH_LOCAL_NETWORK_PERMISSION = 37
    private const val TIMEOUT_MS = 10_000
    private const val HTTP_NOT_FOUND = 404
    private const val MAX_ERROR_BODY_CHARS = 1_000
    private const val HTTP_SERVER_ERROR = 500

    /** What the emulator answers when it fails a request with gRPC's `CANCELLED` status. */
    private const val HTTP_CANCELLED = 499
    private const val WIPE_ATTEMPTS = 3
    private const val WIPE_RETRY_DELAY_MS = 1_000L
  }
}
