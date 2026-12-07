// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared test doubles, #502).
package com.polysocial.utils

import android.Manifest
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat

/** Records permission launches and answers the last request with a test-controlled result. */
internal class RecordingPermissionRequests<Recorded, Result>(
    private val readInputs: (ActivityResultContract<*, *>, Any?) -> List<Recorded>,
    private val onRequest: () -> Unit = {},
) : ActivityResultRegistry() {
  val launches = mutableListOf<Recorded>()
  private var lastRequestCode: Int? = null

  override fun <I, O> onLaunch(
      requestCode: Int,
      contract: ActivityResultContract<I, O>,
      input: I,
      options: ActivityOptionsCompat?,
  ) {
    launches += readInputs(contract, input)
    onRequest()
    lastRequestCode = requestCode
  }

  fun respond(result: Result) {
    val code = checkNotNull(lastRequestCode) { "No permission request was launched." }
    dispatchResult(code, result)
  }
}

/** Records a single-permission request and returns a Boolean result. */
internal fun recordingSinglePermission() =
    RecordingPermissionRequests<String, Boolean>(
        readInputs = { contract, input ->
          check(contract is ActivityResultContracts.RequestPermission)
          listOf(input as String)
        }
    )

/** Records a multiple-permission request and returns a map of grants. */
internal fun recordingMultiplePermissions(onRequest: () -> Unit = {}) =
    RecordingPermissionRequests<List<String>, Map<String, Boolean>>(
        readInputs = { contract, input -> listOf(multiplePermissionNames(contract, input)) },
        onRequest = onRequest,
    )

/** Records each permission name across multiple-permission launches. */
internal fun recordingPermissionNames() =
    RecordingPermissionRequests<String, Map<String, Boolean>>(
        readInputs = ::multiplePermissionNames
    )

private fun multiplePermissionNames(
    contract: ActivityResultContract<*, *>,
    input: Any?,
): List<String> {
  check(contract is ActivityResultContracts.RequestMultiplePermissions)
  return (input as Array<*>).map { it as String }
}

/** Sends the coarse location result, with an explicit fine denial for the Map callback. */
internal fun <I> RecordingPermissionRequests<I, Map<String, Boolean>>.respondCoarse(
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

/** Simulates a system-interrupted permission dialog with no grants in the result. */
internal fun <Recorded> RecordingPermissionRequests<Recorded, Map<String, Boolean>>.interrupt() =
    respond(emptyMap())
