// Contributors: Claude
"use strict";

const { deleteOrphans, runTriggerWork } = require("./registrations");

/**
 * An upload ID as the Security Rules accept it on a photo document (#423): 22 base64url
 * characters, 128 random bits the phone draws for each new upload.
 */
const UPLOAD_ID_PATTERN = /^[A-Za-z0-9_-]{22}$/;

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
  uploadFolder,
};
