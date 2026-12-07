// Contributors: Claude
package com.polysocial.model.user

import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The session's cleanup (`FirestoreSession`) and the profile photo repository get the same
 * [ProfilePhotoCache] (#453): its session, which each clear renews, is what keeps a photo the
 * logout overtook from being shown or cached for the next account.
 */
@HiltAndroidTest
@Config(application = HiltTestApplication::class)
@RunWith(AndroidJUnit4::class)
class ProfilePhotoCacheInjectionTest {
  @get:Rule val hilt = HiltAndroidRule(this)

  @Inject lateinit var first: ProfilePhotoCache
  @Inject lateinit var second: ProfilePhotoCache

  @Test
  fun theAppHasOneProfilePhotoCache() {
    hilt.inject()

    assertSame(first, second)
  }
}
