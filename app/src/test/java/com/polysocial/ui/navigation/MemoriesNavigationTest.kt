// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests of opening Memories from the
// Profile tab, and an album or a photo from it, #394); Konstantinos Perdikeas (directed, reviewed
// and owns them).
package com.polysocial.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.resources.C
import com.polysocial.ui.event.album.AlbumPhotoViewModel
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.ui.memories.MemoriesTags
import com.polysocial.ui.profile.LogoutState
import com.polysocial.ui.profile.ProfileScreen
import com.polysocial.ui.theme.PolySocialTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Profile tab's Memories row opens Memories full screen (#394), whose event headings open their
 * album and whose photos open full screen, both in the Profile tab, Back returning to Memories. The
 * screens are replaced by buttons: they are tested apart.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h800dp")
class MemoriesNavigationTest {
  @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

  private lateinit var navController: NavHostController

  @Before
  fun setUp() {
    rule.setContent {
      navController = rememberNavController()
      PolySocialTheme {
        AppShell(
            navController = navController,
            eventsContent = { TabRootScreen(Tab.EVENTS) },
            mapContent = { _, _ -> TabRootScreen(Tab.MAP) },
            chatsContent = { _, _ -> TabRootScreen(Tab.CHATS) },
            profileContent = {
              ProfileScreen(
                  LogoutState.Idle,
                  {},
                  {},
                  {},
                  onOpenMemories = { navController.navigate(Tab.PROFILE.memoriesRoute) },
              )
            },
            memoriesContent = { navigation ->
              Column(Modifier.testTag(MemoriesTags.SCREEN)) {
                Button(navigation.onBack, Modifier.testTag(MemoriesTags.BACK)) {}
                Button({ navigation.onOpenAlbum(EVENT) }, Modifier.testTag(OPEN_ALBUM)) {}
                Button({ navigation.onOpenPhoto(EVENT, PHOTO) }, Modifier.testTag(OPEN_PHOTO)) {}
              }
            },
            albumContent = { onBack, _ -> Button(onBack, Modifier.testTag(ALBUM_BACK)) {} },
            albumPhotoContent = { onBack -> Button(onBack, Modifier.testTag(PHOTO_BACK)) {} },
        )
      }
    }
    rule.onNodeWithTag(C.Tag.nav_item_profile).performClick()
  }

  private fun route() = navController.currentDestination?.route

  private fun argument(name: String) =
      navController.currentBackStackEntry?.arguments?.getString(name)

  private fun openMemories() {
    rule.onNodeWithTag(MemoriesTags.ENTRY).performClick()
    rule.waitForIdle()
  }

  @Test
  fun theMemoriesRow_opensMemoriesFullScreen_andBackReturnsToTheProfileTab() {
    openMemories()

    rule.onNodeWithTag(MemoriesTags.SCREEN).assertIsDisplayed()
    rule.onAllNodesWithTag(C.Tag.bottom_nav).assertCountEquals(0)
    rule.onAllNodesWithTag(C.Tag.app_bar_title).assertCountEquals(0)
    assertEquals(Tab.PROFILE.memoriesRoute, route())

    rule.onNodeWithTag(MemoriesTags.BACK).performClick()

    rule.onNodeWithTag(MemoriesTags.ENTRY).assertIsDisplayed()
    assertEquals(Tab.PROFILE.rootRoute, route())
  }

  @Test
  fun anEventsHeading_opensItsAlbumInTheProfileTab_andBackReturnsToMemories() {
    openMemories()
    rule.onNodeWithTag(OPEN_ALBUM).performClick()

    assertEquals(Tab.PROFILE.albumRoute, route())
    assertEquals(EVENT, argument(EventDetailViewModel.EVENT_ID_ARG))

    rule.onNodeWithTag(ALBUM_BACK).performClick()

    rule.onNodeWithTag(MemoriesTags.SCREEN).assertIsDisplayed()
    assertEquals(Tab.PROFILE.memoriesRoute, route())
  }

  @Test
  fun aPhoto_opensFullScreen_andBackReturnsToMemories_notToItsAlbum() {
    openMemories()
    rule.onNodeWithTag(OPEN_PHOTO).performClick()

    assertEquals(Tab.PROFILE.albumPhotoRoute, route())
    assertEquals(EVENT, argument(EventDetailViewModel.EVENT_ID_ARG))
    assertEquals(PHOTO, argument(AlbumPhotoViewModel.PHOTO_ID_ARG))

    rule.onNodeWithTag(PHOTO_BACK).performClick()

    rule.onNodeWithTag(MemoriesTags.SCREEN).assertIsDisplayed()
    assertEquals(Tab.PROFILE.memoriesRoute, route())
  }

  private companion object {
    const val EVENT = "event/with a slash"
    const val PHOTO = "photo-1"
    const val OPEN_ALBUM = "test_open_album"
    const val OPEN_PHOTO = "test_open_photo"
    const val ALBUM_BACK = "test_album_back"
    const val PHOTO_BACK = "test_photo_back"
  }
}
