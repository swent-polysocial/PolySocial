// Contributors: OpenAI Codex (resolve the current Firestore instance per operation, #109).
// Contributors: Claude (Hilt binding for the profile repository; Firestore version, #34; shared
// Firestore instance, #45).
// Contributors: OpenAI Codex (provided the profile sync receipt store, #644).
package com.polysocial.model.user

import com.google.firebase.firestore.FirebaseFirestore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Tells Hilt to inject [FirestoreUserProfileRepository] wherever a [UserProfileRepository] is
 * needed.
 */
@Module
@InstallIn(SingletonComponent::class)
object UserProfileModule {
  @Provides
  @Singleton
  internal fun userProfileRepository(
      db: Provider<FirebaseFirestore>,
      receipts: ProfileDetailsReceiptStore,
  ): UserProfileRepository = FirestoreUserProfileRepository(receipts, db::get)
}
