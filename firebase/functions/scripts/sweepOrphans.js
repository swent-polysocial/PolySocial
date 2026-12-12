// Contributors: Claude
"use strict";

// Deletes what was left behind before the deletion triggers existed (#512): registrations, groups
// and group markers under an event that no longer exists (events cancelled before #275's and
// #382's triggers were deployed), and chat messages under a group that no longer exists (groups
// emptied before #382's) or was started again under the same ID after they were sent. Run once
// by a person after #382's functions are deployed: first without --apply, which only counts, then
// with it. Usage is in docs/Operations.md ("Deleting data left by earlier cancellations"). It
// never runs in CI or from an agent, takes no key file (on a real project it uses the person's own
// Google Cloud sign-in), and prints only counts, never an ID, a name or a message.
const { Timestamp } = require("firebase-admin/firestore");
const { MAX_BATCH_WRITES } = require("../registrations");
const { parseProjectArgs } = require("./projectArgs");

/**
 * The parents of `events/{eventId}/{collectionId}/{id}`: its event. Null for a document of any
 * other shape, which the sweep never touches.
 */
function underEvent(collectionId) {
  const pattern = new RegExp(`^(events/[^/]+)/${collectionId}/[^/]+$`);
  return (path) => {
    const match = pattern.exec(path);
    return match && [match[1]];
  };
}

/**
 * The parents of a group chat message, `events/{eventId}/groups/{groupId}/messages/{id}`: its
 * event and its group, in that order ([isOrphanMessage] also reads the group's `createdAt`). The
 * event counts too: the sweep deletes a group whose event is gone, so its messages go with it, and
 * a dry run counts them already. Null for any other `messages`, such as a one-to-one chat's
 * `chats/{pairId}/messages/{id}` (#428), which the sweep never touches.
 */
function underGroup(path) {
  const match = /^((events\/[^/]+)\/groups\/[^/]+)\/messages\/[^/]+$/.exec(path);
  return match && [match[2], match[1]];
}

/** Whether one of a document's [parents] (their snapshots) doesn't exist. */
function hasMissingParent(document, parents) {
  return parents.some((parent) => !parent.exists);
}

/**
 * Whether a group chat [message] is an orphan: its event or its group doesn't exist, or it was
 * sent strictly before its group was created. A client chooses the ID of a group it starts (the
 * rules don't check it), so a student who started a group under an emptied group's ID would
 * otherwise read its old chat; #382's deleteGroupMessages deletes those messages for the same
 * reason. Both times are the server's: since groups and messages exist, the rules require
 * `createdAt == request.time` when either is created, a group's `createdAt` never changes (only
 * `memberUids` does), and a message can only be sent once its group exists, so the group's own
 * messages are never earlier. An equal time is kept.
 *
 * While its event and group exist, a message is kept if it or its group has no timestamp
 * `createdAt` (missing or of another type): no client can write such a document, so it can't come
 * from a group started again under an old ID (the rules give both a server time), its age can't be
 * told, and deleting a live group's message can't be undone. The demo seed, the only script that
 * writes groups, gives each a server `createdAt` and writes no messages, and seeding again first
 * deletes each demo event with everything under it, messages included, then writes its groups
 * again with a new `createdAt`; deleteAccount changes only a group's `memberUids` and a message's
 * `senderId`.
 */
function isOrphanMessage(message, [event, group]) {
  if (!event.exists || !group.exists) return true;
  const sent = message.get("createdAt");
  const started = group.get("createdAt");
  if (!(sent instanceof Timestamp) || !(started instanceof Timestamp)) return false;
  return (
    sent.seconds < started.seconds ||
    (sent.seconds === started.seconds && sent.nanoseconds < started.nanoseconds)
  );
}

/**
 * What the sweep deletes, by collection group, in this order: each document `isOrphan` holds for,
 * given the document and its parents (`parentsOf`) as its page's transaction reads them; by
 * default, a document one of whose parents doesn't exist. Of each document, only the `fields`
 * named are read (by default none: its reference only). The messages go first, so #382's
 * deleteGroupMessages trigger, which runs for each group the sweep deletes, finds nothing left to
 * delete.
 */
const SWEEPS = [
  {
    collectionId: "messages",
    parentsOf: underGroup,
    fields: ["createdAt"],
    isOrphan: isOrphanMessage,
  },
  { collectionId: "groups", parentsOf: underEvent("groups") },
  { collectionId: "groupMembers", parentsOf: underEvent("groupMembers") },
  { collectionId: "attendees", parentsOf: underEvent("attendees") },
];

/**
 * The options in [argv]: `--project <id>`, `--apply`, and on a real project `--yes`, as
 * [parseProjectArgs] checks them. Without `--apply` the sweep deletes nothing. Throws an Error
 * explaining what's wrong.
 */
function parseArgs(argv, env) {
  const { project, flags } = parseProjectArgs(argv, env, ["apply"]);
  return { project, apply: flags.apply };
}

/**
 * Finds every document of [SWEEPS] whose event or group no longer exists, and every group chat
 * message older than its group, and, with `apply`, deletes it. Each collection group is read
 * whole, with no filter (so it needs no index), in pages of MAX_BATCH_WRITES references (`select`:
 * no field but a message's `createdAt`, so never a message's text). A page's parents are read and
 * its orphans deleted in one transaction, so an event written back meanwhile keeps what was
 * written with it (the demo seed writes its events back under the same IDs). A failure is thrown
 * as it is and stops the sweep: what was deleted before stays deleted, and running it again finds
 * the rest. Once it has finished, running it again deletes nothing.
 *
 * @returns {Promise<Object<string, {read: number, orphans: number}>>} for each collection group,
 *   how many documents were read and how many of them were (without `apply`: would be) deleted.
 */
async function sweepOrphans(db, { apply }) {
  const counts = {};
  for (const sweep of SWEEPS) {
    counts[sweep.collectionId] = await sweepCollectionGroup(db, sweep, apply);
  }
  return counts;
}

/** Sweeps one collection group of [SWEEPS], page by page, and returns its counts. */
async function sweepCollectionGroup(db, sweep, apply) {
  const { collectionId, fields = [] } = sweep;
  const pages = db.collectionGroup(collectionId).select(...fields).limit(MAX_BATCH_WRITES);
  const counts = { read: 0, orphans: 0 };
  let last = null;
  for (;;) {
    const page = await (last === null ? pages : pages.startAfter(last)).get();
    if (page.empty) return counts;
    counts.read += page.size;
    counts.orphans += await sweepPage(db, page.docs, sweep, apply);
    last = page.docs[page.size - 1];
  }
}

/**
 * One transaction: reads the parents of the page's [documents], MAX_BATCH_WRITES at a time, and
 * with `apply` deletes each document `isOrphan` finds an orphan (at most a page, so at most
 * MAX_BATCH_WRITES deletes). Returns how many such documents there are. Without `apply` it is a
 * read-only transaction, which can't write and takes no locks, so a dry run never holds up a
 * student's write to a live event or group.
 */
function sweepPage(db, documents, { parentsOf, isOrphan = hasMissingParent }, apply) {
  const children = documents
    .map((document) => ({ document, parents: parentsOf(document.ref.path) }))
    .filter((child) => child.parents !== null);
  const paths = new Set(children.flatMap((child) => child.parents));
  const parents = [...paths].map((path) => db.doc(path));
  if (parents.length === 0) return 0;
  return db.runTransaction(async (transaction) => {
    const stored = new Map();
    for (let i = 0; i < parents.length; i += MAX_BATCH_WRITES) {
      const snapshots = await transaction.getAll(...parents.slice(i, i + MAX_BATCH_WRITES));
      for (const parent of snapshots) stored.set(parent.ref.path, parent);
    }
    const orphans = children.filter((child) =>
      isOrphan(child.document, child.parents.map((path) => stored.get(path))),
    );
    if (apply) for (const orphan of orphans) transaction.delete(orphan.document.ref);
    return orphans.length;
  }, apply ? undefined : { readOnly: true });
}

/** What the sweep prints: the counts of [sweepOrphans] in [project], and nothing else. */
function formatSummary(project, counts, apply) {
  const lines = SWEEPS.map(({ collectionId }) => {
    const { read, orphans } = counts[collectionId];
    return `  ${collectionId}: ${orphans} ${apply ? "deleted" : "to delete"} (${read} read)`;
  });
  if (apply) return [`Deleted in ${project}:`, ...lines];
  const dryRun = `Dry run in ${project}, nothing deleted:`;
  return [dryRun, ...lines, "Run it with --apply to delete them."];
}

/**
 * What a failure prints: an Admin SDK error only by its code, since its message can name
 * documents (event, group and student IDs); an error without a code (a wrong option) by its
 * message.
 */
function describeFailure(error) {
  if (error.code === undefined) return error.message;
  return `Stopped by Firestore error ${error.code}. Run it again to finish.`;
}

async function main() {
  const { project, apply } = parseArgs(process.argv.slice(2), process.env);
  const { deleteApp, initializeApp } = require("firebase-admin/app");
  const { getFirestore } = require("firebase-admin/firestore");
  const app = initializeApp({ projectId: project });
  try {
    const counts = await sweepOrphans(getFirestore(app), { apply });
    process.stdout.write(`${formatSummary(project, counts, apply).join("\n")}\n`);
  } finally {
    await deleteApp(app);
  }
}

if (require.main === module) {
  main().catch((error) => {
    process.stderr.write(`${describeFailure(error)}\n`);
    process.exitCode = 1;
  });
}

module.exports = { describeFailure, formatSummary, parseArgs, sweepOrphans };
