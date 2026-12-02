// Contributors: Claude (Opus 5.5, Anthropic) (the shared random token's tests, #424); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.firebase

import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RandomTokenTest {
  @Test
  fun aToken_has22Base64UrlCharacters_asTheRulesCheck() {
    repeat(100) {
      val token = newRandomToken()
      assertTrue(token, Regex("[A-Za-z0-9_-]{22}").matches(token))
    }
  }

  @Test
  fun aToken_carries128RandomBits() {
    val allOnes =
        object : SecureRandom() {
          override fun nextBytes(bytes: ByteArray) = bytes.fill(-1)
        }

    // 16 bytes of ones are 128 bits: 21 characters of six ones, then the last two bits.
    assertEquals("_".repeat(21) + "w", newRandomToken(allOnes))
    assertEquals(200, List(200) { newRandomToken() }.toSet().size)
  }
}
