// Contributors: OpenAI Codex (shared emulator setup and registration fixtures, #503).
// Contributors: Claude
"use strict";

// Setup for tests that clear Firestore directly. Trigger-driven suites use triggerEmulator.js,
// which disables background triggers while clearing. This folder isn't deployed (firebase.json's
// functions "ignore").
const { after, before, beforeEach } = require("node:test");
const { deleteApp } = require("firebase-admin/app");
const { createEmulatorAdmin, clearEmulatorData } = require("./emulatorAdmin");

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
    ({ app, db } = createEmulatorAdmin(appName));
  });
  after(async () => {
    if (app) await deleteApp(app);
  });
  beforeEach(() => clearEmulatorData("firestore"));
  return () => db;
}

module.exports = { useFirestoreEmulator };
