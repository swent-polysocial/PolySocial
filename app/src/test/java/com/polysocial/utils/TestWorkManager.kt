// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared Kotlin test setup, #502).
package com.polysocial.utils

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper

/** Installs the synchronous WorkManager used by Robolectric integration tests. */
internal fun initializeSynchronousWorkManager(
    context: Context = ApplicationProvider.getApplicationContext(),
) {
  WorkManagerTestInitHelper.initializeTestWorkManager(
      context,
      Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
  )
}
