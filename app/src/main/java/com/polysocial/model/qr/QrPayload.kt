// Contributors: Claude Opus 5.5 (drafted the QR payload format and parser, #337; shared the ID
// check with friendships, #357); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.qr

/**
 * What a scanned PolySocial QR code asks for. The app writes only these two forms:
 * - `polysocial://friend/{uid}`: a student's own code, shown on their profile;
 * - `polysocial://checkin/{eventId}/{token}`: an event's entrance code.
 *
 * Anything else, including a web link, another app's code or a damaged scan, is [Invalid], so the
 * screens show one "not a PolySocial code" message and nothing unchecked reaches Firestore.
 */
sealed interface QrPayload {
  data class Friend(val uid: String) : QrPayload

  data class CheckIn(val eventId: String, val token: String) : QrPayload

  data object Invalid : QrPayload
}

/**
 * The longest ID or token a code may hold: Firebase Auth's maximum UID length. Generated UIDs (28)
 * and Firestore auto-IDs (20) are shorter.
 */
const val MAX_QR_ID_LENGTH = 128

private const val SCHEME = "polysocial://"
private const val FRIEND = "friend"
private const val CHECKIN = "checkin"

/**
 * One ID or token: letters, digits, `-` and `_`. This covers Firebase UIDs, Firestore auto-IDs and
 * the `demo-` IDs, and rules out `/`, `.`/`..`, spaces and percent-encoding.
 */
private val QR_ID = Regex("[A-Za-z0-9_-]{1,$MAX_QR_ID_LENGTH}")

/**
 * Firestore reserves document IDs of this form, so no code may carry one. Shared, so that the other
 * document IDs the app builds are checked against the same pattern.
 */
internal val RESERVED_ID = Regex("__.*__")

/**
 * Whether [text] is an ID a code may carry. `friendshipId` checks both UIDs with it too, since a
 * friend's UID arrives in a scanned friend code.
 */
internal fun isQrId(text: String) = QR_ID.matches(text) && !RESERVED_ID.matches(text)

/**
 * Reads a scanned code. Only surrounding whitespace, as Kotlin's `trim()` defines it, is ignored
 * (scanners can add a newline or a group separator); the scheme and host must be exactly lowercase,
 * and a query, fragment, trailing slash or extra segment makes the code [QrPayload.Invalid].
 */
fun parseQrPayload(raw: String): QrPayload {
  val text = raw.trim()
  if (!text.startsWith(SCHEME)) return QrPayload.Invalid
  val segments = text.removePrefix(SCHEME).split('/')
  val ids = segments.drop(1)
  if (!ids.all(::isQrId)) return QrPayload.Invalid
  return when {
    segments[0] == FRIEND && ids.size == 1 -> QrPayload.Friend(ids[0])
    segments[0] == CHECKIN && ids.size == 2 -> QrPayload.CheckIn(ids[0], ids[1])
    else -> QrPayload.Invalid
  }
}

/**
 * The code a student shows on their profile, or `null` for a UID [parseQrPayload] would refuse, so
 * the screen can show an error instead of a code nobody can scan.
 */
fun friendQrPayload(uid: String): String? = if (isQrId(uid)) "$SCHEME$FRIEND/$uid" else null

/**
 * The entrance code an organizer shows for the event [eventId] (#468), with the stored [token], or
 * `null` when either can't be a QR ID, so the screen shows its error instead of a code nobody can
 * scan.
 */
fun checkInQrPayload(eventId: String, token: String): String? =
    if (isQrId(eventId) && isQrId(token)) "$SCHEME$CHECKIN/$eventId/$token" else null
