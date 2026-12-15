// Contributors: Claude (the demo seed's command-line safety checks, written test-first, #243).
// Contributors: Claude (Opus 5.5, Anthropic) (--presenter and the Storage emulator, #663);
// Konstantinos Perdikeas (directed, reviewed and owns them).
"use strict";

// Unit tests, no emulator: node firebase/functions/scripts/seedDemo.test.js
const { test } = require("node:test");
const assert = require("node:assert/strict");
const { parseArgs } = require("./seedDemo");

const REAL = {};
const EMULATOR = { FIRESTORE_EMULATOR_HOST: "127.0.0.1:8080", FIREBASE_STORAGE_EMULATOR_HOST: "127.0.0.1:9199" };

test("seeding a real project needs the project and an explicit --yes", () => {
  assert.deepEqual(parseArgs(["--project", "polysocial-adba0", "--yes"], REAL), {
    project: "polysocial-adba0",
    remove: false,
    presenters: [],
  });
  assert.throws(() => parseArgs(["--project", "polysocial-adba0"], REAL), /--yes/);
});

test("--remove is passed through, and also needs --yes on a real project", () => {
  assert.deepEqual(parseArgs(["--project", "polysocial-adba0", "--remove", "--yes"], REAL), {
    project: "polysocial-adba0",
    remove: true,
    presenters: [],
  });
  assert.throws(() => parseArgs(["--project", "polysocial-adba0", "--remove"], REAL), /--yes/);
});

test("the project is always required, never guessed", () => {
  assert.throws(() => parseArgs(["--yes"], REAL), /--project/);
  assert.throws(() => parseArgs([], EMULATOR), /--project/);
  assert.throws(() => parseArgs(["--project"], REAL), /--project/);
  assert.throws(() => parseArgs(["--project", "--yes"], REAL), /--project/);
});

test("the emulator needs no --yes, and only takes a demo- project", () => {
  assert.deepEqual(parseArgs(["--project", "demo-polysocial"], EMULATOR), {
    project: "demo-polysocial",
    remove: false,
    presenters: [],
  });
  assert.throws(() => parseArgs(["--project", "polysocial-adba0"], EMULATOR), /demo-/);
});

test("a demo- project outside the emulator is refused, since it can't be a real one", () => {
  assert.throws(() => parseArgs(["--project", "demo-polysocial", "--yes"], REAL), /emulator/);
});

test("an unknown option is refused instead of ignored", () => {
  assert.throws(() => parseArgs(["--project", "polysocial-adba0", "--yes", "--force"], REAL), /--force/);
});

test("--presenter can be given up to twice, each a real account's UID", () => {
  assert.deepEqual(parseArgs(["--project", "p1", "--presenter", "uidA", "--yes", "--presenter", "uidB"], REAL), {
    project: "p1",
    remove: false,
    presenters: ["uidA", "uidB"],
  });
  assert.throws(() => parseArgs(["--project", "p1", "--yes", "--presenter"], REAL), /--presenter needs/);
  assert.throws(() => parseArgs(["--project", "p1", "--presenter", "--yes"], REAL), /--presenter needs/);
  assert.throws(() => parseArgs(["--project", "p1", "--yes", "--presenter", "demo-student-1"], REAL), /real account/);
  assert.throws(
    () => parseArgs(["--project", "p1", "--yes", "--presenter", "a", "--presenter", "b", "--presenter", "c"], REAL),
    /At most 2/,
  );
});

test("--remove finds the presenters' links itself, so it refuses --presenter", () => {
  assert.throws(() => parseArgs(["--project", "p1", "--remove", "--yes", "--presenter", "uidA"], REAL), /leave out/);
});

test("Firestore and Storage are both emulated or both real, never mixed", () => {
  const firestoreOnly = { FIRESTORE_EMULATOR_HOST: "127.0.0.1:8080" };
  const storageOnly = { FIREBASE_STORAGE_EMULATOR_HOST: "127.0.0.1:9199" };
  assert.throws(() => parseArgs(["--project", "demo-polysocial"], firestoreOnly), /both/);
  assert.throws(() => parseArgs(["--project", "p1", "--yes"], storageOnly), /both/);
});
