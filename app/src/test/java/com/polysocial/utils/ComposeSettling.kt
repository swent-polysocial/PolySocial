// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared Kotlin test setup, #502).
package com.polysocial.utils

import androidx.compose.ui.test.junit4.ComposeTestRule

/** Idles Compose and drains test work twice, then waits for the final recomposition. */
internal fun settleCompose(compose: ComposeTestRule, drainTestWork: () -> Unit) {
  repeat(2) {
    compose.waitForIdle()
    drainTestWork()
  }
  compose.waitForIdle()
}
