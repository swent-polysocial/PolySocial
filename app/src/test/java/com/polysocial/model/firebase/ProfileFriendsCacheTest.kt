// Contributors: OpenAI Codex (GPT-6.2 Sol, high, covered a failed synchronous cache clear).
package com.polysocial.model.firebase

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProfileFriendsCacheTest {
  @Test
  fun clearReportsWhenTheDiskWriteFails() {
    val editor = mockk<SharedPreferences.Editor>()
    every { editor.clear() } returns editor
    every { editor.commit() } returns false
    val preferences = mockk<SharedPreferences>()
    every { preferences.edit() } returns editor

    val failure =
        assertThrows(IllegalStateException::class.java) { ProfileFriendsCache(preferences).clear() }

    assertEquals("Could not clear profile friends cache", failure.message)
  }
}
