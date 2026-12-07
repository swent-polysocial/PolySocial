// Contributors: Claude
"use strict";

// Unit tests with fakes, no emulator: node firebase/functions/photos.test.js
const { test } = require("node:test");
const assert = require("node:assert/strict");
const {
  deleteFilesOfDeletedPhoto,
  deletePhotosOfDeletedEvent,
  uploadFolder,
} = require("./photos");
const { backendError, fakeFirestore, fakeLogger } = require("./testing/fakeFirestore");
const { MAX_BATCH_WRITES } = require("./registrations");
const { fakeStorage } = require("./testing/fakeStorage");
const { numbered } = require("./testing/paths");

/** Two upload IDs as the rules accept them: 22 base64url characters. */
const OLD_UPLOAD = "old-upload".padEnd(22, "x");
const NEW_UPLOAD = "new-upload".padEnd(22, "y");

/** The files of the upload `uploadId` of the photo `photoId` of `eventId`, as the app writes them. */
function filesOf(eventId, photoId, uploadId) {
  return ["full.jpg", "thumb.jpg"].map((name) => `albums/${eventId}/${photoId}/${uploadId}/${name}`);
}

/** The photo `u1_0` of `e1`, deleted, as deletePhotoFiles gets it. */
const DELETED_PHOTO = {
  eventId: "e1",
  photoId: "u1_0",
  deleted: { uploaderId: "u1", uploadId: OLD_UPLOAD, status: "ready" },
};

// ---- deletePhotoFiles ----

test("an upload's folder is under its event, its photo and its upload ID", () => {
  assert.equal(uploadFolder("e1", "u1_0", OLD_UPLOAD), `albums/e1/u1_0/${OLD_UPLOAD}/`);
});

// #421's PO review: deleting a photo frees its slot, and a new photo in it gets a new upload ID.
// However late the old document's cleanup runs, or however often it is retried, the new files stay.
test("a deleted photo loses only its own upload's files; a new upload in its slot keeps its own", async () => {
  const kept = [
    ...filesOf("e1", "u1_0", NEW_UPLOAD),
    ...filesOf("e1", "u1_1", OLD_UPLOAD),
    ...filesOf("e2", "u1_0", OLD_UPLOAD),
    "profilePhotos/u1.jpg",
  ];
  const { storage, files } = fakeStorage([...filesOf("e1", "u1_0", OLD_UPLOAD), ...kept]);
  const { logger, logs } = fakeLogger();

  await deleteFilesOfDeletedPhoto({ ...DELETED_PHOTO, storage, logger });
  assert.deepEqual([...files], kept);

  // A retry, or the run after deleteAccount deleted the files itself, finds nothing: no error.
  await deleteFilesOfDeletedPhoto({ ...DELETED_PHOTO, storage, logger });
  assert.deepEqual([...files], kept);
  assert.deepEqual(logs, []);
});

test("an upload that stopped after its thumbnail loses that file", async () => {
  const [full, thumb] = filesOf("e1", "u1_0", OLD_UPLOAD);
  const { storage, files } = fakeStorage([thumb]);
  await deleteFilesOfDeletedPhoto({ ...DELETED_PHOTO, storage, logger: fakeLogger().logger });
  assert.equal(files.size, 0);
  assert.ok(!files.has(full));
});

// deleteAccount and the trigger may both delete one photo's files, and a retry may overlap a run.
test("a file deleted by another run between the listing and its deletion is not an error", async () => {
  const [full, thumb] = filesOf("e1", "u1_0", OLD_UPLOAD);
  const stored = fakeStorage([full, thumb], (call) => {
    if (call === `deleteFile:${full}`) stored.files.delete(full);
  });
  const { logger, logs } = fakeLogger();

  await deleteFilesOfDeletedPhoto({ ...DELETED_PHOTO, storage: stored.storage, logger });

  assert.equal(stored.files.size, 0);
  assert.deepEqual(logs, []);
});

// The rules never store such a document, and Firestore always sends the deleted one. Without its
// upload ID the folder is unknown, and the slot's whole folder may hold a new photo's files.
test("a deleted photo without a valid upload ID deletes nothing and warns, without IDs", async () => {
  for (const deleted of [
    undefined,
    { uploaderId: "u1" },
    { uploaderId: "u1", uploadId: 42 },
    { uploaderId: "u1", uploadId: "" },
    { uploaderId: "u1", uploadId: OLD_UPLOAD.slice(1) },
    { uploaderId: "u1", uploadId: `../${OLD_UPLOAD.slice(3)}` },
  ]) {
    const stored = filesOf("e1", "u1_0", NEW_UPLOAD);
    const calls = [];
    const { storage, files } = fakeStorage(stored, (call) => calls.push(call));
    const { logger, logs } = fakeLogger();

    await deleteFilesOfDeletedPhoto({ ...DELETED_PHOTO, deleted, storage, logger });

    assert.deepEqual(calls, [], JSON.stringify(deleted));
    assert.deepEqual([...files], stored);
    assert.deepEqual(logs, [
      ["warn", "deletePhotoFiles photo without its upload folder", { code: "invalid-photo" }],
    ]);
  }
});

test("a failed list or delete is thrown again, logs only its code, and the retry finishes", async () => {
  for (const failing of ["file-list", "file-delete"]) {
    let failed = false;
    const { storage, files } = fakeStorage(filesOf("e1", "u1_0", OLD_UPLOAD), (call, failure) => {
      if (failure === failing && !failed) {
        failed = true;
        throw backendError(503);
      }
    });
    const { logger, logs } = fakeLogger();

    await assert.rejects(deleteFilesOfDeletedPhoto({ ...DELETED_PHOTO, storage, logger }), {
      code: 503,
    });
    assert.ok(files.size > 0, failing);
    assert.deepEqual(logs, [["error", "deletePhotoFiles failed", { code: 503 }]], failing);
    const logged = JSON.stringify(logs);
    assert.ok(!logged.includes("e1") && !logged.includes("u1"), "no event or uid is logged");

    // The trigger's retry finishes the job.
    await deleteFilesOfDeletedPhoto({ ...DELETED_PHOTO, storage, logger });
    assert.equal(files.size, 0, failing);
  }
});

// ---- deleteEventPhotos ----

/** The deleted event's data, as the trigger gets it: its organizer's UID. */
const DELETED_EVENT = { createdBy: "organizer" };

test("a cancelled event's photo documents are deleted, its other data and other events' are kept", async () => {
  const { db, documents } = fakeFirestore([
    "events/e1/photos/u1_0",
    "events/e1/photos/u2_3",
    "events/e1/attendees/u1",
    "events/e1/checkIns/u1",
    "events/e2",
    "events/e2/photos/u1_0",
  ]);
  const { logger, logs } = fakeLogger();

  await deletePhotosOfDeletedEvent({ eventId: "e1", deleted: DELETED_EVENT, db, logger });

  // The registrations and check-ins are deleteEventRegistrations' job.
  assert.deepEqual([...documents], [
    "events/e1/attendees/u1",
    "events/e1/checkIns/u1",
    "events/e2",
    "events/e2/photos/u1_0",
  ]);
  assert.deepEqual(logs, []);
});

// The demo seed script deletes its events and writes them back under the same IDs and organizers
// (#328 review): what is under the event written back belongs to it.
test("an event its organizer wrote again before the trigger runs keeps its photos", async () => {
  const paths = ["events/e1", "events/e1/photos/u1_0"];
  const { db, documents, state } = fakeFirestore(paths, {}, { "events/e1": DELETED_EVENT });

  await deletePhotosOfDeletedEvent({
    eventId: "e1", deleted: DELETED_EVENT, db, logger: fakeLogger().logger,
  });

  assert.deepEqual([...documents], paths);
  assert.equal(state.commits, 0);
});

test("a failure is thrown again, logs only its code, and the retry finishes", async () => {
  const { db, documents, state } = fakeFirestore(["events/e1/photos/u1_0"]);
  state.failCommit = backendError(14);
  const { logger, logs } = fakeLogger();

  await assert.rejects(deletePhotosOfDeletedEvent({ eventId: "e1", db, logger }), { code: 14 });
  assert.equal(documents.size, 1);
  assert.deepEqual(logs, [["error", "deleteEventPhotos failed", { code: 14 }]]);
  const logged = JSON.stringify(logs);
  assert.ok(!logged.includes("e1") && !logged.includes("u1"), "no event or uid is logged");

  // The trigger's retry finishes the job.
  await deletePhotosOfDeletedEvent({ eventId: "e1", db, logger });
  assert.equal(documents.size, 0);
});

test("a run stopped after its first batch is thrown again, and the retry deletes the rest", async () => {
  const { db, documents, state } = fakeFirestore(
    numbered("events/e1/photos/u", MAX_BATCH_WRITES + 1).map((path) => `${path}_0`),
  );
  state.onCommit = () => {
    state.onCommit = null;
    state.failCommit = backendError(14);
  };
  const { logger, logs } = fakeLogger();

  await assert.rejects(deletePhotosOfDeletedEvent({ eventId: "e1", db, logger }), { code: 14 });
  assert.equal(documents.size, 1);
  assert.deepEqual(logs, [["error", "deleteEventPhotos failed", { code: 14 }]]);

  await deletePhotosOfDeletedEvent({ eventId: "e1", db, logger });
  assert.equal(documents.size, 0);
});

test("a cancelled event's photos lose their files through deletePhotoFiles", async () => {
  const photos = {
    "events/e1/photos/u1_0": { uploaderId: "u1", uploadId: OLD_UPLOAD },
    "events/e1/photos/u2_0": { uploaderId: "u2", uploadId: NEW_UPLOAD },
  };
  const { db, documents } = fakeFirestore(Object.keys(photos), {}, photos);
  const { storage, files } = fakeStorage([
    ...filesOf("e1", "u1_0", OLD_UPLOAD),
    ...filesOf("e1", "u2_0", NEW_UPLOAD),
    ...filesOf("e2", "u1_0", OLD_UPLOAD),
  ]);
  const { logger, logs } = fakeLogger();

  await deletePhotosOfDeletedEvent({ eventId: "e1", deleted: DELETED_EVENT, db, logger });
  // Firestore then runs deletePhotoFiles once for each photo the first trigger deleted.
  for (const [path, deleted] of Object.entries(photos).filter(([path]) => !documents.has(path))) {
    const [, eventId, , photoId] = path.split("/");
    await deleteFilesOfDeletedPhoto({ eventId, photoId, deleted, storage, logger });
  }

  assert.equal(documents.size, 0);
  assert.deepEqual([...files], filesOf("e2", "u1_0", OLD_UPLOAD));
  assert.deepEqual(logs, []);
});
