// Contributors: Claude (Opus 5.5, Anthropic) and Konstantinos Perdikeas (original Friends input,
// #452); OpenAI Codex (adapted the input for Friends and Edit profile, #451).
// Contributors: Claude (Opus 5.5, Anthropic) (Figma review fixes, #451).
package com.polysocial.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.polysocial.R
import com.polysocial.ui.theme.Ink

/** A single-line username input with a fixed @ prefix and an optional keyboard search action. */
@Composable
internal fun UsernameField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    fieldDecoration: Modifier = Modifier,
    enabled: Boolean = true,
    prefixColor: Color = Ink,
    prefixSpacing: Dp = 0.dp,
    onSearch: (() -> Unit)? = null,
) {
  BasicTextField(
      value = value,
      onValueChange = onValueChange,
      enabled = enabled,
      singleLine = true,
      textStyle = screenTextStyle(14, 18f).copy(color = Ink),
      keyboardOptions =
          KeyboardOptions(
              autoCorrectEnabled = false,
              keyboardType = KeyboardType.Ascii,
              imeAction = if (onSearch == null) ImeAction.Default else ImeAction.Search,
          ),
      keyboardActions =
          if (onSearch == null) KeyboardActions.Default
          else KeyboardActions(onSearch = { onSearch() }),
      modifier = modifier.semantics { contentDescription = label },
      decorationBox = { inner ->
        Row(
            Modifier.fillMaxWidth().then(fieldDecoration),
            verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
              stringResource(R.string.username_prefix),
              style = screenTextStyle(14, 18f),
              color = prefixColor,
          )
          Box(Modifier.padding(start = prefixSpacing).weight(1f)) { inner() }
        }
      },
  )
}
