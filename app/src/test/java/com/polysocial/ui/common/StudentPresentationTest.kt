// Contributors: OpenAI Codex (GPT-6.2 Sol, high; preserved student presentation tests, #475).
package com.polysocial.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class StudentPresentationTest {
  @Test
  fun initialsUseTheFirstAndLastNamesAndHaveAnUnavailableMarker() {
    assertEquals("JS", studentInitials("  Julia  Anna Schmid "))
    assertEquals("L", studentInitials("Léa"))
    assertEquals("?", studentInitials("  "))
  }

  @Test
  fun detailsOmitTheSeparatorWhenEitherFieldIsMissing() {
    assertEquals("IN · BA3", studentDetails("IN", "BA3"))
    assertEquals("IN", studentDetails("IN", ""))
    assertEquals("BA3", studentDetails(" ", "BA3"))
    assertEquals("", studentDetails("", ""))
  }
}
