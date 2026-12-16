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
<!-- Contributors: Claude (Opus 5.5, Anthropic) (offline chat messages in the features and offline notes, #642); Franciszek Najda (directed and reviewed). -->

<p align="center">
  <img src="docs/launcher-logo.svg" width="96" alt="PolySocial logo">
</p>

# PolySocial

[![CI](https://github.com/swent-polysocial/PolySocial/actions/workflows/ci.yml/badge.svg)](https://github.com/swent-polysocial/PolySocial/actions/workflows/ci.yml)
[![Quality Gate](https://sonarcloud.io/api/project_badges/measure?project=swent-polysocial_PolySocial&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=swent-polysocial_PolySocial)
[![Coverage](https://sonarcloud.io/api/project_badges/measure?project=swent-polysocial_PolySocial&metric=coverage)](https://sonarcloud.io/summary/new_code?id=swent-polysocial_PolySocial)

> Never go to a campus event alone.

PolySocial is an Android app for EPFL students. It shows the events on campus and helps you find a small group of students to go with.

**[Download the APK](https://github.com/swent-polysocial/PolySocial/releases/latest)** · [What it does](#what-it-does) · [How it's built](#how-its-built) · [For developers](#for-developers)

<p align="center">
  <img src="docs/images/screenshot-map.png" width="240" alt="The Map tab: events as colored markers on a map of Lausanne, with the preview of an open-air cinema night">
  <img src="docs/images/screenshot-find-group.png" width="240" alt="Find a group: three open groups for the event, best match first, each with the reasons it fits">
  <img src="docs/images/screenshot-chat.png" width="240" alt="The group chat: three students agree where to meet before the film">
  <br>
  <em>The map, Find a group and a group chat, with fictional students and events.</em>
</p>

## The idea

Many EPFL students skip campus events, first-years and exchange students most of all. They have heard of the events: Telegram, Instagram and posters cover that. They skip them because they have nobody to go with and don't want to show up alone. The barrier to campus life is social, not informational.

PolySocial answers "who do I go with?". You browse upcoming events on a map of Lausanne and tap **Find a group** on one. The app shows you small groups of students going to the same event, best match first, by shared interests, friends, section and year. Your group plans the outing in a chat, checks in together at the venue, and shares its photos in the event album.

Six students built it for EPFL's Software Enterprise course (SwEnt).

## Install

Download the APK from the **[latest release](https://github.com/swent-polysocial/PolySocial/releases/latest)** and open it on a phone running Android 9 (API 28) or newer. Allow the installation when Android asks.

The APK is the build our CI made for that release, signed with the team's key. If you have a build signed with another key, uninstall it first. Uninstalling removes the app's data from the phone.

Who can sign in:

- **Students**, with a verified EPFL email (`@epfl.ch`) or their EPFL Google account.
- **Associations**, with their own email address. A PolySocial admin verifies each association before it can publish events.

## What it does

- **Events**
  - Browse upcoming events in a list grouped by day, or on an interactive map of Lausanne.
  - Search events and filter them by category, date and distance.
  - Open an event to see its details, a small map and public-transport directions.
  - Tap **I'm going** to keep the event in **My events**, and turn on a reminder one hour before.
- **Groups and chat**
  - Tap **Find a group** on an event you're going to, then join an open group or start one. A group has up to four students. Groups are ranked by shared interests, friends, section and year.
  - Plan the outing in the group chat, and chat one to one with your friends.
  - Unsend a message, delete a chat for yourself, search your chats, and see which chats have unread messages.
- **At the venue**
  - Check in when you arrive, with one location check or by scanning the QR code the organizers show at the entrance.
  - See who in your group has checked in.
- **Event album**
  - Checking in opens the event's shared album. Browse the photos, open them full screen, add up to 10 of your own and delete the ones you added.
  - Photos are deleted 30 days after the event.
- **Friends**
  - Add a friend by scanning their QR code, by username, or from their profile.
  - See your friends on your profile.
- **Profile**
  - Show your name, section, year and interests, with an optional username, bio and photo.
  - Choose who sees your friends list: every student, or only your friends.
- **Account and privacy**
  - Sign up, log in and reset your password with your EPFL email, or sign in with your EPFL Google account.
  - Read what the app stores and who sees it under Profile → **Privacy & data**, and delete your account there.
- **Organizers and associations**
  - Create a public or private event. Pick the place on the map or search for it, and set a capacity if you want one. A private event stays off the map and the public list.
  - Edit or cancel your event, and show its entrance QR code at the door.
  - On a student's event, add students who are going as co-organizers, and open a public event to every EPFL section or only to some.
  - An association sets up its profile. Once verified, it publishes and manages its own events, marked with a verified badge.

**Not built yet:** asking to join a private event (only its organizers can open it for now), reporting and blocking, notifications, association members and roles, and data export.

## Offline and privacy

**Offline.** Events you have already loaded, your registered events and their schedule, your reminders, and the chats and album photos already on the phone stay available without a connection. The map shows the saved events on whatever map tiles the phone already has. In a group chat, or a one-to-one chat that already has a message, a message you send offline waits on the phone and is sent once you are back online; if it can't be sent, you can try again or delete it. Starting a new chat, and sending or changing anything else, needs a connection: the app says so and lets you try again.

**Privacy.** Profiles, photos, chat messages and locations are personal data under the Swiss data protection law (nLPD). Location is read once, only when you allow it, and is never tracked. A student can delete their account in the app, under Profile → **Privacy & data**: this deletes their data, except that the messages they sent stay in their chats without their name. The same screen has the full privacy notice. More detail is in [docs/App-behavior.md](docs/App-behavior.md).

## How it's built

- **App:** Kotlin and Jetpack Compose (Material 3), with the MVVM pattern and Hilt for dependency injection.
- **Backend:** Firebase Authentication, Cloud Firestore, Cloud Storage for photos, and Cloud Functions for account deletion and cleanup.
- **Map and places:** the Mapbox Maps SDK draws the map. Nominatim / OpenStreetMap finds places and addresses.
- **Phone:** GPS for one-off location reads, CameraX and ML Kit to scan QR codes, ZXing to draw them, WorkManager for reminders.
- **Quality:** JUnit, Robolectric, Kaspresso and MockK tests, JaCoCo coverage, SonarCloud, ktfmt, and GitHub Actions for CI.

### Architecture

![PolySocial architecture: one row per feature, from the screens to the services they reach](docs/images/architecture-overview.png)

Every feature is built the same way. A **screen** shows the state its **ViewModel** holds and passes the user's actions to it. The ViewModel calls **repositories and services**, the only code that talks to Firebase, Mapbox, Nominatim or the phone. Each is an interface, with a fake for the tests. There is no local database: offline data comes from Firestore's own cache.

| Key component | Where | What it does |
|---|---|---|
| Screens and ViewModels | `app/src/main/java/com/polysocial/ui` | One folder per feature: sign-in, events, map, groups, chat, friends, profile, associations |
| Repositories and services | `app/src/main/java/com/polysocial/model` | Read and write accounts, profiles, events, registrations, groups, chats, friends, check-ins and photos; reach location, geocoding and reminders |
| Pure logic | `model`, next to its data | Group matching, event filters, QR code parsing and check-in times, in plain Kotlin tested without a phone |
| Security Rules | `firebase/firestore`, `firebase/storage` | Deny everything by default, then say who may read and write what |
| Cloud Functions | `firebase/functions` | Delete an account's data, clean up after a cancelled event or an emptied group, keep friends lists in sync, remove sign-ups that were never verified |

The full design is in [`docs/Architecture-Diagram.md`](docs/Architecture-Diagram.md), mirrored on the wiki's [Architecture Diagram](https://github.com/swent-polysocial/PolySocial/wiki/Architecture-Diagram) page: the layers and packages, navigation, each feature, the data model, the Security Rules and the design decisions.

## For developers

### Setup

You need Android Studio with the Android SDK (compile SDK 37) and JDK 21 or newer.

The app needs two private files that are not in the repository. Both are git-ignored and must never be committed, because the repository is public. Before every commit, check that `git status` doesn't list them.

- **`local.properties`**, at the repository root. Android Studio creates it with the SDK path (`sdk.dir=/path/to/Android/Sdk`) when you open the project. Add `MAPBOX_ACCESS_TOKEN=<token>` with the team's public Mapbox token. Without it the app still builds, and the map shows a setup message.
- **`app/google-services.json`**, the Firebase configuration for `com.polysocial`. Download it from the Firebase console (Project settings → Your apps → `com.polysocial`), or ask a teammate.

Then build with `./gradlew assembleDebug` (on Windows, `./gradlew.bat assembleDebug`). CI creates both files from GitHub secrets. The Mapbox token's rules, Google sign-in and the CI signing key are in [docs/Operations.md](docs/Operations.md#setup).

### Build and test

Run from the repository root:

```bash
./gradlew assembleDebug        # build the debug APK
./gradlew installDebug         # install it on a running emulator or device
./gradlew ktfmtFormat          # format the code (run before every commit)
./gradlew ktfmtCheck lint      # formatting and lint checks, as in CI
./gradlew check                # ktfmtCheck, lint and unit tests (JVM and Robolectric)
./gradlew connectedCheck       # instrumented tests (needs an emulator or device)
```

The Security Rules tests, the tests against the Firebase emulators and the Cloud Functions tests have their own commands in [Running and testing](docs/Operations.md#running-and-testing). To install the build CI makes for each commit on `main`, see [Downloading the CI APK](docs/Operations.md#downloading-the-ci-apk).

### Contributing

Teammates and AI coding agents follow the same documents:

- The wiki's [Team Agreement](https://github.com/swent-polysocial/PolySocial/wiki/Team-Agreement) says how we work and wins on any process question. [Git Conventions](https://github.com/swent-polysocial/PolySocial/wiki/Git-Conventions) covers branches, commits and pull requests.
- [`AGENTS.md`](AGENTS.md) holds the same rules for coding agents, with the architecture rules, the checks to run and the Definition of Done. The wiki's [Agentic Workflow](https://github.com/swent-polysocial/PolySocial/wiki/Agentic-Workflow) shows how the team works with agents, and the [code-review skill](.github/skills/code-review/SKILL.md) checks a change against the team's checklist.
- [`CONTEXT.md`](CONTEXT.md) records the decisions in force and the known traps. [`MODULARITY.md`](MODULARITY.md) explains how to reuse existing code.
- [`docs/Operations.md`](docs/Operations.md) has the deploys and the maintenance scripts. Nothing deploys by itself: after a merge that changes the Security Rules, the indexes or the Cloud Functions, its author deploys by hand or asks a teammate to.

In short: one issue, one branch, one pull request, described with [the template](.github/pull_request_template.md). Conventional Commit messages, for example `feat: add event map`. `./gradlew ktfmtFormat` before every commit. At least one teammate approves before a rebase merge. AI contributions are named in a comment at the top of each file.

### Links

- **Design:** [Figma mockups, page M3](https://www.figma.com/design/7Gt7tmy1ikpNyNBh1P6QdY/App-Mockup?node-id=1930-1634)
- **Wiki:** [Home](https://github.com/swent-polysocial/PolySocial/wiki), with the team's process, the milestone deliverables and the [Architecture Diagram](https://github.com/swent-polysocial/PolySocial/wiki/Architecture-Diagram)
- **Scrum Board:** [GitHub Project](https://github.com/orgs/swent-polysocial/projects/1) (private: sign in to GitHub with access to it)
- **Course:** [SwEnt project guidelines](https://github.com/swent-epfl/public/tree/main/project)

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
