// Contributors: Claude
package com.polysocial.model.user

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.network.NetworkMonitor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Tells Hilt to inject [FirebaseProfilePhotoRepository] wherever a [ProfilePhotoRepository] is
 * needed, and [AndroidProfilePhotoPreparer] for a [ProfilePhotoPreparer] (#453).
 */
@Module
@InstallIn(SingletonComponent::class)
object ProfilePhotoModule {
  @Provides
  @Singleton
  fun profilePhotoRepository(
      db: Provider<FirebaseFirestore>,
      storage: Provider<FirebaseStorage>,
      auth: AuthRepository,
      network: NetworkMonitor,
      cache: ProfilePhotoCache,
  ): ProfilePhotoRepository =
      FirebaseProfilePhotoRepository({ db.get() }, { storage.get() }, auth, network, cache)

  @Provides
  fun profilePhotoPreparer(preparer: AndroidProfilePhotoPreparer): ProfilePhotoPreparer = preparer
}
