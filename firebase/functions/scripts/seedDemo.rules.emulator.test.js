// Contributors: Claude (Opus 5.5, Anthropic) (the seeded demo read under the Security Rules, as
// the presenter on stage, written test-first, #663); Konstantinos Perdikeas (directed, reviewed
// and owns it).
"use strict";

// Seeds the demo with the Admin SDK, as the script does, then reads it as the presenter under the
// real Firestore and Storage rules: what the BOTA demo shows on stage (friends, chats, a group chat,
// the picnic's album in Memories, profile photos) must be readable, and accepting the pending
// friend request must be allowed. Needs `npm ci --prefix firebase` and
// `npm ci --prefix firebase/functions`. Run from the repository root (see docs/Operations.md):
// firebase emulators:exec --project demo-polysocial --only firestore,storage "node firebase/functions/scripts/seedDemo.rules.emulator.test.js"
const { after, before, test } = require("node:test");
const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const path = require("node:path");
const { assertFails, assertSucceeds, initializeTestEnvironment } = require("@firebase/rules-unit-testing");
const {
  collection,
  doc,
  getDoc,
  getDocs,
  orderBy,
  query,
  serverTimestamp,
  updateDoc,
  where,
} = require("firebase/firestore");
const { deleteApp } = require("firebase-admin/app");
const { getStorage } = require("firebase-admin/storage");
const { createEmulatorAdmin, emulatorHost } = require("../testing/emulatorAdmin");
const { seedDemo } = require("./seedDemo");

const PROJECT_ID = "demo-polysocial";
const BUCKET = `${PROJECT_ID}.appspot.com`;
// A fictional stand-in for the presenter's Firebase Auth UID, and a student who isn't presenting.
const PRESENTER = "presenter-uid";
const STRANGER = "stranger-uid";
const RULES = path.join(__dirname, "..", "..");

emulatorHost("FIREBASE_STORAGE_EMULATOR_HOST");
let env;
let admin;

/** A verified EPFL student, as the app's users/{uid} and Firebase Auth have them. */
const student = (uid) =>
  env.authenticatedContext(uid, { email: `${uid}@epfl.ch`, email_verified: true });

before(async () => {
  env = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules: readFileSync(path.join(RULES, "firestore", "firestore.rules"), "utf8") },
    storage: { rules: readFileSync(path.join(RULES, "storage", "storage.rules"), "utf8") },
  });
  await env.clearFirestore();
  await env.clearStorage();
  admin = createEmulatorAdmin("seed-demo-rules-test", { storageBucket: BUCKET });
  for (const uid of [PRESENTER, STRANGER]) {
    await admin.db.doc(`users/${uid}`).set({ uid, accountType: "student", displayName: uid });
  }
  // Now, so the picnic is four days ago and the film night ahead, as on stage.
  await seedDemo(admin.db, getStorage(admin.app).bucket(), new Date(), [PRESENTER]);
});

after(async () => {
  if (admin) await deleteApp(admin.app);
  if (env) await env.cleanup();
});

test("the presenter sees their demo friends, their requests and their friends' profiles", async () => {
  const db = student(PRESENTER).firestore();
  const friendships = await assertSucceeds(
    getDocs(query(collection(db, "friendships"), where("uids", "array-contains", PRESENTER))),
  );
  const statuses = friendships.docs.map((snapshot) => snapshot.get("status")).sort();
  assert.deepEqual(statuses, ["accepted", "accepted", "accepted", "accepted", "pending"]);
  await assertSucceeds(getDoc(doc(db, "publicProfiles/demo-student-1")));
  const friends = await assertSucceeds(getDocs(collection(db, `publicProfiles/${PRESENTER}/friends`)));
  assert.equal(friends.size, 4);
});

test("the presenter can accept the demo student's pending request on stage", async () => {
  const db = student(PRESENTER).firestore();
  await assertSucceeds(
    updateDoc(doc(db, `friendships/demo-student-4~${PRESENTER}`), {
      status: "accepted",
      acceptedAt: serverTimestamp(),
    }),
  );
});

test("the presenter reads their one-to-one chats and the group chats, others don't", async () => {
  const db = student(PRESENTER).firestore();
  const chats = await assertSucceeds(
    getDocs(query(collection(db, "chats"), where("uids", "array-contains", PRESENTER))),
  );
  assert.equal(chats.size, 2);
  const messages = await assertSucceeds(
    getDocs(query(collection(db, `chats/demo-student-1~${PRESENTER}/messages`), orderBy("createdAt"))),
  );
  assert.equal(messages.size, 2);
  const groups = [];
  for (const event of ["events/demo-event-film", "events/demo-event-picnic"]) {
    // Each run gives the groups new IDs: the presenter finds theirs from their marker, as the app does.
    const marker = await assertSucceeds(getDoc(doc(db, `${event}/groupMembers/${PRESENTER}`)));
    groups.push(`${event}/groups/${marker.get("groupId")}`);
  }
  for (const group of groups) {
    await assertSucceeds(getDoc(doc(db, group)));
    const groupMessages = await assertSucceeds(getDocs(query(collection(db, `${group}/messages`), orderBy("createdAt"))));
    assert.equal(groupMessages.size, 3);
  }
  const stranger = student(STRANGER).firestore();
  await assertFails(getDoc(doc(stranger, `chats/demo-student-1~${PRESENTER}`)));
  await assertFails(getDocs(collection(stranger, `${groups[0]}/messages`)));
});

test("the presenter's Memories: the picnic, its ready photos and their files", async () => {
  const context = student(PRESENTER);
  const db = context.firestore();
  await assertSucceeds(getDoc(doc(db, "events/demo-event-picnic")));
  await assertSucceeds(getDoc(doc(db, `events/demo-event-picnic/checkIns/${PRESENTER}`)));
  const photos = await assertSucceeds(
    getDocs(query(collection(db, "events/demo-event-picnic/photos"), where("status", "==", "ready"))),
  );
  assert.equal(photos.size, 6);
  const storage = context.storage(`gs://${BUCKET}`);
  for (const photo of photos.docs) {
    const folder = `albums/demo-event-picnic/${photo.id}/${photo.get("uploadId")}`;
    await assertSucceeds(storage.ref(`${folder}/thumb.jpg`).getMetadata());
    await assertSucceeds(storage.ref(`${folder}/full.jpg`).getMetadata());
  }
  // A student who didn't check in sees neither the photos nor their files.
  const stranger = student(STRANGER);
  await assertFails(
    getDocs(query(collection(stranger.firestore(), "events/demo-event-picnic/photos"), where("status", "==", "ready"))),
  );
  const first = photos.docs[0];
  await assertFails(
    stranger.storage(`gs://${BUCKET}`).ref(`albums/demo-event-picnic/${first.id}/${first.get("uploadId")}/thumb.jpg`).getMetadata(),
  );
});

test("any student sees the demo students' profile photos", async () => {
  await assertSucceeds(student(STRANGER).storage(`gs://${BUCKET}`).ref("profilePhotos/demo-student-1.jpg").getMetadata());
});
