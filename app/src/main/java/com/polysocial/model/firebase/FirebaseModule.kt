// Contributors: OpenAI Codex (replace terminated Firestore instances and document provider
// injection, #156).
// Contributors: Claude (drafted the shared Firestore provider, #45).
// Contributors: Claude (Opus 5.5, Anthropic) (the Cloud Storage provider and its retry limit,
// #424); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.firebase

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Provides the current session's [FirebaseFirestore]. Inject `Provider<FirebaseFirestore>` into
 * repository bindings and resolve it per operation so cleanup can replace the database. Direct
 * injection retains an obsolete instance after cleanup and can fail at injection time while cleanup
 * blocks access.
 */
@Module
@InstallIn(SingletonComponent::class)
object FirebaseModule {
  @Provides fun firestore(session: FirestoreSession): FirebaseFirestore = session.database

  @Provides fun sessionCache(session: FirestoreSession): SessionCache = session

  /**
   * The app's [FirebaseStorage], for the album's photos (#424) and the profile photos (#453).
   * Storage retries an upload or a download for 10 minutes by default, and each chunk of an upload
   * for 1 minute; [STORAGE_RETRY_MILLIS] bounds all four, so a lost connection shows Try again
   * about half a minute after it is lost. It bounds the retries of each file, not the whole photo's
   * upload: a slow upload that keeps progressing is never cut. Inject `Provider<FirebaseStorage>`,
   * so nothing builds it before it is used.
   */
  @Provides
  fun storage(): FirebaseStorage =
      FirebaseStorage.getInstance().apply {
        maxUploadRetryTimeMillis = STORAGE_RETRY_MILLIS
        maxDownloadRetryTimeMillis = STORAGE_RETRY_MILLIS
        maxOperationRetryTimeMillis = STORAGE_RETRY_MILLIS
        maxChunkUploadRetry = STORAGE_RETRY_MILLIS
      }

  /** How long Cloud Storage retries one upload, chunk, download or other operation: 30 s. */
  const val STORAGE_RETRY_MILLIS = 30_000L
}
