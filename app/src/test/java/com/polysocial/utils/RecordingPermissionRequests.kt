// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared test doubles, #502).
package com.polysocial.utils

import android.Manifest
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat

/** Records permission launches and answers the last request with a test-controlled result. */
internal class RecordingPermissionRequests<I, O>(
    private val readInput: (ActivityResultContract<*, *>, Any?) -> I,
    private val onRequest: () -> Unit = {},
) : ActivityResultRegistry() {
  val launches = mutableListOf<I>()
  private var lastRequestCode: Int? = null

  override fun <I, O> onLaunch(
      requestCode: Int,
      contract: ActivityResultContract<I, O>,
      input: I,
      options: ActivityOptionsCompat?,
  ) {
    launches += readInput(contract, input)
    onRequest()
    lastRequestCode = requestCode
  }

  fun respond(result: O) {
    val code = checkNotNull(lastRequestCode) { "No permission request was launched." }
    dispatchResult(code, result)
  }
}

/** Records a single-permission request and returns a Boolean result. */
internal fun recordingSinglePermission() =
    RecordingPermissionRequests<String, Boolean>(
        readInput = { contract, input ->
          check(contract is ActivityResultContracts.RequestPermission)
          input as String
        }
    )

/** Records a multiple-permission request and returns a map of grants. */
internal fun recordingMultiplePermissions(onRequest: () -> Unit = {}) =
    RecordingPermissionRequests<List<String>, Map<String, Boolean>>(
        readInput = { contract, input ->
          check(contract is ActivityResultContracts.RequestMultiplePermissions)
          (input as Array<*>).map { it as String }
        },
        onRequest = onRequest,
    )

/** Sends the coarse location result, with an explicit fine denial for the Map callback. */
internal fun RecordingPermissionRequests<List<String>, Map<String, Boolean>>.respondCoarse(
    granted: Boolean,
    denyFine: Boolean = false,
) {
  respond(
      buildMap {
        put(Manifest.permission.ACCESS_COARSE_LOCATION, granted)
        if (denyFine) put(Manifest.permission.ACCESS_FINE_LOCATION, false)
      }
  )
}
