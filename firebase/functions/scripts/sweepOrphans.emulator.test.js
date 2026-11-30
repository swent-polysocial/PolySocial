// Contributors: Claude
"use strict";

// Runs the sweep against the Firestore emulator, with the Admin SDK as the script does: the
// collection-group pages and their cursors, the transactions and the one-to-one chats left alone.
// Run from the repository root (see the README, "Deleting data left by earlier cancellations"):
// firebase emulators:exec --project demo-polysocial --only firestore "node firebase/functions/scripts/sweepOrphans.emulator.test.js"
const { test } = require("node:test");
const assert = require("node:assert/strict");
const { useFirestoreEmulator } = require("../testing/firestoreEmulator");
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

/** `count` paths `${prefix}0`, `${prefix}1`… */
const numbered = (prefix, count) => Array.from({ length: count }, (_, i) => `${prefix}${i}`);

test("it counts, then deletes, what is under deleted events and groups, then nothing more", async () => {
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
