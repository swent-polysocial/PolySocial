// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared live verification, #386).
// Contributors: Claude (association names read once and shared by the event screens, #128; an
// account switch during a read, after a test audit; the account-switch note, after a review).
package com.polysocial.model.association

import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.network.NetworkMonitor
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val REVALIDATION_INTERVAL_MILLIS = 60_000L

/**
 * Shares a publisher listener and coalesces event-driven refreshes to one read per minute. An
 * online refresh retains the last server-confirmed identity while waiting for a new answer. On
 * first read or reconnect, the row waits for verification, so it can shift content when it appears.
 * Offline, cached identity can supply the badge until an explicit server denial clears it.
 */
@Singleton
class CachedAssociationNames
internal constructor(
    private val associations: AssociationRepository,
    private val auth: AuthRepository,
    network: NetworkMonitor,
    private val scope: CoroutineScope,
) : AssociationNames {
  @Inject
  constructor(
      associations: AssociationRepository,
      auth: AuthRepository,
      network: NetworkMonitor,
  ) : this(associations, auth, network, CoroutineScope(SupervisorJob() + Dispatchers.Default))

  private val connectivity =
      network
          .observeOnline()
          .distinctUntilChanged()
          .shareIn(scope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), replay = 1)
  private val lock = Mutex()
  private var sessionUid: String? = null
  private var sessionScope = scope

  private class Source(
      val revision: MutableStateFlow<Int>,
      val identities: SharedFlow<EventAssociationIdentity?>,
  )

  private val sources = mutableMapOf<String, Source>()

  override suspend fun revalidate(uids: Set<String>) = lock.withLock {
    if (sessionUid != auth.currentUser()?.uid) return@withLock
    uids.forEach { uid -> sources[uid]?.revision?.let { it.value++ } }
  }

  override fun observe(uids: Set<String>): Flow<Map<String, EventAssociationIdentity>> = flow {
    val viewer = auth.currentUser()?.uid
    if (viewer == null || uids.isEmpty()) {
      emit(emptyMap())
      return@flow
    }
    val reads = lock.withLock {
      if (sessionUid != viewer) {
        if (sessionUid != null) sessionScope.cancel()
        sources.clear()
        sessionUid = viewer
        sessionScope =
            CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
      }
      uids.map { uid ->
        sources
            .getOrPut(uid) {
              val revision = MutableStateFlow(0)
              val identities =
                  observeOne(uid, revision)
                      .shareIn(
                          sessionScope,
                          SharingStarted.WhileSubscribed(replayExpirationMillis = 0),
                          replay = 1,
                      )
              Source(revision, identities)
            }
            .identities
            .map { uid to it }
      }
    }
    emitAll(
        combine(reads) { answers ->
          if (auth.currentUser()?.uid != viewer) emptyMap()
          else answers.mapNotNull { (uid, identity) -> identity?.let { uid to it } }.toMap()
        }
    )
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  private fun observeOne(uid: String, revision: StateFlow<Int>): Flow<EventAssociationIdentity?> =
      flow {
        var denied = false
        emitAll(
            connectivity
                .flatMapLatest { online ->
                  var confirmed: EventAssociationIdentity.Verified? = null
                  fun fallback(name: String? = null): EventAssociationIdentity? =
                      when {
                        denied -> EventAssociationIdentity.Unavailable
                        online -> confirmed
                        else -> EventAssociationIdentity.Offline(name)
                      }
                  revision
                      .transform {
                        emit(Unit)
                        // StateFlow keeps the latest request while the collector is suspended.
                        delay(REVALIDATION_INTERVAL_MILLIS)
                      }
                      .flatMapLatest {
                        associations.observeAssociation(uid).map { observation ->
                          val name =
                              (observation.result as? AssociationResult.Found)
                                  ?.association
                                  ?.name
                                  ?.takeUnless(String::isBlank)
                          when {
                            observation.fromCache ||
                                observation.result == AssociationResult.NetworkError ->
                                fallback(name)
                            name != null ->
                                EventAssociationIdentity.Verified(name).also {
                                  denied = false
                                  confirmed = it
                                }
                            else ->
                                EventAssociationIdentity.Unavailable.also {
                                  denied = true
                                  confirmed = null
                                }
                          }
                        }
                      }
                      .onStart { emit(fallback()) }
                }
                .distinctUntilChanged()
        )
      }
}

/** Binds the shared event association observations. */
@Module
@InstallIn(SingletonComponent::class)
interface AssociationNamesModule {
  @Binds fun associationNames(names: CachedAssociationNames): AssociationNames
}
