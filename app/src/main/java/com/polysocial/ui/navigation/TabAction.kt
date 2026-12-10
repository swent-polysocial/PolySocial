// Contributors: OpenAI Codex (removed the deferred Events action, #381).
// Contributors: Claude (app bar actions from the Figma Events, Chats and Profile frames, #84).
// Contributors: Claude (Sonnet 5.5, Anthropic) (the Edit profile pencil removed, #495).
// Contributors: Gemini 4 Neon (high) (removed unused screenTag and placeholder KDoc once Search
// chats replaced the last action placeholder, #646), under Lucas Pinto Ricardo's supervision and
// approval.
package com.polysocial.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.polysocial.R
import com.polysocial.resources.C

/**
 * The action on the right of a tab's app bar, as in Figma. Each one opens a screen inside its tab.
 *
 * @property path Last segment of the action's route, below its tab's route (see [Tab.routeOf]).
 * @property icon Icon shown in the app bar.
 * @property label Content description of the action's icon.
 * @property tag Test tag of the action's app bar button.
 */
enum class TabAction(
    val path: String,
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
    val tag: String,
) {
  SEARCH_CHATS(
      "search",
      R.drawable.ic_search,
      R.string.action_search_chats,
      C.Tag.app_bar_action_search_chats,
  )
}
