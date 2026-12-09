// Contributors: Gemini 4 Neon (high) (tests for shared search normalization, #646), under Lucas
// Pinto Ricardo's supervision and approval.
package com.polysocial.model.text

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchNormalizationTest {

  @Test
  fun stripsAccentsAndLowercases() {
    assertEquals("cafe balelec", "Café Balélec".normalizedForSearch())
    assertEquals("lea", "LÉA".normalizedForSearch())
  }

  @Test
  fun spellsOutUndecomposedLetters() {
    assertEquals("coeur", "Cœur".normalizedForSearch())
    assertEquals("aether", "Æther".normalizedForSearch())
    assertEquals("strasse", "Straße".normalizedForSearch())
    assertEquals("soren", "Søren".normalizedForSearch())
  }

  @Test
  fun preservesEmptyAndPlainAscii() {
    assertEquals("", "".normalizedForSearch())
    assertEquals("cs-311 study", "CS-311 Study".normalizedForSearch())
  }
}
