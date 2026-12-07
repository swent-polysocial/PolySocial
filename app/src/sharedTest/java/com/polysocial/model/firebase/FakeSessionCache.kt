// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared end-to-end test helpers, #409).
package com.polysocial.model.firebase

/** Session cache double that succeeds by default or runs the supplied cleanup for a test. */
class FakeSessionCache(
    private val onClear: suspend () -> CacheClearResult = { CacheClearResult.Cleared },
) : SessionCache {
  override suspend fun clear(): CacheClearResult = onClear()
}
