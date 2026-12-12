// Contributors: Claude (Opus 5.5, Anthropic) (the album's Storage rules tests, written test-first,
// #423); Konstantinos Perdikeas (directed, reviewed and owns it).

// The album's files (#423, designed in #421, Architecture Diagram 3.12) and the profile photos
// (#453, at the end), against the Storage and Firestore emulators: the Storage rules read the
// event, the photo document, the caller's users/{uid}, public profile, deletion marker and
// check-in from Firestore, at most 2 documents per request. Run with
// `firebase emulators:exec --project demo-polysocial --only firestore,storage` (see
// docs/Operations.md).
const { after, before, beforeEach, test } = require("node:test");
const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const path = require("node:path");
const {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
} = require("@firebase/rules-unit-testing");
const { deleteDoc, doc, setDoc, Timestamp } = require("firebase/firestore");

// A "demo-" project never reaches a real Firebase project.
const PROJECT_ID = "demo-polysocial";

/** The photo document's uploadId, the folder its files go in. */
const UPLOAD_ID = "AbCdEfGhIjKlMnOpQr_-09";
const OTHER_UPLOAD_ID = "ZbCdEfGhIjKlMnOpQr_-09";

const KB = 1024;
const MB = 1024 * KB;

let env;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: readFileSync(path.join(__dirname, "../firestore/firestore.rules"), "utf8"),
    },
    storage: { rules: readFileSync(path.join(__dirname, "storage.rules"), "utf8") },
  });
});

/** An event as the app writes it, organized by [organizer]. */
function event(organizer, overrides = {}) {
  return {
    title: "Study session",
    isPrivate: false,
    createdBy: organizer,
    organizerIds: [organizer],
    allowedUids: [organizer],
    isAssociationEvent: false,
    allowedSections: [],
    startTime: Timestamp.fromMillis(1_790_000_000_000),
    ...overrides,
  };
}

const DAY = 86_400_000;

/**
 * A photo document of [uid] with [status], whose expiresAt (the check-in window's end + 30 days)
 * is [expiresInMs] from now: by default 30 days, so the adding window (its end + 7 days, or
 * expiresAt - 23 days) is open.
 */
function photo(uid, status = "uploading", uploadId = UPLOAD_ID, expiresInMs = 30 * DAY) {
  return {
    uploaderId: uid,
    uploadId,
    createdAt: Timestamp.fromMillis(Date.now() - 60_000),
    status,
    expiresAt: Timestamp.fromMillis(Date.now() + expiresInMs),
  };
}

/** Writes Firestore [documents] (path → data) with the rules off. */
async function seedFirestore(documents) {
  await env.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    for (const [documentPath, data] of Object.entries(documents)) {
      await setDoc(doc(db, documentPath), data);
    }
  });
}

/** Deletes the Firestore document at [documentPath] with the rules off. */
async function deleteFirestore(documentPath) {
  await env.withSecurityRulesDisabled(async (context) => {
    await deleteDoc(doc(context.firestore(), documentPath));
  });
}

/** [bytes] bytes, as an upload's body. */
function bytesOf(size) {
  return new Uint8Array(size);
}

/** The path of [file] of the photo [photoId] at [eventId]. */
function filePath(eventId, photoId, file = "full.jpg", uploadId = UPLOAD_ID) {
  return `albums/${eventId}/${photoId}/${uploadId}/${file}`;
}

/** An UploadTask as a plain promise, for assertSucceeds and assertFails. */
function settled(task) {
  return new Promise((resolve, reject) => task.then(resolve, reject));
}

/** [storage] uploads [size] bytes of [contentType] to [filePath]. */
function upload(storage, filePathToWrite, size = 10 * KB, contentType = "image/jpeg") {
  return settled(storage.ref(filePathToWrite).put(bytesOf(size), { contentType }));
}

/** Stores a file at [filePathToWrite] with the rules off. */
async function seedFile(filePathToWrite) {
  await env.withSecurityRulesDisabled(async (context) => {
    await upload(context.storage(), filePathToWrite);
  });
}

/** Storage as [uid] signed in with [email], verified unless [emailVerified] is false. */
function storageAs(uid, email = "student@epfl.ch", emailVerified = true) {
  return env.authenticatedContext(uid, { email, email_verified: emailVerified }).storage();
}

/** Storage as the association account [uid], with its own email. */
function associationStorage(uid) {
  return storageAs(uid, "contact@club.org");
}

// u2 organizes "live", where u1 checked in and u3 only registered; "p" is u2's private event,
// where u1 checked in; "club" is verifiedClub's association event. u1 is uploading u1_0 at "live".
beforeEach(async () => {
  await env.clearFirestore();
  await env.clearStorage();
  await seedFirestore({
    "users/u1": { uid: "u1", accountType: "student" },
    "users/u2": { uid: "u2", accountType: "student" },
    "users/u3": { uid: "u3", accountType: "student" },
    "users/u4": { uid: "u4", accountType: "student" },
    "users/verifiedClub": {
      uid: "verifiedClub", accountType: "association", isAssociationVerified: true,
    },
    "events/live": event("u2"),
    "events/live/attendees/u1": { uid: "u1" },
    "events/live/attendees/u3": { uid: "u3" },
    "events/live/checkIns/u1": { uid: "u1", method: "location" },
    "events/live/photos/u1_0": photo("u1"),
    "events/p": event("u2", { isPrivate: true, allowedUids: ["u2", "u1"] }),
    "events/p/checkIns/u1": { uid: "u1", method: "location" },
    "events/club": event("verifiedClub", { isAssociationEvent: true }),
  });
  await seedFile(filePath("live", "u2_0"));
  await seedFile(filePath("live", "u2_0", "thumb.jpg"));
  await seedFile(filePath("p", "u2_0"));
  await seedFile(filePath("club", "verifiedClub_0"));
});

after(async () => {
  await env.cleanup();
});

/** [storage] reads the metadata of [filePathToRead], which needs the read rule. */
function read(storage, filePathToRead) {
  return storage.ref(filePathToRead).getMetadata();
}

// -- reading --

test("a checked-in student reads the album's files", async () => {
  await assertSucceeds(read(storageAs("u1"), filePath("live", "u2_0")));
  await assertSucceeds(read(storageAs("u1"), filePath("live", "u2_0", "thumb.jpg")));
  await assertSucceeds(read(storageAs("u1"), filePath("p", "u2_0")));
});

test("a student organizer reads the album without checking in", async () => {
  await assertSucceeds(read(storageAs("u2"), filePath("live", "u2_0")));
});

test("a verified association organizer reads its event's album", async () => {
  await assertSucceeds(read(associationStorage("verifiedClub"), filePath("club", "verifiedClub_0")));
});

test("a revoked association organizer can't read its event's album", async () => {
  await seedFirestore({
    "users/verifiedClub": {
      uid: "verifiedClub", accountType: "association", isAssociationVerified: false,
    },
  });
  await assertFails(read(associationStorage("verifiedClub"), filePath("club", "verifiedClub_0")));
});

test("an organizer whose account was deleted can't read the album", async () => {
  await deleteFirestore("users/u2");
  await assertFails(read(storageAs("u2"), filePath("live", "u2_0")));
});

test("a student whose check-in is gone can't read the album", async () => {
  await deleteFirestore("events/live/checkIns/u1");
  await assertFails(read(storageAs("u1"), filePath("live", "u2_0")));
});

test("a checked-in student removed from a private event can't read its album", async () => {
  await seedFirestore({ "events/p": event("u2", { isPrivate: true, allowedUids: ["u2"] }) });
  await assertFails(read(storageAs("u1"), filePath("p", "u2_0")));
});

test("anyone else can't read the album", async () => {
  // u3 registered without checking in, u4 never came.
  await assertFails(read(storageAs("u3"), filePath("live", "u2_0")));
  await assertFails(read(storageAs("u4"), filePath("live", "u2_0")));
  await assertFails(read(associationStorage("verifiedClub"), filePath("live", "u2_0")));
  await assertFails(read(env.unauthenticatedContext().storage(), filePath("live", "u2_0")));
});

test("reading needs a verified EPFL account, or a verified association", async () => {
  await assertFails(read(storageAs("u1", "student@epfl.ch", false), filePath("live", "u2_0")));
  await assertFails(read(storageAs("u1", "someone@gmail.com"), filePath("live", "u2_0")));
  await assertFails(read(storageAs("u2", "someone@gmail.com"), filePath("live", "u2_0")));
  await assertFails(read(storageAs("verifiedClub", "club@epfl.ch", false),
    filePath("club", "verifiedClub_0")));
});

test("an association organizer listed on a student's event reads only as a verified one", async () => {
  await seedFirestore({
    "users/club": { uid: "club", accountType: "association", isAssociationVerified: false },
    "events/live": event("u2", { organizerIds: ["u2", "club"], allowedUids: ["u2", "club"] }),
    // A check-in doesn't let an organizer through the students' branch.
    "events/live/checkIns/club": { uid: "club", method: "location" },
  });
  await assertFails(read(storageAs("club", "club@epfl.ch"), filePath("live", "u2_0")));
});

// A former student co-organizer whose profile became a verified association's (Lucas's review).
test("a verified association still listed on a student's event can't read its album", async () => {
  await seedFirestore({
    "events/live": event("u2", { organizerIds: ["u2", "verifiedClub"] }),
  });
  await assertFails(read(associationStorage("verifiedClub"), filePath("live", "u2_0")));
  await assertSucceeds(read(storageAs("u2"), filePath("live", "u2_0")));
  // Not even a student event it created itself before its profile became an association's,
  // nor another association's event that lists it.
  await seedFirestore({
    "events/own": event("verifiedClub"),
    "events/other": event("otherClub",
      { isAssociationEvent: true, organizerIds: ["otherClub", "verifiedClub"] }),
  });
  await seedFile(filePath("own", "verifiedClub_0"));
  await seedFile(filePath("other", "otherClub_0"));
  await assertFails(read(associationStorage("verifiedClub"), filePath("own", "verifiedClub_0")));
  await assertFails(read(associationStorage("verifiedClub"), filePath("other", "otherClub_0")));
});

test("nobody lists an album's files, not even the organizer", async () => {
  for (const prefix of ["albums/live", "albums/live/u2_0", `albums/live/u2_0/${UPLOAD_ID}`]) {
    await assertFails(storageAs("u1").ref(prefix).listAll());
    await assertFails(storageAs("u2").ref(prefix).listAll());
  }
});

test("nothing outside the album is readable or writable", async () => {
  await seedFile("other/file.jpg");
  await assertFails(read(storageAs("u1"), "other/file.jpg"));
  await assertFails(upload(storageAs("u1"), "other/new.jpg"));
  await assertFails(upload(storageAs("u1"), `albums/live/u1_0/${UPLOAD_ID}/sub/full.jpg`));
});

// -- writing --

test("the uploader writes the thumbnail and the full photo of their uploading photo", async () => {
  await assertSucceeds(upload(storageAs("u1"), filePath("live", "u1_0", "thumb.jpg"), 100 * KB));
  await assertSucceeds(upload(storageAs("u1"), filePath("live", "u1_0", "full.jpg"), MB));
  // Retry writes the same files again.
  await assertSucceeds(upload(storageAs("u1"), filePath("live", "u1_0", "full.jpg")));
});

test("a verified association organizer writes its own photo's files", async () => {
  await seedFirestore({ "events/club/photos/verifiedClub_1": photo("verifiedClub") });
  await assertSucceeds(upload(associationStorage("verifiedClub"),
    filePath("club", "verifiedClub_1")));
});

test("files go only under the photo document's own uploadId", async () => {
  await assertFails(upload(storageAs("u1"),
    filePath("live", "u1_0", "full.jpg", OTHER_UPLOAD_ID)));
});

test("files are written only until the adding window closes, 23 days before expiresAt", async () => {
  await seedFirestore({
    "events/live/photos/u1_1": photo("u1", "uploading", UPLOAD_ID, 23 * DAY + 120_000),
    "events/live/photos/u1_2": photo("u1", "uploading", UPLOAD_ID, 23 * DAY - 120_000),
  });
  await assertSucceeds(upload(storageAs("u1"), filePath("live", "u1_1")));
  await assertFails(upload(storageAs("u1"), filePath("live", "u1_2")));
});

test("a ready photo's files can't be written again", async () => {
  await seedFirestore({ "events/live/photos/u1_0": photo("u1", "ready") });
  await assertFails(upload(storageAs("u1"), filePath("live", "u1_0")));
});

test("nobody writes another student's photo, or one with no document", async () => {
  await assertFails(upload(storageAs("u2"), filePath("live", "u1_0")));
  await assertFails(upload(storageAs("u1"), filePath("live", "u1_1")));
});

test("uploads stop at the deletion marker, while the profile is still there", async () => {
  // deleteAccount writes the marker first, then deletes the check-ins, then the profile (#425).
  await seedFirestore({ "deletedAccounts/u1": {} });
  await assertFails(upload(storageAs("u1"), filePath("live", "u1_0", "thumb.jpg")));
  await assertFails(upload(storageAs("u1"), filePath("live", "u1_0")));
  await deleteFirestore("users/u1");
  await assertFails(upload(storageAs("u1"), filePath("live", "u1_0")));
});

test("writing needs a verified email", async () => {
  await assertFails(upload(storageAs("u1", "student@epfl.ch", false), filePath("live", "u1_0")));
  await assertFails(upload(env.unauthenticatedContext().storage(), filePath("live", "u1_0")));
});

test("only full.jpg and thumb.jpg, as JPEG", async () => {
  for (const file of ["photo.jpg", "full.png", "thumb.jpeg", "full.jpg.exe"]) {
    await assertFails(upload(storageAs("u1"), filePath("live", "u1_0", file)));
  }
  await assertFails(upload(storageAs("u1"), filePath("live", "u1_0"), 10 * KB, "image/png"));
  await assertFails(upload(storageAs("u1"), filePath("live", "u1_0"), 10 * KB, "text/html"));
});

test("the full photo is at most 1 MB and the thumbnail at most 100 KB", async () => {
  await assertFails(upload(storageAs("u1"), filePath("live", "u1_0", "full.jpg"), MB + 1));
  await assertFails(upload(storageAs("u1"), filePath("live", "u1_0", "thumb.jpg"), 100 * KB + 1));
});

test("no client deletes a file, not even its uploader", async () => {
  await seedFile(filePath("live", "u1_0"));
  await assertFails(storageAs("u1").ref(filePath("live", "u1_0")).delete());
  await assertFails(storageAs("u2").ref(filePath("live", "u1_0")).delete());
});

test("the seeded files are really there, so the denied reads are the rules'", async () => {
  let metadata;
  await env.withSecurityRulesDisabled(async (context) => {
    metadata = await read(context.storage(), filePath("live", "u2_0"));
  });
  assert.equal(metadata.contentType, "image/jpeg");
});

// -- profile photos (#453, decided in #366, Architecture Diagram 3.9) --

/** The profile photo of [uid]. */
function photoPath(uid) {
  return `profilePhotos/${uid}.jpg`;
}

/** The public profile of the fictional student [uid], which only a student writes. */
async function seedPublicProfile(uid) {
  await seedFirestore({
    [`publicProfiles/${uid}`]: {
      displayName: "Test Student", section: "IN", year: "BA3", interests: [],
    },
  });
}

/**
 * An association account [uid] with an @epfl.ch email (#161): still an association. Verified
 * unless [verified] is false.
 */
async function epflAssociationStorage(uid, verified = true) {
  await seedFirestore({
    [`users/${uid}`]: { uid, accountType: "association", isAssociationVerified: verified },
  });
  return storageAs(uid, "club@epfl.ch");
}

/**
 * Storage as each kind of association account, by UID: verified or pending, with its own email
 * or an @epfl.ch one.
 */
async function everyAssociationStorage() {
  await seedFirestore({
    "users/pendingClub": {
      uid: "pendingClub", accountType: "association", isAssociationVerified: false,
    },
  });
  return {
    verifiedClub: associationStorage("verifiedClub"),
    pendingClub: associationStorage("pendingClub"),
    epflClub: await epflAssociationStorage("epflClub"),
    pendingEpflClub: await epflAssociationStorage("pendingEpflClub", false),
  };
}

/** Deletes the file at [filePathToDelete] with the rules off, as deleteAccount does. */
async function deleteStoredFile(filePathToDelete) {
  await env.withSecurityRulesDisabled(async (context) => {
    await context.storage().ref(filePathToDelete).delete();
  });
}

test("a student uploads their own profile photo, up to 500 KB, and replaces it", async () => {
  await seedPublicProfile("u1");
  await assertSucceeds(upload(storageAs("u1"), photoPath("u1"), 500 * KB));
  await assertSucceeds(upload(storageAs("u1"), photoPath("u1"), 20 * KB));
});

test("a profile photo is a JPEG of at most 500 KB", async () => {
  await seedPublicProfile("u1");
  await assertFails(upload(storageAs("u1"), photoPath("u1"), 500 * KB + 1));
  await assertFails(upload(storageAs("u1"), photoPath("u1"), 10 * KB, "image/png"));
  await assertFails(upload(storageAs("u1"), photoPath("u1"), 10 * KB, "text/html"));
});

test("a student writes only their own profile photo's path", async () => {
  await seedPublicProfile("u1");
  await seedPublicProfile("u2");
  await assertFails(upload(storageAs("u1"), photoPath("u2")));
  for (const name of [
    "u1", "u1.png", "u1.jpeg", "xu1.jpg", "u1.jpg.jpg", "u1/photo.jpg", "u1.jpg/x",
  ]) {
    await assertFails(upload(storageAs("u1"), `profilePhotos/${name}`));
  }
});

// The write checks the private profile, not the public one (decided 2026-12-03, #453).
test("a student saved before #229, without a public profile yet, uploads a profile photo", async () => {
  // u4 has a private profile but no public one; the photo's time waits for the public copy.
  await assertSucceeds(upload(storageAs("u4"), photoPath("u4")));
});

test("a profile photo upload needs the student's own users/{uid}, public profile or not", async () => {
  await seedPublicProfile("newStudent");
  await assertFails(upload(storageAs("newStudent"), photoPath("newStudent")));
});

// A student without a username can delete users/{uid} and create it again as an association's,
// which keeps their public profile; deleteAccount refuses associations, so it would stay forever.
test("a profile recreated as an unverified association can't upload, though its public profile stays", async () => {
  await seedPublicProfile("u1");
  await seedFirestore({
    "users/u1": { uid: "u1", accountType: "association", isAssociationVerified: false },
  });
  await assertFails(upload(storageAs("u1"), photoPath("u1")));
});

// Known gap (#453 review), written down in docs/Operations.md and CONTEXT.md instead of widening
// a rule: a photo uploaded before the profile became an association's stays, readable by any
// student, and neither its owner (no longer a student) nor deleteAccount (which refuses
// associations) can remove it, so whoever deletes the association by hand deletes it too.
test("known gap: a student turned association can't replace or delete its old photo", async () => {
  await seedPublicProfile("u1");
  await assertSucceeds(upload(storageAs("u1"), photoPath("u1")));
  // Allowed while u1 has no username; the public profile stays.
  await deleteFirestore("users/u1");
  await seedFirestore({
    "users/u1": { uid: "u1", accountType: "association", isAssociationVerified: false },
  });
  await assertFails(upload(storageAs("u1"), photoPath("u1"), 20 * KB));
  await assertFails(storageAs("u1").ref(photoPath("u1")).delete());
  await assertSucceeds(read(storageAs("u2"), photoPath("u1")));
});

test("a profile photo upload stops at the deletion marker, public profile or not", async () => {
  await seedPublicProfile("u1");
  await seedFirestore({ "deletedAccounts/u1": {} });
  await assertFails(upload(storageAs("u1"), photoPath("u1")));
});

// deleteAccount's profile transaction writes the marker and deletes both profiles, then it deletes
// the photo; the deleted user's ID token stays valid for up to an hour (#445 review).
test("a deleted account's still-valid token can't upload a profile photo again", async () => {
  await seedPublicProfile("u1");
  await assertSucceeds(upload(storageAs("u1"), photoPath("u1")));
  await seedFirestore({ "deletedAccounts/u1": {} });
  await deleteFirestore("users/u1");
  await deleteFirestore("publicProfiles/u1");
  await assertFails(upload(storageAs("u1"), photoPath("u1")));
});

// The case the #445 review asked for: once deleteAccount has also deleted the photo, uploading
// one again is a new file, not a replacement.
test("after deleteAccount, a fresh upload with the still-valid token is denied", async () => {
  await seedPublicProfile("u1");
  await seedFile(photoPath("u1"));
  await seedFirestore({ "deletedAccounts/u1": {} });
  await deleteFirestore("users/u1");
  await deleteFirestore("publicProfiles/u1");
  await deleteStoredFile(photoPath("u1"));
  await assertFails(upload(storageAs("u1"), photoPath("u1")));
});

// An association never has a public profile (only a student writes one), whatever its email.
test("no association uploads a profile photo, verified or not, @epfl.ch or not", async () => {
  for (const [uid, storage] of Object.entries(await everyAssociationStorage())) {
    await assertFails(upload(storage, photoPath(uid)));
  }
});

test("uploading a profile photo needs a verified @epfl.ch account", async () => {
  await seedPublicProfile("u1");
  await assertFails(upload(storageAs("u1", "student@epfl.ch", false), photoPath("u1")));
  await assertFails(upload(storageAs("u1", "someone@gmail.com"), photoPath("u1")));
  await assertFails(upload(env.unauthenticatedContext().storage(), photoPath("u1")));
});

test("any student reads a profile photo, with or without a profile of their own", async () => {
  await seedFile(photoPath("u1"));
  await assertSucceeds(read(storageAs("u2"), photoPath("u1")));
  await assertSucceeds(read(storageAs("u1"), photoPath("u1")));
  // No users/{uid} yet, as during the profile step: a student, as in the Firestore rules.
  await assertSucceeds(read(storageAs("newStudent"), photoPath("u1")));
});

test("no association reads a profile photo, even with an @epfl.ch email", async () => {
  await seedFile(photoPath("u1"));
  await assertFails(read(associationStorage("verifiedClub"), photoPath("u1")));
  await assertFails(read(await epflAssociationStorage("epflClub"), photoPath("u1")));
});

test("reading a profile photo needs a verified @epfl.ch account", async () => {
  await seedFile(photoPath("u1"));
  await assertFails(read(storageAs("u2", "student@epfl.ch", false), photoPath("u1")));
  await assertFails(read(storageAs("u2", "someone@gmail.com"), photoPath("u1")));
  await assertFails(read(env.unauthenticatedContext().storage(), photoPath("u1")));
});

test("nobody lists the profile photos", async () => {
  await seedFile(photoPath("u1"));
  await assertFails(storageAs("u1").ref("profilePhotos").listAll());
});

test("only its owner deletes a profile photo", async () => {
  await seedFile(photoPath("u1"));
  await assertFails(storageAs("u2").ref(photoPath("u1")).delete());
  await assertFails(storageAs("u1", "student@epfl.ch", false).ref(photoPath("u1")).delete());
  await assertSucceeds(storageAs("u1").ref(photoPath("u1")).delete());
});

test("an association can't delete a profile photo, not even at its own UID", async () => {
  await seedFile(photoPath("epflClub"));
  await assertFails((await epflAssociationStorage("epflClub")).ref(photoPath("epflClub")).delete());
});

test("a pending association can't read or delete a profile photo either", async () => {
  await seedFile(photoPath("u1"));
  const associations = await everyAssociationStorage();
  for (const uid of ["pendingClub", "pendingEpflClub"]) {
    await seedFile(photoPath(uid));
    await assertFails(read(associations[uid], photoPath("u1")));
    await assertFails(associations[uid].ref(photoPath(uid)).delete());
  }
});

test("deleting a profile photo needs a signed-in @epfl.ch student", async () => {
  await seedFile(photoPath("u1"));
  // u1's UID, but signed in with another email: no longer an EPFL account.
  await assertFails(storageAs("u1", "someone@gmail.com").ref(photoPath("u1")).delete());
  await assertFails(env.unauthenticatedContext().storage().ref(photoPath("u1")).delete());
  // Still there, so both were refused by the rules, not for a missing file.
  await assertSucceeds(read(storageAs("u2"), photoPath("u1")));
});
