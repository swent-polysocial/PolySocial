// Contributors: Claude
"use strict";

// A fake Cloud Storage shared by the Cloud Functions' unit tests (no emulator). This folder isn't
// deployed (firebase.json's functions "ignore").
const { backendError } = require("./fakeFirestore");

/**
 * A fake Cloud Storage (Admin SDK) whose default bucket holds the files `paths`, kept in the set
 * `files`, as the profile photo (#453) and the album's files (#425) use it:
 * `bucket().file(path).delete(options)` deletes one, failing with HTTP 404 when it is missing,
 * unless `ignoreNotFound` is set, as the Admin SDK does; `bucket().getFiles({ prefix })` answers
 * `[files]`, those whose path starts with `prefix`, in order. `onCall(call, failure)` runs before
 * each, with the call as text (`deleteFile:<path>`, `listFiles:<prefix>`) and the name a test fails
 * it by (`file-delete`, `file-list`), so a test can record the calls and make one throw.
 */
function fakeStorage(paths, onCall = () => {}) {
  const files = new Set(paths);
  const file = (name) => ({
    name,
    async delete(options = {}) {
      onCall(`deleteFile:${name}`, "file-delete");
      if (!files.has(name) && options.ignoreNotFound !== true) throw backendError(404);
      files.delete(name);
    },
  });
  const storage = {
    bucket: () => ({
      file,
      async getFiles({ prefix }) {
        onCall(`listFiles:${prefix}`, "file-list");
        return [[...files].filter((path) => path.startsWith(prefix)).sort().map(file)];
      },
    }),
  };
  return { storage, files };
}

module.exports = { fakeStorage };
