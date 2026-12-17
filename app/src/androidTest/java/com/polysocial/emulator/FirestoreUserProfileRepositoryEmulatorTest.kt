// Contributors: OpenAI Codex (offline mirrored profile saves on two clients, #644).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared emulator fixtures and seeding, #502).
// Contributors: OpenAI Codex (explicit original profile in edit tests, #449).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; #446 emulator regression under
// Lucas Pinto Ricardo’s supervision and approval).
// Contributors: Claude (profile repository tests against the Firestore emulator, #119; offline,
// wrong-typed field and createdAt tests after an adversarial test review; offline helper's
// Wi-Fi hint and failure reporting, #181; offline helper moved to OfflineDevice.kt, #126; the flag
// test's control edit through the repository, #229).
// Contributors: OpenAI Codex (receipt recovery, rejection cleanup and stale public copy tests,
// #644).
package com.polysocial.emulator

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.CreateProfileResult
import com.polysocial.model.user.EnsurePublicProfileResult
import com.polysocial.model.user.FirestorePublicProfileRepository
import com.polysocial.model.user.FirestoreUserProfileRepository
import com.polysocial.model.user.PUBLIC_PROFILES_COLLECTION
import com.polysocial.model.user.ProfileDetailsReceipt
import com.polysocial.model.user.ProfileDetailsReceiptStore
import com.polysocial.model.user.ProfileDetailsSync
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.ProfileVisibility
import com.polysocial.model.user.PublicProfile
import com.polysocial.model.user.PublicProfileResult
import com.polysocial.model.user.USERS_COLLECTION
import com.polysocial.model.user.UpdateProfileResult
import com.polysocial.model.user.UserProfile
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests [FirestoreUserProfileRepository] against the Firestore and Auth emulators, so its
 * transactions, field names and types go through the real Firestore and the Security Rules (#35).
 *
 * The rules themselves (other uids, unverified emails, locked fields) are covered in detail by
 * firebase/firestore/firestore.rules.test.js. These tests also verify the mirrored profile writes.
 */
@EmulatorTest
@RunWith(AndroidJUnit4::class)
class FirestoreUserProfileRepositoryEmulatorTest {

  @get:Rule val emulator = FirebaseEmulator()

  private val repository by lazy { FirestoreUserProfileRepository(emulator.firestore) }

  private fun receiptStore() =
      ProfileDetailsReceiptStore(
          ApplicationProvider.getApplicationContext<Context>()
              .getSharedPreferences(
                  "profile-test-${java.util.UUID.randomUUID()}",
                  Context.MODE_PRIVATE,
              )
      )

  private fun document(uid: String): DocumentReference =
      emulator.firestore.collection(USERS_COLLECTION).document(uid)

  private suspend fun signInStudent(): UserProfile =
      student(emulator.signInVerifiedUser(STUDENT_EMAIL).uid)

  /**
   * Creates `users/[uid]` as an admin, with every field of a valid profile, then [overrides], minus
   * the fields in [omit].
   */
  private suspend fun createAsAdmin(
      uid: String,
      email: String,
      overrides: Map<String, Any> = emptyMap(),
      omit: Set<String> = emptySet(),
  ) =
      emulator.createAsAdmin(
          USERS_COLLECTION,
          uid,
          mapOf(
              "uid" to uid,
              "email" to email,
              "displayName" to "Test Association",
              "section" to "IN",
              "year" to "BA3",
              "accountType" to "association",
              "createdAt" to CREATED_AT,
          ) + overrides - omit,
      )

  private suspend fun storedProfile(uid: String): UserProfile {
    val result = repository.getProfile(uid)
    assertTrue("Expected a stored profile, got $result", result is ProfileResult.Found)
    return (result as ProfileResult.Found).profile
  }

  @Test
  fun createProfile_createsOnce_thenReportsAlreadyExistsAndKeepsTheFirst() = runBlocking {
    val profile = signInStudent()

    assertEquals(CreateProfileResult.Created, repository.createProfile(profile))
    val first = storedProfile(profile.uid)
    // Set by the server, so the profile really reached the emulator.
    assertNotNull(first.createdAt)

    assertEquals(
        CreateProfileResult.AlreadyExists,
        repository.createProfile(profile.copy(displayName = "Another Name", year = "MA1")),
    )
    assertEquals(first, storedProfile(profile.uid))
  }

  @Test
  fun createProfile_neverWritesTheVerifiedFlag() = runBlocking {
    val profile = signInStudent()

    assertEquals(
        CreateProfileResult.Created,
        repository.createProfile(profile.copy(isAssociationVerified = true)),
    )

    assertFalse(storedProfile(profile.uid).isAssociationVerified)
    assertFalse(document(profile.uid).get().await().contains("isAssociationVerified"))
  }

  @Test
  fun createProfile_forAnotherUid_returnsUnexpectedError() = runBlocking {
    val profile = signInStudent()

    // The transaction's first read of the other uid's document is denied, so no write is tried.
    // That the create rule also denies the write is checked by the rules tests ("a transaction can
    // create your own users/{uid}, not read or write another's").
    assertEquals(
        CreateProfileResult.UnexpectedError,
        repository.createProfile(student(OTHER_UID)),
    )
    // The same student can create their own profile, so the error comes from the other uid.
    assertEquals(CreateProfileResult.Created, repository.createProfile(profile))
  }

  @Test
  fun createProfile_offline_returnsNetworkErrorAndWritesNothing() = runBlocking {
    val profile = signInStudent()

    val result = offline(profile.uid) { repository.createProfile(profile) }

    assertEquals(CreateProfileResult.NetworkError, result)
    assertEquals(ProfileResult.NotFound, repository.getProfile(profile.uid))
  }

  @Test
  fun updateProfile_withoutAProfile_returnsNotFoundAndCreatesNothing() = runBlocking {
    val profile = signInStudent()

    assertEquals(UpdateProfileResult.NotFound, repository.updateProfile(profile, profile))
    assertEquals(ProfileResult.NotFound, repository.getProfile(profile.uid))
  }

  @Test
  fun updateProfile_changesOnlyTheEditableFields() = runBlocking {
    val profile = signInStudent()
    repository.createProfile(profile)
    val created = storedProfile(profile.uid)

    val result =
        repository.updateProfile(
            profile.copy(
                displayName = "Renamed Student",
                section = "SC",
                year = "MA1",
                email = "changed.email@epfl.ch",
                accountType = AccountType.ASSOCIATION,
                isAssociationVerified = true,
            ),
            profile,
        )

    assertEquals(UpdateProfileResult.Updated, result)
    assertEquals(
        created.copy(displayName = "Renamed Student", section = "SC", year = "MA1"),
        storedProfile(profile.uid),
    )
  }

  @Test
  fun updateProfile_mirrorsDetailsAndClearsThemThroughFirestore() = runBlocking {
    val original = signInStudent()
    val publicProfiles = FirestorePublicProfileRepository(emulator.firestore)
    assertEquals(CreateProfileResult.Created, repository.createProfile(original))
    val visible = original.copy(profileVisibility = ProfileVisibility.PUBLIC, bio = "Test bio")
    for (edited in listOf(visible, original)) {
      assertEquals(
          UpdateProfileResult.Updated,
          repository.updateProfile(edited, storedProfile(original.uid)),
      )
      val privateProfile = storedProfile(original.uid)
      val publicResult = publicProfiles.getPublicProfile(original.uid)
      assertTrue(
          "Expected a public profile, got $publicResult",
          publicResult is PublicProfileResult.Found,
      )
      val publicProfile = (publicResult as PublicProfileResult.Found).profile
      assertEquals(edited.profileVisibility, privateProfile.profileVisibility)
      assertEquals(edited.profileVisibility, publicProfile.profileVisibility)
      assertEquals(edited.bio, privateProfile.bio)
      assertEquals(edited.bio, publicProfile.bio)
    }
  }

  @Test
  fun updateProfile_offline_returnsNetworkErrorAndKeepsTheProfile() = runBlocking {
    val profile = signInStudent()
    repository.createProfile(profile)

    val result =
        offline(profile.uid) { repository.updateProfile(profile.copy(year = "MA1"), profile) }

    assertEquals(UpdateProfileResult.NetworkError, result)
    assertEquals("BA3", storedProfile(profile.uid).year)
  }

  @Test
  fun queuedDetails_mergeWithAnotherDevicesEditAndRemoveBioFromBothCopies() = runBlocking {
    val original = signInStudent().copy(bio = "Old bio")
    assertEquals(CreateProfileResult.Created, repository.createProfile(original))
    val second = StudentApps.all.first()
    var activeClient = emulator.firestore
    val queueingRepository = FirestoreUserProfileRepository { activeClient }
    val privateDoc = second.firestore.collection(USERS_COLLECTION).document(original.uid)
    val publicDoc = second.firestore.collection(PUBLIC_PROFILES_COLLECTION).document(original.uid)
    try {
      withTimeout(30_000) {
        second.auth
            .signInWithEmailAndPassword(STUDENT_EMAIL, FirebaseEmulator.TEST_PASSWORD)
            .await()
        emulator.firestore.disableNetwork().await()
        val queued = async {
          queueingRepository.saveDetails(
              original.copy(year = "MA1", interests = setOf("music"), bio = null),
              original,
          )
        }
        queueingRepository.observeDetailsSync(original.uid).first {
          it == ProfileDetailsSync.Pending
        }
        assertFalse(queued.isCompleted)
        assertEquals("BA3", privateDoc.get(Source.SERVER).await().getString("year"))

        // The same student can open a new Firestore session even if an earlier one is pending.
        activeClient = second.firestore
        assertEquals(
            ProfileDetailsSync.Idle,
            queueingRepository.observeDetailsSync(original.uid).first(),
        )
        assertEquals(
            UpdateProfileResult.Updated,
            queueingRepository.saveDetails(original.copy(section = "EL"), original),
        )
        activeClient = emulator.firestore
        emulator.firestore.enableNetwork().await()
        assertEquals(UpdateProfileResult.Updated, queued.await())
        queueingRepository.observeDetailsSync(original.uid).first { it == ProfileDetailsSync.Idle }
        for (ref in listOf(privateDoc, publicDoc)) {
          val saved = ref.get(Source.SERVER).await()
          assertEquals("EL", saved.getString("section"))
          assertEquals("MA1", saved.getString("year"))
          assertEquals(listOf("music"), saved.get("interests"))
          assertFalse(saved.contains("bio"))
        }
      }
    } finally {
      emulator.firestore.enableNetwork().await()
      second.auth.signOut()
    }
  }

  @Test
  fun rejectedQueuedDetails_reportFailureAndKeepTheTwoServerCopies() = runBlocking {
    val original = signInStudent()
    assertEquals(CreateProfileResult.Created, repository.createProfile(original))
    val receipts = receiptStore()
    val writer = FirestoreUserProfileRepository(receipts) { emulator.firestore }
    try {
      emulator.firestore.disableNetwork().await()
      val queued = async { writer.saveDetails(original.copy(year = "MA1"), original) }
      // This status is published after the receipt is durable and Firestore accepts the local
      // write.
      awaitStep("the offline save to enter Pending") {
        writer.observeDetailsSync(original.uid).first { it == ProfileDetailsSync.Pending }
      }
      assertNotNull(receipts.read(original.uid))
      assertEquals(
          UpdateProfileResult.UnexpectedError,
          writer.saveDetails(original.copy(section = "EL"), original),
      )
      val whilePending = FirestoreUserProfileRepository(receipts) { emulator.firestore }
      assertEquals(
          ProfileDetailsSync.Pending,
          awaitStep("the reopened repository to load the pending receipt") {
            whilePending.observeDetailsSync(original.uid).first()
          },
      )

      emulator.createAsAdmin("deletedAccounts", original.uid, emptyMap())
      emulator.firestore.enableNetwork().await()
      assertEquals(
          UpdateProfileResult.UnexpectedError,
          awaitStep("Firestore to reject the queued write") { queued.await() },
      )
      awaitStep("the original repository to show the rejection") {
        writer.observeDetailsSync(original.uid).first { it == ProfileDetailsSync.Failed }
      }
      assertEquals(null, receipts.read(original.uid))

      // The rejected batch leaves the original private and public values on the server.
      emulator.deleteAsAdmin("deletedAccounts", original.uid)
      val publicDoc =
          emulator.firestore.collection(PUBLIC_PROFILES_COLLECTION).document(original.uid)
      for (ref in listOf(document(original.uid), publicDoc)) {
        assertEquals(
            "BA3",
            awaitStep("the original year to be readable from the server") {
                  ref.get(Source.SERVER).await()
                }
                .getString("year"),
        )
      }
      val reopened = FirestoreUserProfileRepository(receipts) { emulator.firestore }
      assertEquals(
          ProfileDetailsSync.Idle,
          awaitStep("the reopened repository to have no unresolved save") {
            reopened.observeDetailsSync(original.uid).first { it != ProfileDetailsSync.Pending }
          },
      )
    } finally {
      emulator.firestore.enableNetwork().await()
      receipts.clear()
    }
  }

  private suspend fun <T : Any> awaitStep(description: String, step: suspend () -> T): T =
      checkNotNull(withTimeoutOrNull(30_000) { step() }) { "Timed out waiting for $description" }

  @Test
  fun reopeningAfterAnUnobservedRejectionReportsFailureForOneSession() = runBlocking {
    val original = signInStudent()
    assertEquals(CreateProfileResult.Created, repository.createProfile(original))
    val receipts = receiptStore()
    try {
      // The process ended before it saw the rejection, so the server still has the old year.
      receipts.save(ProfileDetailsReceipt.create(original.uid, mapOf("year" to "MA1")))
      val recovering = FirestoreUserProfileRepository(receipts) { emulator.firestore }
      assertEquals(
          ProfileDetailsSync.Failed,
          awaitStep("a settled mismatch to be reported") {
            recovering.observeDetailsSync(original.uid).first { it != ProfileDetailsSync.Pending }
          },
      )
      assertEquals(null, receipts.read(original.uid))
      assertEquals(ProfileDetailsSync.Failed, recovering.observeDetailsSync(original.uid).first())
      val reopened = FirestoreUserProfileRepository(receipts) { emulator.firestore }
      assertEquals(ProfileDetailsSync.Idle, reopened.observeDetailsSync(original.uid).first())
    } finally {
      receipts.clear()
    }
  }

  @Test
  fun reopeningAfterAcknowledgementVerifiesAndClearsTheReceipt() = runBlocking {
    val original = signInStudent()
    assertEquals(CreateProfileResult.Created, repository.createProfile(original))
    val receipts = receiptStore()
    try {
      // Model a process ending after Firestore acknowledged the batch and before local cleanup.
      assertEquals(
          UpdateProfileResult.Updated,
          repository.saveDetails(original.copy(year = "MA1"), original),
      )
      receipts.save(ProfileDetailsReceipt.create(original.uid, mapOf("year" to "MA1")))
      val reopened = FirestoreUserProfileRepository(receipts) { emulator.firestore }
      withTimeout(30_000) {
        assertEquals(
            ProfileDetailsSync.Idle,
            reopened.observeDetailsSync(original.uid).first { it != ProfileDetailsSync.Pending },
        )
      }
      assertEquals(null, receipts.read(original.uid))
    } finally {
      receipts.clear()
    }
  }

  @Test
  fun savingDetails_repairsAStalePublicCopyWithoutUndoingOtherEdits() = runBlocking {
    val original = signInStudent()
    assertEquals(CreateProfileResult.Created, repository.createProfile(original))
    emulator.updateFieldAsAdmin(USERS_COLLECTION, original.uid, "section", "EL")

    withTimeout(30_000) {
      assertEquals(
          UpdateProfileResult.Updated,
          repository.saveDetails(original.copy(year = "MA1"), original),
      )
      val publicDoc =
          emulator.firestore.collection(PUBLIC_PROFILES_COLLECTION).document(original.uid)
      for (ref in listOf(document(original.uid), publicDoc)) {
        val saved = ref.get(Source.SERVER).await()
        assertEquals("EL", saved.getString("section"))
        assertEquals("MA1", saved.getString("year"))
      }
    }
  }

  @Test
  fun savingDetails_repairsALegacyMissingPublicCopy() = runBlocking {
    val original = signInStudent()
    assertEquals(CreateProfileResult.Created, repository.createProfile(original))
    emulator.deleteAsAdmin(PUBLIC_PROFILES_COLLECTION, original.uid)
    // The fallback reads the current private document, including another edit made since loading.
    emulator.updateFieldAsAdmin(USERS_COLLECTION, original.uid, "section", "EL")

    withTimeout(30_000) {
      assertEquals(
          UpdateProfileResult.Updated,
          repository.saveDetails(original.copy(year = "MA1"), original),
      )
      val publicDoc =
          emulator.firestore.collection(PUBLIC_PROFILES_COLLECTION).document(original.uid)
      for (ref in listOf(document(original.uid), publicDoc)) {
        val saved = ref.get(Source.SERVER).await()
        assertEquals("EL", saved.getString("section"))
        assertEquals("MA1", saved.getString("year"))
      }
    }
  }

  @Test
  fun getProfile_readsEveryStoredField_includingTheFlagAnAdminSet() = runBlocking {
    val uid = emulator.signInVerifiedUser(ASSOCIATION_EMAIL).uid
    createAsAdmin(uid, ASSOCIATION_EMAIL, mapOf("isAssociationVerified" to true))

    val stored = storedProfile(uid)

    assertEquals(
        UserProfile(
            uid = uid,
            email = ASSOCIATION_EMAIL,
            displayName = "Test Association",
            section = "IN",
            year = "BA3",
            accountType = AccountType.ASSOCIATION,
            isAssociationVerified = true,
            createdAt = CREATED_AT,
        ),
        stored,
    )
    assertTrue(stored.isVerifiedAssociation)
  }

  @Test
  fun getProfile_withAWrongTypedField_returnsUnexpectedError() = runBlocking {
    val uid = emulator.signInVerifiedUser(ASSOCIATION_EMAIL).uid
    createAsAdmin(uid, ASSOCIATION_EMAIL, mapOf("year" to 3))

    assertEquals(ProfileResult.UnexpectedError, repository.getProfile(uid))
  }

  @Test
  fun getProfile_withAMissingField_returnsUnexpectedError() = runBlocking {
    val uid = emulator.signInVerifiedUser(ASSOCIATION_EMAIL).uid
    // Only displayName is missing, so the error can only come from that field.
    createAsAdmin(uid, ASSOCIATION_EMAIL, omit = setOf("displayName"))

    assertEquals(ProfileResult.UnexpectedError, repository.getProfile(uid))
  }

  @Test
  fun getProfile_withTheFlagStoredAsAString_readsAsNotVerified() = runBlocking {
    val uid = emulator.signInVerifiedUser(ASSOCIATION_EMAIL).uid
    // An admin typo in the console: the string "true" instead of the boolean (#45).
    createAsAdmin(uid, ASSOCIATION_EMAIL, mapOf("isAssociationVerified" to "true"))

    val stored = storedProfile(uid)

    assertFalse(stored.isAssociationVerified)
    assertFalse(stored.isVerifiedAssociation)
  }

  @Test
  fun rulesDenyAClientCreatingItsProfileAsVerified() = runBlocking {
    val profile = signInStudent()
    val fields = mapOf("uid" to profile.uid, "displayName" to profile.displayName)

    assertPermissionDenied { document(profile.uid).set(fields + VERIFIED).await() }

    // The same document without the flag is accepted, so the denial comes from the flag.
    document(profile.uid).set(fields).await()
    assertTrue(document(profile.uid).get().await().exists())
  }

  @Test
  fun rulesDenyAClientSettingTheVerifiedFlagOnItsProfile() = runBlocking {
    val profile = signInStudent()
    repository.createProfile(profile)

    assertPermissionDenied { document(profile.uid).update(VERIFIED).await() }

    assertFalse(storedProfile(profile.uid).isAssociationVerified)
    // An edit of an editable field is accepted, so the denial comes from the flag. It goes through
    // the repository, as the app's edits do: the rules refuse a year change that leaves the public
    // profile behind (#229 review).
    assertEquals(
        UpdateProfileResult.Updated,
        repository.updateProfile(profile.copy(year = "MA1"), profile),
    )
    assertEquals("MA1", storedProfile(profile.uid).year)
  }

  // The rules refuse a public copy whose photo time differs from users/{uid}'s (#453), so these
  // run the stored-time copy against them.
  @Test
  fun updateProfileAndEnsurePublicProfile_keepTheStoredPhotoTime() = runBlocking {
    val profile = signInStudent()
    assertEquals(CreateProfileResult.Created, repository.createProfile(profile))
    // As the profile photo's upload does: the server's time in both profiles, in one write.
    val time = FieldValue.serverTimestamp()
    emulator.firestore
        .batch()
        .update(document(profile.uid), "photoUpdatedAt", time)
        .update(publicDocument(profile.uid), "photoUpdatedAt", time)
        .commit()
        .await()
    val stored = storedProfile(profile.uid).photoUpdatedAt
    assertNotNull(stored)

    // The caller's profile was read before the photo, so it has no time: a form's edit (only its
    // changed fields) and a full replacement (no original) both keep the stored one.
    for ((year, original) in listOf("MA1" to profile, "MA2" to null)) {
      assertEquals(
          UpdateProfileResult.Updated,
          repository.updateProfile(profile.copy(year = year), original),
      )
      assertEquals(stored, storedProfile(profile.uid).photoUpdatedAt)
      assertEquals(stored, publicProfile(profile.uid).photoUpdatedAt)
    }

    emulator.deleteAsAdmin(PUBLIC_PROFILES_COLLECTION, profile.uid)
    assertEquals(EnsurePublicProfileResult.Created, repository.ensurePublicProfile(profile.uid))
    assertEquals(stored, publicProfile(profile.uid).photoUpdatedAt)
  }

  private fun publicDocument(uid: String): DocumentReference =
      emulator.firestore.collection(PUBLIC_PROFILES_COLLECTION).document(uid)

  private suspend fun publicProfile(uid: String): PublicProfile {
    val result = FirestorePublicProfileRepository(emulator.firestore).getPublicProfile(uid)
    assertTrue("Expected a public profile, got $result", result is PublicProfileResult.Found)
    return (result as PublicProfileResult.Found).profile
  }

  /** Runs [block] offline, then waits until [uid]'s document can be read from the server again. */
  private suspend fun <T> offline(uid: String, block: suspend () -> T): T =
      whileOffline(document(uid), block)

  private suspend fun assertPermissionDenied(write: suspend () -> Unit) {
    try {
      write()
      fail("The Security Rules let a client set isAssociationVerified")
    } catch (e: FirebaseFirestoreException) {
      assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, e.code)
    }
  }

  private companion object {
    /** Fictional accounts: no real user data in tests. */
    const val STUDENT_EMAIL = "test.student@epfl.ch"
    const val ASSOCIATION_EMAIL = "test.association@example.com"
    const val OTHER_UID = "fictional-other-user"
    val CREATED_AT: Instant = Instant.ofEpochSecond(1_790_000_000)
    val VERIFIED = mapOf("isAssociationVerified" to true)

    fun student(uid: String) = emulatorStudentProfile(uid, STUDENT_EMAIL, "Test Student")
  }
}
