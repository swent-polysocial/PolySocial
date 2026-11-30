// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared outlined Material action, #475).
package com.polysocial.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.polysocial.ui.theme.Border
import com.polysocial.ui.theme.Ink

/**
 * A Material action with the app's 1 dp outline and default ink. The caller supplies its layout and
 * label. Some actions use a filled disabled treatment, while others keep their outline.
 */
@Composable
internal fun OutlinedActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(contentColor = Ink),
    outlineWhenDisabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
  OutlinedButton(
      onClick = onClick,
      modifier = modifier,
      enabled = enabled,
      shape = shape,
      colors = colors,
      border = if (enabled || outlineWhenDisabled) BorderStroke(1.dp, Border) else null,
      contentPadding = contentPadding,
      content = content,
  )
}
