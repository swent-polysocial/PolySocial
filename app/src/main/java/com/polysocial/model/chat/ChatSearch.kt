// Contributors: Gemini 4 Neon (high) (pure chat search filtering, #646), under Lucas Pinto
// Ricardo's supervision and approval.
package com.polysocial.model.chat

import com.polysocial.model.text.normalizedForSearch

/**
 * The text fields of a chat that client-side search checks (#646).
 *
 * @property title The event title (for a group chat) or friend's display name (for a one-to-one
 *   chat), or null while loading or unavailable so placeholder labels are never falsely matched.
 * @property participants First names of the other group members, empty for one-to-one chats. Group
 *   rows display first names only (`ChatRow.otherNames`), so search intentionally matches those
 *   rather than carrying extra full-name fields through `ChatsViewModel`.
 * @property latestMessage Text of the latest message, or null when the chat has none or the latest
 *   message was unsent.
 */
data class SearchableChat(
    val title: String?,
    val participants: List<String> = emptyList(),
    val latestMessage: String? = null,
)

/**
 * Whether [chat] matches [query], ignoring case and accents (#646). Every whitespace-separated word
 * in [query] must appear in at least one non-blank field of [chat] (title, participant name, or
 * latest message). A blank query matches every chat.
 */
fun matchesChatQuery(chat: SearchableChat, query: String): Boolean {
  val tokens = searchTokens(query)
  return tokens.isEmpty() || matchesTokens(chat, tokens)
}

/**
 * Keeps the entries of [items] whose [searchable] representation matches [query], preserving their
 * original order (#646). Filters only chats already loaded on the device, so it works offline and
 * issues no Firestore queries.
 */
fun <T> filterChats(items: List<T>, query: String, searchable: (T) -> SearchableChat): List<T> {
  val tokens = searchTokens(query)
  if (tokens.isEmpty()) return items
  return items.filter { matchesTokens(searchable(it), tokens) }
}

private fun matchesTokens(chat: SearchableChat, tokens: List<String>): Boolean {
  val fields = buildList {
    chat.title?.takeIf { it.isNotBlank() }?.let { add(it.normalizedForSearch()) }
    chat.participants.forEach { name -> if (name.isNotBlank()) add(name.normalizedForSearch()) }
    chat.latestMessage?.takeIf { it.isNotBlank() }?.let { add(it.normalizedForSearch()) }
  }
  if (fields.isEmpty()) return false
  return tokens.all { token -> fields.any { field -> field.contains(token) } }
}

private fun searchTokens(query: String): List<String> {
  val trimmed = query.trim()
  if (trimmed.isEmpty()) return emptyList()
  return trimmed.normalizedForSearch().split(WHITESPACE).filter { it.isNotEmpty() }
}

private val WHITESPACE = Regex("\\s+")
