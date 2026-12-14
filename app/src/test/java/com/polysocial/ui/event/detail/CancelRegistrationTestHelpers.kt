// Contributors: Claude (Opus 5.5, Anthropic) (cancelling through the sheet in ViewModel tests,
// #390); Ayoub Fechtane (directed, reviewed and owns it).
package com.polysocial.ui.event.detail

/**
 * Cancels the registration as a student does since #390: tap "✓ Going", then confirm in the sheet.
 */
internal fun EventDetailViewModel.cancelThroughTheSheet() {
  onCancelRegistration()
  onConfirmCancelRegistration()
}
