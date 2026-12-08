// Contributors: Claude (Opus 5.5, Anthropic) (the album repository's unit tests, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import com.google.android.gms.tasks.OnCompleteListener
import com.google.firebase.storage.OnProgressListener
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.UploadTask
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.Executor

// Cloud Storage's answers for the photo repositories' unit tests: the album's (#424) and the
// profile photo's (#453).

/** The exception Storage throws after an HTTP [code] answer, or a failure [cause] (code 0). */
fun storageError(code: Int, cause: Throwable? = null): StorageException =
    StorageException.fromExceptionAndHttpCode(cause, code)!!

/**
 * A finished upload of [size] bytes: its progress listener hears half of them twice, as the SDK may
 * repeat a value, then all of them, or only half when it fails with [failure].
 */
fun finishedUpload(size: Int, failure: Exception?): UploadTask =
    mockk<UploadTask>().also { task ->
      every { task.isComplete } returns true
      every { task.removeOnProgressListener(any()) } returns task
      every { task.exception } returns failure
      every { task.isCanceled } returns false
      every { task.result } returns mockk()
      every {
        task.addOnProgressListener(any<OnProgressListener<UploadTask.TaskSnapshot>>())
      } answers
          {
            val listener = firstArg<OnProgressListener<UploadTask.TaskSnapshot>>()
            val heard =
                if (failure == null) listOf(size / 2L, size / 2L, size.toLong())
                else listOf(size / 2L, size / 2L)
            heard.forEach { sent ->
              listener.onProgress(
                  mockk<UploadTask.TaskSnapshot>().also {
                    every { it.bytesTransferred } returns sent
                  }
              )
            }
            task
          }
    }

/** An upload still running: it hears no progress and never completes, until it is cancelled. */
fun runningUpload(): UploadTask =
    mockk<UploadTask>().also { task ->
      every { task.isComplete } returns false
      every {
        task.addOnProgressListener(any<OnProgressListener<UploadTask.TaskSnapshot>>())
      } returns task
      every { task.removeOnProgressListener(any()) } returns task
      every {
        task.addOnCompleteListener(
            any<Executor>(),
            any<OnCompleteListener<UploadTask.TaskSnapshot>>(),
        )
      } returns task
      every { task.cancel() } returns true
    }
