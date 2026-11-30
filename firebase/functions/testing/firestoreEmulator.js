// Contributors: Claude
"use strict";

// Setup shared by the scripts' tests against the Firestore emulator alone (no Functions emulator,
// so no trigger runs while a script deletes). This folder isn't deployed (firebase.json's
// functions "ignore").
const { after, before, beforeEach } = require("node:test");
const { deleteApp, initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");

// A "demo-" project never reaches a real Firebase project.
const PROJECT_ID = "demo-polysocial";

/**
 * Registers the test file's hooks: before its tests, makes an Admin app named `appName` on the
 * Firestore emulator; before each test, deletes every document; after them, deletes the app.
 * Fails at once, with the command to run, outside `firebase emulators:exec`. Returns a function
 * giving the app's Firestore once the tests run.
 */
function useFirestoreEmulator(appName) {
  const host = process.env.FIRESTORE_EMULATOR_HOST;
  if (!host) {
    throw new Error(
      "FIRESTORE_EMULATOR_HOST is not set: run this test inside " +
        '`firebase emulators:exec --project demo-polysocial --only firestore "..."`.',
    );
  }
  let app;
  let db;
  before(() => {
    app = initializeApp({ projectId: PROJECT_ID }, appName);
    db = getFirestore(app);
  });
  after(async () => {
    if (app) await deleteApp(app);
  });
  beforeEach(async () => {
    const response = await fetch(
      `http://${host}/emulator/v1/projects/${PROJECT_ID}/databases/(default)/documents`,
      { method: "DELETE" },
    );
    if (!response.ok) {
      throw new Error(`Couldn't clear the Firestore emulator: HTTP ${response.status}`);
    }
  });
  return () => db;
}

module.exports = { useFirestoreEmulator };
