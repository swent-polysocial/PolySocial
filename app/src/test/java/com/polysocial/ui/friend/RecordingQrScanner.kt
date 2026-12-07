// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared test doubles, #502).
package com.polysocial.ui.friend

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier

/**
 * Records camera inputs and callbacks. [onStart] runs at every camera start and returns true to
 * simulate a failure to open.
 */
internal class RecordingQrScanner(
    private val onStart: (() -> Boolean)? = null,
) : QrScanner {
  var scanning: Boolean? = null
    private set

  var torchOn: Boolean? = null
    private set

  var onCode: ((String) -> Unit)? = null
    private set

  var onError: (() -> Unit)? = null
    private set

  @Composable
  override fun Camera(
      scanning: Boolean,
      torchOn: Boolean,
      onCode: (String) -> Unit,
      onError: () -> Unit,
      modifier: Modifier,
  ) {
    this.scanning = scanning
    this.torchOn = torchOn
    this.onCode = onCode
    this.onError = onError
    if (onStart != null) {
      LaunchedEffect(Unit) { if (onStart()) onError() }
    }
    Box(modifier)
  }
}
