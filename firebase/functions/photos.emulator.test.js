// Contributors: Claude
"use strict";

// Deletes album photos and events in the Firestore emulator and waits for the deletePhotoFiles and
// deleteEventPhotos triggers (#425), running in the Functions emulator, to delete the photos and
// their files in the Storage emulator. Run from the repository root (see the README):
// firebase emulators:exec --project demo-polysocial --only firestore,auth,functions,storage "node --test --test-concurrency=1 firebase/functions/*.emulator.test.js"
const { beforeEach, test } = require("node:test");
const assert = require("node:assert/strict");
const { getApp } = require("firebase-admin/app");
const { getStorage } = require("firebase-admin/storage");
const { deleteFilesOfDeletedPhoto, deletePhotosOfDeletedEvent } = require("./photos");
const {
  emulatorEnv,
  pathsIn,
  useTriggerEmulators,
  waitFor,
  waitUntil,
} = require("./testing/triggerEmulator");

const APP_NAME = "deletePhotoFiles";
emulatorEnv("FIREBASE_STORAGE_EMULATOR_HOST");
const database = useTriggerEmulators(APP_NAME);

/** The Admin SDK's Cloud Storage on the emulator, as the functions get it. */
function storage() {
  return getStorage(getApp(APP_NAME));
}

beforeEach(() => storage().bucket().deleteFiles());

/** An upload ID as the rules accept it (22 base64url characters), told apart by `name`. */
function uploadIdOf(name) {
  return name.padEnd(22, "x");
}

/** Stores the fictional event `eventId`, created by `organizer`. */
function seedEvent(eventId) {
  return database().doc(`events/${eventId}`).set({
    title: "Fictional study session",
    createdBy: "organizer",
    organizerIds: ["organizer"],
  });
}

/**
 * Stores the album photo `photoId` of `eventId` (`<uid>_<slot>`), as the app writes it (#424),
 * with its upload's `full.jpg` and `thumb.jpg`. Returns the document's data.
 */
async function seedPhoto(eventId, photoId, uploadId) {
  const data = {
    uploaderId: photoId.split("_")[0],
    uploadId,
    createdAt: new Date(),
    status: "ready",
    expiresAt: new Date(),
  };
  await database().doc(`events/${eventId}/photos/${photoId}`).set(data);
  for (const name of ["full.jpg", "thumb.jpg"]) {
    await storage()
      .bucket()
      .file(`albums/${eventId}/${photoId}/${uploadId}/${name}`)
      .save(Buffer.from("fictional jpeg"), { contentType: "image/jpeg" });
  }
  return data;
}

/** The sorted paths of every album file stored under `prefix`. */
async function filesIn(prefix = "albums/") {
  const [files] = await storage().bucket().getFiles({ prefix });
  return files.map((file) => file.name).sort();
}

/** The two files of the upload `uploadId` of the photo `photoId` of `eventId`. */
function filesOf(eventId, photoId, uploadId) {
  return ["full.jpg", "thumb.jpg"].map((name) => `albums/${eventId}/${photoId}/${uploadId}/${name}`);
}

test("deleting a photo deletes its upload's files, other photos keep theirs", async () => {
  await seedPhoto("e1", "u1_0", uploadIdOf("a"));
  await seedPhoto("e1", "u2_0", uploadIdOf("b"));

  // Its uploader deletes it (#424), as the TTL policy or an admin would.
  await database().doc("events/e1/photos/u1_0").delete();

  await waitFor(filesIn, filesOf("e1", "u2_0", uploadIdOf("b")));
});

// #421's PO review: a slot used again gets a new upload ID, and the old photo's cleanup deletes
// only its own upload's folder, whether it runs before or after the new upload, or again later.
test("a slot used again keeps its new files however late the old photo's cleanup runs", async () => {
  const old = await seedPhoto("e1", "u1_0", uploadIdOf("old"));

  await database().doc("events/e1/photos/u1_0").delete();
  // The student adds a new photo at once, which takes the freed slot with a new upload ID, while
  // the trigger for the old one runs.
  await seedPhoto("e1", "u1_0", uploadIdOf("new"));

  await waitFor(filesIn, filesOf("e1", "u1_0", uploadIdOf("new")));
  // A late delivery of the old photo's deletion, as a retry would run it, finds nothing of it.
  await deleteFilesOfDeletedPhoto({
    eventId: "e1",
    photoId: "u1_0",
    deleted: old,
    storage: storage(),
    logger: { error() {}, warn() {} },
  });
  assert.deepEqual(await filesIn(), filesOf("e1", "u1_0", uploadIdOf("new")));
  assert.equal((await database().doc("events/e1/photos/u1_0").get()).get("uploadId"), uploadIdOf("new"));
});

test("cancelling an event deletes its photos, then their files; other events' are kept", async () => {
  await seedEvent("cancelled");
  await seedPhoto("cancelled", "u1_0", uploadIdOf("a"));
  await seedPhoto("cancelled", "u2_3", uploadIdOf("b"));
  await seedEvent("kept");
  await seedPhoto("kept", "u1_0", uploadIdOf("c"));

  await database().doc("events/cancelled").delete();

  await waitFor(() => pathsIn(database(), "photos"), ["events/kept/photos/u1_0"]);
  await waitFor(filesIn, filesOf("kept", "u1_0", uploadIdOf("c")));
});

// A failed run, then retried, as the trigger's retry does: the work is called directly, on photos
// under an event that was never stored, so the deployed deleteEventPhotos itself doesn't run, and
// deletePhotoFiles deletes the files of what the retry deletes. A run stopped after a full batch is
// covered with fakes (photos.test.js).
test("a failed run deletes nothing, and the retry deletes the photos, then their files", async () => {
  const db = database();
  await seedPhoto("cancelled", "u1_0", uploadIdOf("a"));
  await seedPhoto("cancelled", "u2_0", uploadIdOf("b"));
  await seedPhoto("still-on", "u1_0", uploadIdOf("c"));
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
  assert.equal((await filesIn()).length, 6);
  assert.deepEqual(logs, [["deleteEventPhotos failed", { code: 14 }]]);

  await deletePhotosOfDeletedEvent({ eventId: "cancelled", db, logger });

  assert.deepEqual(await pathsIn(db, "photos"), ["events/still-on/photos/u1_0"]);
  await waitFor(filesIn, filesOf("still-on", "u1_0", uploadIdOf("c")));
});

// The demo seed script deletes its events and writes them back under the same IDs and organizers
// (#328 review): a photo under the event written back belongs to it.
test("an event written again under its ID keeps its new photos and their files", async () => {
  await seedEvent("again");
  await seedPhoto("again", "u1_0", uploadIdOf("old"));
  await seedEvent("gone");
  await seedPhoto("gone", "u1_0", uploadIdOf("gone"));

  await database().doc("events/again").delete();
  await seedEvent("again");
  await seedPhoto("again", "u2_0", uploadIdOf("new"));
  await database().doc("events/gone").delete();

  // Wait for the later deletion's triggers, then give the earlier ones a margin to run too. The
  // old photo may be gone or kept, depending on whether its trigger ran before the event came
  // back; the new one and its files must stay.
  await waitUntil(filesIn, (left) => !left.some((path) => path.startsWith("albums/gone/")));
  await new Promise((resolve) => setTimeout(resolve, 1000));
  assert.ok((await pathsIn(database(), "photos")).includes("events/again/photos/u2_0"));
  const left = await filesIn("albums/again/u2_0/");
  assert.deepEqual(left, filesOf("again", "u2_0", uploadIdOf("new")));
});
