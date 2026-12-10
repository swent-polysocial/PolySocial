// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, #458).
package com.polysocial.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.user.AccountType
import com.polysocial.resources.C
import com.polysocial.ui.theme.PolySocialTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The dot on the tab bar's Chats icon (#458, Figma section 28) in [AppShell]. */
@RunWith(AndroidJUnit4::class)
class ChatsDotShellTest {

  @get:Rule val composeTestRule = createAndroidComposeRule<ComponentActivity>()

  private val unread = mutableStateOf(false)

  /** The `ViewModelStoreOwner` [AppShell] gave the dot's source, last time it read it. */
  private var owner: ViewModelStoreOwner? = null
  private var reads = 0

  private fun setShell(accountType: AccountType = AccountType.STUDENT) {
    composeTestRule.setContent {
      PolySocialTheme {
        AppShell(
            accountType = accountType,
            eventsContent = { TabRootScreen(Tab.EVENTS) },
            profileContent = { TabRootScreen(Tab.PROFILE) },
            chatsContent = { _, _ -> TabRootScreen(Tab.CHATS) },
            mapContent = { _, _ -> TabRootScreen(Tab.MAP) },
            organizationContent = { _, _ -> TabRootScreen(Tab.PROFILE) },
            associationHeader = {},
            chatsUnread = {
              owner = LocalViewModelStoreOwner.current
              reads++
              unread.value
            },
        )
      }
    }
  }

  private fun dots() =
      composeTestRule.onAllNodesWithTag(C.Tag.nav_chats_unread_dot, useUnmergedTree = true)

  private val unreadLabel: String
    get() = composeTestRule.activity.getString(R.string.chats_unread_dot)

  @Test
  fun anUnreadChat_showsTheDot_onEveryTab_andAccessibilityServicesHearIt() {
    unread.value = true
    setShell()

    Tab.entries.forEach { tab ->
      composeTestRule.onNodeWithTag(tab.navItemTag).performClick()
      composeTestRule
          .onNodeWithTag(C.Tag.nav_chats_unread_dot, useUnmergedTree = true)
          .assertIsDisplayed()
      composeTestRule
          .onNodeWithTag(Tab.CHATS.navItemTag)
          .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, unreadLabel))
    }
  }

  @Test
  fun everyChatRead_showsNoDot_andTheDotFollowsTheSource() {
    setShell()
    dots().assertCountEquals(0)
    composeTestRule
        .onNodeWithTag(Tab.CHATS.navItemTag)
        .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))

    unread.value = true
    composeTestRule.waitForIdle()
    dots().assertCountEquals(1)

    unread.value = false
    composeTestRule.waitForIdle()
    dots().assertCountEquals(0)
  }

  @Test
  fun theDotsSource_belongsToTheEventsGraph_whichLogoutPops() {
    setShell()
    composeTestRule.onNodeWithTag(Tab.CHATS.navItemTag).performClick()
    composeTestRule.waitForIdle()

    // Not the Activity, which would keep the ViewModel, and its student, after a logout.
    assertEquals(Tab.EVENTS.route, (owner as NavBackStackEntry).destination.route)
  }

  @Test
  fun anAssociation_hasNoChatsTab_andNeverReadsTheDot() {
    unread.value = true
    setShell(AccountType.ASSOCIATION)
    composeTestRule.waitForIdle()

    dots().assertCountEquals(0)
    assertEquals(0, reads)
  }
}
