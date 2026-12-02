// Contributors: Claude (Opus 5.5, Anthropic) (drafted the Hilt binding for the album's photos,
// #424); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.network.NetworkMonitor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Provider
import javax.inject.Singleton

/** Tells Hilt to inject [FirestorePhotoRepository] wherever a [PhotoRepository] is needed. */
@Module
@InstallIn(SingletonComponent::class)
object PhotoModule {
  @Provides
  @Singleton
  fun photoRepository(
      db: Provider<FirebaseFirestore>,
      storage: Provider<FirebaseStorage>,
      auth: AuthRepository,
      network: NetworkMonitor,
      clock: Clock,
  ): PhotoRepository =
      FirestorePhotoRepository({ db.get() }, { storage.get() }, auth, network, clock)
}
