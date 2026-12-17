// Contributors: OpenAI Codex (tested device-only profile sync receipts, #644).
// Contributors: Claude (Anthropic) (failed disk write test, #644).
package com.polysocial.model.user

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.firestore.FieldValue
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfileDetailsReceiptStoreTest {
  private val preferences =
      ApplicationProvider.getApplicationContext<Context>()
          .getSharedPreferences("profile-receipt-test", Context.MODE_PRIVATE)

  @Test
  fun receiptSurvivesReopeningWithoutStoringTheProfileValues() {
    val bio = "Fictional volunteer bio"
    val receipt =
        ProfileDetailsReceipt.create("student", mapOf("bio" to bio, "interests" to listOf("music")))
    ProfileDetailsReceiptStore(preferences).save(receipt)
    val reopened = ProfileDetailsReceiptStore(preferences)

    assertNull(reopened.read("another-student"))
    val loaded = requireNotNull(reopened.read("student"))
    assertEquals(receipt, loaded)
    assertFalse(preferences.all.values.single().toString().contains(bio))
    assertTrue(loaded.matches(mapOf("bio" to bio, "interests" to listOf("music"), "year" to "BA1")))
    assertFalse(loaded.matches(mapOf("bio" to bio, "interests" to listOf("sports"))))
  }

  @Test
  fun removingABioMatchesAProfileWithNoBio() {
    val receipt = ProfileDetailsReceipt.create("student", mapOf("bio" to FieldValue.delete()))

    assertTrue(receipt.matches(emptyMap()))
    assertFalse(receipt.matches(mapOf("bio" to "Old fictional bio")))
  }

  @Test
  fun confirmingAnOldReceiptCannotRemoveANewerOne() {
    val store = ProfileDetailsReceiptStore(preferences)
    val old = ProfileDetailsReceipt.create("student", mapOf("year" to "BA2"))
    val recent = ProfileDetailsReceipt.create("student", mapOf("year" to "BA3"))
    store.save(old)
    store.save(recent)

    store.clearIfCurrent(old)
    assertEquals(recent, store.read("student"))

    store.clearIfCurrent(recent)
    assertNull(store.read("student"))
  }

  @Test
  fun aReceiptThatCannotReachTheDiskFailsTheSave() {
    val editor = mockk<SharedPreferences.Editor>(relaxed = true)
    every { editor.commit() } returns false
    val full = mockk<SharedPreferences> { every { edit() } returns editor }

    assertThrows(IOException::class.java) {
      ProfileDetailsReceiptStore(full)
          .save(ProfileDetailsReceipt.create("student", mapOf("year" to "MA1")))
    }
  }
}
