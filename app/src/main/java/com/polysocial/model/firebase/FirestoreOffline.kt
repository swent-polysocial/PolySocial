// Contributors: Claude (Opus 5.5, Anthropic) (one offline check for every repository, #527);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.firebase

import com.google.firebase.firestore.FirebaseFirestoreException

/**
 * Whether this failure means Firestore's server couldn't be reached, so the user's way out is to
 * try again once the connection is back. It is the app's only offline check: every repository maps
 * it to its `NetworkError` (#527).
 *
 * Two codes count:
 * - `UNAVAILABLE`: no connection, or it dropped.
 * - `DEADLINE_EXCEEDED`: the server didn't answer in time, as on a slow or flaky connection. That
 *   is a network condition, not a refusal or a bug, so "Try again" is the right way out, not
 *   "something went wrong".
 *
 * Anything else, including null and an exception that isn't Firestore's, isn't offline.
 */
internal fun Exception?.isOffline(): Boolean =
    this is FirebaseFirestoreException &&
        (code == FirebaseFirestoreException.Code.UNAVAILABLE ||
            code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED)
