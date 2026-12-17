// Contributors: OpenAI Codex (offline saves, recovery and clearing settled receipts, #644).
// Contributors: OpenAI Codex (preserve concurrent profile edits, #449).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; profile visibility and bio for #446 under
// Lucas Pinto Ricardo’s supervision and approval).
// Contributors: OpenAI Codex (refresh Firestore and handle blocked cache access, #156).
// Contributors: Claude (Firestore profile repository, #34; cancelled tasks and wrong-typed fields
// reported as errors after review; reading isAssociationVerified, #45; other unexpected failures
// reported as errors, #182; the student's public profile written in the same transaction, #229;
// reportFailures moved to FirestoreFailures.kt to share it, after review, #229; interests, #230;
// the missing public profile repaired, #291).
// Contributors: Claude (Opus 5.5, Anthropic) (the username read and kept in the public copy, #448).
package com.polysocial.model.user

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/** Firestore collection holding the private profiles, one document per Firebase Auth UID. */
const val USERS_COLLECTION = "users"

/** The field of `users/{uid}` and `publicProfiles/{uid}` naming the student's username (#448). */
internal const val USERNAME_FIELD = "username"

/**
 * [UserProfileRepository] backed by Firestore. Documents are converted to and from maps by hand, so
 * the stored field names are exactly the ones the Security Rules check (see CONTEXT.md).
 *
 * Writes run in a transaction: it reads the document before writing, which is how "create once" and
 * "update only if it exists" are checked, and it needs the server, so offline it fails instead of
 * being queued like a plain write. A student's public profile, `publicProfiles/{uid}` (#229), is
 * written in the same transaction, so the app always saves the two together, and the Security Rules
 * accept the public one only as a copy of `users/{uid}` as it is after that write, so it never
 * holds anything but its owner's own values. An association gets none; the stored account type
 * decides on an update. Edit Profile details use a field-level batch with the same guarantees for
 * both profile copies, and can wait for the server after being submitted offline.
 */
class FirestoreUserProfileRepository
internal constructor(
    private val receipts: ProfileDetailsReceiptStore?,
    private val database: () -> FirebaseFirestore,
) : UserProfileRepository {
  constructor(database: () -> FirebaseFirestore) : this(null, database)

  constructor(db: FirebaseFirestore) : this({ db })

  private class DetailsSave(
      val uid: String,
      val client: FirebaseFirestore,
      val status: ProfileDetailsSync?,
  )

  private val detailsSave = MutableStateFlow<DetailsSave?>(null)

  private val db: FirebaseFirestore
    get() = database()

  private fun document(uid: String): DocumentReference =
      db.collection(USERS_COLLECTION).document(uid)

  private fun publicDocument(uid: String): DocumentReference =
      db.collection(PUBLIC_PROFILES_COLLECTION).document(uid)

  override suspend fun getProfile(uid: String): ProfileResult =
      reportFailures(ProfileResult.NetworkError, ProfileResult.UnexpectedError) {
        val snapshot = document(uid).get().await()
        if (!snapshot.exists()) ProfileResult.NotFound
        else
            snapshot.toUserProfile()?.let { ProfileResult.Found(it) }
                ?: ProfileResult.UnexpectedError
      }

  override suspend fun createProfile(profile: UserProfile): CreateProfileResult =
      reportFailures(CreateProfileResult.NetworkError, CreateProfileResult.UnexpectedError) {
        profile.requireValidBio()
        val ref = document(profile.uid)
        val created =
            db.runTransaction { transaction ->
                  if (transaction.get(ref).exists()) false
                  else {
                    transaction.set(ref, profile.toNewDocument())
                    // A new profile has no username and no photo: both come once it exists.
                    if (profile.accountType == AccountType.STUDENT)
                        transaction.set(
                            publicDocument(profile.uid),
                            profile.toPublicProfileDocument(username = null, photoUpdatedAt = null),
                        )
                    true
                  }
                }
                .await()
        if (created) CreateProfileResult.Created else CreateProfileResult.AlreadyExists
      }

  override suspend fun updateProfile(
      profile: UserProfile,
      original: UserProfile?,
  ): UpdateProfileResult =
      reportFailures(UpdateProfileResult.NetworkError, UpdateProfileResult.UnexpectedError) {
        profile.requireValidBio()
        if (updateProfileTransaction(db, profile, original).await()) UpdateProfileResult.Updated
        else UpdateProfileResult.NotFound
      }

  @OptIn(ExperimentalCoroutinesApi::class)
  override fun observeDetailsSync(uid: String) =
      detailsSave
          .flatMapLatest { save ->
            if (save?.uid == uid && isCurrentClient(save.client)) {
              flowOf(save.status ?: ProfileDetailsSync.Idle)
            } else {
              recoveredDetailsSync(uid, save)
            }
          }
          .distinctUntilChanged()

  /**
   * Reconcile the receipt against a settled server snapshot after restart. A mismatch stays visible
   * in this session after the receipt is cleared, including for later observers.
   */
  private fun recoveredDetailsSync(uid: String, previous: DetailsSave?) = flow {
    val receipt = withContext(Dispatchers.IO) { receipts?.read(uid) }
    if (receipt == null) {
      emit(ProfileDetailsSync.Idle)
    } else {
      emit(ProfileDetailsSync.Pending)
      val client = db
      val snapshot = settledDetails(uid, client) ?: return@flow
      val confirmed = snapshot.data?.let(receipt::matches) == true
      withContext(Dispatchers.IO + NonCancellable) {
        if (isCurrentClient(client)) {
          try {
            receipts?.clearIfCurrent(receipt)
          } finally {
            if (!confirmed) {
              detailsSave.compareAndSet(
                  previous,
                  DetailsSave(uid, client, ProfileDetailsSync.Failed),
              )
            }
          }
        }
      }
      if (confirmed) emit(ProfileDetailsSync.Idle)
    }
  }
      .catch { failure ->
        if (failure is CancellationException) throw failure
        emit(ProfileDetailsSync.Failed)
      }

  private suspend fun settledDetails(uid: String, client: FirebaseFirestore): DocumentSnapshot? =
      callbackFlow<DocumentSnapshot> {
            val listener =
                client.collection(USERS_COLLECTION).document(uid).addSnapshotListener(
                    MetadataChanges.INCLUDE
                ) { snapshot, failure ->
                  when {
                    !isCurrentClient(client) -> close()
                    failure != null -> close(failure)
                    snapshot != null &&
                        !snapshot.metadata.isFromCache &&
                        !snapshot.metadata.hasPendingWrites() -> trySend(snapshot)
                    else -> Unit
                  }
                }
            awaitClose { listener.remove() }
          }
          .firstOrNull()

  private fun isCurrentClient(client: FirebaseFirestore): Boolean =
      try {
        db === client
      } catch (_: Exception) {
        // The session can be blocked while the previous account's cache is being cleared.
        false
      }

  override suspend fun saveDetails(
      profile: UserProfile,
      original: UserProfile,
  ): UpdateProfileResult =
      reportFailures(UpdateProfileResult.NetworkError, UpdateProfileResult.UnexpectedError) {
        require(profile.uid == original.uid && original.accountType == AccountType.STUDENT)
        profile.requireValidBio()
        val changes = profile.changedDetails(original)
        if (changes.isEmpty()) return@reportFailures UpdateProfileResult.Updated
        val client = db
        val privateRef = client.collection(USERS_COLLECTION).document(profile.uid)
        val publicRef = client.collection(PUBLIC_PROFILES_COLLECTION).document(profile.uid)
        val previous = detailsSave.value
        val preparing = DetailsSave(profile.uid, client, status = null)
        if (
            (previous?.uid == profile.uid &&
                previous.client === client &&
                (previous.status == null || previous.status == ProfileDetailsSync.Pending)) ||
                !detailsSave.compareAndSet(previous, preparing)
        ) {
          return@reportFailures UpdateProfileResult.UnexpectedError
        }
        // Persist and hand off the write together even if the editor closes. Show Pending only
        // once the receipt is durable and the batch has been submitted.
        val task =
            withContext(NonCancellable) {
              var active = preparing
              try {
                val receipt = receipts?.let { store ->
                  ProfileDetailsReceipt.create(profile.uid, changes).also {
                    withContext(Dispatchers.IO) {
                      check(isCurrentClient(client))
                      store.save(it)
                      if (!isCurrentClient(client)) {
                        store.clearIfCurrent(it)
                        error("Profile session changed before submission")
                      }
                    }
                  }
                }
                check(isCurrentClient(client))
                val batch =
                    client.batch().update(privateRef, changes).update(publicRef, changes).commit()
                val pending = DetailsSave(profile.uid, client, ProfileDetailsSync.Pending)
                if (detailsSave.compareAndSet(preparing, pending)) active = pending
                batch
                    .continueWithTask { batch ->
                      if (batch.isSuccessful) Tasks.forResult(true)
                      else repairLegacyProfile(client, profile, original, batch.exception)
                    }
                    .addOnCompleteListener(Dispatchers.IO.asExecutor()) { completed ->
                      val updated = completed.isSuccessful && completed.result
                      try {
                        if (receipt != null) receipts.clearIfCurrent(receipt)
                      } catch (_: Exception) {
                        // A leftover receipt is checked against the server on the next visit.
                      } finally {
                        val status =
                            if (updated) ProfileDetailsSync.Idle else ProfileDetailsSync.Failed
                        detailsSave.compareAndSet(pending, DetailsSave(profile.uid, client, status))
                      }
                    }
              } catch (failure: Exception) {
                detailsSave.compareAndSet(
                    active,
                    DetailsSave(profile.uid, client, ProfileDetailsSync.Failed),
                )
                throw failure
              }
            }
        if (task.await()) UpdateProfileResult.Updated else UpdateProfileResult.NotFound
      }

  /** A missing or stale public copy can cause the field-level batch to be refused. */
  private fun repairLegacyProfile(
      client: FirebaseFirestore,
      profile: UserProfile,
      original: UserProfile,
      exception: Exception?,
  ): Task<Boolean> {
    val failure = exception ?: IllegalStateException("Profile save cancelled")
    val code = (failure as? FirebaseFirestoreException)?.code
    if (
        !isCurrentClient(client) ||
            (code != FirebaseFirestoreException.Code.NOT_FOUND &&
                code != FirebaseFirestoreException.Code.PERMISSION_DENIED)
    ) {
      return Tasks.forException(failure)
    }
    val editedDetails =
        original.copy(
            section = profile.section,
            year = profile.year,
            interests = profile.interests,
            bio = profile.bio,
        )
    return updateProfileTransaction(client, editedDetails, original)
  }

  private fun updateProfileTransaction(
      client: FirebaseFirestore,
      profile: UserProfile,
      original: UserProfile?,
  ): Task<Boolean> {
    val ref = client.collection(USERS_COLLECTION).document(profile.uid)
    return client.runTransaction { transaction ->
      val stored = transaction.get(ref)
      if (!stored.exists()) false
      else {
        val edited =
            if (original == null) profile
            else {
              require(original.uid == profile.uid)
              val latest = requireNotNull(stored.toUserProfile())
              require(latest.accountType == AccountType.STUDENT && latest.uid == profile.uid)
              latest.applyEdits(original, profile)
            }
        transaction.update(
            ref,
            edited.toEditableFields() + edited.detailsUpdate(stored),
        )
        // Also writes one a student saved before #229 lacks. The stored username and
        // photo time are kept: they aren't editable fields.
        if (stored.getString("accountType") != AccountType.ASSOCIATION.value)
            transaction.set(
                client.collection(PUBLIC_PROFILES_COLLECTION).document(profile.uid),
                edited.toPublicProfileDocument(
                    stored.get(USERNAME_FIELD) as? String,
                    stored.readPhotoUpdatedAt(),
                ),
            )
        true
      }
    }
  }

  override suspend fun ensurePublicProfile(uid: String): EnsurePublicProfileResult =
      reportFailures(
          EnsurePublicProfileResult.NetworkError,
          EnsurePublicProfileResult.UnexpectedError,
      ) {
        val publicRef = publicDocument(uid)
        db.runTransaction<EnsurePublicProfileResult> { transaction ->
              val stored = transaction.get(document(uid))
              val profile = stored.toUserProfile()
              when {
                !stored.exists() -> EnsurePublicProfileResult.NotFound
                profile == null -> EnsurePublicProfileResult.UnexpectedError
                // Before reading publicProfiles, which the rules deny an association.
                profile.accountType == AccountType.ASSOCIATION ->
                    EnsurePublicProfileResult.NotNeeded
                transaction.get(publicRef).exists() -> EnsurePublicProfileResult.NotNeeded
                else -> {
                  transaction.set(
                      publicRef,
                      profile.toPublicProfileDocument(profile.username, profile.photoUpdatedAt),
                  )
                  EnsurePublicProfileResult.Created
                }
              }
            }
            .await()
      }
}

/** Keep the write mask to the fields edited in this form, including an explicit bio removal. */
private fun UserProfile.changedDetails(original: UserProfile): Map<String, Any> = buildMap {
  if (section != original.section) put("section", section)
  if (year != original.year) put("year", year)
  if (interests != original.interests) put("interests", orderedInterests(interests))
  if (bio != original.bio) put(BIO_FIELD, bio ?: FieldValue.delete())
}

/** Apply only changes made in this form to the latest transaction snapshot. */
private fun UserProfile.applyEdits(original: UserProfile, edited: UserProfile): UserProfile =
    copy(
        displayName =
            if (edited.displayName != original.displayName) edited.displayName else displayName,
        section = if (edited.section != original.section) edited.section else section,
        year = if (edited.year != original.year) edited.year else year,
        interests = if (edited.interests != original.interests) edited.interests else interests,
        bio = if (edited.bio != original.bio) edited.bio else bio,
        profileVisibility =
            if (edited.profileVisibility != original.profileVisibility) edited.profileVisibility
            else profileVisibility,
    )

/** The fields of a new `users/{uid}` document. `isAssociationVerified` is never written here. */
private fun UserProfile.toNewDocument(): Map<String, Any> =
    toEditableFields() +
        toProfileDetailsDocument() +
        mapOf(
            "uid" to uid,
            "email" to email,
            "accountType" to accountType.value,
            "createdAt" to FieldValue.serverTimestamp(),
        )

private fun UserProfile.toEditableFields(): Map<String, Any> =
    mapOf(
        "displayName" to displayName,
        "section" to section,
        "year" to year,
        "interests" to orderedInterests(interests),
    )

private fun UserProfile.detailsUpdate(stored: DocumentSnapshot): Map<String, Any> {
  val details = toProfileDetailsDocument()
  val removed =
      listOf(PROFILE_VISIBILITY_FIELD, BIO_FIELD)
          .filter { it !in details && stored.contains(it) }
          .associateWith { FieldValue.delete() }
  return details + removed
}

/**
 * The profile in this document, or `null` if a required field is missing, unknown, or stored with
 * the wrong type (Firestore throws for a field of another type). `isAssociationVerified` counts
 * only when it is the boolean `true`, like the rules' `== true`: an admin sets it by hand, so a
 * missing field or a typo such as the string "true" means not verified instead of an unreadable
 * profile.
 */
private fun DocumentSnapshot.toUserProfile(): UserProfile? =
    try {
      readUserProfile()
    } catch (e: RuntimeException) {
      null
    }

private fun DocumentSnapshot.readUserProfile(): UserProfile? {
  val accountType =
      AccountType.entries.firstOrNull { it.value == getString("accountType") } ?: return null
  return UserProfile(
      uid = getString("uid") ?: return null,
      email = getString("email") ?: return null,
      displayName = getString("displayName") ?: return null,
      section = getString("section") ?: return null,
      year = getString("year") ?: return null,
      accountType = accountType,
      isAssociationVerified = get("isAssociationVerified") == true,
      createdAt = getTimestamp("createdAt")?.toInstant(),
      interests = readInterests() ?: return null,
      // The rules only store a string; anything else reads as no username.
      username = get(USERNAME_FIELD) as? String,
      profileVisibility = readProfileVisibility(),
      bio = readBio(),
      photoUpdatedAt = readPhotoUpdatedAt(),
  )
}

/**
 * The stored interests (#230): none for a profile saved before them, `null` (unreadable) if they
 * aren't a list of strings. A code no longer in [INTERESTS] is left out, so the profile stays
 * readable and is never saved back with it, which the rules would refuse.
 */
private fun DocumentSnapshot.readInterests(): Set<String>? {
  val stored = get("interests") ?: return emptySet()
  val codes = (stored as? List<*>)?.map { it as? String ?: return null } ?: return null
  return codes.filter { it in INTERESTS }.toSet()
}
