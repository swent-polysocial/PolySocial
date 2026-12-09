// Contributors: Claude
"use strict";

const { deleteAllMatching, deleteOrphans, runTriggerWork } = require("./registrations");

/**
 * An upload ID as the Security Rules accept it on a photo document (#423): 22 base64url
 * characters, 128 random bits the phone draws for each new upload.
 */
const UPLOAD_ID_PATTERN = /^[A-Za-z0-9_-]{22}$/;

/** A photo document's path, `events/{eventId}/photos/{photoId}`, with its two IDs. */
const PHOTO_PATH = /^events\/([^/]+)\/photos\/([^/]+)$/;

/**
 * The Storage folder of one upload of the photo `photoId` of `eventId`,
 * `albums/{eventId}/{photoId}/{uploadId}/` (Architecture Diagram 3.12), or null when `uploadId`
 * isn't one the rules accept: the rules never store another, and without it the folder is
 * unknown. Never the slot's whole folder `albums/{eventId}/{photoId}/`: a slot used again holds
 * its new photo under another upload ID, which a late cleanup of the old one must not reach
 * (#421's PO review). The trailing slash keeps the folder from matching a longer name.
 */
function uploadFolder(eventId, photoId, uploadId) {
  return typeof uploadId === "string" && UPLOAD_ID_PATTERN.test(uploadId)
    ? `albums/${eventId}/${photoId}/${uploadId}/`
    : null;
}

/**
 * Deletes every file under `folder` in the default bucket (a photo's `full.jpg` and `thumb.jpg`,
 * the only names the Storage rules let a client write there). A folder already empty, or a file
 * deleted meanwhile (by the trigger or `deleteAccount`, which may both run for one photo), is not
 * an error, so running it again finishes the job.
 */
async function deleteFolder(storage, folder) {
  const [files] = await storage.bucket().getFiles({ prefix: folder });
  await Promise.all(files.map((file) => file.delete({ ignoreNotFound: true })));
}

/**
 * Deletes the files of every album photo the user `uid` uploaded, then the photo documents, for
 * `deleteAccount` (#425): the collection-group query `photos where uploaderId == <uid>` (its
 * index is in firestore.indexes.json), with [deleteAllMatching], 500 at a time, querying again
 * until none is left. For each photo, the files of its own upload's folder go first, then the
 * document, in one batch per page, so every file is gone before `deleteAccount` deletes the Auth
 * user and reports success (Lucas's review of #566); the `deletePhotoFiles` trigger each deleted
 * document fires then finds nothing. A failure leaves the documents of the page whose files it
 * was deleting, so a retry finds them again and finishes. A page's folders are deleted all at
 * once, up to three Storage requests a photo, without a limit: a student has at most 10 photos
 * an event (their slots, #421), so a full page of 500 means photos at 50 events or more, and if
 * the callable still runs out of time, Retry carries on with the documents left.
 *
 * It must run after the deletion marker: from then on the Firestore rules refuse the student a
 * new photo document and the `ready` update, and the Storage rules refuse a new file (#423), so
 * the query finds every photo that can still exist and no file can be written behind it. A photo
 * document whose path or upload ID isn't one the rules write has no folder anyone could know: it
 * is deleted, with a warning that holds no ID.
 *
 * @param {object} db Firestore (Admin SDK).
 * @param {{bucket: function(): object}} storage Cloud Storage (Admin SDK).
 * @param {string} uid the deleted account's UID.
 * @param {{warn: function(string, object): void}} logger where a malformed photo is reported.
 */
function deleteUserPhotos(db, storage, uid, logger) {
  const photos = db.collectionGroup("photos").where("uploaderId", "==", uid);
  return deleteAllMatching(db, photos, (page) => Promise.all(page.map((photo) => {
    const ids = PHOTO_PATH.exec(photo.ref.path);
    const folder = ids && uploadFolder(ids[1], ids[2], photo.get("uploadId"));
    if (folder) return deleteFolder(storage, folder);
    logger.warn("deleteAccount photo without its upload folder", { code: "invalid-photo" });
    return null;
  })));
}

/**
 * Runs when `events/{eventId}/photos/{photoId}` is deleted, whatever deleted it (#421): its
 * uploader, `deleteAccount`, the event's [deletePhotosOfDeletedEvent], an admin, or the TTL
 * policy on `photos.expiresAt` 30 days after the event (TTL deletions fire triggers). Deletes the
 * files of the deleted document's own upload, the folder of its `uploadId` read from the deleted
 * snapshot, never the slot's: a new photo in the same slot has another upload ID, so however late
 * this runs or retries, its files stay, and no "was it created again?" check is needed. Finding
 * no file is not an error. A deleted document without a valid `uploadId` (the rules never store
 * one, and Firestore always sends the deleted document) deletes nothing and logs a warning
 * without IDs; the bucket's lifecycle rule deletes anything left under `albums/` after 60 days.
 * A failure is logged and thrown again by [runTriggerWork], so the trigger, deployed with
 * retries, runs again until the files are gone.
 *
 * @param {object} args
 * @param {string} args.eventId the deleted photo's event ID.
 * @param {string} args.photoId the deleted photo's ID.
 * @param {object|undefined} args.deleted the deleted photo document's data, for its `uploadId`.
 * @param {{bucket: function(): object}} args.storage Cloud Storage (Admin SDK).
 * @param {{error: function(string, object): void, warn: function(string, object): void}}
 *   args.logger where a failure or a photo without its upload ID is logged.
 */
function deleteFilesOfDeletedPhoto({ eventId, photoId, deleted, storage, logger }) {
  return runTriggerWork("deletePhotoFiles", logger, async () => {
    const folder = uploadFolder(eventId, photoId, deleted?.uploadId);
    if (folder === null) {
      logger.warn("deletePhotoFiles photo without its upload folder", { code: "invalid-photo" });
      return;
    }
    await deleteFolder(storage, folder);
  });
}

/**
 * Runs when `events/{eventId}` is deleted ("Cancel event" deletes the event, #130): deletes the
 * event's album photo documents `events/{eventId}/photos/*` (#425) with [deleteOrphans], 500 per
 * transaction, querying again until none is left; each deleted document fires deletePhotoFiles,
 * which deletes its files. Once the event is gone, nobody can read or delete them: the rules read
 * the event. Like the registrations and the groups, it stops as soon as the event exists again
 * written by the same creator (the demo seed script writes its events back under the same IDs,
 * #328 review), and an event anyone else creates under that ID doesn't stop it (#382). It is its
 * own trigger beside deleteEventRegistrations and deleteEventGroups, so each is retried on its
 * own and the deployed ones keep their jobs. A failure is logged and thrown again by
 * [runTriggerWork], so the trigger runs again until every photo is gone.
 *
 * @param {object} args
 * @param {string} args.eventId the deleted event's ID.
 * @param {object|undefined} args.deleted the deleted event's data, for its `createdBy`.
 * @param {object} args.db Firestore (Admin SDK), which bypasses the Security Rules.
 * @param {{error: function(string, object): void}} args.logger where a failure is logged.
 */
function deletePhotosOfDeletedEvent({ eventId, deleted, db, logger }) {
  return runTriggerWork("deleteEventPhotos", logger, () =>
    deleteOrphans(db, db.collection("events").doc(eventId), "photos", deleted?.createdBy));
}

module.exports = {
  deleteFilesOfDeletedPhoto,
  deletePhotosOfDeletedEvent,
  deleteUserPhotos,
  uploadFolder,
};
