// Contributors: OpenAI Codex (shared emulator setup and registration fixtures, #503).
// Contributors: Claude (the demo seed against the Firestore emulator, written test-first, #243;
// trimmed after review to what seeding and removing touch).
// Contributors: Claude (Opus 5.5, Anthropic) (Storage, the presenters' links and their removal,
// #663, and the previous run's late cleanups after seeding again, from Lucas's review of #684);
// Konstantinos Perdikeas (directed, reviewed and owns them).
"use strict";

// Seeds and removes the demo data in the Firestore and Storage emulators, with the Admin SDK as
// the script does. Run from the repository root (see docs/Operations.md):
// firebase emulators:exec --project demo-polysocial --only firestore,storage "node firebase/functions/scripts/seedDemo.emulator.test.js"
const { after, before, beforeEach, test } = require("node:test");
const assert = require("node:assert/strict");
const { deleteApp } = require("firebase-admin/app");
const { getStorage } = require("firebase-admin/storage");
const { clearEmulatorData, createEmulatorAdmin, emulatorHost } = require("../testing/emulatorAdmin");
const { deleteMessagesOfDeletedGroup } = require("../groups");
const { deleteFilesOfDeletedPhoto } = require("../photos");
const { buildDemoData, demoFiles, demoPaths, demoRun } = require("./demoData");
const { newUploadId, removeDemo, seedDemo } = require("./seedDemo");

const NOW = new Date("2026-11-09T09:00:00Z");
const BUCKET = "demo-polysocial.appspot.com";
// A fictional stand-in for the presenter's Firebase Auth UID.
const PRESENTER = "presenter-uid";
// Documents that aren't the demo's, such as a teammate's real test data, including the
// presenter's own profile and a friendship and chat between two real students.
const OTHERS = [
  "users/real-student",
  "events/real-event",
  "events/real-event/attendees/real-student",
  `users/${PRESENTER}`,
  `publicProfiles/${PRESENTER}`,
  `publicProfiles/${PRESENTER}/friends/real-student`,
  `friendships/${PRESENTER}~real-student`,
  `chats/${PRESENTER}~real-student`,
  `chats/${PRESENTER}~real-student/messages/m1`,
  `users/${PRESENTER}/readChats/${PRESENTER}~real-student`,
];
const OTHER_FILES = ["profilePhotos/real-student.jpg", "albums/real-event/real-student_0/u/thumb.jpg"];

emulatorHost("FIREBASE_STORAGE_EMULATOR_HOST");
let app;
let db;
let bucket;

before(() => {
  ({ app, db } = createEmulatorAdmin("seed-demo-test", { storageBucket: BUCKET }));
  bucket = getStorage(app).bucket();
});

after(async () => {
  if (app) await deleteApp(app);
});

beforeEach(async () => {
  await clearEmulatorData("firestore");
  await bucket.deleteFiles();
  await Promise.all(OTHERS.map((path) => db.doc(path).set({ kept: true })));
  await Promise.all(OTHER_FILES.map((path) => bucket.file(path).save(Buffer.from("kept"))));
});

async function existing(paths) {
  const snapshots = await Promise.all(paths.map((path) => db.doc(path).get()));
  return snapshots.filter((snapshot) => snapshot.exists).map((snapshot) => snapshot.ref.path);
}

async function existingFiles(paths) {
  const found = await Promise.all(paths.map(async (path) => ((await bucket.file(path).exists())[0] ? path : null)));
  return found.filter(Boolean);
}

/** The IDs of the run most tests seed, so they know its group paths and files. */
const RUN = demoRun(newUploadId);

/** Every path seeding writes in [run] with the presenter, whatever the time. */
const seededPaths = (run = RUN) =>
  buildDemoData({ now: NOW, run, presenters: [PRESENTER], geoPoint: () => null, timestamp: () => null, serverTime: () => null })
    .map((doc) => doc.path);

test("seeding writes every demo document and file, and leaves everything else alone", async () => {
  const written = await seedDemo(db, bucket, NOW, [PRESENTER], RUN);

  assert.deepEqual(await existing(seededPaths()), seededPaths());
  const files = demoFiles(RUN).map((file) => file.path);
  assert.deepEqual(await existingFiles(files), files);
  assert.deepEqual(written, { documents: seededPaths().length, files: files.length });
  const [metadata] = await bucket.file(files[0]).getMetadata();
  assert.equal(metadata.contentType, "image/jpeg");
  assert.deepEqual(await existing(OTHERS), OTHERS);
  for (const path of OTHERS) assert.deepEqual((await db.doc(path).get()).data(), { kept: true });
  assert.deepEqual(await existingFiles(OTHER_FILES), OTHER_FILES);
});

/** The presenter's markers on a demo one-to-one chat and on a demo group chat, as the app writes them. */
const PRESENTER_MARKERS = [
  `users/${PRESENTER}/readChats/demo-student-1~${PRESENTER}`,
  `users/${PRESENTER}/hiddenChats/demo-student-3~${PRESENTER}`,
  `users/${PRESENTER}/readGroupChats/demo-event-film~${RUN.groupIds["demo-group-film"]}`,
  `users/${PRESENTER}/hiddenGroupChats/demo-event-picnic~${RUN.groupIds["demo-group-picnic"]}`,
];

test("removing deletes the demo, the presenter's links and markers, and nothing else, without --presenter", async () => {
  await seedDemo(db, bucket, NOW, [PRESENTER], RUN);
  await Promise.all(PRESENTER_MARKERS.map((path) => db.doc(path).set({ createdAt: NOW })));

  await removeDemo(db, bucket);

  assert.deepEqual(await existing([...seededPaths(), ...PRESENTER_MARKERS]), []);
  assert.deepEqual(await existingFiles(demoFiles(RUN).map((file) => file.path)), []);
  assert.deepEqual(await existing(OTHERS), OTHERS);
  assert.deepEqual(await existingFiles(OTHER_FILES), OTHER_FILES);
});

/** The jam session's demo group in [run]. */
const jamGroup = (run) => `events/demo-event-jam/groups/${run.groupIds["demo-group-jam"]}`;

/** A real student going to the demo jam session and joining its group in [run], as the app writes it. */
async function realStudentJoinsTheJam(run) {
  await db.doc("events/demo-event-jam/attendees/real-student").set({ uid: "real-student" });
  await db.doc("events/demo-event-jam/groupMembers/real-student").set({ groupId: run.groupIds["demo-group-jam"] });
  await db.doc(jamGroup(run)).update({
    memberUids: ["demo-student-4", "demo-student-1", "demo-student-5", "real-student"],
  });
  await db.doc("events/demo-event-jam/groups/real-group").set({ memberUids: ["real-student"] });
}

/** A real student who went to the picnic, added a photo and sent a demo student a friend request. */
async function realStudentWentToThePicnic() {
  await db.doc("events/demo-event-picnic/checkIns/real-student").set({ uid: "real-student" });
  await db.doc("events/demo-event-picnic/photos/real-student_0").set({ uploaderId: "real-student" });
  await bucket.file("albums/demo-event-picnic/real-student_0/u2/full.jpg").save(Buffer.from("photo"));
  await db.doc("friendships/demo-student-2~real-student").set({ uids: ["demo-student-2", "real-student"] });
}

const REAL_STUDENT_ON_THE_DEMO = [
  "events/demo-event-jam/attendees/real-student",
  "events/demo-event-jam/groupMembers/real-student",
  "events/demo-event-jam/groups/real-group",
  "events/demo-event-picnic/checkIns/real-student",
  "events/demo-event-picnic/photos/real-student_0",
  "friendships/demo-student-2~real-student",
];

test("removing also deletes what real students added to the demo, files included", async () => {
  await seedDemo(db, bucket, NOW, [], RUN);
  await realStudentJoinsTheJam(RUN);
  await realStudentWentToThePicnic();

  await removeDemo(db, bucket);

  assert.deepEqual(await existing([...demoPaths(), ...REAL_STUDENT_ON_THE_DEMO]), []);
  assert.deepEqual(await existingFiles(["albums/demo-event-picnic/real-student_0/u2/full.jpg"]), []);
  assert.deepEqual(await existing(OTHERS), OTHERS);
  assert.deepEqual(await existingFiles(OTHER_FILES), OTHER_FILES);
});

test("seeding again resets the demo, dropping students who went or joined and a dropped presenter", async () => {
  await seedDemo(db, bucket, NOW, [PRESENTER], RUN);
  await realStudentJoinsTheJam(RUN);
  const next = demoRun(newUploadId);

  await seedDemo(db, bucket, NOW, [], next);

  assert.deepEqual(await existing(demoPaths()), demoPaths());
  assert.deepEqual(await existing(REAL_STUDENT_ON_THE_DEMO), []);
  assert.deepEqual(await existing(seededPaths(next).filter((path) => path.includes(PRESENTER))), []);
  // The last run's groups are gone, not reset: the new run's have new IDs.
  assert.deepEqual(await existing(seededPaths().filter((path) => path.includes("/groups/"))), []);
  assert.deepEqual((await db.doc(jamGroup(next)).get()).get("memberUids"), [
    "demo-student-4",
    "demo-student-1",
    "demo-student-5",
  ]);
  // Another event's registration of the same student is theirs, not the demo's.
  assert.deepEqual(await existing(OTHERS), OTHERS);
});

const silent = { error: () => {}, warn: () => {} };

/**
 * Runs the previous run's cleanup triggers late, as Firebase may after a reseed: deletePhotoFiles
 * for each of [photos] (the deleted documents, as the trigger gets them) and deleteGroupMessages
 * for each of [groups] (their paths).
 */
async function lateCleanups(photos, groups) {
  const storage = getStorage(app);
  for (const { ref, data } of photos) {
    const [, eventId, , photoId] = ref.path.split("/");
    await deleteFilesOfDeletedPhoto({ eventId, photoId, deleted: data, storage, logger: silent });
  }
  for (const path of groups) {
    const [, eventId, , groupId] = path.split("/");
    await deleteMessagesOfDeletedGroup({ eventId, groupId, db, logger: silent });
  }
}

/** The picnic's photo documents, as `{ ref, data }`. */
async function picnicPhotos() {
  return (await db.collection("events/demo-event-picnic/photos").get()).docs.map((photo) => ({
    ref: photo.ref,
    data: photo.data(),
  }));
}

/** Each demo group's path with its number of chat messages. */
async function groupMessageCounts() {
  const counts = {};
  for (const event of ["demo-event-film", "demo-event-picnic"]) {
    for (const group of (await db.collection(`events/${event}/groups`).get()).docs) {
      counts[group.ref.path] = (await group.ref.collection("messages").get()).size;
    }
  }
  return counts;
}

test("the last run's late cleanups leave the photos and group chats seeded again", async () => {
  await seedDemo(db, bucket, NOW, [PRESENTER]);
  const oldPhotos = await picnicPhotos();
  const oldGroups = Object.keys(await groupMessageCounts());

  await seedDemo(db, bucket, NOW, [PRESENTER]);
  await lateCleanups(oldPhotos, oldGroups);

  const photos = await picnicPhotos();
  assert.equal(photos.length, 6);
  const files = photos.flatMap(({ ref, data }) =>
    ["full.jpg", "thumb.jpg"].map((name) => `albums/demo-event-picnic/${ref.id}/${data.uploadId}/${name}`),
  );
  assert.deepEqual(await existingFiles(files), files);
  assert.deepEqual(Object.values(await groupMessageCounts()), [3, 3]);
});

test("with the last run's IDs, the same late cleanups would empty them: why each run has new ones", async () => {
  await seedDemo(db, bucket, NOW, [PRESENTER], RUN);
  const oldPhotos = await picnicPhotos();
  const oldGroups = Object.keys(await groupMessageCounts());

  await seedDemo(db, bucket, NOW, [PRESENTER], RUN);
  await lateCleanups(oldPhotos, oldGroups);

  const albumFiles = demoFiles(RUN).map((file) => file.path).filter((path) => path.startsWith("albums/"));
  assert.deepEqual(await existingFiles(albumFiles), []);
  assert.deepEqual(Object.values(await groupMessageCounts()), [0, 0]);
});
