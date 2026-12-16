// Contributors: Claude (the fictional demo data for the M2 review, #243).
// Contributors: Claude (Opus 5.5, Anthropic) (each demo event's attendeeCount, #405).
// Contributors: Claude (Sonnet 5.5, Anthropic) (each demo event's allowedSections, #369).
// Contributors: Claude (Opus 5.5, Anthropic) (a past event with check-ins and album photos,
// profile photos, friendships, group and one-to-one chats, and the presenters' links, #663);
// Konstantinos Perdikeas (directed, reviewed and owns it).
"use strict";

// The fictional data seedDemo.js writes for a demo: a verified association, eight public events
// over the next week around EPFL, a picnic four days ago whose album has photos (Memories, #394),
// groups with their chats, friendships, one-to-one chats, and the fictional students' profile
// photos. Every document ID starts with DEMO_PREFIX, except the links to the presenters: the real
// accounts used on stage, passed as `presenters`, become friends of demo students, chat with them,
// join a demo group and went to the picnic. Their own profiles are never written; only documents
// that name a demo student or sit under a demo event are. The fields are the ones the app writes
// (the Firestore mappings under app/src/main/java/com/polysocial/model), so the app and the
// Security Rules read them like their own. Nothing here is a real person, address or
// organization; only the venues are real places. Every message is a demo student's: the script
// never writes words for a presenter.

const DEMO_PREFIX = "demo-";
const ZONE = "Europe/Zurich";

const ASSOCIATION = "demo-association";

/** At most 2 presenters: the demo groups they join hold 4 people (GROUP_CAPACITY in the app). */
const MAX_PRESENTERS = 2;

/** What a Firebase Auth UID can be: 1 to 128 letters, digits, `-` or `_` (as in chats.js). */
const UID_PATTERN = /^[A-Za-z0-9_-]{1,128}$/;

/** Fictional students, with codes from ProfileOptions.kt and interests in INTERESTS order. */
const STUDENTS = [
  { id: "demo-student-1", name: "Léa Martin", section: "IN", year: "BA3", interests: ["music", "games", "tech"],
    bio: "Guitar, board games and too many side projects." },
  { id: "demo-student-2", name: "Noah Keller", section: "SC", year: "BA5", interests: ["sports", "outdoors", "tech"],
    bio: "Volleyball after class, hiking on weekends." },
  { id: "demo-student-3", name: "Inès Rossi", section: "AR", year: "MA1", interests: ["cinema", "photography", "arts"],
    bio: "Always looking for someone to go to the cinema with." },
  { id: "demo-student-4", name: "Jonas Weber", section: "GM", year: "BA1", interests: ["sports", "music", "parties"],
    bio: "First year, new to Lausanne." },
  { id: "demo-student-5", name: "Sara Haddad", section: "SV", year: "MA2", interests: ["music", "cooking", "volunteering"],
    bio: "I cook too much, so come and eat." },
  { id: "demo-student-6", name: "Tim Nguyen", section: "IN", year: "BA3", interests: ["games", "tech", "startups"],
    bio: "Strategy games and hackathons." },
];

/**
 * The events, each `day` days after today in Zurich, from `start` to `end` (local "HH:MM").
 * Starting tomorrow at the earliest and within six days keeps them all upcoming and inside the
 * window the Events tab and the map show, whenever the script runs.
 */
const EVENTS = [
  {
    id: "demo-event-study", by: "demo-student-1", category: "STUDY", day: 1, start: "14:00", end: "17:00", capacity: 20,
    title: "Analysis II exam prep", place: "Rolex Learning Center", at: [46.5184, 6.5681],
    description: "Going through last year's exam together. Bring your notes; we'll split into small tables.",
  },
  {
    id: "demo-event-jam", by: ASSOCIATION, category: "PARTY", day: 2, start: "20:30", end: "23:30", capacity: null,
    title: "Open-air jam session", place: "Satellite", at: [46.5206, 6.5655],
    description: "Bring an instrument or just come to listen. Open stage all evening.",
  },
  {
    id: "demo-event-volleyball", by: "demo-student-2", category: "SPORTS", day: 2, start: "18:00", end: "20:00", capacity: 12,
    title: "Beach volleyball after class", place: "UNIL-EPFL Sports Centre", at: [46.5185, 6.5793],
    description: "Casual games, all levels welcome. Teams are mixed on the spot.",
  },
  {
    id: "demo-event-film", by: "demo-student-3", category: "CULTURE", day: 3, start: "19:30", end: "22:00", capacity: null,
    title: "Film night: Swiss classics", place: "Rolex Forum", at: [46.5187, 6.5676],
    description: "Two short Swiss classics with subtitles, then a chat over drinks.",
  },
  {
    id: "demo-event-run", by: "demo-student-4", category: "SPORTS", day: 4, start: "17:30", end: "19:00", capacity: null,
    title: "Sunset run by the lake", place: "Parc du Denantou", at: [46.5094, 6.6506],
    description: "An easy 6 km along the lake, about 6 min/km. We wait for everyone.",
  },
  {
    id: "demo-event-cooking", by: "demo-student-5", category: "OTHER", day: 5, start: "18:30", end: "21:00", capacity: 8,
    title: "Cooking together: Lebanese dinner", place: "EPFL Esplanade", at: [46.5197, 6.5661],
    description: "We cook mezze together, then eat. Ingredients are shared; tell us about allergies.",
  },
  {
    id: "demo-event-vinyl", by: ASSOCIATION, category: "CULTURE", day: 5, start: "20:00", end: "22:00", capacity: 40,
    title: "Vinyl listening night", place: "SG building, EPFL", at: [46.5193, 6.5633],
    description: "Members bring their favourite records; we listen to one side each.",
  },
  {
    id: "demo-event-boardgames", by: "demo-student-6", category: "OTHER", day: 6, start: "19:00", end: "22:30", capacity: null,
    title: "Board games evening", place: "Le Giacometti", at: [46.5198, 6.5629],
    description: "Strategy and party games, from quick rounds to a long campaign.",
  },
];

/**
 * The picnic four days ago, the one past event: its album holds PHOTOS, so it shows in the
 * Memories of everyone who checked in (#394), for the 30 days after its check-in window.
 */
const PAST_EVENT = {
  id: "demo-event-picnic", by: "demo-student-5", category: "OTHER", day: -4, start: "12:00", end: "15:00", capacity: null,
  title: "Lakeside picnic", place: "Vidy beach", at: [46.5155, 6.596],
  description: "Bring something to share and a frisbee. We stay until sunset.",
};

/** Who went to the picnic and checked in, besides the presenters. */
const PICNIC_CHECKED_IN = ["demo-student-2", "demo-student-5", "demo-student-6"];

/**
 * Groups (the creator first), each `key` the start of its ID (see demoRun). `presenters: true` adds
 * the presenters after the demo members; those groups keep room for MAX_PRESENTERS. The others stay
 * open (at most 3 of 4 places taken).
 */
const GROUPS = [
  { key: "demo-group-jam", event: "demo-event-jam", members: ["demo-student-4", "demo-student-1", "demo-student-5"] },
  { key: "demo-group-volleyball", event: "demo-event-volleyball", members: ["demo-student-2", "demo-student-4"] },
  { key: "demo-group-study", event: "demo-event-study", members: ["demo-student-6"] },
  { key: "demo-group-film", event: "demo-event-film", members: ["demo-student-3", "demo-student-1"], presenters: true },
  { key: "demo-group-picnic", event: PAST_EVENT.id, members: ["demo-student-6", "demo-student-2"], presenters: true },
];

/** Album photos of the picnic: the uploader's slot, its file in demoAssets, minutes after the start. */
const PHOTOS = [
  { by: "demo-student-5", slot: 0, asset: "album-0", minutes: 20 },
  { by: "demo-student-2", slot: 0, asset: "album-1", minutes: 45 },
  { by: "demo-student-6", slot: 0, asset: "album-3", minutes: 70 },
  { by: "demo-student-5", slot: 1, asset: "album-4", minutes: 100 },
  { by: "demo-student-2", slot: 1, asset: "album-2", minutes: 170 },
  { by: "demo-student-6", slot: 1, asset: "album-5", minutes: 175 },
];

/** Accepted friendships between demo students (friends in common for Find a group). */
const DEMO_FRIENDS = [
  ["demo-student-1", "demo-student-2"],
  ["demo-student-3", "demo-student-5"],
  ["demo-student-2", "demo-student-6"],
];

/** Each presenter's accepted demo friends, and the demo student whose request is pending. */
const PRESENTER_FRIENDS = ["demo-student-1", "demo-student-2", "demo-student-3", "demo-student-6"];
const PRESENTER_REQUEST_FROM = "demo-student-4";

/**
 * Group chats: messages by demo members, `ago` minutes before now (an upcoming event's, which must
 * stay in the past whenever the script runs) or `afterStart` minutes after the past event's start.
 */
const GROUP_MESSAGES = {
  "demo-group-film": [
    { by: "demo-student-3", ago: 60 * 5, text: "Hi all! Shall we meet at the Rolex Forum entrance at 19:15?" },
    { by: "demo-student-1", ago: 60 * 4, text: "Works for me. I'll save us seats near the middle." },
    { by: "demo-student-3", ago: 30, text: "There are drinks after the films, so stay for a chat." },
  ],
  "demo-group-picnic": [
    { by: "demo-student-6", afterStart: -60 * 20, text: "I'll bring the frisbee and some snacks." },
    { by: "demo-student-2", afterStart: -60 * 19, text: "Great, I have a big blanket. Meet at the beach entrance?" },
    { by: "demo-student-6", afterStart: 200, text: "That was fun! The photos are in the album." },
  ],
};

/** One-to-one chats of each presenter: messages by the demo friend, `minutes` before now. */
const PRESENTER_CHATS = {
  "demo-student-1": [
    { minutes: 60 * 26, text: "Hey! Are you coming to the film night?" },
    { minutes: 60 * 25, text: "We're in a group already, join us if you like." },
  ],
  "demo-student-3": [
    { minutes: 60 * 3, text: "Thanks for the picnic photos tip, the album is great." },
  ],
};

/** Minutes Zurich is ahead of UTC at [date]. */
function zurichOffsetMinutes(date) {
  const name = new Intl.DateTimeFormat("en-US", { timeZone: ZONE, timeZoneName: "longOffset" })
    .formatToParts(date)
    .find((part) => part.type === "timeZoneName").value; // "GMT+01:00"
  const match = name.match(/GMT([+-])(\d{2}):(\d{2})/);
  if (!match) return 0;
  const minutes = Number(match[2]) * 60 + Number(match[3]);
  return match[1] === "-" ? -minutes : minutes;
}

/** The moment it is [time] ("HH:MM") in Zurich, [day] days after [now]'s date in Zurich. */
function zurichTime(now, day, time) {
  const parts = Object.fromEntries(
    new Intl.DateTimeFormat("en-CA", { timeZone: ZONE, year: "numeric", month: "2-digit", day: "2-digit" })
      .formatToParts(now)
      .map((part) => [part.type, part.value]),
  );
  const [hour, minute] = time.split(":").map(Number);
  const wall = Date.UTC(Number(parts.year), Number(parts.month) - 1, Number(parts.day) + day, hour, minute);
  return new Date(wall - zurichOffsetMinutes(new Date(wall)) * 60 * 1000);
}

const MINUTE_MS = 60 * 1000;
const DAY_MS = 24 * 60 * MINUTE_MS;

/** How long check-ins and album photos are kept after the check-in window (CheckIn.kt). */
const KEPT_AFTER_WINDOW_MS = 30 * DAY_MS;

/** The pair ID of two UIDs, as the app's friendshipId: sorted, joined by `~`. */
function pairId(a, b) {
  return a < b ? `${a}~${b}` : `${b}~${a}`;
}

/**
 * The IDs one run of the script gives its groups and album uploads, each drawn from [newId] (an
 * upload ID in the app's format, [A-Za-z0-9_-]{22}): `{ groupIds, uploadIds }`, a group's ID its
 * key and a new ID, and one upload ID per photo, in PHOTOS order. They are new on every run
 * because the cleanup triggers of the previous run's deletion may still be running (Lucas's review
 * of #684): deleteGroupMessages empties a group's chat even once the group exists again, and
 * deletePhotoFiles deletes the deleted photo's upload folder, so the same IDs would let a late run
 * empty the new chats and delete the new photos' files. The paths --remove needs don't use them:
 * it deletes the events with everything under them and every file under a demo album.
 */
function demoRun(newId) {
  return {
    groupIds: Object.fromEntries(GROUPS.map((group) => [group.key, `${group.key}-${newId()}`])),
    uploadIds: PHOTOS.map(() => newId()),
  };
}

/** The Storage folder of a photo's files in [run]: `albums/{eventId}/{photoId}/{uploadId}`. */
function photoFolder(run, index) {
  const photo = PHOTOS[index];
  return `albums/${PAST_EVENT.id}/${photo.by}_${photo.slot}/${run.uploadIds[index]}`;
}

/**
 * Checks the presenters' UIDs: each a Firebase Auth UID, none a demo ID, no duplicate, at most
 * MAX_PRESENTERS. Returns them; throws an Error explaining what's wrong.
 */
function checkPresenters(presenters) {
  if (presenters.length > MAX_PRESENTERS) {
    throw new Error(`At most ${MAX_PRESENTERS} presenters: the demo groups hold 4 people`);
  }
  for (const uid of presenters) {
    if (!UID_PATTERN.test(uid)) throw new Error(`--presenter needs a Firebase Auth UID, not ${uid}`);
    if (uid.startsWith(DEMO_PREFIX)) throw new Error(`--presenter is a real account's UID, not ${uid}`);
  }
  if (new Set(presenters).size !== presenters.length) throw new Error("A presenter is given twice");
  return presenters;
}

/**
 * The demo documents as `{ path, data }`, for a script running at [now] with the IDs of [run] (see
 * demoRun), linked to the real accounts [presenters] (see checkPresenters). The Admin SDK's types
 * come in as functions, so this stays plain data that tests can check without Firebase:
 * [geoPoint] (latitude, longitude), [timestamp] (a Date) and [serverTime] (the server's time).
 */
function buildDemoData({ now, run, presenters = [], geoPoint, timestamp, serverTime }) {
  checkPresenters(presenters);
  const at = (ms) => timestamp(new Date(ms));
  const docs = [];
  const add = (path, data) => docs.push({ path, data });
  add(`users/${ASSOCIATION}`, {
    uid: ASSOCIATION,
    // .invalid is reserved: this address can never belong to anyone. Nobody signs in as it.
    email: "campus-sounds@demo.invalid",
    displayName: "",
    section: "",
    year: "",
    interests: [],
    accountType: "association",
    isAssociationVerified: true,
    createdAt: serverTime(),
  });
  add(`associations/${ASSOCIATION}`, {
    name: "Campus Sounds",
    type: "CLUB",
    about: "A fictional music club for the PolySocial demo: jam sessions, listening nights and concerts on campus.",
    website: "https://campus-sounds.invalid",
    createdAt: serverTime(),
  });
  for (const student of STUDENTS) {
    add(`publicProfiles/${student.id}`, {
      displayName: student.name,
      section: student.section,
      year: student.year,
      interests: [...student.interests],
      profileVisibility: "public",
      bio: student.bio,
      // The time of the photo in demoAssets, which the app fetches from profilePhotos/{uid}.jpg.
      photoUpdatedAt: at(now.getTime() - DAY_MS),
    });
  }

  // Who is going: each group's members, the presenters in theirs, and the picnic's check-ins.
  const groups = GROUPS.map((group) => ({
    ...group,
    id: run.groupIds[group.key],
    members: group.presenters ? [...group.members, ...presenters] : [...group.members],
  }));
  const events = [...EVENTS, PAST_EVENT];
  const going = new Map(events.map((event) => [event.id, new Set()]));
  for (const group of groups) for (const uid of group.members) going.get(group.event).add(uid);
  const checkedIn = [...PICNIC_CHECKED_IN, ...presenters];
  for (const uid of checkedIn) going.get(PAST_EVENT.id).add(uid);
  const times = new Map(
    events.map((event) => [
      event.id,
      { start: zurichTime(now, event.day, event.start), end: zurichTime(now, event.day, event.end) },
    ]),
  );
  for (const event of events) {
    const { start, end } = times.get(event.id);
    add(`events/${event.id}`, {
      title: event.title,
      description: event.description,
      category: event.category,
      location: geoPoint(event.at[0], event.at[1]),
      locationName: event.place,
      startTime: timestamp(start),
      endTime: timestamp(end),
      capacity: event.capacity,
      isPrivate: false,
      createdBy: event.by,
      organizerIds: [event.by],
      allowedUids: [event.by],
      isAssociationEvent: event.by === ASSOCIATION,
      // Open to every section: the Security Rules close an event without the field (#369).
      allowedSections: [],
      attendeeCount: going.get(event.id).size,
    });
    for (const uid of going.get(event.id)) {
      add(`events/${event.id}/attendees/${uid}`, { uid, registeredAt: serverTime() });
    }
  }

  // The picnic: its check-ins and album, kept 30 days after the check-in window like the app's.
  const picnic = times.get(PAST_EVENT.id);
  const expiresAt = at(picnic.end.getTime() + KEPT_AFTER_WINDOW_MS);
  checkedIn.forEach((uid, index) => {
    add(`events/${PAST_EVENT.id}/checkIns/${uid}`, {
      uid,
      checkedInAt: at(picnic.start.getTime() + (10 + 5 * index) * MINUTE_MS),
      method: "location",
      expiresAt,
    });
  });
  PHOTOS.forEach((photo, index) => {
    add(`events/${PAST_EVENT.id}/photos/${photo.by}_${photo.slot}`, {
      uploaderId: photo.by,
      uploadId: run.uploadIds[index],
      createdAt: at(picnic.start.getTime() + photo.minutes * MINUTE_MS),
      status: "ready",
      expiresAt,
    });
  });

  for (const group of groups) {
    const eventPath = `events/${group.event}`;
    add(`${eventPath}/groups/${group.id}`, {
      capacity: 4,
      memberUids: group.members,
      createdBy: group.members[0],
      createdAt: serverTime(),
    });
    for (const uid of group.members) add(`${eventPath}/groupMembers/${uid}`, { groupId: group.id });
    (GROUP_MESSAGES[group.key] ?? []).forEach((message, index) => {
      const sent =
        message.ago === undefined
          ? times.get(group.event).start.getTime() + message.afterStart * MINUTE_MS
          : now.getTime() - message.ago * MINUTE_MS;
      add(`${eventPath}/groups/${group.id}/messages/demo-message-${index + 1}`, {
        senderId: message.by,
        text: message.text,
        createdAt: at(sent),
      });
    });
  }

  // Friendships, as accepted ones are stored (#338) with both friend-list rows the
  // syncFriendLists trigger keeps (#357): with the same acceptedAt, it finds nothing to change.
  const befriend = (a, b, daysAgo) => {
    const accepted = at(now.getTime() - daysAgo * DAY_MS);
    add(`friendships/${pairId(a, b)}`, {
      uids: [a, b].sort(),
      requestedBy: a,
      status: "accepted",
      createdAt: at(now.getTime() - (daysAgo + 1) * DAY_MS),
      acceptedAt: accepted,
    });
    add(`publicProfiles/${a}/friends/${b}`, { acceptedAt: accepted });
    add(`publicProfiles/${b}/friends/${a}`, { acceptedAt: accepted });
  };
  DEMO_FRIENDS.forEach(([a, b], index) => befriend(a, b, 10 + index));
  for (const presenter of presenters) {
    PRESENTER_FRIENDS.forEach((friend, index) => befriend(friend, presenter, 2 + index));
    add(`friendships/${pairId(PRESENTER_REQUEST_FROM, presenter)}`, {
      uids: [PRESENTER_REQUEST_FROM, presenter].sort(),
      requestedBy: PRESENTER_REQUEST_FROM,
      status: "pending",
      createdAt: at(now.getTime() - 2 * 60 * MINUTE_MS),
    });
    for (const [friend, messages] of Object.entries(PRESENTER_CHATS)) {
      const chat = `chats/${pairId(friend, presenter)}`;
      add(chat, { uids: [friend, presenter].sort() });
      messages.forEach((message, index) => {
        add(`${chat}/messages/demo-message-${index + 1}`, {
          senderId: friend,
          text: message.text,
          createdAt: at(now.getTime() - message.minutes * MINUTE_MS),
        });
      });
    }
  }
  return docs;
}

/** The demo students' profile photos as `{ path, asset }`, the asset a JPEG in demoAssets. */
function profileFiles() {
  return STUDENTS.map((student, index) => ({ path: `profilePhotos/${student.id}.jpg`, asset: `profile-${index + 1}.jpg` }));
}

/**
 * The demo's Storage files in [run] (see demoRun) as `{ path, asset }`, the asset a JPEG in
 * demoAssets: each album photo's full photo and thumbnail, and each demo student's profile photo.
 */
function demoFiles(run) {
  const albumFiles = PHOTOS.flatMap((photo, index) => [
    { path: `${photoFolder(run, index)}/full.jpg`, asset: `${photo.asset}-full.jpg` },
    { path: `${photoFolder(run, index)}/thumb.jpg`, asset: `${photo.asset}-thumb.jpg` },
  ]);
  return [...albumFiles, ...profileFiles()];
}

/**
 * The demo's own paths, which don't depend on the time, the run or the presenters, so removal finds
 * them all: every event (with everything under it), profile and other demo- document. The links
 * to the presenters (friendships, chats, friend-list rows) are found from the demo students.
 */
function demoPaths() {
  const stub = () => null;
  return buildDemoData({ now: new Date(0), run: demoRun(() => ""), geoPoint: stub, timestamp: stub, serverTime: stub })
    .map((doc) => doc.path)
    .filter((path) => path.split("/").length === 2);
}

module.exports = {
  ASSOCIATION,
  DEMO_PREFIX,
  MAX_PRESENTERS,
  STUDENTS,
  buildDemoData,
  checkPresenters,
  demoFiles,
  demoPaths,
  demoRun,
  profileFiles,
};
