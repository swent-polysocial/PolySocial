// Contributors: OpenAI Codex (shared emulator setup and registration fixtures, #503).
// Contributors: Claude (Opus 5.5, Anthropic) (the attendeeCount an account deletion lowers, against
// the Firestore emulator, from #372's prototype, #405).
"use strict";

// Runs registrations.js against the Firestore emulator, with the Admin SDK as the functions do. Run
// from the repository root with the other emulator tests (see docs/Operations.md, "Cloud
// Functions"):
// firebase emulators:exec --project demo-polysocial --only firestore,auth,functions,storage "node --test --test-concurrency=1 firebase/functions/*.emulator.test.js"
const { test } = require("node:test");
const assert = require("node:assert/strict");
const { useFirestoreEmulator } = require("./testing/firestoreEmulator");
const { seedEventAttendees } = require("./testing/emulatorAdmin");
const {
  deleteCountedRegistration,
  deleteRegistrationsOfDeletedEvent,
  deleteUserRegistrations,
} = require("./registrations");

const database = useFirestoreEmulator("attendee-count-test");

/** Stores the event [eventId] with [count] as attendeeCount (none if undefined) and [attendees]. */
function seed(eventId, data) {
  return seedEventAttendees(database(), eventId, data);
}

/** The event's stored attendeeCount ("missing", or "no event") and its registrations, sorted. */
async function state(eventId) {
  const event = await database().doc(`events/${eventId}`).get();
  const attendees = await database().collection(`events/${eventId}/attendees`).get();
  return {
    count: event.exists ? (event.get("attendeeCount") ?? "missing") : "no event",
    attendees: attendees.docs.map((attendee) => attendee.id).sort(),
  };
}

const logger = { error: () => assert.fail("the trigger failed") };

test("deleting an account's registrations lowers each of their events' counter by one", async () => {
  await seed("a", { count: 3, attendees: ["gone", "u1", "u2"] });
  await seed("b", { count: 1, attendees: ["gone"] });
  await seed("c", { count: 2, attendees: ["u1", "u2"] });

  await deleteUserRegistrations(database(), "gone");

  assert.deepEqual(await state("a"), { count: 2, attendees: ["u1", "u2"] });
  assert.deepEqual(await state("b"), { count: 0, attendees: [] });
  assert.deepEqual(await state("c"), { count: 2, attendees: ["u1", "u2"] });
});

test("running it again, as a retry does, lowers nothing twice", async () => {
  await seed("a", { count: 3, attendees: ["gone", "u1", "u2"] });
  await seed("b", { count: 2, attendees: ["gone", "u1"] });

  await deleteUserRegistrations(database(), "gone");
  await deleteUserRegistrations(database(), "gone");

  assert.deepEqual(await state("a"), { count: 2, attendees: ["u1", "u2"] });
  assert.deepEqual(await state("b"), { count: 1, attendees: ["u1"] });
});

test("a deleted event's, a counterless event's or a zero counter's registration is deleted alone", async () => {
  await database().doc("events/deleted/attendees/gone").set({ uid: "gone", registeredAt: new Date(0) });
  await seed("legacy", { attendees: ["gone", "u1"] });
  await seed("zero", { count: 0, attendees: ["gone"] });

  await deleteUserRegistrations(database(), "gone");

  assert.deepEqual(await state("deleted"), { count: "no event", attendees: [] });
  assert.deepEqual(await state("legacy"), { count: "missing", attendees: ["u1"] });
  assert.deepEqual(await state("zero"), { count: 0, attendees: [] });
});

test("a registration the student already cancelled isn't counted again", async () => {
  await seed("a", { count: 3, attendees: ["gone", "u1", "u2"] });
  const registration = database().doc("events/a/attendees/gone");
  // The student's own cancellation, as the app makes it: the registration and the counter together.
  await database().runTransaction(async (transaction) => {
    transaction.delete(registration);
    transaction.update(database().doc("events/a"), { attendeeCount: 2 });
  });

  // deleteAccount's transaction for the registration its query found just before.
  await deleteCountedRegistration(database(), registration);

  assert.deepEqual(await state("a"), { count: 2, attendees: ["u1", "u2"] });
});

test("a deleted event's trigger and an account deletion running together don't disturb each other", async () => {
  await seed("a", { count: 2, attendees: ["gone", "u1"] });
  await seed("b", { count: 2, attendees: ["gone", "u1"] });
  await database().doc("events/a").delete();

  await Promise.all([
    deleteRegistrationsOfDeletedEvent({ eventId: "a", db: database(), logger }),
    deleteUserRegistrations(database(), "gone"),
  ]);

  assert.deepEqual(await state("a"), { count: "no event", attendees: [] });
  assert.deepEqual(await state("b"), { count: 1, attendees: ["u1"] });
});

test("the trigger keeps a rewritten event's registrations and its counter, as the demo seed needs", async () => {
  await seed("demo-event", { count: 2, attendees: ["demo-1", "demo-2"] });

  // The trigger of the event's earlier deletion runs after the seed wrote it back.
  await deleteRegistrationsOfDeletedEvent({ eventId: "demo-event", db: database(), logger });

  assert.deepEqual(await state("demo-event"), { count: 2, attendees: ["demo-1", "demo-2"] });
});
