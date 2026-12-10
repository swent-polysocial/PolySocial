// Contributors: Claude Opus 5.5 (drafted the Hilt binding for registrations, #121).
// Contributors: Claude (Opus 5.5, Anthropic) (the clock for the cancel rate limit, #414); Ayoub
// Fechtane (directed, reviewed and owns it).
package com.polysocial.model.registration

import com.google.firebase.firestore.FirebaseFirestore
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.network.NetworkMonitor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Tells Hilt to inject [FirestoreRegistrationRepository] wherever a [RegistrationRepository] is
 * needed.
 */
@Module
@InstallIn(SingletonComponent::class)
object RegistrationModule {
  @Provides
  @Singleton
  fun registrationRepository(
      db: Provider<FirebaseFirestore>,
      auth: AuthRepository,
      network: NetworkMonitor,
      clock: Clock,
  ): RegistrationRepository = FirestoreRegistrationRepository({ db.get() }, auth, network, clock)
}
