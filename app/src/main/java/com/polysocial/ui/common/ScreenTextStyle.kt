// Contributors: OpenAI Codex (GPT-6.2 Sol, high; moved shared screen typography, #475).
// Contributors: OpenAI Codex (the original Privacy screen typography).
package com.polysocial.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp

// Preserve the Figma sizes and line heights while inheriting the app's font family.
@Composable
internal fun screenTextStyle(
    size: Int,
    lineHeight: Float,
    weight: FontWeight = FontWeight.Normal,
): TextStyle =
    MaterialTheme.typography.bodyMedium.copy(
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        fontWeight = weight,
        lineHeightStyle =
            LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
