// Contributors: OpenAI Codex (GPT-6.2 Sol, high; association observation fake and terminal errors,
// #386).
// Contributors: Claude (test fake for association profiles, #126).
package com.polysocial.model.association

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile

/**
 * In-memory [AssociationRepository] for tests of the screens built on it (#125, #127, #128, #134).
 * Set the next result of each operation, and check how often each one was called and with what. Set
 * [gate] to keep every operation suspended until the test completes it, to observe a loading or
 * saving state.
 */
class FakeAssociationRepository(
    getAssociationResult: AssociationResult = AssociationResult.NotFound,
) : AssociationRepository {
  private data class Delivery(val observation: AssociationObservation, val endsCollection: Boolean)

  private val observations =
      MutableStateFlow(
          Delivery(AssociationObservation(getAssociationResult), getAssociationResult.isError())
      )

  var getAssociationResult: AssociationResult
    get() = observations.value.observation.result
    set(result) {
      publishAssociation(result, fromCache = false)
    }

  /** Use [endsCollection] for denial and when simulating an unreadable snapshot that stays open. */
  fun publishAssociation(
      result: AssociationResult,
      fromCache: Boolean,
      endsCollection: Boolean = result.isError(),
  ) {
    observations.value = Delivery(AssociationObservation(result, fromCache), endsCollection)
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
    emitAll(
        observations.transformWhile { delivery ->
          emit(delivery.observation)
          !delivery.endsCollection
        }
    )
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

private fun AssociationResult.isError() =
    this == AssociationResult.NetworkError || this == AssociationResult.UnexpectedError
