// Contributors: OpenAI Codex (GPT-6.2 Sol, high; event association identity test fake, #386).
// Contributors: Claude (test fake for the shared association names, #128).
package com.polysocial.model.association

import kotlinx.coroutines.flow.flow

/** Emits the verified identities configured in [known] for the requested organizers. */
class FakeAssociationNames(var known: Map<String, String> = emptyMap()) : AssociationNames {
  val requestedUids = mutableListOf<String>()

  override suspend fun revalidate(uids: Set<String>) = Unit

  override fun observe(uids: Set<String>) = flow {
    requestedUids.addAll(uids)
    emit(known.filterKeys { it in uids }.mapValues { EventAssociationIdentity.Verified(it.value) })
  }
}
