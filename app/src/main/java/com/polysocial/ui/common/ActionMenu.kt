// Contributors: Claude
package com.polysocial.ui.common

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Ink

/** One action of an [ActionMenu]: its [label], its test [tag], and [onClick], what it does. */
class ActionMenuItem(val label: String, val tag: String, val onClick: () -> Unit)

/**
 * The Friends design's menu (Friends' row options, #360; Unsend's, #436, in both chats; Delete for
 * me's, #438): [items] in bold 14/18 Ink on Bg, with 14 dp corners, while [expanded]. Choosing an
 * item calls [onDismissRequest], which closes the menu, then the item's action; an outside tap or
 * Back calls only [onDismissRequest]. Each caller keeps its own anchor, opening gesture and
 * [modifier] (for example a width).
 */
@Composable
fun ActionMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<ActionMenuItem>,
    modifier: Modifier = Modifier,
) {
  DropdownMenu(
      expanded = expanded,
      onDismissRequest = onDismissRequest,
      modifier = modifier,
      shape = RoundedCornerShape(14.dp),
      containerColor = Bg,
  ) {
    items.forEach { item ->
      DropdownMenuItem(
          text = {
            Text(item.label, style = screenTextStyle(14, 18f, FontWeight.Bold), color = Ink)
          },
          onClick = {
            onDismissRequest()
            item.onClick()
          },
          modifier = Modifier.testTag(item.tag),
      )
    }
  }
}
