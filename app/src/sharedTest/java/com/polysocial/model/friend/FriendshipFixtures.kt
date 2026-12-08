// Contributors: OpenAI Codex (GPT-6.2 Sol, high; moved the fixture to sharedTest, #629).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared Kotlin test fixtures, #502).
package com.polysocial.model.friend

import java.time.Instant

/** A test friendship with the same canonical pair ID and UID order as an actual document. */
internal fun testFriendship(
    first: String,
    second: String,
    requestedBy: String,
    status: FriendshipStatus = FriendshipStatus.PENDING,
    createdAt: Instant = Instant.EPOCH,
    acceptedAt: Instant? = null,
): Friendship =
    Friendship(
        id = checkNotNull(friendshipId(first, second)),
        uids = listOf(first, second).sorted(),
        requestedBy = requestedBy,
        status = status,
        createdAt = createdAt,
        acceptedAt = acceptedAt,
    )
