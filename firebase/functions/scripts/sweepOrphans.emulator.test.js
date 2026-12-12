// Contributors: Claude
"use strict";

// Runs the sweep against the Firestore emulator, with the Admin SDK as the script does: the
// collection-group pages and their cursors, the transactions, the messages' and groups' stored
// times, and the one-to-one chats left alone.
// Run from the repository root (see docs/Operations.md, "Deleting data left by earlier
// cancellations"):
// firebase emulators:exec --project demo-polysocial --only firestore "node firebase/functions/scripts/sweepOrphans.emulator.test.js"
const { execFile } = require("node:child_process");
const { test } = require("node:test");
const assert = require("node:assert/strict");
const { Timestamp } = require("firebase-admin/firestore");
const { useFirestoreEmulator } = require("../testing/firestoreEmulator");
const { numbered } = require("../testing/paths");
const { pathsIn } = require("../testing/triggerEmulator");
const { sweepOrphans } = require("./sweepOrphans");

const firestore = useFirestoreEmulator("sweep-orphans-test");

const SWEPT = ["messages", "groups", "groupMembers", "attendees"];

/** Every document of the swept collection groups, by collection group. */
async function sweptPaths(db) {
  const entries = await Promise.all(SWEPT.map(async (id) => [id, await pathsIn(db, id)]));
  return Object.fromEntries(entries);
}

/** Writes each of [paths] with fictional fields, in batches of 500. */
async function seed(db, paths) {
  for (let i = 0; i < paths.length; i += 500) {
    const batch = db.batch();
    for (const path of paths.slice(i, i + 500)) batch.set(db.doc(path), { seeded: true });
    await batch.commit();
  }
}

// A cursor that doesn't move would read the same page forever: the timeout makes it a failure, and
// deleting the app afterwards (useFirestoreEmulator) stops the loop, so the run ends.
test("it counts, then deletes, what is under deleted events and groups, then nothing more", { timeout: 60_000 }, async () => {
  const db = firestore();
  const kept = {
    messages: ["chats/a_b/messages/m1", "chats/c_d/messages/m2", "events/open/groups/g1/messages/m3"],
    groups: ["events/open/groups/g1"],
    groupMembers: ["events/open/groupMembers/s1"],
    attendees: numbered("events/open/attendees/s", 30),
  };
  // 520 registrations under the cancelled event: the attendees take two pages.
  const orphans = {
    messages: ["events/cancelled/groups/g2/messages/m4", "events/open/groups/emptied/messages/m5"],
    groups: ["events/cancelled/groups/g2"],
    groupMembers: ["events/cancelled/groupMembers/s2"],
    attendees: numbered("events/cancelled/attendees/s", 520),
  };
  // Only the chat a_b and the event "open" exist: chat c_d, "cancelled" and "emptied" don't.
  await seed(db, [
    "chats/a_b",
    "events/open",
    ...Object.values(kept).flat(),
    ...Object.values(orphans).flat(),
  ]);
  const everything = await sweptPaths(db);
  const counts = {
    messages: { read: 5, orphans: 2 },
    groups: { read: 2, orphans: 1 },
    groupMembers: { read: 2, orphans: 1 },
    attendees: { read: 550, orphans: 520 },
  };

  assert.deepEqual(await sweepOrphans(db, { apply: false }), counts);
  assert.deepEqual(await sweptPaths(db), everything);

  assert.deepEqual(await sweepOrphans(db, { apply: true }), counts);
  const left = Object.fromEntries(SWEPT.map((id) => [id, [...kept[id]].sort()]));
  assert.deepEqual(await sweptPaths(db), left);
  assert.ok((await db.doc("chats/a_b").get()).exists);
  assert.ok((await db.doc("events/open").get()).exists);

  assert.deepEqual(await sweepOrphans(db, { apply: true }), {
    messages: { read: 3, orphans: 0 },
    groups: { read: 1, orphans: 0 },
    groupMembers: { read: 1, orphans: 0 },
    attendees: { read: 30, orphans: 0 },
  });
  assert.deepEqual(await sweptPaths(db), left);
});

test("under a group started again under the same ID, only the messages older than it go", { timeout: 60_000 }, async () => {
  const db = firestore();
  const group = "events/open/groups/reused";
  // With microseconds, the finest time Firestore keeps: "earlier" is in the same millisecond.
  const started = new Timestamp(1_790_000_000, 500_001_000);
  const message = (seconds, nanoseconds) => ({
    senderId: "fictional-sender",
    text: "Fictional plan",
    createdAt: new Timestamp(started.seconds + seconds, nanoseconds),
  });
  await seed(db, ["events/open"]);
  await db.doc(group).set({ capacity: 4, memberUids: ["fictional-member"], createdAt: started });
  await db.doc(`${group}/messages/older`).set(message(-60, 0));
  await db.doc(`${group}/messages/earlier`).set(message(0, started.nanoseconds - 1_000));
  await db.doc(`${group}/messages/same`).set(message(0, started.nanoseconds));
  await db.doc(`${group}/messages/newer`).set(message(60, 0));
  const everything = await sweptPaths(db);
  const counts = {
    messages: { read: 4, orphans: 2 },
    groups: { read: 1, orphans: 0 },
    groupMembers: { read: 0, orphans: 0 },
    attendees: { read: 0, orphans: 0 },
  };

  assert.deepEqual(await sweepOrphans(db, { apply: false }), counts);
  assert.deepEqual(await sweptPaths(db), everything);

  assert.deepEqual(await sweepOrphans(db, { apply: true }), counts);
  assert.deepEqual((await sweptPaths(db)).messages, [`${group}/messages/newer`, `${group}/messages/same`]);
  assert.ok((await db.doc(group).get()).exists);
});

/**
 * Runs the script as a person does, in its own process with this one's environment (so on the
 * emulator), and returns its exit code and output. Stopped after a minute, so a sweep that never
 * ends fails the test instead of hanging it.
 */
function runScript(...args) {
  const script = require.resolve("./sweepOrphans");
  return new Promise((resolve) => {
    execFile(process.execPath, [script, ...args], { timeout: 60_000 }, (error, stdout, stderr) =>
      resolve({ code: error ? error.code : 0, stdout, stderr }),
    );
  });
}

test("run as a command, it prints only counts, never an ID or a message", async () => {
  const db = firestore();
  await seed(db, [
    "events/hidden-event/groups/hidden-group",
    "events/hidden-event/groupMembers/hidden-student",
    "events/hidden-event/attendees/hidden-student",
  ]);
  await db
    .doc("events/hidden-event/groups/hidden-group/messages/hidden-message")
    .set({ senderId: "hidden-student", text: "hidden text" });
  const everything = await sweptPaths(db);
  const lines = (verb) => [
    `  messages: 1 ${verb} (1 read)`,
    `  groups: 1 ${verb} (1 read)`,
    `  groupMembers: 1 ${verb} (1 read)`,
    `  attendees: 1 ${verb} (1 read)`,
  ];

  const dryRun = await runScript("--project", "demo-polysocial");

  assert.equal(dryRun.code, 0, dryRun.stderr);
  assert.deepEqual(dryRun.stdout.split("\n"), [
    "Dry run in demo-polysocial, nothing deleted:",
    ...lines("to delete"),
    "Run it with --apply to delete them.",
    "",
  ]);
  assert.deepEqual(await sweptPaths(db), everything);

  const applied = await runScript("--project", "demo-polysocial", "--apply");

  assert.equal(applied.code, 0, applied.stderr);
  assert.deepEqual(applied.stdout.split("\n"), [
    "Deleted in demo-polysocial:",
    ...lines("deleted"),
    "",
  ]);
  assert.deepEqual(await sweptPaths(db), Object.fromEntries(SWEPT.map((id) => [id, []])));
  // Node's own warnings may go to stderr, but nothing the sweep read.
  const ids = ["hidden-event", "hidden-group", "hidden-student", "hidden-message"];
  for (const secret of [...ids, "hidden text"]) {
    assert.ok(!`${dryRun.stderr}${applied.stderr}`.includes(secret), `${secret} was printed`);
  }

  assert.deepEqual(await runScript("--project", "demo-polysocial", "--remove"), {
    code: 1,
    stdout: "",
    stderr: "Unknown option --remove\n",
  });
});
