// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared student UI primitives, #475).
// Contributors: OpenAI Codex (display optional bios at either visibility setting, #449).
// Contributors: Claude Opus 5.5 (moved the scanned student's card out of Scan a friend's code so
// the group member's profile shares it, #368); Konstantinos Perdikeas (directed, reviewed and owns
// it).
// Contributors: Claude (Opus 5.5, Anthropic) (Figma review fixes, #449).
// Contributors: OpenAI Codex (optional username beneath the name, #451).
// Contributors: Claude (Opus 5.5, Anthropic) (Figma review fixes, #451).
package com.polysocial.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polysocial.R
import com.polysocial.model.user.PublicProfile
import com.polysocial.resources.C
import com.polysocial.ui.theme.Border
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.Success
import com.polysocial.ui.theme.SuccessSoft

/**
 * A student's public profile as Figma "Scanned student · Public profile" draws it: their [photo]
 * (#453) or initials, name, optional username, section and year, optional bio, then interests (none
 * shown when they chose none). Shared by Scan a friend's code (#359), a group member's profile
 * (#368), My profile (#495) and the friend card. The bio and photo remain visible for both public
 * and private profiles (#449, #453).
 */
@Composable
fun StudentProfileCard(
    profile: PublicProfile,
    modifier: Modifier = Modifier,
    photo: ShownPhoto? = null,
) {
  Column(modifier) {
    ProfileHeader(profile, photo)
    profile.bio
        ?.takeIf { it.isNotBlank() }
        ?.let { bio ->
          Spacer(Modifier.height(16.dp))
          Text(
              bio,
              color = Ink,
              style = screenTextStyle(14, 20f),
              modifier = Modifier.testTag(C.Tag.student_profile_bio),
          )
        }
    Spacer(Modifier.height(if (profile.bio.isNullOrBlank()) 30.dp else 16.dp))
    ProfileInterests(profile)
  }
}

@Composable
private fun ProfileHeader(profile: PublicProfile, photo: ShownPhoto?) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    StudentAvatar(photo, Modifier.size(60.dp).background(SuccessSoft, CircleShape)) {
      Text(
          studentInitials(profile.displayName),
          color = Success,
          style = screenTextStyle(20, 16.4f, FontWeight.Bold),
      )
    }
    Spacer(Modifier.width(14.dp))
    Column {
      Text(
          profile.displayName,
          color = Ink,
          style = screenTextStyle(22, 27.7f, FontWeight.ExtraBold),
          modifier = Modifier.testTag(C.Tag.student_profile_name).semantics { heading() },
      )
      profile.username
          ?.takeIf { it.isNotBlank() }
          ?.let { name ->
            Text(
                stringResource(R.string.profile_username_handle, name),
                color = Ink2,
                style = screenTextStyle(13, 17f),
                modifier = Modifier.testTag(C.Tag.student_profile_username),
            )
          }
      Text(
          studentDetails(profile.section, profile.year),
          color = Ink2,
          style = screenTextStyle(14, 18f),
          modifier = Modifier.testTag(C.Tag.student_profile_details),
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileInterests(profile: PublicProfile) {
  val interests = profile.interests.mapNotNull(::interestLabel)
  if (interests.isEmpty()) return
  Text(
      stringResource(R.string.scan_friend_interests),
      color = Ink,
      style = screenTextStyle(16, 20f, FontWeight.Bold),
  )
  Spacer(Modifier.height(8.dp))
  FlowRow(
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    for (interest in interests) {
      Text(
          stringResource(interest),
          color = Ink,
          style = screenTextStyle(13, 16.4f, FontWeight.SemiBold),
          modifier =
              Modifier.heightIn(min = 32.dp)
                  .border(1.dp, Border, RoundedCornerShape(16.dp))
                  .padding(horizontal = 13.dp, vertical = 8.dp)
                  .testTag(C.Tag.student_profile_interest),
      )
    }
  }
}
