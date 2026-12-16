// Contributors: Claude (the fictional demo data's tests, written test-first, #243; trimmed to the
// safety and date checks after review).
// Contributors: Claude (Opus 5.5, Anthropic) (the demo events' attendeeCount, #405).
// Contributors: Claude (Sonnet 5.5, Anthropic) (the demo events' allowedSections, #369).
// Contributors: Claude (Opus 5.5, Anthropic) (the presenters, the past event's album, chats and
// files, written test-first, and each run's new group and upload IDs, #663); Konstantinos
// Perdikeas (directed, reviewed and owns them).
"use strict";

// Unit tests, no emulator: node firebase/functions/scripts/demoData.test.js
// They check what can go wrong silently: a document outside the demo- IDs (seeding or --remove
// would then touch real data), paths that change with the date (--remove would miss old ones), the
// Zurich date arithmetic, and profile codes the app no longer offers. The data itself isn't
// re-asserted here.
const { test } = require("node:test");
const assert = require("node:assert/strict");
const { appInterests, appProfileOptions } = require("../../appProfileOptions");
const fs = require("node:fs");
const path = require("node:path");
const { DEMO_PREFIX, MAX_PRESENTERS, STUDENTS, buildDemoData, checkPresenters, demoFiles, demoPaths, demoRun } =
  require("./demoData");

// Monday 9 November 2026, 10:00 in Zurich.
const NOW = new Date("2026-11-09T09:00:00Z");
const DAY_MS = 24 * 60 * 60 * 1000;

// Stand-ins for the Admin SDK's types, so the builder's output can be checked without it.
const types = {
  geoPoint: (latitude, longitude) => ({ geo: [latitude, longitude] }),
  timestamp: (date) => ({ at: date.toISOString() }),
  serverTime: () => ({ serverTime: true }),
};

// Fictional stand-ins for the presenters' Firebase Auth UIDs: one sorts before "demo-", one after.
const PRESENTERS = ["Presenter0uid", "zPresenter1uid"];
/** A run whose IDs are numbered upload IDs from [first] on, as random ones would be: all different. */
const numberedRun = (first = 0) => {
  let next = first;
  return demoRun(() => `upload${String(next++).padStart(16, "0")}`);
};
const RUN = numberedRun();
const build = (now = NOW, presenters = [], run = RUN) => buildDemoData({ now, run, presenters, ...types });
const PAST = "events/demo-event-picnic";
const DOC_ID = /^[A-Za-z0-9_~-]+$/;
const at = (value) => new Date(value.at);
const now = () => NOW;
// Top-level documents of a collection, such as "events/demo-event-jam" but not its groups.
const docsIn = (collection, now = NOW) =>
  build(now).filter(({ path }) => new RegExp(`^${collection}/[^/]+$`).test(path));

test("without presenters, every document has only demo- IDs, so seeding never touches real data", () => {
  for (const { path } of build()) {
    // In "events/demo-event-jam/groups/demo-group-jam" the IDs are the odd segments.
    const ids = path.split("/").filter((_, i) => i % 2 === 1);
    for (const id of ids) assert.ok(id.startsWith(DEMO_PREFIX), `${path}: ${id} isn't a demo ID`);
  }
});

test("with presenters, every document is a demo one or names a demo student, never a presenter's own", () => {
  for (const { path } of build(NOW, PRESENTERS)) {
    const [collection, id] = path.split("/");
    // Under a demo event or profile, or a pair ID with a demo student: removal finds it.
    const demoOwned =
      id.startsWith(DEMO_PREFIX) ||
      id.split("~").some((uid) => uid.startsWith(DEMO_PREFIX)) ||
      /^publicProfiles\/[^/]+\/friends\/demo-student-\d$/.test(path);
    assert.ok(demoOwned, `${path} isn't linked to a demo document`);
    for (const presenter of PRESENTERS) {
      assert.notEqual(path, `users/${presenter}`);
      assert.notEqual(path, `publicProfiles/${presenter}`);
      if (path.startsWith(`publicProfiles/${presenter}/`)) {
        assert.match(path, new RegExp(`^publicProfiles/${presenter}/friends/demo-student-\\d$`));
      }
    }
    assert.ok(["users", "associations", "publicProfiles", "events", "friendships", "chats"].includes(collection), path);
    for (const segment of path.split("/")) assert.match(segment, DOC_ID, path);
  }
});

test("presenters must be real UIDs, at most two and each once", () => {
  assert.deepEqual(checkPresenters(PRESENTERS), PRESENTERS);
  assert.equal(MAX_PRESENTERS, 2);
  assert.throws(() => checkPresenters(["a", "b", "c"]), /At most 2/);
  assert.throws(() => checkPresenters(["demo-student-1"]), /real account/);
  assert.throws(() => checkPresenters(["a/b"]), /UID/);
  assert.throws(() => checkPresenters([""]), /UID/);
  assert.throws(() => checkPresenters(["a".repeat(129)]), /UID/);
  assert.throws(() => checkPresenters(["same", "same"]), /twice/);
  assert.throws(() => build(NOW, ["demo-x"]), /real account/);
});

test("the paths don't depend on when it runs, so --remove finds everything seeded earlier", () => {
  const later = new Date(NOW.getTime() + 40 * DAY_MS);
  assert.deepEqual(build(later).map((doc) => doc.path), build().map((doc) => doc.path));
  // demoPaths lists the top-level demo documents; everything else is under one or found from one.
  assert.deepEqual(
    demoPaths(),
    build().map((doc) => doc.path).filter((path) => path.split("/").length === 2),
  );
  for (const presenters of [[], PRESENTERS]) {
    for (const { path } of build(NOW, presenters)) {
      const top = path.split("/").slice(0, 2).join("/");
      // A link found from a demo student: a friendship or chat with one, or a friend-list row
      // naming one, which --remove derives from that friendship.
      const linked =
        (/^(friendships|chats)\//.test(top) && top.includes(DEMO_PREFIX)) ||
        /^publicProfiles\/[^/]+\/friends\/demo-/.test(path);
      assert.ok(demoPaths().includes(top) || linked, `${path} isn't found by --remove`);
    }
  }
});

test("the events are upcoming within 7 days whenever the script runs, but the picnic", () => {
  const later = new Date(NOW.getTime() + 123 * DAY_MS + 5 * 60 * 60 * 1000);
  for (const now of [NOW, later]) {
    for (const { path, data } of docsIn("events", now).filter(({ path }) => path !== PAST)) {
      assert.ok(at(data.startTime) > now, `${path} starts before now`);
      assert.ok(at(data.startTime) - now < 7 * DAY_MS, `${path} starts after 7 days`);
      assert.ok(at(data.endTime) > at(data.startTime), `${path} ends before it starts`);
    }
  }
});

test("events start at the same Zurich time in winter and summer", () => {
  const zurichClock = (date) =>
    new Intl.DateTimeFormat("en-GB", { timeZone: "Europe/Zurich", hour: "2-digit", minute: "2-digit", hourCycle: "h23" })
      .format(date);
  const startClocks = (now) => docsIn("events", now).map(({ data }) => zurichClock(at(data.startTime)));
  const winter = startClocks(NOW);
  // Summer time (UTC+2) must not shift them by an hour.
  assert.deepEqual(startClocks(new Date("2027-06-14T08:00:00Z")), winter);
  // The study session is set to start at 14:00 Zurich time, not 14:00 UTC.
  assert.ok(winter.includes("14:00"), `unexpected start times ${winter}`);
});

test("public profiles use the section, year and interest codes the app offers", () => {
  const { sections, years } = appProfileOptions();
  const interests = appInterests();
  for (const { path, data } of docsIn("publicProfiles")) {
    assert.ok(sections.includes(data.section), `${path}: ${data.section}`);
    assert.ok(years.includes(data.year), `${path}: ${data.year}`);
    // Known codes, each once, in the app's order, as the rules require.
    assert.deepEqual(data.interests, interests.filter((code) => data.interests.includes(code)), path);
    assert.equal(new Set(data.interests).size, data.interests.length, path);
  }
});

test("each demo event is open to every section, so the Security Rules let students read it", () => {
  const events = docsIn("events");
  assert.ok(events.length > 0, "no demo events");
  for (const { path, data } of events) {
    assert.deepEqual(data.allowedSections, [], path);
  }
});

test("each event's attendeeCount is the whole number of registrations seeded under it", () => {
  for (const presenters of [[], PRESENTERS]) {
    const docs = build(NOW, presenters);
    const events = docs.filter(({ path }) => /^events\/[^/]+$/.test(path));
    assert.ok(events.some(({ data }) => data.attendeeCount > 0), "no demo event has anyone going");
    for (const { path, data } of events) {
      const registrations = docs.filter((doc) => doc.path.startsWith(`${path}/attendees/`));
      assert.ok(Number.isInteger(data.attendeeCount), `${path}: ${data.attendeeCount}`);
      assert.equal(data.attendeeCount, registrations.length, path);
    }
  }
});

test("every group member is registered with a marker, and no group has more than 4", () => {
  const docs = build(NOW, PRESENTERS);
  const paths = new Set(docs.map((doc) => doc.path));
  for (const { path, data } of docs.filter(({ path }) => /^events\/[^/]+\/groups\/[^/]+$/.test(path))) {
    const [, eventId, , groupId] = path.split("/");
    assert.ok(data.memberUids.length <= data.capacity && data.capacity === 4, path);
    assert.equal(data.createdBy, data.memberUids[0], path);
    for (const uid of data.memberUids) {
      assert.ok(paths.has(`events/${eventId}/attendees/${uid}`), `${uid} in ${path} isn't registered`);
      const marker = docs.find((doc) => doc.path === `events/${eventId}/groupMembers/${uid}`);
      assert.equal(marker?.data.groupId, groupId, `${uid}'s marker in ${eventId}`);
    }
  }
  // Each presenter joins the film night's and the picnic's group.
  for (const presenter of PRESENTERS) {
    assert.ok(paths.has(`events/demo-event-film/groupMembers/${presenter}`));
    assert.ok(paths.has(`${PAST}/groupMembers/${presenter}`));
  }
});

test("the picnic is past and in everyone's Memories: checked in, with photos kept 30 days after", () => {
  const later = new Date(NOW.getTime() + 37 * DAY_MS + 3 * 60 * 60 * 1000);
  for (const now of [NOW, later]) {
    const docs = build(now, PRESENTERS);
    const event = docs.find(({ path }) => path === PAST).data;
    const end = at(event.endTime);
    assert.ok(end < now, "the picnic isn't over");
    assert.ok(now - end < 7 * DAY_MS, "the picnic is too long ago for the demo");
    const kept = new Date(end.getTime() + 30 * DAY_MS).toISOString();
    const attendees = docs.filter(({ path }) => path.startsWith(`${PAST}/attendees/`)).map(({ data }) => data.uid);
    const checkIns = docs.filter(({ path }) => path.startsWith(`${PAST}/checkIns/`));
    assert.deepEqual(checkIns.map(({ data }) => data.uid).sort(), [...attendees].sort());
    for (const presenter of PRESENTERS) assert.ok(attendees.includes(presenter), presenter);
    for (const { path, data } of checkIns) {
      assert.equal(data.expiresAt.at, kept, path);
      assert.equal(data.method, "location", path);
      assert.ok(at(data.checkedInAt) >= at(event.startTime) && at(data.checkedInAt) <= end, path);
    }
    const photos = docs.filter(({ path }) => path.startsWith(`${PAST}/photos/`));
    assert.ok(photos.length >= 3, "too few photos for the album");
    for (const { path, data } of photos) {
      const photoId = path.split("/").pop();
      // The slot is the uploader's: {uploaderId}_{0-9}, and the uploader checked in.
      assert.match(photoId, new RegExp(`^${data.uploaderId}_[0-9]$`), path);
      assert.ok(attendees.includes(data.uploaderId), path);
      assert.match(data.uploadId, /^[A-Za-z0-9_-]{22}$/, path);
      assert.equal(data.status, "ready", path);
      assert.equal(data.expiresAt.at, kept, path);
      assert.ok(at(data.createdAt) < now, path);
    }
  }
});

test("each photo and profile has its files, within the Storage rules' limits", () => {
  const files = demoFiles(RUN);
  const paths = files.map((file) => file.path);
  for (const { path, data } of build(NOW).filter(({ path }) => path.startsWith(`${PAST}/photos/`))) {
    const folder = `albums/demo-event-picnic/${path.split("/").pop()}/${data.uploadId}`;
    assert.ok(paths.includes(`${folder}/full.jpg`), folder);
    assert.ok(paths.includes(`${folder}/thumb.jpg`), folder);
  }
  for (const student of STUDENTS) assert.ok(paths.includes(`profilePhotos/${student.id}.jpg`), student.id);
  const limits = { "full.jpg": 1024 * 1024, "thumb.jpg": 100 * 1024 };
  for (const file of files) {
    const bytes = fs.readFileSync(path.join(__dirname, "demoAssets", file.asset));
    // A JPEG starts with FF D8.
    assert.deepEqual([...bytes.subarray(0, 2)], [0xff, 0xd8], file.asset);
    const limit = limits[file.path.split("/").pop()] ?? 500 * 1024;
    assert.ok(bytes.length <= limit, `${file.asset}: ${bytes.length} bytes`);
  }
  assert.equal(new Set(paths).size, paths.length, "a file is written twice");
});

test("friendships are stored as the app stores them, with both friend-list rows when accepted", () => {
  const docs = build(NOW, PRESENTERS);
  const paths = new Set(docs.map((doc) => doc.path));
  const friendships = docs.filter(({ path }) => path.startsWith("friendships/"));
  for (const { path, data } of friendships) {
    const [first, second] = data.uids;
    assert.ok(first < second, path);
    assert.equal(path, `friendships/${first}~${second}`);
    assert.ok(data.uids.includes(data.requestedBy), path);
    assert.ok(at(data.createdAt) < now(), path);
    const rows = [`publicProfiles/${first}/friends/${second}`, `publicProfiles/${second}/friends/${first}`];
    if (data.status === "accepted") {
      for (const row of rows) {
        assert.equal(docs.find((doc) => doc.path === row)?.data.acceptedAt.at, data.acceptedAt.at, row);
      }
    } else {
      assert.equal(data.status, "pending", path);
      // A request someone else sent: the presenter accepts it on stage.
      assert.ok(data.requestedBy.startsWith(DEMO_PREFIX), path);
      for (const row of rows) assert.ok(!paths.has(row), row);
    }
  }
  for (const presenter of PRESENTERS) {
    const own = friendships.filter(({ data }) => data.uids.includes(presenter));
    assert.ok(own.filter(({ data }) => data.status === "accepted").length >= 2, presenter);
    assert.equal(own.filter(({ data }) => data.status === "pending").length, 1, presenter);
  }
});

test("chats are between friends, and every message is a member's, sent before now", () => {
  for (const now of [NOW, new Date("2027-06-14T21:55:00Z")]) {
    const docs = build(now, PRESENTERS);
    const accepted = new Set(
      docs.filter(({ path, data }) => path.startsWith("friendships/") && data.status === "accepted").map(({ path }) => path.split("/")[1]),
    );
    for (const { path, data } of docs.filter(({ path }) => /^chats\/[^/]+$/.test(path))) {
      const pair = path.split("/")[1];
      assert.equal(data.uids.join("~"), pair, path);
      assert.ok(accepted.has(pair), `${path}: not friends`);
    }
    const messages = docs.filter(({ path }) => path.includes("/messages/"));
    assert.ok(messages.length > 0);
    for (const { path, data } of messages) {
      // Only demo students write: the script never writes words for a presenter.
      assert.ok(data.senderId.startsWith(DEMO_PREFIX), path);
      assert.ok(at(data.createdAt) < now, `${path} is in the future`);
      assert.ok(data.text.length > 0 && data.text.length <= 1000, path);
      const chat = docs.find((doc) => doc.path === path.split("/messages/")[0]).data;
      assert.ok((chat.uids ?? chat.memberUids).includes(data.senderId), `${path}: not a member`);
    }
  }
});

test("each run gives its groups and uploads new IDs, so the last run's late cleanups can't reach them", () => {
  const ids = (run) => {
    const docs = build(NOW, PRESENTERS, run);
    const groups = docs.filter(({ path }) => /^events\/[^/]+\/groups\/[^/]+$/.test(path)).map(({ path }) => path);
    const uploads = docs.filter(({ path }) => path.startsWith(`${PAST}/photos/`)).map(({ data }) => data.uploadId);
    const folders = demoFiles(run).map(({ path }) => path).filter((path) => path.startsWith("albums/"));
    return { docs, groups, uploads, folders };
  };
  const first = ids(numberedRun(0));
  const second = ids(numberedRun(100));
  assert.equal(first.groups.length, 5);
  // deleteGroupMessages empties a group's chat by its path, deletePhotoFiles an upload's folder.
  for (const group of first.groups) assert.ok(!second.groups.includes(group), group);
  for (const upload of first.uploads) assert.ok(!second.uploads.includes(upload), upload);
  for (const file of first.folders) assert.ok(!second.folders.includes(file), file);
  // The photo slots and every top-level path stay, so --remove still finds them.
  const slots = (docs) => docs.filter(({ path }) => path.startsWith(`${PAST}/photos/`)).map(({ path }) => path);
  assert.deepEqual(slots(second.docs), slots(first.docs));
  const top = (docs) => docs.map(({ path }) => path).filter((path) => path.split("/").length === 2);
  assert.deepEqual(top(second.docs), top(first.docs));
  // The film and picnic chats, the markers and the files all follow the run's IDs.
  for (const { docs, groups, folders } of [first, second]) {
    for (const group of groups.filter((path) => /demo-group-(film|picnic)-/.test(path))) {
      assert.equal(docs.filter(({ path }) => path.startsWith(`${group}/messages/`)).length, 3, group);
    }
    for (const { path, data } of docs.filter(({ path }) => /\/groupMembers\//.test(path))) {
      assert.ok(groups.includes(`${path.split("/groupMembers/")[0]}/groups/${data.groupId}`), path);
    }
    for (const { path, data } of docs.filter(({ path }) => path.startsWith(`${PAST}/photos/`))) {
      assert.ok(folders.includes(`albums/demo-event-picnic/${path.split("/").pop()}/${data.uploadId}/full.jpg`), path);
    }
  }
});
