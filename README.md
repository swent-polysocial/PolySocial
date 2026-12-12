<!-- Contributors: OpenAI Codex (GPT-6.2 Sol, high; M3 design and milestone links, #545). -->
<!-- Contributors: OpenAI Codex (GPT-6.2 Sol, high; #447 under Lucas Pinto Ricardo’s supervision and approval). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (JDK 21 in the prerequisites, #456 review). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (the album's Features row, #388); Konstantinos Perdikeas (directed, reviewed and owns it). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (the attendee recount and the capacity deploy order, #405; the functions' deploy noted, #373). -->
<!-- Contributors: OpenAI Codex (group membership account-deletion cleanup and deploy order, #241). -->
<!-- Contributors: OpenAI Codex (manual association verification guide and PR #245 review revisions, #135). -->
<!-- Contributors: OpenAI Codex (association onboarding integration notes, #125). -->
<!-- Contributors: OpenAI Codex (Google sign-in setup and review clarifications for #106). -->
<!-- Contributors: OpenAI Codex (Google entry behavior for #107). -->
<!-- Contributors: Claude (drafted the README structure, Setup, Running and testing, Tech stack and Project links sections; Firestore index deployment, #49; Firestore emulator tests, #117; Security Rules deployment); OpenAI Codex (documented startup routing and rebase reconciliation); OpenAI Codex (Mapbox integration and setup, #50; one-off Map location privacy note, #51). -->
<!-- Contributors: OpenAI Codex (verification startup integration and Back sign-out, #31). -->
<!-- Contributors: Claude (Sprint 2 and Sprint 3 status in the Features table and the startup routing notes). -->
<!-- Contributors: OpenAI Codex (bundled Profile privacy notice and unavailable actions, #103). -->

<!-- Contributors: OpenAI Codex (CI APK download, installation and Mapbox setup instructions, #137). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) drafted the Cloud Functions section, #206; Mohamed Khellaf (reviewed and revised). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) drafted the Deploying to Firebase section, #228, and later said any team member deploys; Franciszek Najda (reviewed #228). -->
<!-- Contributors: Claude (public profiles deleted with the account, #229; the deletion marker and deploy order, after review, #229). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (deleteAccount deploy status, budget alert and image cleanup policy, 2026-11-05). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (the Seeding demo data section, #243). -->
<!-- Contributors: Claude (Fable 5.2, Anthropic) (Features table statuses, section order and the move of behavior notes to docs/App-behavior.md, #340; review fixes by Claude (Opus 5.5, Anthropic)). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (the deleteEventRegistrations trigger and registrations in deleteAccount, #275). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (the deleteEventGroups and deleteGroupMessages triggers, their tests and deploy, the event's guard on its creator, and the `testing` folder left out of the functions deploy in firebase.json, which can't hold a comment, #382). -->
<!-- Contributors: OpenAI Codex (CI signing, direct APK downloads, Firebase setup and review fixes for #383). -->
<!-- Contributors: Claude (Fable 5.2, Anthropic) (the scheduled deleteUnverifiedAccounts function, its retention period and first deploy, #226). -->
<!-- Contributors: Claude Opus 5.5 (the friendships' deploy order, #357, deleteAccount first after review); Konstantinos Perdikeas (directed, reviewed and owns it). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (the notice's deletion section that states the period, after review, #226). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (one-to-one chats and delete-for-me markers in deleteAccount, and their deploy order, #429). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (the check-in rules, TTL policy and index deploy, #467). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (the entrance code's deploy, #468). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (check-ins deleted with the account and the event, and their deploy, #472); Konstantinos Perdikeas (directed, reviewed and owns it). -->
<!-- Contributors: Claude (Sonnet 5.5, Anthropic) (the allowedSections backfill and the deploy order of #369). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (Cloud Storage's setup, its rules tests and deploy, #423); Konstantinos Perdikeas (directed, reviewed and owns it). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (the Storage emulator in the repository tests' command, #424); Konstantinos Perdikeas (directed, reviewed and owns it). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (the read markers deleted with the account, and unread chats marked done, #458). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (the M3 docs refresh: end-to-end tests, stale setup and verification notes); Konstantinos Perdikeas (directed, reviewed and owns it). -->
<!-- Contributors: Claude (Opus 5.5, Anthropic) (the demo seed's presenters, picnic album, chats, friendships and Storage files, and the generated images in firebase/functions/scripts/demoAssets, #663); Konstantinos Perdikeas (directed, reviewed and owns it). -->

# PolySocial

[![CI](https://github.com/swent-polysocial/PolySocial/actions/workflows/ci.yml/badge.svg)](https://github.com/swent-polysocial/PolySocial/actions/workflows/ci.yml)
[![Quality Gate](https://sonarcloud.io/api/project_badges/measure?project=swent-polysocial_PolySocial&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=swent-polysocial_PolySocial)
[![Coverage](https://sonarcloud.io/api/project_badges/measure?project=swent-polysocial_PolySocial&metric=coverage)](https://sonarcloud.io/summary/new_code?id=swent-polysocial_PolySocial)

> Never go alone. Find a group to attend EPFL campus events with.

An Android app built for the EPFL Software Enterprise (SwEnt) course.

## About

Many EPFL students, in particular first-years and exchange students, skip campus events. It's not that they don't hear about them (Telegram, Instagram and posters already cover that). It's that they have nobody to go with and don't want to show up alone.

PolySocial turns event discovery into group discovery. A student browses upcoming events on an interactive Lausanne map, taps **"Find a group"** on one, and is matched with a small group of other students going to the same event, based on shared interests, common friends, section and year. The group gets a chat to plan the outing, checks in together at the venue, and shares its photos in the event album.

The barrier to campus life is social rather than informational: PolySocial answers *"who do I go with?"*.

## Features

| Feature | Status |
|---|---|
| Sign up, log in and password recovery with a verified EPFL email; sign in with Google (EPFL accounts only) | Done |
| Profile with section, year, interests, a username, a bio and an optional photo; public or private profile | Done |
| Events list with search and filters (category, date, distance), grouped by day | Done |
| Event detail with a small map and public-transport directions; organizers edit or cancel their events and add student co-organizers | Done |
| Interactive map of upcoming public events, with the same filters and distance when location is allowed | Done |
| Create public or private events, with a map location picker, place search, a capacity and the sections it's open to | Done |
| "I'm going" and **My events**, available offline, with a reminder 1 h before | Done |
| **Find a group:** join or start a small group for an event, ranked by shared interests, friends, section and year | Done |
| Group chat and one-to-one chats with friends; unsend a message, delete a chat for me | Done |
| Friends: add by QR code, by username or from a profile | Done |
| Check-in at the venue (one-off GPS read or entrance QR code) | Done |
| Association accounts: sign up with any email, set up the association, verified by hand by a PolySocial admin; verified associations manage their own events | Done |
| Account deletion from Profile → Privacy & data | Done |
| Unread chats: bold rows on the Chats tab and a dot on its icon | Done |
| Shared event album, unlocked by check-in: browse, open full screen, add up to 10 photos | Done |
| Association members and roles | Planned |
| Report and block, in-app notifications | Planned |

**Privacy:** location is never tracked continuously. It is read once for a feature, and only when you allow it. Profiles, photos, chats and locations are personal data under the Swiss nLPD; students can delete their account and its data in the app (Profile → **Privacy & data**), where the full privacy notice is also available offline; associations ask the project team. Data export isn't available yet.

**Offline:** events you've loaded, your registered events and their schedule, and reminders stay available offline. The map shows cached events on whatever map tiles are already cached.

How the privacy notice, the one-off location read and the startup routing behave in detail is in [docs/App-behavior.md](docs/App-behavior.md).

## Tech stack

- **Kotlin** and **Jetpack Compose** (Material 3), **MVVM** with `StateFlow` UI state; dependency injection with **Hilt**
- **Firebase:** Authentication, Cloud Firestore (with offline persistence), Cloud Storage for photos, Cloud Functions (see [Cloud Functions](docs/Operations.md#cloud-functions)), Local Emulator Suite for tests
- **Maps:** Mapbox Maps SDK and its Compose extension; **Nominatim / OpenStreetMap** for geocoding
- **Device:** GPS (one-off location), CameraX + ML Kit to scan QR codes and ZXing to draw them, WorkManager for reminders
- **Quality:** JUnit, Robolectric, Kaspresso, MockK, JaCoCo coverage, SonarCloud, ktfmt, GitHub Actions CI

## Architecture

![PolySocial architecture: one row per feature, from the screens to the services they reach](docs/images/architecture-overview.png)

Every feature has the same layers (MVVM, as in Android's [app architecture guide](https://developer.android.com/topic/architecture)):

**Compose screen → ViewModel → repository or service interface → Firebase, Mapbox, Nominatim or the device**

- A **screen** shows its ViewModel's UI state and forwards the user's actions to it. It never reads data itself.
- A **ViewModel** (a `@HiltViewModel`, except the small `DirectionsViewModel` its screen creates) holds the screen's state in one `StateFlow` (loading, empty, success or error) and calls repositories and pure logic.
- **Pure logic** imports nothing from Android or Firebase, so it is unit-tested without a device: group matching, event filtering and validation, QR payload parsing, check-in windows, reminder times.
- A **repository or service** is a Kotlin interface with one real implementation and fakes for the tests; Hilt injects it. `ChatsRepository` is the exception: a plain class that combines `GroupRepository` and `MessageRepository` for the Chats tab. Only the implementations use Firebase, HTTP or location APIs. The Mapbox renderer is the one exception on the UI side: it draws ViewModel state and never queries data.
- Offline data comes from Firestore's own persisted cache; there is no local database.

**Packages** under `app/src/main/java/com/polysocial/`:

| Package | What it holds |
|---|---|
| `ui/navigation` | The app shell: app bar, bottom bar (Events, Map, Chats, Profile) and the `NavHost`, with one back stack per tab |
| `ui/<feature>` | Screens and their ViewModels: `auth` and `login`, `start` (startup routing), `event` (`list`, `detail`, `create`, `checkin`, `entrance`), `map`, `group`, `chat`, `friend`, `profile`, `association` (with the association accounts' own shell) |
| `ui/common`, `ui/theme` | Shared UI parts (loading and error states, form parts, chips, sheets) and the Material 3 theme |
| `model/<feature>` | The feature's data classes, its repository interfaces and their Firebase implementations, its pure logic and its Hilt modules (`…Module.kt`) |
| `model/firebase` | The Firebase instances and the session guard, which keeps one account from reading another's offline cache |
| `resources/C.kt` | Test tags |

`MainActivity` hosts the Compose app (the sign-in flow, then the app shell) and `PolySocialApp` starts Hilt. Tests live in `app/src/test` (JVM and Robolectric), `app/src/androidTest` (device tests; `emulator/` runs against the Firebase emulators, and `endtoend/` drives the whole app through its main flows: the student flow, managing an event, finding a group and chatting, a friend chat, offline registered events and the event album) and `app/src/sharedTest` (fakes both use).

**Key components:**

- **Repositories** (`model/<feature>/…Repository.kt`): `AuthRepository`, `UserProfileRepository` (the private `users/{uid}`), `PublicProfileRepository` and `UsernameRepository` (what other students see), `ProfileFriendsRepository`, `EventRepository`, `RegistrationRepository` ("I'm going", within the event's capacity), `GroupRepository`, `MessageRepository` (group chats), `OneToOneChatRepository`, `ChatsRepository` (the Chats tab), `FriendRepository`, `CheckInRepository`, `PhotoRepository` (the album, in Cloud Storage), `ProfilePhotoRepository` (the profile photo, in Cloud Storage), `AssociationRepository` with the cached `AssociationNames`, and `AccountDeletionRepository`, which calls the `deleteAccount` function.
- **Group matching** (`model/group/GroupMatching.kt`): `rankGroups` ranks an event's groups for a student by shared interests, friends, section and year. It is a deterministic heuristic in plain Kotlin, unit-tested without Firebase.
- **Device and external services**, each behind an interface: `LocationService` (one location read when asked, never tracking), `GeocodingService` (Nominatim), `ReminderScheduler` (WorkManager), `NetworkMonitor`, `DirectionsLauncher` (public-transport directions in the phone's maps app), `PhotoPreparer` (resizes and compresses photos before upload) and `QrScanner` (in `ui/friend`: CameraX and ML Kit, whose codes the pure `QrPayload` parser checks). `MapEventSource` feeds the map that `MapboxRenderer` draws.
- **Cloud Functions** (`firebase/functions`): `deleteAccount`, triggers that delete what a cancelled event or an emptied group leaves behind, the album photo deletions (`deleteEventPhotos` when an event is deleted, `deletePhotoFiles` when a photo document is deleted), `syncFriendLists`, and the daily `deleteUnverifiedAccounts`. See [Cloud Functions](docs/Operations.md#cloud-functions).
- **Security Rules:** `firebase/firestore/firestore.rules` and `firebase/storage/storage.rules` deny everything by default and decide who reads and writes what. Their tests run against the Firebase emulators (see [Running and testing](docs/Operations.md#running-and-testing)).

Navigation, each feature slice, the data model, the Security Rules table and the design decisions are on the wiki's **[Architecture Diagram](https://github.com/swent-polysocial/PolySocial/wiki/Architecture-Diagram)** page (source: [`docs/Architecture-Diagram.md`](docs/Architecture-Diagram.md)). The decisions in force and the known traps are in [`CONTEXT.md`](CONTEXT.md).

## Setup

The app needs two private files that are **not in the repository**. Both are git-ignored and must never be committed, because the repository is public.

| File | What it holds | How to get it |
|---|---|---|
| `local.properties` (repository root) | The Android SDK path: `sdk.dir=/path/to/Android/Sdk`. Also `MAPBOX_ACCESS_TOKEN`, the team’s dedicated public Mapbox token. | Android Studio creates it when you open the project. Otherwise, write that one line yourself. |
| `app/google-services.json` | The Firebase configuration for `com.polysocial` | Firebase console → Project settings → *Your apps* → Android app `com.polysocial` → download `google-services.json`. Or ask a teammate. |

**Prerequisites:** Android Studio with the Android SDK (compile SDK 37), and JDK 21 or newer, as CI uses: the rules emulator needs it, and the organizer initials' unit tests need a JDK whose `BreakIterator` keeps a flag emoji whole (JDK 20 or newer).

Then build with `./gradlew assembleDebug` (on Windows, `./gradlew.bat assembleDebug`). CI creates both private files from GitHub secrets.

Before every commit, check that `git status` never lists these files. If it does, fix `.gitignore` first and don't commit them.

The Mapbox token's rules, Google sign-in and the CI signing key are in [`docs/Operations.md`](docs/Operations.md#setup).

## Running and testing

Run from the repository root:

```bash
./gradlew assembleDebug        # build the debug APK
./gradlew installDebug         # install it on a running emulator or device
./gradlew ktfmtFormat          # format the code (run before every commit)
./gradlew ktfmtCheck lint      # formatting and lint checks, as in CI
./gradlew check                # unit tests (JVM and Robolectric)
./gradlew connectedCheck       # instrumented tests (needs an emulator or device)
./gradlew jacocoTestReport     # coverage report, as uploaded to SonarCloud
```

The Security Rules tests, the tests against the Firebase emulators, the Cloud Functions tests, the deploys and the maintenance scripts are in [`docs/Operations.md`](docs/Operations.md#running-and-testing).

## Project links

- **Figma mockups** are maintained on [M3](https://www.figma.com/design/7Gt7tmy1ikpNyNBh1P6QdY/App-Mockup?node-id=1930-1634). The [M2 page](https://www.figma.com/design/7Gt7tmy1ikpNyNBh1P6QdY/App-Mockup?node-id=123-467) shows the [M2 delivery version](https://www.figma.com/design/7Gt7tmy1ikpNyNBh1P6QdY/App-Mockup?version-id=2420714461856722284&node-id=130-657). The [M1 delivery snapshot](https://www.figma.com/design/7Gt7tmy1ikpNyNBh1P6QdY/App-Mockup?version-id=2410718999360391777&node-id=123-467) is in Figma version history.
- **Scrum Board:** [GitHub Project](https://github.com/orgs/swent-polysocial/projects/1) (private: sign in to GitHub with access to it). The Product Backlog is draft items, and Sprint tasks are issues.
- **Wiki:** [Home](https://github.com/swent-polysocial/PolySocial/wiki), with the [Team Agreement](https://github.com/swent-polysocial/PolySocial/wiki/Team-Agreement) and [Architecture Diagram](https://github.com/swent-polysocial/PolySocial/wiki/Architecture-Diagram)
- **Course:** [SwEnt project guidelines](https://github.com/swent-epfl/public/tree/main/project)

## Contributing

Teammates and AI coding agents follow the same documents:

- The wiki's [Team Agreement](https://github.com/swent-polysocial/PolySocial/wiki/Team-Agreement): how we work (Scrum, branches, commits, reviews, Definition of Done). It wins on any process question.
- [`AGENTS.md`](AGENTS.md): the same rules for AI coding agents, with the project's fixed decisions, the architecture rules, the build and test commands and the Definition of Done.
- [`CONTEXT.md`](CONTEXT.md): the current state, the design decisions in force, the known traps and the open questions. Read it before starting; a PR that changes a decision updates it.
- [`MODULARITY.md`](MODULARITY.md): how to find existing code and reuse it only where it truly fits, before writing new code.
- [`.github/skills/code-review/SKILL.md`](.github/skills/code-review/SKILL.md): the code-review skill, which reviews a PR or a local diff against the team's checklist.
- The wiki's [Agentic Workflow](https://github.com/swent-polysocial/PolySocial/wiki/Agentic-Workflow): how the team develops PolySocial with AI coding agents, using these documents.

In short:

- One issue, one branch, one PR: `feature/<issue>-<slug>`, `fix/…`, `chore/…`. PR descriptions follow [the template](.github/pull_request_template.md).
- Conventional Commit messages, for example `feat: add event map`.
- `./gradlew ktfmtFormat` before every commit, and the checks in [Running and testing](docs/Operations.md#running-and-testing) before a PR is ready for review.
- At least one teammate approves before a PR is rebase-merged; a Security Rules change also needs the reviewer's sign-off and a deploy after the merge (see [Deploying to Firebase](docs/Operations.md#deploying-to-firebase)).
- AI contributions are acknowledged in a comment at the top of each file.

## Team

| Member | GitHub |
|---|---|
| Konstantinos | [@perdikeas](https://github.com/perdikeas) |
| Lucas | [@LucasPintoRicardo](https://github.com/LucasPintoRicardo) |
| Franciszek | [@FranciszekNajda](https://github.com/FranciszekNajda) |
| Mohamed | [@mohamedkhellaf](https://github.com/mohamedkhellaf) |
| Ayoub | [@Ayoub-fct](https://github.com/Ayoub-fct) |
| Mehdi | [@mehdifddl](https://github.com/mehdifddl) |

Scrum Master and Product Owner rotate every Sprint: see [Roles & Rotation](https://github.com/swent-polysocial/PolySocial/wiki/Roles-and-Rotation).
