// Contributors: OpenAI Codex (GPT-6.2 Sol, high; association observation test fake, #386).
// Contributors: Claude (test fake for association profiles, #126).
package com.polysocial.model.association

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/**
 * In-memory [AssociationRepository] for tests of the screens built on it (#125, #127, #128, #134).
 * Set the next result of each operation, and check how often each one was called and with what.
 * Set [gate] to keep every operation suspended until the test completes it, to observe a loading
 * or saving state.
 */
class FakeAssociationRepository(
    getAssociationResult: AssociationResult = AssociationResult.NotFound,
) : AssociationRepository {
  private val observations = MutableStateFlow(AssociationObservation(getAssociationResult))

  var getAssociationResult: AssociationResult
    get() = observations.value.result
    set(result) {
      observations.value = AssociationObservation(result)
    }

  fun publishAssociation(result: AssociationResult, fromCache: Boolean) {
    observations.value = AssociationObservation(result, fromCache)
  }

  var createAssociationResult: CreateAssociationResult = CreateAssociationResult.Created
  var updateAssociationResult: UpdateAssociationResult = UpdateAssociationResult.Updated

  var gate: CompletableDeferred<Unit>? = null

  /** The UIDs passed to [getAssociation] or [observeAssociation], in call order. */
  val requestedUids = mutableListOf<String>()

  /** The associations passed to [createAssociation], in call order. */
  val createdAssociations = mutableListOf<Association>()

  /** The associations passed to [updateAssociation], in call order. */
  val updatedAssociations = mutableListOf<Association>()

  override suspend fun getAssociation(uid: String): AssociationResult {
    requestedUids += uid
    gate?.await()
    return getAssociationResult
  }

  override fun observeAssociation(uid: String) = flow {
    requestedUids += uid
    gate?.await()
    emitAll(observations)
  }

  override suspend fun createAssociation(association: Association): CreateAssociationResult {
    createdAssociations += association
    gate?.await()
    return createAssociationResult
  }

  override suspend fun updateAssociation(association: Association): UpdateAssociationResult {
    updatedAssociations += association
    gate?.await()
    return updateAssociationResult
  }
}
