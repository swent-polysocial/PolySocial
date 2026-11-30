// Contributors: Claude
"use strict";

// Unit tests with the shared fakes, no emulator:
// node --test firebase/functions/scripts/sweepOrphans.test.js
// The emulator test (sweepOrphans.emulator.test.js) checks the real Admin SDK.
const { test } = require("node:test");
const assert = require("node:assert/strict");
const { Timestamp } = require("firebase-admin/firestore");
const { MAX_BATCH_WRITES } = require("../registrations");
const { backendError, fakeFirestore } = require("../testing/fakeFirestore");
const { numbered } = require("../testing/paths");
const { describeFailure, formatSummary, parseArgs, sweepOrphans } = require("./sweepOrphans");

/** What the sweep never deletes: an existing event, its group and chat, and one-to-one chats. */
const KEPT = [
  "events/open",
  "events/open/attendees/s1",
  "events/open/groupMembers/s1",
  "events/open/groups/g1",
  "events/open/groups/g1/messages/m1",
  "chats/s1_s2",
  "chats/s1_s2/messages/m2",
  // A one-to-one chat's messages are never swept, even without their chat.
  "chats/s3_s4/messages/m3",
];

/** What events cancelled and groups emptied before the triggers existed left behind. */
const ORPHANS = [
  // A group its last member left, under an event that still exists.
  "events/open/groups/emptied/messages/m4",
  // A cancelled event, with a group, its chat and a group without its document.
  "events/cancelled/groups/g2",
  "events/cancelled/groups/g2/messages/m5",
  "events/cancelled/groups/g3/messages/m6",
  "events/cancelled/groupMembers/s2",
  "events/cancelled/attendees/s2",
  "events/cancelled/attendees/s3",
];

const COUNTS = {
  messages: { read: 6, orphans: 3 },
  groups: { read: 2, orphans: 1 },
  groupMembers: { read: 2, orphans: 1 },
  attendees: { read: 3, orphans: 2 },
};

const sorted = (paths) => [...paths].sort();

test("a dry run counts what is under a deleted event or group, and deletes nothing", async () => {
  const { db, documents, state } = fakeFirestore([...KEPT, ...ORPHANS]);

  assert.deepEqual(await sweepOrphans(db, { apply: false }), COUNTS);

  assert.deepEqual(sorted(documents), sorted([...KEPT, ...ORPHANS]));
  assert.equal(state.commits, 0);
  // One read-only transaction per page: it can't write, and takes no locks on live documents.
  assert.deepEqual(state.readOnly, [true, true, true, true]);
});

test("with apply it deletes exactly those, and keeps one-to-one chats", async () => {
  const { db, documents } = fakeFirestore([...KEPT, ...ORPHANS]);

  assert.deepEqual(await sweepOrphans(db, { apply: true }), COUNTS);

  assert.deepEqual(sorted(documents), sorted(KEPT));
});

test("running it again deletes nothing more", async () => {
  const { db, documents, state } = fakeFirestore([...KEPT, ...ORPHANS]);
  await sweepOrphans(db, { apply: true });
  const commits = state.commits;

  assert.deepEqual(await sweepOrphans(db, { apply: true }), {
    messages: { read: 3, orphans: 0 },
    groups: { read: 1, orphans: 0 },
    groupMembers: { read: 1, orphans: 0 },
    attendees: { read: 1, orphans: 0 },
  });
  assert.equal(state.commits, commits);
  assert.deepEqual(sorted(documents), sorted(KEPT));
});

test("more than a page is read in pages of 500 and deleted in batches of 500", async () => {
  // In document order: 700 under "cancelled", 150 under "old", then 600 kept under "open".
  const kept = ["events/open", ...numbered("events/open/attendees/s", 600)];
  const orphans = [
    ...numbered("events/cancelled/attendees/s", 700),
    ...numbered("events/old/attendees/s", 150),
  ];
  const { db, documents, state } = fakeFirestore([...kept, ...orphans]);

  const counts = await sweepOrphans(db, { apply: true });

  assert.deepEqual(counts.attendees, { read: 1450, orphans: 850 });
  assert.deepEqual(sorted(documents), sorted(kept));
  // The fake refuses a page or a commit of more than 500; the third page has no orphan.
  assert.equal(state.commits, 2);
});

test("a page of 500 messages with 1000 events and groups reads them 500 at a time", async () => {
  const messages = numbered("events/e", MAX_BATCH_WRITES).map((event) => `${event}/groups/g/messages/m`);
  const { db, documents } = fakeFirestore(messages);

  const counts = await sweepOrphans(db, { apply: true });

  assert.deepEqual(counts.messages, { read: MAX_BATCH_WRITES, orphans: MAX_BATCH_WRITES });
  assert.equal(documents.size, 0);
});

test("a failure stops the sweep with its error, and running it again finishes", async () => {
  const { db, documents, state } = fakeFirestore([...KEPT, ...ORPHANS]);
  // The messages' commit succeeds, then the groups' fails.
  state.onCommit = () => {
    state.onCommit = null;
    state.failCommit = backendError(14);
  };

  await assert.rejects(sweepOrphans(db, { apply: true }), { code: 14 });

  // What was deleted stays deleted, and nothing after the failure was swept.
  const left = ORPHANS.filter((path) => !path.includes("/messages/"));
  assert.deepEqual(sorted(documents), sorted([...KEPT, ...left]));

  assert.deepEqual(await sweepOrphans(db, { apply: true }), {
    ...COUNTS,
    messages: { read: 3, orphans: 0 },
  });
  assert.deepEqual(sorted(documents), sorted(KEPT));
});

test("an event written back before its page is checked keeps what is under it", async () => {
  const { db, documents, state } = fakeFirestore([...KEPT, ...ORPHANS]);
  state.onTransaction = (stored) => stored.add("events/cancelled");

  await sweepOrphans(db, { apply: true });

  // Only the messages of groups that don't exist go.
  const gone = ["events/open/groups/emptied/messages/m4", "events/cancelled/groups/g3/messages/m6"];
  const kept = ORPHANS.filter((path) => !gone.includes(path));
  assert.deepEqual(sorted(documents), sorted([...KEPT, "events/cancelled", ...kept]));
});

/**
 * A group started again, at [STARTED], under the ID of an emptied group whose chat stayed. Its
 * time has microseconds, which Firestore keeps, so a comparison in milliseconds would be wrong.
 */
const REUSED = "events/open/groups/reused";
const STARTED = new Timestamp(1_790_000_000, 500_001_000);
const at = (seconds, nanoseconds = STARTED.nanoseconds) => ({
  createdAt: new Timestamp(STARTED.seconds + seconds, nanoseconds),
  senderId: "fictional-sender",
  text: "Fictional plan",
});

test("a message older than its group is counted in a dry run, then deleted; a newer one is kept", async () => {
  const kept = ["events/open", REUSED, `${REUSED}/messages/newer`];
  const older = `${REUSED}/messages/older`;
  const fields = {
    [REUSED]: { createdAt: STARTED },
    [older]: at(-60),
    [`${REUSED}/messages/newer`]: at(60),
  };
  const { db, documents } = fakeFirestore([...kept, older], {}, fields);

  const counts = await sweepOrphans(db, { apply: false });

  assert.deepEqual(counts.messages, { read: 2, orphans: 1 });
  assert.deepEqual(sorted(documents), sorted([...kept, older]));

  assert.deepEqual(await sweepOrphans(db, { apply: true }), counts);
  assert.deepEqual(sorted(documents), sorted(kept));
});

test("a message sent at its group's very time is kept, one a microsecond earlier is deleted", async () => {
  const kept = ["events/open", REUSED, `${REUSED}/messages/same`];
  const fields = {
    [REUSED]: { createdAt: STARTED },
    [`${REUSED}/messages/same`]: at(0),
    // Firestore keeps microseconds, so this is the closest earlier time it can store.
    [`${REUSED}/messages/earlier`]: at(0, STARTED.nanoseconds - 1_000),
  };
  const { db, documents } = fakeFirestore([...kept, `${REUSED}/messages/earlier`], {}, fields);

  assert.deepEqual((await sweepOrphans(db, { apply: true })).messages, { read: 2, orphans: 1 });

  assert.deepEqual(sorted(documents), sorted(kept));
});

test("without a timestamp on a message or its group, the message stays while its group exists", async () => {
  const untimed = "events/open/groups/untimed";
  const kept = [
    "events/open",
    REUSED,
    untimed,
    `${REUSED}/messages/without-time`,
    `${REUSED}/messages/wrong-type`,
    `${untimed}/messages/m1`,
  ];
  const gone = [
    `${REUSED}/messages/older`,
    // Without its group, a message goes whatever its time.
    "events/open/groups/emptied/messages/without-time",
  ];
  const fields = {
    [REUSED]: { createdAt: STARTED },
    [`${REUSED}/messages/without-time`]: { senderId: "fictional-sender", text: "Fictional plan" },
    [`${REUSED}/messages/wrong-type`]: { ...at(-60), createdAt: STARTED.toMillis() - 60_000 },
    [`${REUSED}/messages/older`]: at(-60),
    // Its group has no createdAt, so its age can't be told.
    [`${untimed}/messages/m1`]: at(-120),
  };
  const { db, documents } = fakeFirestore([...kept, ...gone], {}, fields);

  assert.deepEqual((await sweepOrphans(db, { apply: true })).messages, { read: 5, orphans: 2 });

  assert.deepEqual(sorted(documents), sorted(kept));
});

test("of all it reads, only the messages' createdAt is a field: never their text", async () => {
  const { db, state } = fakeFirestore([...KEPT, ...ORPHANS]);

  await sweepOrphans(db, { apply: false });

  assert.deepEqual(state.selected, [
    ["messages", ["createdAt"]],
    ["groups", []],
    ["groupMembers", []],
    ["attendees", []],
  ]);
});

const REAL = {};
const EMULATOR = { FIRESTORE_EMULATOR_HOST: "127.0.0.1:8080" };

test("without --apply it is a dry run, and a real project still needs --yes", () => {
  assert.deepEqual(parseArgs(["--project", "demo-polysocial"], EMULATOR), {
    project: "demo-polysocial",
    apply: false,
  });
  assert.deepEqual(parseArgs(["--project", "polysocial-adba0", "--yes", "--apply"], REAL), {
    project: "polysocial-adba0",
    apply: true,
  });
  assert.throws(() => parseArgs(["--project", "polysocial-adba0", "--apply"], REAL), /--yes/);
  assert.throws(() => parseArgs(["--project", "demo-polysocial", "--remove"], EMULATOR), /--remove/);
});

test("it prints only counts, and a dry run says that nothing was deleted", () => {
  assert.deepEqual(formatSummary("demo-polysocial", COUNTS, false), [
    "Dry run in demo-polysocial, nothing deleted:",
    "  messages: 3 to delete (6 read)",
    "  groups: 1 to delete (2 read)",
    "  groupMembers: 1 to delete (2 read)",
    "  attendees: 2 to delete (3 read)",
    "Run it with --apply to delete them.",
  ]);
  assert.deepEqual(formatSummary("demo-polysocial", COUNTS, true), [
    "Deleted in demo-polysocial:",
    "  messages: 3 deleted (6 read)",
    "  groups: 1 deleted (2 read)",
    "  groupMembers: 1 deleted (2 read)",
    "  attendees: 2 deleted (3 read)",
  ]);
});

test("a Firestore failure prints only its code, never the IDs in its message", () => {
  const printed = describeFailure(backendError(14));

  assert.equal(printed, "Stopped by Firestore error 14. Run it again to finish.");
  assert.equal(describeFailure(new Error("Unknown option --remove")), "Unknown option --remove");
});
