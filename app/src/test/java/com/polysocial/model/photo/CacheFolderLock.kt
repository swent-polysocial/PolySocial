// Contributors: Claude (Opus 5.5, Anthropic) (the photo cache's tests, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import java.time.Duration
import org.junit.Assert.assertTrue

/**
 * Waits until [caller], a thread calling [CacheFolder]'s [method] (`"store"` or `"clear"`), is
 * blocked waiting for the folder's lock; fails with [notWaiting] if [caller] ends first, since it
 * then didn't wait.
 */
internal fun awaitCacheFolderLock(method: String, caller: Thread, notWaiting: String) {
  val deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos()
  while (!aThreadWaitsForTheLock(method)) {
    assertTrue(notWaiting, caller.isAlive)
    check(System.nanoTime() < deadline) { "The $method never started" }
    Thread.yield()
  }
}

/** Whether a thread running [CacheFolder]'s [method] is blocked, waiting for its lock. */
private fun aThreadWaitsForTheLock(method: String) =
    // The method blocks on a Dispatchers.IO worker, not on the thread that called it, so every
    // thread is searched for the method's withContext lambda (a compiler-made name).
    Thread.getAllStackTraces().any { (thread, stack) ->
      thread.state == Thread.State.BLOCKED &&
          stack.any { it.className.startsWith(CacheFolder::class.java.name + "\$" + method) }
    }
