// Contributors: Claude
package com.polysocial.ui.common

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Ink

/**
 * The Friends design's notice (Friends' failures, #361; Unsend's, #436, in both chats; Delete for
 * me's, #438): a dark snackbar with [message] and one [action] button, which calls [onAction]. It
 * stays until the screen removes it; accessibility services read it when it appears and can dismiss
 * it, which calls [onDismiss]. [tag] and [actionTag] tag the notice and its button.
 */
@Composable
fun NoticeSnackbar(
    message: String,
    action: String,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
    tag: String,
    actionTag: String,
    modifier: Modifier = Modifier,
) {
  Snackbar(
      modifier =
          modifier.testTag(tag).semantics {
            liveRegion = LiveRegionMode.Polite
            dismiss {
              onDismiss()
              true
            }
          },
      shape = RoundedCornerShape(12.dp),
      containerColor = Ink,
      contentColor = Bg,
      action = {
        TextButton(onClick = onAction, modifier = Modifier.testTag(actionTag)) {
          Text(action, style = screenTextStyle(13, 17f, FontWeight.Bold), color = Bg)
        }
      },
  ) {
    Text(message, style = screenTextStyle(13, 17f))
  }
}
