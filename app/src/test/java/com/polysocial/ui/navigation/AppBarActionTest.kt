// Contributors: OpenAI Codex (M3 app bar action regression coverage, #381).
// Contributors: OpenAI Codex (inject Profile placeholder after logout rebase, #109).
// Contributors: Claude (UI tests for the app bar actions, #84).
// Contributors: Claude (Opus 5.5, Anthropic) (the Chats tab's stand-in, #364).
// Contributors: Claude (Opus 5.5, Anthropic) (the Chats tab's stand-in takes the one-to-one opener,
// #432).
// Contributors: Gemini 4 Neon (high) (updated tests for Search chats replacing the Chats search
// placeholder, #646), under Lucas Pinto Ricardo's supervision and approval.
package com.polysocial.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.resources.C
import com.polysocial.ui.theme.PolySocialTheme
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppBarActionTest {

  @get:Rule val composeTestRule = createAndroidComposeRule<ComponentActivity>()

  private fun string(id: Int, vararg args: Any) = composeTestRule.activity.getString(id, *args)

  private var chatsOwner: ViewModelStoreOwner? = null
  private var searchChatsOwner: ViewModelStoreOwner? = null

  @Before
  fun setUp() {
    composeTestRule.setContent {
      PolySocialTheme {
        AppShell(
            eventsContent = { TabRootScreen(Tab.EVENTS) },
            profileContent = { TabRootScreen(Tab.PROFILE) },
            chatsContent = { _, _ ->
              chatsOwner = LocalViewModelStoreOwner.current
              TabRootScreen(Tab.CHATS)
            },
            searchChatsContent = { nav ->
              searchChatsOwner = nav.chatsViewModelStoreOwner
              Column(Modifier.testTag(SEARCH_CHATS_STUB_TAG)) {
                Button(onClick = nav.onBack, modifier = Modifier.testTag(SEARCH_CHATS_BACK_TAG)) {
                  Text("Back")
                }
                Button(
                    onClick = { nav.onOpenChat("e1", "g1") },
                    modifier = Modifier.testTag(SEARCH_CHATS_OPEN_GROUP_TAG),
                ) {
                  Text("Group")
                }
                Button(
                    onClick = { nav.onOpenOneToOneChat("a~b") },
                    modifier = Modifier.testTag(SEARCH_CHATS_OPEN_PAIR_TAG),
                ) {
                  Text("Direct")
                }
              }
            },
            groupChatContent = { Text("Group chat", Modifier.testTag(GROUP_CHAT_STUB_TAG)) },
            oneToOneChatContent = { Text("Direct chat", Modifier.testTag(ONE_TO_ONE_STUB_TAG)) },
            mapContent = { _, _ -> TabRootScreen(Tab.MAP) },
        )
      }
    }
  }

  private fun select(tab: Tab) = composeTestRule.onNodeWithTag(tab.navItemTag).performClick()

  private fun pressBack() {
    composeTestRule.runOnIdle { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
    composeTestRule.waitForIdle()
  }

  private fun assertNoActionShown() {
    TabAction.entries.forEach { composeTestRule.onAllNodesWithTag(it.tag).assertCountEquals(0) }
  }

  @Test
  fun chats_showTheirFigmaAction() {
    val expected =
        mapOf(
            Tab.CHATS to TabAction.SEARCH_CHATS,
        )
    expected.forEach { (tab, action) ->
      select(tab)
      composeTestRule
          .onNodeWithTag(action.tag)
          .assertIsDisplayed()
          .assertContentDescriptionEquals(string(action.label))
      TabAction.entries
          .filter { it != action }
          .forEach { composeTestRule.onAllNodesWithTag(it.tag).assertCountEquals(0) }
    }
  }

  @Test
  fun theEventsTab_hasNoAction() {
    select(Tab.EVENTS)
    assertNoActionShown()
    assertNull(Tab.EVENTS.action)
  }

  @Test
  fun theMapTab_hasNoAction() {
    select(Tab.MAP)

    composeTestRule.onNodeWithTag(Tab.MAP.screenTag).assertIsDisplayed()
    assertNoActionShown()
  }

  @Test
  fun theProfileTab_hasNoPencil_itsMyProfileRowReplacesIt() {
    select(Tab.PROFILE)

    composeTestRule.onNodeWithTag(Tab.PROFILE.screenTag).assertIsDisplayed()
    assertNoActionShown()
    assertNull(Tab.PROFILE.action)
  }

  @Test
  fun notificationsAction_opensItsPlaceholderInsideTheTab_andBackReturnsToTheTabRoot() {
    val tab = Tab.EVENTS
    val action = TabAction.NOTIFICATIONS
    select(tab)

    composeTestRule.onNodeWithTag(action.tag).performClick()

    composeTestRule.onNodeWithTag(action.screenTag).assertIsDisplayed()
    composeTestRule
        .onNodeWithText(string(R.string.placeholder_coming_soon, string(action.label)))
        .assertIsDisplayed()
    composeTestRule.onNodeWithTag(C.Tag.app_bar_title).assertTextEquals(string(tab.label))
    composeTestRule.onNodeWithTag(tab.navItemTag).assertIsSelected()
    // The screen an action opens doesn't offer the action again.
    assertNoActionShown()

    pressBack()

    composeTestRule.onNodeWithTag(tab.screenTag).assertIsDisplayed()
    composeTestRule.onAllNodesWithTag(action.screenTag).assertCountEquals(0)
    composeTestRule.onNodeWithTag(action.tag).assertIsDisplayed()
  }

  @Test
  fun searchChatsAction_opensFullScreenSearch_andNavigatesToChatsAndBack() {
    select(Tab.CHATS)

    composeTestRule.onNodeWithTag(TabAction.SEARCH_CHATS.tag).performClick()

    composeTestRule.onNodeWithTag(SEARCH_CHATS_STUB_TAG).assertIsDisplayed()
    assertSame(chatsOwner, searchChatsOwner)
    composeTestRule.onAllNodesWithTag(C.Tag.app_bar_title).assertCountEquals(0)
    composeTestRule.onAllNodesWithTag(Tab.CHATS.navItemTag).assertCountEquals(0)
    assertNoActionShown()

    composeTestRule.onNodeWithTag(SEARCH_CHATS_OPEN_GROUP_TAG).performClick()
    composeTestRule.onNodeWithTag(GROUP_CHAT_STUB_TAG).assertIsDisplayed()
    pressBack()
    composeTestRule.onNodeWithTag(SEARCH_CHATS_STUB_TAG).assertIsDisplayed()

    composeTestRule.onNodeWithTag(SEARCH_CHATS_OPEN_PAIR_TAG).performClick()
    composeTestRule.onNodeWithTag(ONE_TO_ONE_STUB_TAG).assertIsDisplayed()
    pressBack()
    composeTestRule.onNodeWithTag(SEARCH_CHATS_STUB_TAG).assertIsDisplayed()

    composeTestRule.onNodeWithTag(SEARCH_CHATS_BACK_TAG).performClick()
    composeTestRule.onNodeWithTag(Tab.CHATS.screenTag).assertIsDisplayed()
    composeTestRule.onNodeWithTag(TabAction.SEARCH_CHATS.tag).assertIsDisplayed()
  }

  @Test
  fun searchChats_doubleTapBack_returnsToChatsRootOnce() {
    select(Tab.CHATS)
    composeTestRule.onNodeWithTag(TabAction.SEARCH_CHATS.tag).performClick()
    composeTestRule.onNodeWithTag(SEARCH_CHATS_STUB_TAG).assertIsDisplayed()

    // Second tap lands during the exit transition, before Search chats leaves the stack.
    composeTestRule.mainClock.autoAdvance = false
    try {
      composeTestRule.onNodeWithTag(SEARCH_CHATS_BACK_TAG).performClick()
      composeTestRule.mainClock.advanceTimeBy(50)
      composeTestRule.onNodeWithTag(SEARCH_CHATS_BACK_TAG).performClick()
    } finally {
      composeTestRule.mainClock.autoAdvance = true
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag(Tab.CHATS.screenTag).assertIsDisplayed()
    composeTestRule.onNodeWithTag(TabAction.SEARCH_CHATS.tag).assertIsDisplayed()
  }

  @Test
  fun searchChats_doubleTapOpenResult_navigatesOnce() {
    select(Tab.CHATS)
    composeTestRule.onNodeWithTag(TabAction.SEARCH_CHATS.tag).performClick()
    composeTestRule.onNodeWithTag(SEARCH_CHATS_STUB_TAG).assertIsDisplayed()

    composeTestRule.mainClock.autoAdvance = false
    try {
      composeTestRule.onNodeWithTag(SEARCH_CHATS_OPEN_GROUP_TAG).performClick()
      composeTestRule.mainClock.advanceTimeBy(50)
      composeTestRule.onNodeWithTag(SEARCH_CHATS_OPEN_GROUP_TAG).performClick()
      composeTestRule.onNodeWithTag(SEARCH_CHATS_OPEN_PAIR_TAG).performClick()
    } finally {
      composeTestRule.mainClock.autoAdvance = true
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag(GROUP_CHAT_STUB_TAG).assertIsDisplayed()
    pressBack()
    composeTestRule.onNodeWithTag(SEARCH_CHATS_STUB_TAG).assertIsDisplayed()
  }

  @Test
  fun anOpenAction_staysOpenWhenSwitchingTabsAndBack() {
    select(Tab.CHATS)
    composeTestRule.onNodeWithTag(TabAction.SEARCH_CHATS.tag).performClick()

    select(Tab.EVENTS)
    composeTestRule.onNodeWithTag(Tab.EVENTS.screenTag).assertIsDisplayed()
    assertNoActionShown()
    select(Tab.CHATS)

    composeTestRule.onNodeWithTag(TabAction.SEARCH_CHATS.screenTag).assertIsDisplayed()
  }

  private companion object {
    const val SEARCH_CHATS_STUB_TAG = "search_chats_stub"
    const val SEARCH_CHATS_BACK_TAG = "search_chats_stub_back"
    const val SEARCH_CHATS_OPEN_GROUP_TAG = "search_chats_stub_group"
    const val SEARCH_CHATS_OPEN_PAIR_TAG = "search_chats_stub_pair"
    const val GROUP_CHAT_STUB_TAG = "group_chat_stub"
    const val ONE_TO_ONE_STUB_TAG = "one_to_one_stub"
  }
}
