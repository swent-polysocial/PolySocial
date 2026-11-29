// Contributors: Claude (Opus 5.5, Anthropic) (the default observer of one public profile, #552).
package com.polysocial.model.user

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The defaults [PublicProfileRepository] gives a repository that doesn't override them. */
class PublicProfileRepositoryTest {
  private val profile =
      PublicProfile(uid = "u1", displayName = "Test Student", section = "IN", year = "BA3")

  /** A repository with only the required reads, and how many times it was asked for one. */
  private class ReadsOnly(private val answer: PublicProfileResult) : PublicProfileRepository {
    var reads = 0
      private set

    override suspend fun getPublicProfile(uid: String): PublicProfileResult {
      reads++
      return answer
    }

    override suspend fun getPublicProfiles(uids: Collection<String>) =
        PublicProfilesResult.Found(emptyMap())
  }

  @Test
  fun observePublicProfile_withoutAListener_emitsOneReadAndEnds() = runTest {
    val repository = ReadsOnly(PublicProfileResult.Found(profile))

    assertEquals(
        listOf(PublicProfileResult.Found(profile)),
        repository.observePublicProfile("u1").toList(),
    )
    assertEquals(1, repository.reads)
  }
}
