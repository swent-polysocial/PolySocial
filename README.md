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
- **Firebase:** Authentication, Cloud Firestore (with offline persistence), Cloud Storage for photos, Cloud Functions (see [Cloud Functions](#cloud-functions)), Local Emulator Suite for tests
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
- **Cloud Functions** (`firebase/functions`): `deleteAccount`, triggers that delete what a cancelled event or an emptied group leaves behind, the album photo deletions (`deleteEventPhotos` when an event is deleted, `deletePhotoFiles` when a photo document is deleted), `syncFriendLists`, and the daily `deleteUnverifiedAccounts`. See [Cloud Functions](#cloud-functions).
- **Security Rules:** `firebase/firestore/firestore.rules` and `firebase/storage/storage.rules` deny everything by default and decide who reads and writes what. Their tests run against the Firebase emulators (see [Running and testing](#running-and-testing)).

Navigation, each feature slice, the data model, the Security Rules table and the design decisions are on the wiki's **[Architecture Diagram](https://github.com/swent-polysocial/PolySocial/wiki/Architecture-Diagram)** page (source: [`docs/Architecture-Diagram.md`](docs/Architecture-Diagram.md)). The decisions in force and the known traps are in [`CONTEXT.md`](CONTEXT.md).

## Setup

The app needs two private files that are **not in the repository**. Both are git-ignored and must never be committed, because the repository is public.

| File | What it holds | How to get it |
|---|---|---|
| `local.properties` (repository root) | The Android SDK path: `sdk.dir=/path/to/Android/Sdk`. Also `MAPBOX_ACCESS_TOKEN`, the team’s dedicated public Mapbox token. | Android Studio creates it when you open the project. Otherwise, write that one line yourself. |
| `app/google-services.json` | The Firebase configuration for `com.polysocial` | Firebase console → Project settings → *Your apps* → Android app `com.polysocial` → download `google-services.json`. Or ask a teammate. |

**Prerequisites:** Android Studio with the Android SDK (compile SDK 37), and JDK 21 or newer, as CI uses: the rules emulator needs it, and the organizer initials' unit tests need a JDK whose `BreakIterator` keeps a flag emoji whole (JDK 20 or newer).

Then build with `./gradlew assembleDebug` (on Windows, `./gradlew.bat assembleDebug`). CI creates both private files from GitHub secrets.

### Mapbox setup

The prototype keeps the current account and signup public token. The team decides production billing, usage thresholds and token rotation before release; this setup does not add a payment method.

One **public** (`pk.`) token is enough for the initial PolySocial prototype, including teammates' local builds. The signup token can be used for initial development. Card-free trial accounts currently allow 100 monthly active mobile users and cannot create additional tokens until a payment method is added; see [Mapbox signup and trial limits](https://docs.mapbox.com/accounts/guides/signup/). Before production, create a dedicated PolySocial public token with only `styles:read` and `fonts:read` scopes. Separate development/release tokens can help track usage and rotate credentials independently, but are not required for the prototype.

Put `MAPBOX_ACCESS_TOKEN=your-public-token` in each checkout's git-ignored root `local.properties`. Gradle generates `mapbox_access_token`; never commit a token resource or package a secret (`sk.`) token. A public token is included in the installed app, so minimal scopes and usage monitoring still matter. Downloads from the Mapbox Maven repository need no secret token. The `ndk27` artifacts support Android’s 16 KB memory page requirement.

Mapbox mobile tokens cannot use Google’s package/SHA-1 restrictions; URL restrictions are intended for browser requests and must not be enabled for this Android token. For production, use a dedicated token per app/environment, minimal scopes, usage monitoring and rotation. Configure email usage notifications for the Maps SDK in the team’s Mapbox account settings, with monthly-active-user thresholds agreed by the team. These alerts do not stop billed usage; Mapbox has no configurable spending cap. Keep the separate Firebase/Google Cloud budget alert in place. See [Mapbox installation](https://docs.mapbox.com/android/maps/guides/install/), [token restrictions](https://docs.mapbox.com/accounts/guides/tokens/) and [usage notifications](https://docs.mapbox.com/accounts/guides/invoices/#spending-alerts).

Without a token, CI and local builds still compile and the map displays a setup state. The account/token must be provided before native map rendering, tile errors and billing can be verified on a device. The map observes `EventRepository.getUpcomingPublicEvents()` through `RepositoryMapEventSource`: public events update live, cached events remain usable offline, and Retry starts a new collection after a query error. The 14-day window is fixed when collection starts. Event-query Retry preserves a healthy map and its camera; renderer-only Retry keeps the event listener and preview. Individual resource failures after first map load leave cached areas and markers usable, with unavailable tiles potentially blank; only initial/style failures show the map Retry state. No fixture events are used in production.

**Map privacy:** Mapbox receives map resource requests for the viewed area. The renderer does not enable a location puck, GPS subscription or geofencing. Optional Mapbox telemetry and geofencing consent are set to disabled through the Compose attribution control when the map is created; SDK initialization/accounting requests still occur. Mapbox’s logo, attribution and telemetry preference dialog remain visible. No map tile prefetching or explicit offline region downloads are added; tiles already cached by the SDK remain usable. The app's privacy notice, under Profile → Privacy & data (#103), says what the map sends.

Before every commit, check that `git status` never lists these files. If it does, fix `.gitignore` first and don't commit them.

### Google sign-in setup

In Firebase console → Authentication → Sign-in method, enable **Google** and select a support email. Keep **one account per email address** enabled.

In Project settings → Your apps → `com.polysocial`, register the **SHA-1 fingerprints** for every teammate's debug keystore, CI, and release/Play signing keystores (`./gradlew signingReport` for local fingerprints). Download a fresh, git-ignored `app/google-services.json` and ask the repository owner to update the CI secret. The config must include the **Web OAuth client ID**, which generates `default_web_client_id`; never hardcode it or commit keystores. If an older config has no Web OAuth client (`client_type: 3`), compilation fails with **unresolved reference `default_web_client_id`** before the runtime configuration check can run. Re-download the config and update the CI secret.

### CI APK signing setup

A repository maintainer provisions a dedicated CI signing key once. In a private temporary directory, generate a password-protected keystore and read its public SHA-1 fingerprint:

```bash
umask 077
keytool -genkeypair -storetype PKCS12 -keystore ci-apk.p12 -alias polysocial-ci \
  -keyalg RSA -keysize 3072 -validity 9125 -dname 'CN=PolySocial CI'
keytool -list -v -keystore ci-apk.p12 -alias polysocial-ci
```

Store the base64-encoded keystore in the GitHub Actions secret `CI_APK_KEYSTORE` and its password in `CI_APK_KEYSTORE_PASSWORD`. With the GitHub CLI, run:

```bash
base64 < ci-apk.p12 | gh secret set CI_APK_KEYSTORE --repo swent-polysocial/PolySocial
gh secret set CI_APK_KEYSTORE_PASSWORD --repo swent-polysocial/PolySocial
```

Enter the password at the prompt and remove the temporary keystore after both secrets are set. Keep the same key for future builds so Android accepts them as updates. GitHub hides saved secret values. If the key is lost or replaced, register the new SHA-1 in Firebase and have testers uninstall the previous APK once.

Only the final publishing step on `main` reads these secrets. It verifies the signed APK and prints its public certificate fingerprint.

Register the key's **SHA-1** under Firebase Project settings → Your apps → `com.polysocial`. Download the updated `google-services.json` to the git-ignored `app/google-services.json` and update the existing `GOOGLE_SERVICES` Actions secret with the base64-encoded file:

```bash
base64 < app/google-services.json | gh secret set GOOGLE_SERVICES --repo swent-polysocial/PolySocial
```

Check the first published APK on an Android phone with both Google and email sign-in. Install a second CI APK over it to verify the update.

## Downloading the CI APK

Milestone builds are attached to the [Releases](https://github.com/swent-polysocial/PolySocial/releases). For any other commit on `main`, use the CI artifact:

Sign in to GitHub (artifacts cannot be downloaded anonymously). After a successful push to `main`, open [CI - Test Runner](https://github.com/swent-polysocial/PolySocial/actions/workflows/ci.yml), choose the successful run for the desired commit on `main`, and download **polysocial.apk** directly from its **Artifacts** section. Open the downloaded APK on your phone to install it as-is, without unzipping.

If you are moving from an APK signed before [#383](https://github.com/swent-polysocial/PolySocial/issues/383) or from a developer's APK signed with a different key, uninstall it once before switching. Uninstalling removes the app's local data. Subsequent CI APKs install as updates. Install on an Android phone running Android 9 (API 28) or newer, allowing installation from that source when Android asks.

The APK is built from the commit whose checks, unit tests, device-test shards, Sonar analysis and release build all succeeded; the device-test shards build their own APKs. Artifacts expire after **7 days**, so use a recent successful `main` run for a Sprint review, or the milestone's release. PR runs do not publish an APK. The one-day `ci-main-debug-apk` artifact is an internal handoff between jobs; download **polysocial.apk**.

For the CI APK to show the map, a repository maintainer must configure the GitHub Actions `LOCAL_PROPERTIES` secret with base64-encoded properties containing `MAPBOX_ACCESS_TOKEN=your-public-token` (see [Mapbox setup](#mapbox-setup)). A developer's local file is not available to GitHub's runner. An absent secret or token still allows a successful build, but the installed app shows the map setup state. Only use a public `pk.` token; never include a secret `sk.` token or a developer's SDK path in this CI configuration.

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

Firestore Security Rules (`firebase/firestore/firestore.rules`) are tested against the Firebase Local Emulator Suite, with Firebase's `@firebase/rules-unit-testing` library. This needs [Node.js](https://nodejs.org) 20 or newer, the [Firebase CLI](https://firebase.google.com/docs/cli) and Java 21 or newer (for the emulator). Install the test packages once, then run the tests from the repository root:

```bash
npm ci --prefix firebase
firebase emulators:exec --project demo-polysocial --only firestore "node firebase/firestore/firestore.rules.test.js"
```

The Cloud Storage Security Rules (`firebase/storage/storage.rules`, the event album's photos and the students' profile photos) read Firestore, so their tests start both emulators (Storage on port 9199):

```bash
firebase emulators:exec --project demo-polysocial --only firestore,storage "node firebase/storage/storage.rules.test.js"
```

The `demo-` project ID keeps everything on the local emulator, never a real Firebase project. CI runs both rules tests too, but still paste their local output in any PR that changes the rules.

Repository tests that need the real Firestore, Auth and Cloud Storage (queries, listeners, transactions, files, and the Security Rules on top) run against the same emulators; the album's tests (#424) also need the Storage emulator, on port 9199. They are instrumented tests marked `@EmulatorTest`, in `app/src/androidTest/java/com/polysocial/emulator`. Start an Android emulator, then run from the repository root:

```bash
firebase emulators:exec --project demo-polysocial --only firestore,auth,storage "./gradlew connectedDebugAndroidTest -Pemulator"
```

On Windows, `emulators:exec` runs the script with `cmd.exe`, which doesn't understand `./gradlew`. Use `gradlew.bat` without `./`:

```powershell
firebase emulators:exec --project demo-polysocial --only firestore,auth,storage "gradlew.bat connectedDebugAndroidTest -Pemulator"
```

`-Pemulator` runs **only** the emulator tests, in place of the regular instrumented tests, so run `./gradlew connectedCheck` separately for those. Without the flag, `connectedCheck` skips the emulator tests. `-Pemulator=all` runs both, which is what CI does inside `firebase emulators:exec`. The tests reach the host machine at `10.0.2.2`, which only works from an Android emulator, not from a physical device.

## Deploying to Firebase

Nothing deploys the Security Rules, the Firestore indexes or the Cloud Functions automatically: CI only tests them. When a PR that changes `firebase/firestore/firestore.rules`, `firebase/firestore/firestore.indexes.json`, `firebase/storage/storage.rules` or `firebase/functions` is merged into `main`, **its author deploys it, or asks a teammate to: any team member can deploy**. They note in the PR that it was deployed. Always deploy from an up-to-date `main` (`git switch main && git pull` first), never from a feature branch, which could publish rules that aren't merged yet; the Firebase console (Firestore → Rules) then shows the new version with its publish time. Until then the app on `main` and production disagree: #220's rules and #214's index were missing from production until 2026-10-29.

Deploy with the [Firebase CLI](https://firebase.google.com/docs/cli) (`firebase login` first), and always with `--only`, since a plain `firebase deploy` deploys everything at once:

```bash
firebase deploy --only firestore:rules --project <project-id>     # firebase/firestore/firestore.rules
firebase deploy --only firestore:indexes --project <project-id>   # firebase/firestore/firestore.indexes.json
firebase deploy --only storage --project <project-id>             # firebase/storage/storage.rules
```

**Cloud Storage, once per project (#423).** The event album's photos (#421) are in the default Cloud Storage bucket, which needs the Blaze plan. A person creates it in the Firebase console (Storage → Get started), never an agent. Production's bucket is in **`us-east1`** (created on 9 December 2026, #632), where Firebase's no-cost Storage quota applies; #421 first chose `europe-west6`. Photos are therefore stored in the United States, which the privacy notice says wherever it covers photos (from #627). **A bucket's location can never change**, so check it before confirming. Start it in production mode (everything denied), then deploy `firebase/storage/storage.rules` as above. These rules read Firestore (the event, the photo's document, the profile, the check-in), so the first deploy asks to give Storage access to Firestore: accept, or every album request is refused. The app's `google-services.json` names this bucket (`storage_bucket`) only if it was downloaded after Storage was enabled: if every album request fails, download it again (README, Setup) and check that it has `storage_bucket`. Then add the album's lifecycle rule, which the Architecture Diagram's 3.12 relies on: in the Google Cloud console, Cloud Storage → Buckets → the bucket → Lifecycle → Add a rule, action *Delete object*, conditions *Age* 60 days and object name prefix `albums/`. It catches a rare album file left without its document (an upload that finished just after its photo was deleted), and never touches a profile photo.

**Order depends on the change.** For public-profile deletion (#229), deploy `deleteAccount` first, then the Security Rules, then distribute the app. For #241 group cleanup, deploy its restrictive rules first, as described below under Cloud Functions. For #229 the order matters both ways: with the old function, deleting an account leaves the public profile behind and writes no `deletedAccounts/{uid}` marker; with the old rules, the new app's profile creation (which also writes `publicProfiles/{uid}`) is refused. The function uses the Admin SDK, so it works with either version of the rules.

For friendships (#357), deploy **`deleteAccount` first, then the rules**. Once the rules are live, any client can create friendships, and an account deleted while the previous `deleteAccount` still runs would keep them. The new function deletes friendships with the Admin SDK, so it is safe to deploy before the rules.

For one-to-one chats (#429), deploy **`deleteAccount` first, then #428's rules** (and #437's and #441's marker rules). Once they are live, students can create chats and delete-for-me markers, and an account deleted while the previous `deleteAccount` still runs would stay in its chats' `uids` and keep its markers. The new step finds nothing until then, so it is safe to deploy before the rules.

For check-ins (#467), deploy **the rules right after the merge**, before anyone runs or distributes an app built from `main`: cancelling a registration now also deletes the student's check-in in the same write, and with the old rules (no `checkIns` rule) that delete is refused, so every cancellation fails. Deploy the indexes too: they add the TTL policy on `checkIns.expiresAt`, which deletes each check-in 30 days after its event (usually within a day of `expiresAt`; the console shows it under Firestore → Time-to-live once active), and the `checkIns.uid` collection-group index that #472's `deleteAccount` step needs. The local emulator ignores TTL policies, so nothing tests the deletion itself. For the entrance code (#468), deploy **the rules right after the merge** as well (they add `checkInCode` and the QR branch of the check-in rule), then the indexes, which add the same TTL policy on `checkInCode.expiresAt`.

For the album (#423), deploy **both rule files right after the merge**: the Firestore rules (they add `events/{eventId}/photos`), then the Storage rules. No app uses them yet (#424 builds the data layer), so the order between the two doesn't matter, but both must be live before an app built with #424 is distributed. Deploy the indexes too: they add the TTL policy on `photos.expiresAt`, which deletes each photo document 30 days after its event's check-in window, and with it, through #425's `deletePhotoFiles`, its files. Without it, expired photos are never deleted.

For the profile photo (#453), deploy **`deleteAccount` first, then the Storage rules and the Firestore rules**, right after the merge, once the bucket exists (above). With the Storage rules live, a student can upload a photo, and an older `deleteAccount` would leave it behind when they delete their account. The Firestore rules must be live before an app that writes `photoUpdatedAt` is distributed: the older ones refuse a public profile that holds it.

`<project-id>` is the `project_id` in your `app/google-services.json`. Functions deploy as described in [Cloud Functions](#cloud-functions). A new index takes a few minutes to build (Firebase console → Firestore → Indexes); until it's ready, the query that needs it fails. The local emulator doesn't need indexes.

## Backfilling allowedSections

Every event keeps `allowedSections`, the EPFL sections whose students can read it (`[]` for every section, #369). The Security Rules treat an event **without** the field as closed to students: a rule that accepted its absence would let a list query return the events of every section (see CONTEXT.md, Traps). Events created before the field existed don't have it, so a script gives it to them.

`firebase/functions/scripts/backfillAllowedSections.js` sets `allowedSections: []` on every event that doesn't have it as a list, each event in its own transaction, and leaves the others alone. It prints only counts, refuses to run without an explicit `--project` and `--yes`, and refuses a `demo-` project outside the emulator, like the attendee recount:

```bash
npm ci --prefix firebase/functions                     # once
gcloud auth application-default login                  # once; needs the Google Cloud CLI
node firebase/functions/scripts/backfillAllowedSections.js --project <project-id> --yes
```

**Deploy order of #369** (run each step before the next). The restriction is only real once the rules enforce it, so the Sections row of Create event (the picker PR) ships last:

1. Merge the PR with the rules and the section-aware query (#523) and this one. Right after the merge, from an up-to-date `main`, deploy the indexes (`firebase deploy --only firestore:indexes --project <project-id>`) and wait until they are built (Firebase console → Firestore → Indexes). The new upcoming-events query needs two composite indexes; until they exist it fails, so students who already have that app would see an error.
2. Run the backfill above. It works under the current rules, so nothing breaks while it runs.
3. Distribute the app (CI publishes the APK when the PR merges). The new query is accepted by the current rules, so students can already update.
4. Deploy the Security Rules (`firebase deploy --only firestore:rules --project <project-id>`). An app from before the section-aware query can no longer list the upcoming events (its query doesn't prove the section), so do it once most students have updated. Run the backfill once more right before, to catch the events an older app created since step 2.
5. **Final backfill and check, after the rules are active.** An older app can still create an event without `allowedSections` between the last run of step 4 and the moment the new rules take effect, and the section-aware query leaves such an event out. Once the rules are active the older app can no longer create one (the rules require `allowedSections` to be a list), so a run now is the last. Run the backfill again, then run it a **second time** to check: it must print `gave allowedSections to 0`. If the second run gives it to any event, something is still creating events without the field: do not go on, and find out what (an older build is the likely cause).
6. Only then merge the picker PR (#524). Before the rules are deployed, an event saved as restricted to some sections would still be readable by every student, and until the final check an event could still be missing the field, so the screen that offers the choice must not ship earlier.

Tests (CI doesn't run them; paste their output in a PR that changes the script):

```bash
node --test firebase/functions/scripts/backfillAllowedSections.test.js
firebase emulators:exec --project demo-polysocial --only firestore "node firebase/functions/scripts/backfillAllowedSections.emulator.test.js"
```
## Cloud Functions

Server code lives in `firebase/functions` (plain JavaScript, Node.js 22). It has eight functions:

- the callable **`deleteAccount`** (region `europe-west6`): it first writes an empty `deletedAccounts/{uid}` marker, in a transaction of its own that refuses association accounts (#425), which stops the user's still-valid ID token from recreating their profiles, registering for an event, checking in or adding album photos; then it deletes their check-ins (#472, with the collection-group query `checkIns where uid == <UID>`, in batches until none is left: before the profile, so the album's Storage rules never let a deleted account in, #425); then their private profile `users/{uid}` and public profile `publicProfiles/{uid}` together (the same transaction writes the marker again); then their profile photo `profilePhotos/{uid}.jpg` in Cloud Storage (#453; none is not an error), their registrations for events (each lowering its event's `attendeeCount` by one, #405), their friendships (#357), their place in their one-to-one chats and their delete-for-me markers (#429: the other student keeps a chat, with the deleted account's UID taken out of its `uids`; a chat nobody else is left in, because the other account is deleted too, is deleted with its messages; the account's `users/{uid}/hiddenChats` and `hiddenGroupChats` markers are deleted, and its read markers `readChats` and `readGroupChats`, #458), then messages' sender account links and group memberships, then their album photos (#425: for each photo the collection-group query `photos where uploaderId == <UID>` finds, the files of its upload's folder `albums/{eventId}/{photoId}/{uploadId}/`, then the document), then their Firebase Auth user, and returns `{ deleted: true }` only once all are gone. It refuses a sign-in older than 5 minutes (`failed-precondition`, details `recent-login-required`) and association accounts (`failed-precondition`, details `association`: they ask the PolySocial team through the privacy contact). Whoever deletes an association by hand also deletes what this function deletes for a student, if any of it is there: a student without a username can delete their `users/{uid}` and create it again as an association's, which keeps their public profile `publicProfiles/{uid}` (name, section, year, interests, bio and `photoUpdatedAt`) and their `profilePhotos/{uid}.jpg` in Cloud Storage, both still readable by students, and then neither they (no client deletes a public profile, and only a student may delete the photo) nor this function can delete them (a known gap, #453 review). Each step can be retried safely. Events the user created are kept. The Admin SDK bypasses the Security Rules, so the function itself checks who may delete what.
- the Firestore trigger **`deleteEventRegistrations`** (region `europe-west1`, because Eventarc delivers the `eur3` database's events only to `europe-west1` or `europe-west4`): when `events/{eventId}` is deleted, it deletes the event's registrations `events/{eventId}/attendees/*`, then its check-ins `checkIns/*` and its entrance code `checkInCode/current` (#472). It stops as soon as the event exists again with the same `createdBy`, since the registrations then belong to the event its organizer wrote back: the demo seed script deletes its events and writes them back under the same IDs and organizers. An event anyone else creates under that ID (a client chooses the ID; the rules make `createdBy` the creator's UID) doesn't stop it (#382). It is deployed with retries, so a failed run is retried until it succeeds.
- the Firestore triggers **`deleteEventGroups`** and **`deleteGroupMessages`** (#382, in the same region, with retries): when `events/{eventId}` is deleted, `deleteEventGroups` deletes the event's groups `events/{eventId}/groups/*` and their one-group-per-event markers `events/{eventId}/groupMembers/*`, stopping like `deleteEventRegistrations` when its organizer writes the event back; when a group is deleted (by its last member leaving, by `deleteAccount` taking out its last member, or by `deleteEventGroups`), `deleteGroupMessages` deletes that group's chat messages `.../messages/*`, and only those, even if a group is started again under the same ID (a client chooses it, so that student would otherwise read the old chat). A deleted account's own messages are anonymised by `deleteAccount`, not deleted, so the students who remain keep the conversation.
- the Firestore triggers **`deleteEventPhotos`** and **`deletePhotoFiles`** (#425, in the same region, with retries): when `events/{eventId}` is deleted, `deleteEventPhotos` deletes the event's album photo documents `events/{eventId}/photos/*`, stopping like `deleteEventRegistrations` when its organizer writes the event back; whenever a photo document is deleted (by its uploader, `deleteAccount`, `deleteEventPhotos`, an admin or the TTL policy on `photos.expiresAt`), `deletePhotoFiles` deletes the files of that document's own upload, `albums/{eventId}/{photoId}/{uploadId}/`, with the `uploadId` of the deleted document, never the slot's whole folder: a new photo in the same slot has another `uploadId`, so its files stay however late the cleanup runs. Finding no file is not an error (`deleteAccount` deletes a student's files itself, before its Auth user).
- the Firestore trigger **`syncFriendLists`** (#447, region `europe-west1`, with retries) reconciles both students' profile friend lists after each friendship write. It reads the current friendship and writes both entries with its acceptance time or deletes both entries in one transaction. Account deletion removes the source friendships and triggers the same cleanup.
- the scheduled **`deleteUnverifiedAccounts`** (region `europe-west6`, every day at 03:00 `Europe/Zurich`, #226): it deletes the email/password sign-ups (Firebase Auth accounts with an email and the `password` provider) whose email is still unverified more than **7 days** after they were created, so a mistyped or abandoned sign-up stops reserving an address its real owner may need. The period is one constant, `UNVERIFIED_ACCOUNT_RETENTION_DAYS` in `firebase/functions/deleteUnverifiedAccountsHandler.js`; the app's privacy notice states it too, under "Deleting your account" (`privacy_notice_deletion_body`), so change both together. It lists every Auth user in pages and never touches a verified account, an unverified one that is 7 days old or younger, or an account of another kind: the Admin SDK reports an account without any email as unverified too, so one without an email or without the `password` provider (Google, phone, anonymous, made by hand without a password, or of a provider added later) is kept, as is one whose email, providers or creation time can't be read. The accounts found are deleted in batches of 500: first any `users/{uid}` document stored for them, then the accounts (`deleteUsers`). An account that never verified can't have written anything (every Security Rule requires a verified email), so there is nothing else to clean up and no `deletedAccounts/{uid}` marker. "Unverified" is about the email only: an association whose email is verified but whose review is pending is never deleted. A failure doesn't stop the run: a page that can't be listed ends the listing, since the next page's token comes with the page, but the accounts found on the pages before it are still deleted, and a batch whose documents or accounts can't be deleted is counted and the next batch is tried. The run logs only counts and error codes, never an email or a UID, and ends as failed so that Cloud Scheduler and the function's logs show it. It isn't retried: the next day's run deletes what is left.

Install the packages once (Node.js **22.12 or newer**: `firebase-admin` depends on `jwks-rsa`, which needs `^20.19 || ^22.12 || >=23`), then run the unit tests, which use fakes and need no emulator:

```bash
npm ci --prefix firebase/functions
node --test firebase/functions/deleteAccountHandler.test.js firebase/functions/registrations.test.js firebase/functions/deleteUnverifiedAccountsHandler.test.js firebase/functions/groups.test.js firebase/functions/photos.test.js firebase/functions/syncFriendLists.test.js
```

The emulator tests call `deleteAccount` over HTTP, like the app, delete events, groups and album photos to run the triggers (their shared setup and fakes are in `firebase/functions/testing`, which isn't deployed), check the `attendeeCount` that deleting registrations lowers (#405) and what the other student keeps of a one-to-one chat (#429), and run the cleanup of unverified accounts on accounts imported with their creation time, with the Auth, Firestore, Functions and Storage emulators (one file at a time, since each clears the emulators). Storage holds the profile photo `deleteAccount` deletes (#453) and the album's files that `deleteAccount` and `deletePhotoFiles` delete (#425): without it, every deletion fails at the profile photo's step. The Functions emulator runs a scheduled function only through the Pub/Sub emulator, so it lists `deleteUnverifiedAccounts` as ignored: the tests call the cleanup's handler directly, and one calls the exported function in the test's own process, as Cloud Scheduler's HTTP request reaches it.

```bash
firebase emulators:exec --project demo-polysocial --only firestore,auth,functions,storage "node --test --test-concurrency=1 firebase/functions/*.emulator.test.js"
```

Use the npm Firebase CLI (`npm install -g firebase-tools`, as CI does) with Node.js 22.12 or newer. The standalone CLI (`curl -sL firebase.tools | bash`) ignores the installed Node.js and runs the function with its own bundled Node 20, which fails to load the function (`ERR_REQUIRE_ESM`) before any test runs; the same applies to the deploy below, which loads the code locally first. The emulator warns if your Node.js isn't version 22; the tests still run on a newer one.

**Deploying is manual.** After a change to `firebase/functions` reaches `main`, its author deploys it, or asks a teammate to (see [Deploying to Firebase](#deploying-to-firebase); `firebase login` first). Cloud Functions need the Blaze plan with its budget alert; the project has been on it since 2026-11-05, and the alert is set up:

```bash
npm ci --prefix firebase/functions
firebase deploy --only functions --project <project-id>
```

Keep `--only functions`: a plain `firebase deploy` would also deploy the Security Rules and indexes. The app calls `deleteAccount` in `europe-west6`; if the region changes, change it in both `firebase/functions/deleteAccountHandler.js` (`REGION`) and the app. The first deploy of `deleteEventRegistrations` (#275) enables Eventarc and grants its service agent access; if it fails because those permissions are still propagating, run the same deploy again a few minutes later.

**After #447 merges, deploy the friend-list trigger and rules from up-to-date `main`.** Then run the backfill once, before releasing the friends-list UI (#450), to reconcile friendships accepted before the trigger was live. A teammate runs the script with their own Google Cloud sign-in.

```bash
npm ci --prefix firebase/functions
firebase deploy --only functions:syncFriendLists,firestore:rules --project <project-id>
gcloud auth application-default login
node firebase/functions/scripts/backfillFriendLists.js --project <project-id> --yes
```

The script requires an explicit project and confirmation. It uses the same transaction as the trigger, so it can be run again if interrupted. The Functions emulator tests exercise the trigger, account deletion and the backfill's reconciliation against demo data.

**After #472 merges, deploy the functions** (the same command, no rules or index; the `checkIns.uid` index the account step queries was deployed with #467): until then, deleting an account keeps its check-ins and cancelling an event keeps its check-ins and entrance code, until the TTL policy deletes them 30 days after the event. It updates `deleteAccount` and `deleteEventRegistrations` only.

**After #425 merges, deploy the index first, then the functions**, from an up-to-date `main`, once the Cloud Storage bucket exists, with its `albums/` lifecycle rule ([Deploying to Firebase](#deploying-to-firebase); production's was created on 9 December 2026, #632). `deleteAccount`'s album step queries `photos where uploaderId == <UID>`, which needs the new collection-group index on `photos.uploaderId`: deploy it (`firebase deploy --only firestore:indexes --project <project-id>`), **wait until the console shows it built** (Firestore → Indexes), then deploy the functions (the same command as above). With the functions first, every account deletion fails at that step until the index is built. The deploy updates `deleteAccount` (the marker in its own first transaction, the check-ins before the profile, the album photos before the Auth user) and creates `deleteEventPhotos` and `deletePhotoFiles`; no rules change. Deploy them before an app that adds photos (#388) is distributed: until then, deleting an account or an event, or the TTL policy, would leave the photos' files behind.

**After #382 merges, deploy the functions** (the same command, no rules or index): until then, cancelling an event still leaves its groups, markers and messages, and a group its last member left keeps its messages. The deploy creates `deleteEventGroups` and `deleteGroupMessages` and updates `deleteEventRegistrations`, whose guard now also checks the event's creator; nothing else changes. They only clean up deletions made after they are live (deployed on 2026-11-22): what earlier cancelled events and emptied groups left behind was deleted on 2026-12-02 by the one-off sweep in [Deleting data left by earlier cancellations](#deleting-data-left-by-earlier-cancellations).

The first deploy of `deleteUnverifiedAccounts` (#226) enables the Cloud Scheduler API (`cloudscheduler.googleapis.com`) and creates the job `firebase-schedule-deleteUnverifiedAccounts-europe-west6` in `europe-west6`, with the same command and no other step; if it fails because the API was only just enabled, run the same deploy again a few minutes later. It is the project's only Cloud Scheduler job: a job costs USD 0.10 a month beyond the allowance of three free jobs per Google account. Its first run, at the next 03:00, deletes the email/password sign-ups that are already unverified and older than 7 days, so look at the Auth user list first; beyond 500 of them, the Admin SDK's limit of one `deleteUsers` call per second can refuse the later batches, and the following nights finish the backlog. Google Cloud console → Cloud Scheduler lists the job with the status of its last execution, and **Actions → Force run** starts it by hand.

Each deploy also stores the function's image in Artifact Registry. `europe-west6` deletes images older than 1 day, which keeps it within the free tier; `europe-west1` (the trigger's region) and any new region need the same policy (`firebase functions:artifacts:setpolicy --location <region> --days 1 --project <project-id>`), or the deploy asks for it and, without a terminal, fails after deploying the function.

**Group cleanup (#241):** deploy the rules that block deleted tokens from starting/joining groups or recreating membership markers before enabling the updated function. Cleanup then uses the existing collection-group index on `groups.memberUids`, rereads each group in a transaction and removes the user and their marker together, deleting an empty group as ordinary leave does. Failures preserve Auth and return an error so Retry completes the cleanup. Surviving groups keep their original opaque creator identifier. All messages sent by the deleted account, including former and orphaned chats, retain their text/time with an empty `senderId` and a deleted-account label. Deploy the new collection-group index on `messages.senderId` and wait for it to be ready before enabling the function. Deleted tokens lose chat read/send access immediately. Message text is not redacted, and cached copies on other devices may persist until refreshed or cleared. See `docs/Group-Chat-Deletion.md`.

**Not in CI yet:** CI runs neither the function's unit tests nor the Functions emulator, and doesn't deploy. Adding them needs a workflow change, which needs team approval, so run both commands above locally and paste their output in any PR that changes `firebase/functions`.

## Seeding demo data

For demos such as the M2 review (#243) and BOTA (#663), `firebase/functions/scripts/seedDemo.js` fills the project with **fictional** data, so a demo never depends on whatever is in the database:
- a verified association ("Campus Sounds") and 8 public events over the next week around EPFL (2 of them the association's);
- 6 fictional students, with public profiles, bios and profile photos, some of them friends;
- groups with their group chats, 3 of them open;
- a "Lakeside picnic" 4 days ago that they checked in to, whose album has 6 photos, so it shows in Memories (#394).

Nobody can sign in as any of them: demo with your own account. With `--presenter <uid>` (at most twice, since the groups they join hold 4), that real account is linked to the demo:
- 4 demo students are its friends, and 1 has sent it a pending request to accept on stage;
- 2 of those friends have one-to-one chats with it;
- it joins the film night's group and its chat, and went to the picnic, so the picnic's photos are in its Memories.

The script never writes a message as a presenter, and never writes the presenter's own profile. The UID is the account's **User UID** in the Firebase console (Authentication → Users). Only the venues are real places. The images in `firebase/functions/scripts/demoAssets` are generated drawings (by Claude), not photos of anyone.

Every document it writes has an ID starting with `demo-`, or names a demo student (a friendship, a chat or a friend-list row). Removing (and seeding, which first removes) deletes those:
- each demo event and demo profile **with everything under it, whoever wrote it**: a teammate's "I'm going", group, check-in or photo on a demo event goes too, since it only exists because of a fictional event;
- every friendship and one-to-one chat with a demo student, with their friend-list rows and the other student's read and delete-for-me markers on those chats and on the demo group chats. It finds them from the demo side, so `--remove` needs no `--presenter`;
- every Storage file under a demo event's album (`albums/demo-…`), and the demo students' profile photos.

Nothing else in the project is read or changed. Each run gives the demo groups and album photos new IDs, so the previous run's cleanup triggers, which can run late, never empty the new group chats or delete the new photos. Dates are relative to when it runs (tomorrow to 6 days ahead, and the picnic 4 days ago, Zurich time), so seed again shortly before a demo. That also resets the scenario, so a demo can start with nobody going.

It uses the Admin SDK, which bypasses the Security Rules, with **your own Google sign-in**, never a key file. Run it yourself (never from CI or an agent), from the repository root, with an account that can edit the project:

```bash
npm ci --prefix firebase/functions                     # once
gcloud auth application-default login                  # once; needs the Google Cloud CLI
node firebase/functions/scripts/seedDemo.js --project <project-id> --yes            # write or refresh
node firebase/functions/scripts/seedDemo.js --project <project-id> --presenter <uid> --yes   # linked to your account
node firebase/functions/scripts/seedDemo.js --project <project-id> --remove --yes   # delete it all
```

`<project-id>` is the `project_id` in your `app/google-services.json`. The files go to its default bucket, `<project-id>.firebasestorage.app`. The script refuses to run without an explicit `--project` and `--yes`, and refuses a `demo-` project outside the emulator. It also refuses to run with only one of Firestore and Storage in the emulator. If Google reports a missing quota project, run `gcloud auth application-default set-quota-project <project-id>` once.

Tests (CI doesn't run them, like the Cloud Functions tests; paste their output in a PR that changes the scripts). The emulator test needs the npm Firebase CLI, as in [Cloud Functions](#cloud-functions):

```bash
node firebase/functions/scripts/demoData.test.js
node firebase/functions/scripts/seedDemo.test.js
npm ci --prefix firebase                                # once, for the rules test below
firebase emulators:exec --project demo-polysocial --only firestore,storage "node firebase/functions/scripts/seedDemo.emulator.test.js && node firebase/functions/scripts/seedDemo.rules.emulator.test.js"
```

The second emulator test reads the seeded demo as the presenter under the real Firestore and Storage rules, so a demo can't fail on a permission it lacks.

The `scripts` folder is excluded from the Cloud Functions deploy in `firebase.json`.

## Deleting data left by earlier cancellations

The deletion triggers only clean up deletions made after they were deployed. Events cancelled before #275's `deleteEventRegistrations` kept their registrations, events cancelled before #382's `deleteEventGroups` kept their groups and group markers, and groups emptied before #382's `deleteGroupMessages` kept their chat messages. No screen reads them any more, but they are personal data with no owner. `firebase/functions/scripts/sweepOrphans.js` deletes them once (#512): the `attendees`, `groups` and `groupMembers` under every event that no longer exists, and the `messages` under every group (or group's event) that no longer exists or was created after they were sent: a client chooses the ID of a group it starts, so a student who started a group under an emptied group's ID would otherwise read its old chat (`deleteGroupMessages` deletes those messages for the same reason). Both times are the server's, as the rules require. While its group exists, a message is kept if it or its group has no timestamp `createdAt`, which no client can write: its age can't be told. It never touches one-to-one chats (`chats/{pairId}/messages`, #428) or anything else.

It reads each of those collection groups whole, with no filter (so it needs no index), in pages of 500 document references (no field but a message's `createdAt`, so never its text). Each page's events and groups are read and its orphans deleted in one transaction of at most 500 deletes, so an event written back meanwhile keeps what was written with it. It prints only counts, never an ID, a name or a message. Without `--apply` it deletes nothing and prints what it would delete. Like the demo seed, it uses the Admin SDK with **your own Google sign-in**, never a key file: run it yourself (never from CI or an agent), from the repository root. It refuses to run without an explicit `--project` and `--yes` (the dry run too), and refuses a `demo-` project outside the emulator:

```bash
npm ci --prefix firebase/functions                     # once
gcloud auth application-default login                  # once; needs the Google Cloud CLI
node firebase/functions/scripts/sweepOrphans.js --project <project-id> --yes            # dry run: counts only
node firebase/functions/scripts/sweepOrphans.js --project <project-id> --yes --apply    # deletes them
```

**When to run it:** once, after #382's functions are deployed (so nothing new is left behind after it), and not while seeding demo data. It ran on the real project on 2026-12-02, and its second dry run printed `0 to delete` everywhere. Run the dry run first and check that the counts look plausible, then `--apply`, then the dry run once more: it must print `0 to delete` everywhere. Each group it deletes fires `deleteGroupMessages`, which finds nothing left, since the messages go first. If it stops with an error, it prints only the error's code (for example `7`: your account can't edit the project); what it deleted stays deleted, and running it again finishes the job. Its reads are one per document of the four collection groups (one-to-one chat messages included, read with only their `createdAt`) plus each page's events and groups, well within the free quota at the project's size.

Tests (CI doesn't run them; paste their output in a PR that changes the script):

```bash
node --test firebase/functions/scripts/sweepOrphans.test.js
firebase emulators:exec --project demo-polysocial --only firestore "node firebase/functions/scripts/sweepOrphans.emulator.test.js"
```

## Recounting attendees

Every event keeps `attendeeCount`, the number of students going, which the app's register and cancel transactions change by one and the Security Rules check against the event's `capacity` (#372, built by #373). **Nobody edits `attendeeCount` by hand** (Firebase console included): a wrong value lets an event take too many students or refuses them too early, and a value stored as a decimal (`3.0`, which the console or a non-JavaScript client can write) locks the event until it is recounted. Code that writes registrations with the Admin SDK keeps it itself: `deleteAccount` lowers it with each registration it deletes, and the demo seed writes it (#405).

`firebase/functions/scripts/recountAttendees.js` sets every event's `attendeeCount` to the number of its registrations, each event in one transaction, and always writes it as a whole number. It prints how many events it recounted and how many had another count (it never prints an event or a student), and running it again changes nothing. Run it yourself (never from CI or an agent), with your own Google sign-in, like the demo seed:

```bash
npm ci --prefix firebase/functions                     # once
gcloud auth application-default login                  # once; needs the Google Cloud CLI
node firebase/functions/scripts/recountAttendees.js --project <project-id> --yes
```

It refuses to run without an explicit `--project` and `--yes`, and refuses a `demo-` project outside the emulator. **When to run it:** once, right after #373's Security Rules are deployed, so the events that already had registrations start from their real count, and again whenever a counter looks wrong.

**Deploy order of the capacity work** (Architecture Diagram, decision 21, "Rollout"):

1. After #405 is merged: deploy the functions (`deleteAccount` then lowers the counter; without a counter it lowers nothing, so this works with the current rules). Deployed on 2026-11-18.
2. Right after #373 is merged, in the same sitting: deploy its Security Rules, then run this recount once. CI publishes the new APK at the merge, and its "I'm going" is refused until the rules are deployed.
3. Then students update the app: an app from before #373 can no longer register once its rules are deployed.

Tests (CI doesn't run them; paste their output in a PR that changes the script):

```bash
node --test firebase/functions/scripts/recountAttendees.test.js
firebase emulators:exec --project demo-polysocial --only firestore "node firebase/functions/scripts/recountAttendees.emulator.test.js"
```


## Verifying an association

Only PolySocial admins who are Firebase/Google Cloud project owners perform this
manual operation. The Android app never writes `isAssociationVerified`.
Email verification and association approval are separate checks.

1. In the correct Firebase project, open **Authentication → Users**, locate the
   applicant and check that their email is verified. Copy their UID; never put
   applicant details in a public issue or test fixture.
2. Open **Firestore Database → users → {uid}**. Confirm `accountType` is the
   string `association` and the document belongs to that same UID. An association
   with an `@epfl.ch` email is valid and still receives only association access.
   Do not turn a student account into an association by editing its type.
3. In **Firestore Database → Rules**, compare the published rules with
   `firebase/firestore/firestore.rules` on current `main`, including the
   `associations/{uid}` owner access and verified name/type lock from #126
   (merged in #220). If they differ, deploy the rules from current `main`
   (any team member can) before continuing; see
   [Deploying to Firebase](#deploying-to-firebase).
   Open **Data → associations → {uid}** and check the name, type, about and
   optional website against independent official evidence. If either document
   is missing, ask the applicant to finish setup; do not create it by hand.
4. After accepting the request, add or edit **`isAssociationVerified`** in
   `users/{uid}` with Firestore type **boolean**, value **`true`**. The string
   `"true"` does not verify the association. Never add this field to
   `associations/{uid}` or to client-writable metadata.
5. Re-read both documents and confirm the UID, association name and type are
   still the ones reviewed. If anything changed during review, revoke approval
   and check again. Name/type are locked while approved.
6. Ask the applicant to restart the app (or sign out and back in). Approval
   opens the association's own app, with its Events, Map and Organization tabs
   (#140). Approval permits publishing and managing
   only their own events; it grants no student profile, group, chat or matching
   access.

To **undo verification**, set the same boolean to **`false`**. On the next app
start, #127's merged pending app shows pending review again. Server rules deny
new verified-only operations when they evaluate the revoked flag. Revocation
neither deletes events nor retracts data already cached. It also unlocks
name/type editing, so re-check identity before approving again.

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
- `./gradlew ktfmtFormat` before every commit, and the checks in [Running and testing](#running-and-testing) before a PR is ready for review.
- At least one teammate approves before a PR is rebase-merged; a Security Rules change also needs the reviewer's sign-off and a deploy after the merge (see [Deploying to Firebase](#deploying-to-firebase)).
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
