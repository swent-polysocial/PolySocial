// Contributors: Claude
"use strict";

// Paths and IDs for the Cloud Functions' tests (unit and emulator). This folder isn't deployed
// (firebase.json's functions "ignore").

/** `count` paths `${prefix}0`, `${prefix}1`… */
function numbered(prefix, count) {
  return Array.from({ length: count }, (_, i) => `${prefix}${i}`);
}

/** An upload ID as the rules accept it (22 base64url characters, #423), told apart by `name`. */
function uploadIdOf(name) {
  return `upload-${name}`.padEnd(22, "x");
}

/**
 * The paths of the files `names` of the upload `uploadId` of the album photo `photoId` of
 * `eventId`, by default the two the app writes.
 */
function albumFiles(eventId, photoId, uploadId, names = ["full.jpg", "thumb.jpg"]) {
  return names.map((name) => `albums/${eventId}/${photoId}/${uploadId}/${name}`);
}

module.exports = { albumFiles, numbered, uploadIdOf };
