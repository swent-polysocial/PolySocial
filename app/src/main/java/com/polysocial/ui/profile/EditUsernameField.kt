// Contributors: OpenAI Codex (optional username editor from the approved #367 frames, #451).
package com.polysocial.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.polysocial.R
import com.polysocial.ui.common.screenTextStyle
import com.polysocial.ui.theme.Accent
import com.polysocial.ui.theme.AccentText
import com.polysocial.ui.theme.Border
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.Surface

@Composable
internal fun EditUsernameField(form: EditProfileState.Editing, onUsername: (String) -> Unit) {
  val label = stringResource(R.string.edit_profile_username)
  val message =
      form.usernameProblem?.let {
        stringResource(
            when (it) {
              EditProfileState.UsernameProblem.FORMAT -> R.string.edit_profile_username_format
              EditProfileState.UsernameProblem.RESERVED -> R.string.edit_profile_username_reserved
              EditProfileState.UsernameProblem.TAKEN -> R.string.edit_profile_username_taken
            }
        )
      }
  val shape = RoundedCornerShape(12.dp)
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(label, style = screenTextStyle(13, 16f, FontWeight.Bold), color = Ink)
    BasicTextField(
        value = form.username,
        onValueChange = onUsername,
        enabled = !form.locked,
        singleLine = true,
        textStyle = screenTextStyle(14, 18f).copy(color = Ink),
        keyboardOptions =
            KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
        modifier =
            Modifier.fillMaxWidth().testTag(EditProfileTags.USERNAME).semantics {
              contentDescription = label
              if (message != null) error(message)
            },
        decorationBox = { inner ->
          Row(
              Modifier.fillMaxWidth()
                  .heightIn(min = 44.dp)
                  .background(Surface, shape)
                  .border(1.dp, if (message != null) Accent else Border, shape)
                  .padding(horizontal = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
                stringResource(R.string.add_by_username_prefix),
                style = screenTextStyle(14, 18f),
                color = Ink,
            )
            Box(Modifier.weight(1f)) { inner() }
          }
        },
    )
    if (message != null) {
      Text(
          message,
          Modifier.testTag(EditProfileTags.USERNAME_ERROR),
          style = screenTextStyle(12, 15f, FontWeight.Bold),
          color = AccentText,
      )
    }
    Text(
        stringResource(R.string.add_by_username_hint),
        style = screenTextStyle(12, 15f),
        color = Ink2,
    )
  }
}
