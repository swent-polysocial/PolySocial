// Contributors: OpenAI Codex (GPT-6.2 Sol, high; moved the shared header, #475).
// Contributors: Claude and OpenAI Codex (the group screens' original header).
package com.polysocial.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polysocial.R
import com.polysocial.ui.theme.Ink

/** A subpage’s Back control and accessible title. */
@Composable
internal fun SubpageHeader(@StringRes title: Int, tag: String, onBack: () -> Unit) {
  SubpageHeader(tag, onBack) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = Ink,
        modifier = Modifier.semantics { heading() },
    )
  }
}

/** The shared Back control with screen-specific header content. */
@Composable
internal fun SubpageHeader(tag: String, onBack: () -> Unit, content: @Composable () -> Unit) {
  Row(
      Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 6.dp, end = 20.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
        Modifier.size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onBack)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
      Icon(
          painterResource(R.drawable.ic_back),
          contentDescription = stringResource(R.string.event_detail_navigate_back),
          tint = Ink,
          modifier = Modifier.size(22.dp),
      )
    }
    content()
  }
}
