// Contributors: Claude
package com.polysocial.utils

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import com.polysocial.resources.C

// The profile photos a list's rows draw (#666), for the screens' unit and device tests.

/** A profile photo, `StudentAvatar`'s image, drawn inside the row tagged [rowTag]. */
fun profilePhotoIn(rowTag: String): SemanticsMatcher =
    hasTestTag(C.Tag.profile_photo).and(hasAnyAncestor(hasTestTag(rowTag)))

/**
 * Whether the row tagged [rowTag] draws a profile photo rather than the initials. It looks in the
 * unmerged tree: a row that is a button merges its children.
 */
fun SemanticsNodeInteractionsProvider.showsProfilePhotoIn(rowTag: String): Boolean =
    onAllNodes(profilePhotoIn(rowTag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
