// Contributors: Claude (Opus 5.5, Anthropic) (shared from the entrance code's token for the album's
// upload IDs, #424); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.firebase

import java.security.SecureRandom
import java.util.Base64

/** The random bytes of a [newRandomToken]: 128 bits, too many to guess. */
private const val RANDOM_TOKEN_BYTES = 16

/**
 * A new random token: [RANDOM_TOKEN_BYTES] random bytes as 22 base64url characters without padding,
 * the format the Security Rules check with `[A-Za-z0-9_-]{22}`. Used for the entrance code's tokens
 * (#468) and the album's upload IDs (#424), which only work if nobody can guess them.
 */
fun newRandomToken(random: SecureRandom = SecureRandom()): String =
    Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(ByteArray(RANDOM_TOKEN_BYTES).also(random::nextBytes))
