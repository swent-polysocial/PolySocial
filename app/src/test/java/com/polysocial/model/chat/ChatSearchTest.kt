// Contributors: Gemini 4 Neon (high) (tests for pure chat search filtering, #646), under Lucas
// Pinto Ricardo's supervision and approval.
package com.polysocial.model.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSearchTest {

  private val cineClub =
      SearchableChat(
          title = "Ciné-club: Dune",
          participants = listOf("Léa", "Tom", "Sara"),
          latestMessage = "Popcorn is on me!",
      )

  private val friendLea =
      SearchableChat(
          title = "Léa Martin",
          latestMessage = "On my way to Cœur de campus",
      )

  private val emptyChat =
      SearchableChat(title = null, participants = emptyList(), latestMessage = null)

  @Test
  fun blankQuery_matchesEverythingAndKeepsOrder() {
    val all = listOf(cineClub, friendLea, emptyChat)
    assertTrue(matchesChatQuery(emptyChat, ""))
    assertTrue(matchesChatQuery(emptyChat, "   \t  "))
    assertEquals(all, filterChats(all, "") { it })
    assertEquals(all, filterChats(all, "   ") { it })
  }

  @Test
  fun matchesTitle_ignoringCaseAndAccents() {
    assertTrue(matchesChatQuery(cineClub, "cine"))
    assertTrue(matchesChatQuery(cineClub, "DUNE"))
    assertTrue(matchesChatQuery(friendLea, "lea martin"))
  }

  @Test
  fun matchesParticipantsAndLatestMessage() {
    assertTrue(matchesChatQuery(cineClub, "sara"))
    assertTrue(matchesChatQuery(cineClub, "popcorn"))
    assertTrue(matchesChatQuery(friendLea, "coeur"))
  }

  @Test
  fun multiWordQuery_requiresEveryTokenAcrossFields() {
    assertTrue(matchesChatQuery(cineClub, "lea dune"))
    assertTrue(matchesChatQuery(cineClub, "tom popcorn"))
    assertFalse(matchesChatQuery(cineClub, "lea ski"))
  }

  @Test
  fun chatWithNoSearchableFields_neverMatchesNonBlankQuery() {
    assertFalse(matchesChatQuery(emptyChat, "group"))
    assertFalse(
        matchesChatQuery(
            SearchableChat(title = "  ", participants = listOf(" "), latestMessage = ""),
            "a",
        )
    )
  }

  @Test
  fun filterChats_preservesOriginalOrder() {
    val items = listOf("first" to cineClub, "second" to friendLea, "third" to emptyChat)

    val matched = filterChats(items, "lea") { it.second }

    assertEquals(listOf("first", "second"), matched.map { it.first })
  }

  @Test
  fun combiningMarkOnlyQuery_matchesEverything() {
    val titleOnly = SearchableChat(title = "Study group")
    assertTrue(matchesChatQuery(titleOnly, "\u0301"))
    assertEquals(listOf(titleOnly), filterChats(listOf(titleOnly), "\u0301") { it })
  }

  @Test
  fun titleOnlyDefaults_matchesTitle() {
    val titleOnly = SearchableChat(title = "Study group")
    assertTrue(matchesChatQuery(titleOnly, "study"))
  }
}
