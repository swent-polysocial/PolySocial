// Contributors: OpenAI Codex (shared emulator setup and registration fixtures, #503).
// Contributors: Claude (the demo seed against the Firestore emulator, written test-first, #243;
// trimmed after review to what seeding and removing touch).
"use strict";

// Seeds and removes the demo data in the Firestore emulator, with the Admin SDK as the script does.
// Run from the repository root (see the README):
// firebase emulators:exec --project demo-polysocial --only firestore "node firebase/functions/scripts/seedDemo.emulator.test.js"
const { beforeEach, test } = require("node:test");
const assert = require("node:assert/strict");
const { useFirestoreEmulator } = require("../testing/firestoreEmulator");
const { demoPaths } = require("./demoData");
const { removeDemo, seedDemo } = require("./seedDemo");

const NOW = new Date("2026-11-09T09:00:00Z");
// Documents that aren't the demo's, such as a teammate's real test data.
const OTHERS = ["users/real-student", "events/real-event", "events/real-event/attendees/real-student"];

const database = useFirestoreEmulator("seed-demo-test");

beforeEach(async () => {
  await Promise.all(OTHERS.map((path) => database().doc(path).set({ kept: true })));
});

async function existing(paths) {
  const snapshots = await Promise.all(paths.map((path) => database().doc(path).get()));
  return snapshots.filter((snapshot) => snapshot.exists).map((snapshot) => snapshot.ref.path);
}

test("seeding leaves every other document alone", async () => {
  await seedDemo(database(), NOW);

  assert.deepEqual(await existing(OTHERS), OTHERS);
  for (const path of OTHERS) assert.deepEqual((await database().doc(path).get()).data(), { kept: true });
});

test("removing deletes every demo document and nothing else", async () => {
  await seedDemo(database(), NOW);
  await removeDemo(database());

  assert.deepEqual(await existing(demoPaths()), []);
  assert.deepEqual(await existing(OTHERS), OTHERS);
});

/** A real student going to the demo jam session and joining its group, as the app writes it. */
async function realStudentJoinsTheJam() {
  await database().doc("events/demo-event-jam/attendees/real-student").set({ uid: "real-student" });
  await database().doc("events/demo-event-jam/groupMembers/real-student").set({ groupId: "demo-group-jam" });
  await database().doc("events/demo-event-jam/groups/demo-group-jam").update({
    memberUids: ["demo-student-4", "demo-student-1", "demo-student-5", "real-student"],
  });
  await database().doc("events/demo-event-jam/groups/real-group").set({ memberUids: ["real-student"] });
}

const REAL_STUDENT_ON_THE_JAM = [
  "events/demo-event-jam/attendees/real-student",
  "events/demo-event-jam/groupMembers/real-student",
  "events/demo-event-jam/groups/real-group",
];

test("removing also deletes what real students added under demo events", async () => {
  await seedDemo(database(), NOW);
  await realStudentJoinsTheJam();

  await removeDemo(database());

  assert.deepEqual(await existing([...demoPaths(), ...REAL_STUDENT_ON_THE_JAM]), []);
  assert.deepEqual(await existing(OTHERS), OTHERS);
});

test("seeding again resets the demo events, dropping students who went or joined", async () => {
  await seedDemo(database(), NOW);
  await realStudentJoinsTheJam();

  await seedDemo(database(), NOW);

  assert.deepEqual(await existing(demoPaths()), demoPaths());
  assert.deepEqual(await existing(REAL_STUDENT_ON_THE_JAM), []);
  assert.deepEqual((await database().doc("events/demo-event-jam/groups/demo-group-jam").get()).get("memberUids"), [
    "demo-student-4",
    "demo-student-1",
    "demo-student-5",
  ]);
  // Another event's registration of the same student is theirs, not the demo's.
  assert.deepEqual(await existing(OTHERS), OTHERS);
});
