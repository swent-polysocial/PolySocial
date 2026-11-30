// Contributors: Claude
"use strict";

// Document paths for the Cloud Functions' tests (unit and emulator). This folder isn't deployed
// (firebase.json's functions "ignore").

/** `count` paths `${prefix}0`, `${prefix}1`… */
function numbered(prefix, count) {
  return Array.from({ length: count }, (_, i) => `${prefix}${i}`);
}

module.exports = { numbered };
