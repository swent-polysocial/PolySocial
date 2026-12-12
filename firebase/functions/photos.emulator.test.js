// Contributors: Claude
"use strict";

// Deletes album photos and events in the Firestore emulator and waits for the deletePhotoFiles and
// deleteEventPhotos triggers (#425), running in the Functions emulator, to delete the photos and
// their files in the Storage emulator. Run from the repository root (see docs/Operations.md):
// firebase emulators:exec --project demo-polysocial --only firestore,auth,functions,storage "node --test --test-concurrency=1 firebase/functions/*.emulator.test.js"
const { beforeEach, test } = require("node:test");
const assert = require("node:assert/strict");
const { getApp } = require("firebase-admin/app");
const { getStorage } = require("firebase-admin/storage");
const { deleteFilesOfDeletedPhoto, deletePhotosOfDeletedEvent } = require("./photos");
const {
  emulatorEnv,
  filesIn,
  pathsIn,
  seedAlbumPhoto,
  useTriggerEmulators,
  waitFor,
  waitUntil,
} = require("./testing/triggerEmulator");
const { albumFiles, uploadIdOf } = require("./testing/paths");

const APP_NAME = "deletePhotoFiles";
emulatorEnv("FIREBASE_STORAGE_EMULATOR_HOST");
const database = useTriggerEmulators(APP_NAME);

/** The Admin SDK's Cloud Storage on the emulator, as the functions get it. */
function storage() {
  return getStorage(getApp(APP_NAME));
}

beforeEach(() => storage().bucket().deleteFiles());

/** Stores the fictional event `eventId`, created by `organizer`. */
function seedEvent(eventId) {
  return database().doc(`events/${eventId}`).set({
    title: "Fictional study session",
    createdBy: "organizer",
    organizerIds: ["organizer"],
  });
}

test("deleting a photo deletes its upload's files, other photos keep theirs", async () => {
  await seedAlbumPhoto(database(), storage(), "e1", "u1_0", "u1", uploadIdOf("a"));
  await seedAlbumPhoto(database(), storage(), "e1", "u2_0", "u2", uploadIdOf("b"));

  // Its uploader deletes it (#424), as the TTL policy or an admin would.
  await database().doc("events/e1/photos/u1_0").delete();

  await waitFor(() => filesIn(storage()), albumFiles("e1", "u2_0", uploadIdOf("b")));
});

// #421's PO review: a slot used again gets a new upload ID, and the old photo's cleanup deletes
// only its own upload's folder, whether it runs before or after the new upload, or again later.
test("a slot used again keeps its new files however late the old photo's cleanup runs", async () => {
  await seedAlbumPhoto(database(), storage(), "e1", "u1_0", "u1", uploadIdOf("old"));
  // The deleted document's data, as the trigger gets it.
  const old = (await database().doc("events/e1/photos/u1_0").get()).data();

  await database().doc("events/e1/photos/u1_0").delete();
  // The student adds a new photo at once, which takes the freed slot with a new upload ID, while
  // the trigger for the old one runs.
  await seedAlbumPhoto(database(), storage(), "e1", "u1_0", "u1", uploadIdOf("new"));

  await waitFor(() => filesIn(storage()), albumFiles("e1", "u1_0", uploadIdOf("new")));
  // A late delivery of the old photo's deletion, as a retry would run it, finds nothing of it.
  await deleteFilesOfDeletedPhoto({
    eventId: "e1",
    photoId: "u1_0",
    deleted: old,
    storage: storage(),
    logger: { error() {}, warn() {} },
  });
  assert.deepEqual(await filesIn(storage()), albumFiles("e1", "u1_0", uploadIdOf("new")));
  assert.equal((await database().doc("events/e1/photos/u1_0").get()).get("uploadId"), uploadIdOf("new"));
});

test("cancelling an event deletes its photos, then their files; other events' are kept", async () => {
  await seedEvent("cancelled");
  await seedAlbumPhoto(database(), storage(), "cancelled", "u1_0", "u1", uploadIdOf("a"));
  await seedAlbumPhoto(database(), storage(), "cancelled", "u2_3", "u2", uploadIdOf("b"));
  await seedEvent("kept");
  await seedAlbumPhoto(database(), storage(), "kept", "u1_0", "u1", uploadIdOf("c"));

  await database().doc("events/cancelled").delete();

  await waitFor(() => pathsIn(database(), "photos"), ["events/kept/photos/u1_0"]);
  await waitFor(() => filesIn(storage()), albumFiles("kept", "u1_0", uploadIdOf("c")));
});

// A failed run, then retried, as the trigger's retry does: the work is called directly, on photos
// under an event that was never stored, so the deployed deleteEventPhotos itself doesn't run, and
// deletePhotoFiles deletes the files of what the retry deletes. A run stopped after a full batch is
// covered with fakes (photos.test.js).
test("a failed run deletes nothing, and the retry deletes the photos, then their files", async () => {
  const db = database();
  await seedAlbumPhoto(db, storage(), "cancelled", "u1_0", "u1", uploadIdOf("a"));
  await seedAlbumPhoto(db, storage(), "cancelled", "u2_0", "u2", uploadIdOf("b"));
  await seedAlbumPhoto(db, storage(), "still-on", "u1_0", "u1", uploadIdOf("c"));
  const failing = new Proxy(db, {
    get(target, key) {
      if (key === "runTransaction") {
        return () => Promise.reject(Object.assign(new Error("Fictional failure"), { code: 14 }));
      }
      const value = Reflect.get(target, key);
      return typeof value === "function" ? value.bind(target) : value;
    },
  });
  const logs = [];
  const logger = { error: (...entry) => logs.push(entry) };

  await assert.rejects(
    deletePhotosOfDeletedEvent({ eventId: "cancelled", db: failing, logger }),
    { code: 14 },
  );
  assert.equal((await pathsIn(db, "photos")).length, 3);
  assert.equal((await filesIn(storage())).length, 6);
  assert.deepEqual(logs, [["deleteEventPhotos failed", { code: 14 }]]);

  await deletePhotosOfDeletedEvent({ eventId: "cancelled", db, logger });

  assert.deepEqual(await pathsIn(db, "photos"), ["events/still-on/photos/u1_0"]);
  await waitFor(() => filesIn(storage()), albumFiles("still-on", "u1_0", uploadIdOf("c")));
});

// The demo seed script deletes its events and writes them back under the same IDs and organizers
// (#328 review): a photo under the event written back belongs to it.
test("an event written again under its ID keeps its new photos and their files", async () => {
  await seedEvent("again");
  await seedAlbumPhoto(database(), storage(), "again", "u1_0", "u1", uploadIdOf("old"));
  await seedEvent("gone");
  await seedAlbumPhoto(database(), storage(), "gone", "u1_0", "u1", uploadIdOf("gone"));

  await database().doc("events/again").delete();
  await seedEvent("again");
  await seedAlbumPhoto(database(), storage(), "again", "u2_0", "u2", uploadIdOf("new"));
  await database().doc("events/gone").delete();

  // Wait for the later deletion's triggers, then give the earlier ones a margin to run too. The
  // old photo may be gone or kept, depending on whether its trigger ran before the event came
  // back; the new one and its files must stay.
  await waitUntil(
    () => filesIn(storage()),
    (left) => !left.some((path) => path.startsWith("albums/gone/")),
  );
  await new Promise((resolve) => setTimeout(resolve, 1000));
  assert.ok((await pathsIn(database(), "photos")).includes("events/again/photos/u2_0"));
  const left = await filesIn(storage(), "albums/again/u2_0/");
  assert.deepEqual(left, albumFiles("again", "u2_0", uploadIdOf("new")));
});
