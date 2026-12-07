// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared test doubles, #502).
package com.polysocial.auth

import com.polysocial.model.auth.AssociationSignupStore

/** In-memory record of pending association sign-ups, keyed by normalized address. */
class MemoryAssociationSignupStore : AssociationSignupStore {
  val emails = mutableSetOf<String>()

  override suspend fun remember(email: String) {
    emails += email.trim().lowercase()
  }

  override suspend fun contains(email: String) = email.trim().lowercase() in emails

  override suspend fun clear(email: String) {
    emails -= email.trim().lowercase()
  }
}
