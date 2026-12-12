// Contributors: Claude (the demo seed script for the M2 review, #243).
// Contributors: Claude (Opus 5.5, Anthropic) (its options shared through projectArgs.js, #405).
// Contributors: Claude (Opus 5.5, Anthropic) (the presenters, Storage files and the links found
// from the demo side on --remove, and new group and upload IDs each run, #663); Konstantinos
// Perdikeas (directed, reviewed and owns it).
"use strict";

// Writes (or, with --remove, deletes) the fictional demo data from demoData.js, with its Storage
// files from demoAssets. Usage and the one-time sign-in are in docs/Operations.md
// ("Seeding demo data"). It touches only the demo- documents and files, everything under the demo
// events (including what real students added to them), and the documents that link a demo student
// to someone (friendships, one-to-one chats, friend-list rows and those chats' read markers), never
// anything else, and takes no key file: on a real project it uses the person's own Google Cloud
// sign-in (gcloud auth application-default login).
const { randomBytes } = require("node:crypto");
const fs = require("node:fs");
const path = require("node:path");
const { FieldValue, GeoPoint, Timestamp } = require("firebase-admin/firestore");
const {
  DEMO_PREFIX,
  STUDENTS,
  buildDemoData,
  checkPresenters,
  demoFiles,
  demoPaths,
  demoRun,
  profileFiles,
} = require("./demoData");
const { parseProjectArgs } = require("./projectArgs");

/** Writes per batch, below Firestore's 500. */
const BATCH_SIZE = 400;

/** The folder of the demo's JPEGs, generated fictional images. */
const ASSETS = path.join(__dirname, "demoAssets");

/** Every file under a demo event's album: `albums/demo-…`, whoever uploaded it. */
const DEMO_ALBUMS_PREFIX = `albums/${DEMO_PREFIX}`;

/**
 * The options in [argv]: `--project <id>`, `--remove`, on a real project `--yes`, as
 * [parseProjectArgs] checks them, and any `--presenter <uid>` (seeding only, see checkPresenters).
 * Firestore and Storage must both be emulated or both be real, so a run never mixes the two.
 * Throws an Error explaining what's wrong.
 */
function parseArgs(argv, env) {
  const presenters = [];
  const rest = [];
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] !== "--presenter") {
      rest.push(argv[i]);
      continue;
    }
    const value = argv[i + 1];
    if (!value || value.startsWith("--")) throw new Error("--presenter needs a Firebase Auth UID");
    presenters.push(value);
    i++;
  }
  if (Boolean(env.FIRESTORE_EMULATOR_HOST) !== Boolean(env.FIREBASE_STORAGE_EMULATOR_HOST)) {
    throw new Error("Run Firestore and Storage both in the emulator, or neither: --only firestore,storage");
  }
  const { project, flags } = parseProjectArgs(rest, env, ["remove"]);
  if (flags.remove && presenters.length > 0) {
    throw new Error("--remove finds the presenters' links itself: leave out --presenter");
  }
  return { project, remove: flags.remove, presenters: checkPresenters(presenters) };
}

/** Commits [writes] (each `(batch) => void`) in batches of BATCH_SIZE. */
async function commitAll(db, writes) {
  for (let i = 0; i < writes.length; i += BATCH_SIZE) {
    const batch = db.batch();
    for (const write of writes.slice(i, i + BATCH_SIZE)) write(batch);
    await batch.commit();
  }
}

/** A new upload ID, as the app draws one: 128 random bits in 22 base64url characters. */
const newUploadId = () => randomBytes(16).toString("base64url");

/**
 * Writes every demo document as of [now], linked to [presenters], and the demo's files to
 * [bucket], after [removeDemo]: the scenario starts again from scratch, without students who went
 * to or joined a demo event since the last run. Its groups and uploads get [run]'s IDs, new ones
 * by default, so the previous run's cleanup triggers can't reach them (see demoRun). Returns how
 * many documents and files it wrote.
 */
async function seedDemo(db, bucket, now, presenters = [], run = demoRun(newUploadId)) {
  await removeDemo(db, bucket);
  const docs = buildDemoData({
    now,
    run,
    presenters,
    geoPoint: (latitude, longitude) => new GeoPoint(latitude, longitude),
    timestamp: (date) => Timestamp.fromDate(date),
    serverTime: () => FieldValue.serverTimestamp(),
  });
  await commitAll(db, docs.map(({ path: docPath, data }) => (batch) => batch.set(db.doc(docPath), data)));
  const files = demoFiles(run);
  await Promise.all(
    files.map(({ path: filePath, asset }) =>
      bucket.file(filePath).save(fs.readFileSync(path.join(ASSETS, asset)), {
        contentType: "image/jpeg",
        resumable: false,
      }),
    ),
  );
  return { documents: docs.length, files: files.length };
}

/** Whether [uid] is a demo account's, whose own documents are deleted by their path. */
const isDemo = (uid) => typeof uid === "string" && uid.startsWith(DEMO_PREFIX);

/**
 * The documents that link a demo student to anyone, found from the demo side, so removing needs
 * no presenter: every friendship and one-to-one chat with a demo student, each friendship's two
 * friend-list rows, and the non-demo students' read and delete-for-me markers on those chats and on
 * the demo events' group chats. Returns `{ chats, others }`: the chats (deleted with their
 * messages) and the other references.
 */
async function demoLinks(db, eventPaths) {
  const byPath = new Map();
  const chats = new Map();
  for (const student of STUDENTS) {
    for (const snapshot of (await db.collection("friendships").where("uids", "array-contains", student.id).get()).docs) {
      byPath.set(snapshot.ref.path, snapshot.ref);
      const [first, second] = snapshot.id.split("~");
      if (first && second) {
        for (const [owner, friend] of [[first, second], [second, first]]) {
          const row = db.doc(`publicProfiles/${owner}/friends/${friend}`);
          byPath.set(row.path, row);
        }
      }
    }
    for (const snapshot of (await db.collection("chats").where("uids", "array-contains", student.id).get()).docs) {
      chats.set(snapshot.ref.path, snapshot.ref);
      for (const uid of snapshot.id.split("~").filter((uid) => uid && !isDemo(uid))) {
        for (const markers of ["readChats", "hiddenChats"]) {
          const marker = db.doc(`users/${uid}/${markers}/${snapshot.id}`);
          byPath.set(marker.path, marker);
        }
      }
    }
  }
  for (const eventPath of eventPaths) {
    const eventId = eventPath.split("/")[1];
    for (const group of (await db.collection(`${eventPath}/groups`).get()).docs) {
      const members = group.get("memberUids");
      if (!Array.isArray(members)) continue;
      for (const uid of members.filter((uid) => typeof uid === "string" && uid && !isDemo(uid) && !uid.includes("/"))) {
        for (const markers of ["readGroupChats", "hiddenGroupChats"]) {
          const marker = db.doc(`users/${uid}/${markers}/${eventId}~${group.id}`);
          byPath.set(marker.path, marker);
        }
      }
    }
  }
  return { chats: [...chats.values()], others: [...byPath.values()] };
}

/**
 * Deletes every demo document and file: each demo event and demo profile with everything under it,
 * whoever wrote it (registrations, groups, check-ins and photos real students added only exist
 * because of the fictional event), the links [demoLinks] finds, the other demo documents by path,
 * every file under a demo event's album and the demo students' profile photos. Missing ones are
 * fine; nothing else is touched. Returns how many documents and files it deleted or looked for.
 */
async function removeDemo(db, bucket) {
  const paths = demoPaths();
  const recursive = paths.filter((docPath) => /^(events|publicProfiles)\/[^/]+$/.test(docPath));
  const links = await demoLinks(
    db,
    paths.filter((docPath) => docPath.startsWith("events/")),
  );
  await Promise.all([...recursive.map((docPath) => db.doc(docPath)), ...links.chats].map((ref) => db.recursiveDelete(ref)));
  const others = [
    ...links.others,
    ...paths.filter((docPath) => !recursive.includes(docPath)).map((docPath) => db.doc(docPath)),
  ];
  await commitAll(db, others.map((ref) => (batch) => batch.delete(ref)));

  const [albumFiles] = await bucket.getFiles({ prefix: DEMO_ALBUMS_PREFIX });
  const files = [...albumFiles, ...profileFiles().map(({ path: filePath }) => bucket.file(filePath))];
  await Promise.all(files.map((file) => file.delete({ ignoreNotFound: true })));
  return { documents: recursive.length + links.chats.length + others.length, files: files.length };
}

async function main() {
  const { project, remove, presenters } = parseArgs(process.argv.slice(2), process.env);
  const { deleteApp, initializeApp } = require("firebase-admin/app");
  const { getFirestore } = require("firebase-admin/firestore");
  const { getStorage } = require("firebase-admin/storage");
  // The project's default bucket, the storage_bucket in app/google-services.json.
  const app = initializeApp({ projectId: project, storageBucket: `${project}.firebasestorage.app` });
  try {
    const db = getFirestore(app);
    const bucket = getStorage(app).bucket();
    const { documents, files } = remove ? await removeDemo(db, bucket) : await seedDemo(db, bucket, new Date(), presenters);
    const linked = presenters.length > 0 ? `, linked to ${presenters.length} presenter(s)` : "";
    process.stdout.write(
      `${remove ? "Removed" : "Wrote"} ${documents} demo documents and ${files} files in ${project}${linked}.\n`,
    );
  } finally {
    await deleteApp(app);
  }
}

if (require.main === module) {
  main().catch((error) => {
    process.stderr.write(`${error.message}\n`);
    process.exitCode = 1;
  });
}

module.exports = { newUploadId, parseArgs, removeDemo, seedDemo };
