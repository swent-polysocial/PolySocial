// Contributors: OpenAI Codex (shared Admin setup and emulator cleanup, #503).
"use strict";

const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");

// A "demo-" project never reaches a real Firebase project.
const PROJECT_ID = "demo-polysocial";

/** Require an emulator address before constructing an Admin client or clearing its data. */
function emulatorHost(variable) {
  const host = process.env[variable];
  if (!host) {
    throw new Error(
      `${variable} is not set: run inside firebase emulators:exec --project ${PROJECT_ID}.`,
    );
  }
  return host;
}

/** Create the named Admin app and Firestore client for the fictional emulator project. */
function createEmulatorAdmin(appName, options = {}) {
  emulatorHost("FIRESTORE_EMULATOR_HOST");
  const app = initializeApp({ ...options, projectId: PROJECT_ID }, appName);
  return { app, db: getFirestore(app) };
}

/** Delete the selected emulator's documents or Auth accounts and fail clearly on an HTTP error. */
async function clearEmulatorData(service) {
  if (service !== "firestore" && service !== "auth") {
    throw new Error(`Unknown emulator service: ${service}.`);
  }
  const host = emulatorHost(
    service === "firestore" ? "FIRESTORE_EMULATOR_HOST" : "FIREBASE_AUTH_EMULATOR_HOST",
  );
  const resource = service === "firestore" ? "databases/(default)/documents" : "accounts";
  const response = await fetch(`http://${host}/emulator/v1/projects/${PROJECT_ID}/${resource}`, {
    method: "DELETE",
  });
  if (!response.ok) throw new Error(`Could not clear the ${service} emulator (HTTP ${response.status}).`);
}

/** Store an event and its fictional registrations, preserving an omitted counter and extra fields. */
async function seedEventAttendees(db, eventId, { count, attendees, ...fields }) {
  const data = { title: eventId, ...fields };
  if (count !== undefined) data.attendeeCount = count;
  await db.doc(`events/${eventId}`).set(data);
  for (const uid of attendees) {
    await db.doc(`events/${eventId}/attendees/${uid}`).set({ uid, registeredAt: new Date(0) });
  }
}

module.exports = { PROJECT_ID, emulatorHost, createEmulatorAdmin, clearEmulatorData, seedEventAttendees };
