// Contributors: Claude
package com.polysocial.ui.profile

import android.net.Uri
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.user.FakeCameraPhotoFile
import com.polysocial.model.user.FakeProfilePhotoPreparer
import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.FakeUsernameRepository
import com.polysocial.model.user.PROFILE_PHOTO_MAX_BYTES
import com.polysocial.model.user.PrepareProfilePhotoResult
import com.polysocial.model.user.ProfilePhotoPreparer
import com.polysocial.model.user.ProfilePhotoRepository
import com.polysocial.model.user.ProfilePhotoResult
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.RemoveProfilePhotoResult
import com.polysocial.model.user.SetProfilePhotoResult
import com.polysocial.model.user.UserProfile
import com.polysocial.ui.profile.EditPhotoState.Busy
import com.polysocial.ui.profile.EditPhotoState.Problem
import com.polysocial.ui.profile.EditPhotoState.Retry
import com.polysocial.utils.MainDispatcherRule
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Edit profile's optional photo (#453): add, change, remove, and every way out of a problem. */
@RunWith(AndroidJUnit4::class)
class EditProfilePhotoViewModelTest {
  @get:Rule val main = MainDispatcherRule()

  private val at = Instant.parse("2026-12-07T09:00:00Z")
  private val profile = UserProfile("u1", "a@epfl.ch", "Test Student", "IN", "BA3")
  private val withPhoto = profile.copy(photoUpdatedAt = at)
  private val auth = FakeAuthRepository(AuthUser("u1", "a@epfl.ch", isEmailVerified = true))
  private val photos = FakeProfilePhotoRepository("u1")
  private val preparer = FakeProfilePhotoPreparer()
  private val camera = FakeCameraPhotoFile()
  private val picked = Uri.parse("content://media/picked/1")
  private val jpeg = byteArrayOf(1, 2, 3)

  private fun viewModel(
      stored: UserProfile = profile,
      prepare: ProfilePhotoPreparer = preparer,
      repository: ProfilePhotoRepository = photos,
  ): EditProfileViewModel =
      EditProfileViewModel(
              auth,
              FakeUserProfileRepository(ProfileResult.Found(stored)),
              FakeUsernameRepository("u1"),
              repository,
              prepare,
              camera,
          )
          .also { settle() }

  private fun settle() = main.dispatcher.scheduler.advanceUntilIdle()

  private fun EditProfileViewModel.form() = uiState.value as EditProfileState.Editing

  private fun EditProfileViewModel.photoState() = form().photo

  @Test
  fun aProfileWithAPhoto_showsItOnceRead_andOffersToChangeOrRemoveIt() {
    photos.photos["u1"] = jpeg

    val vm = viewModel(withPhoto)

    assertTrue(vm.photoState().hasPhoto)
    assertArrayEquals(jpeg, vm.photo.value?.jpeg)
    assertEquals(listOf("u1" to at), photos.reads)
  }

  @Test
  fun aProfileWithoutAPhoto_showsTheInitials_withoutReadingOne() {
    val vm = viewModel()

    assertEquals(EditPhotoState(hasPhoto = false), vm.photoState())
    assertNull(vm.photo.value)
    assertEquals(emptyList<Pair<String, Instant>>(), photos.reads)
  }

  @Test
  fun aPickedPhoto_isPreparedAndSavedAtOnce_thenShown() {
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)
    val vm = viewModel()

    vm.photoPicked(picked)
    assertEquals(Busy.SAVING, vm.photoState().busy)
    assertTrue(vm.form().locked)
    settle()

    assertEquals(EditPhotoState(hasPhoto = true), vm.photoState())
    assertArrayEquals(jpeg, vm.photo.value?.jpeg)
    assertArrayEquals(jpeg, photos.photos["u1"])
    assertEquals(listOf(picked), preparer.prepared)
    assertFalse(vm.form().locked)
  }

  @Test
  fun changingThePhoto_replacesTheOneShown() {
    photos.photos["u1"] = byteArrayOf(9)
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)
    val vm = viewModel(withPhoto)

    vm.photoPicked(picked)
    settle()

    assertArrayEquals(jpeg, vm.photo.value?.jpeg)
    assertArrayEquals(jpeg, photos.photos["u1"])
  }

  @Test
  fun closingThePickerWithoutAPhoto_changesNothing() {
    val vm = viewModel()

    vm.photoPicked(null)
    settle()

    assertEquals(EditPhotoState(), vm.photoState())
    assertEquals(emptyList<Uri>(), preparer.prepared)
  }

  @Test
  fun aTakenPhoto_isSaved_andTheCamerasFileDeletedOncePrepared() {
    val vm = viewModel()
    val target = vm.cameraTarget()!!
    preparer.results[target] = PrepareProfilePhotoResult.Prepared(jpeg)

    vm.photoTaken(target, saved = true)
    settle()

    assertEquals(1, camera.creates)
    assertEquals(1, camera.deletes)
    assertArrayEquals(jpeg, photos.photos["u1"])
    assertArrayEquals(jpeg, vm.photo.value?.jpeg)
  }

  @Test
  fun aCameraClosedWithoutAPhoto_deletesItsFile_andSavesNothing() {
    val vm = viewModel()
    val target = vm.cameraTarget()!!

    vm.photoTaken(target, saved = false)
    settle()

    assertEquals(1, camera.deletes)
    assertEquals(emptyList<Uri>(), preparer.prepared)
    assertEquals(EditPhotoState(), vm.photoState())
  }

  @Test
  fun noFileForTheCamera_saysTheCameraCouldNotOpen() {
    camera.uri = null
    val vm = viewModel()

    assertNull(vm.cameraTarget())

    assertEquals(Problem.CAMERA_UNAVAILABLE, vm.photoState().problem)
  }

  @Test
  fun noCameraApp_deletesTheFile_andPointsToTheGallery() {
    val vm = viewModel()
    vm.cameraTarget()

    vm.cameraUnavailable()

    assertEquals(1, camera.deletes)
    assertEquals(Problem.CAMERA_UNAVAILABLE, vm.photoState().problem)
    assertNull(vm.photoState().retry)
  }

  @Test
  fun noGalleryApp_pointsToTheCamera() {
    val vm = viewModel()

    vm.galleryUnavailable()

    assertEquals(Problem.GALLERY_UNAVAILABLE, vm.photoState().problem)
  }

  @Test
  fun aRefusedCamera_offersSettings_andIsGoneOnceAllowed() {
    val vm = viewModel()

    vm.cameraDenied()
    assertEquals(Problem.CAMERA_DENIED, vm.photoState().problem)
    assertNull(vm.photoState().retry)

    vm.cameraAllowed()
    assertNull(vm.photoState().problem)
  }

  @Test
  fun allowingTheCamera_keepsAnyOtherProblem() {
    val vm = viewModel()
    vm.galleryUnavailable()

    vm.cameraAllowed()

    assertEquals(Problem.GALLERY_UNAVAILABLE, vm.photoState().problem)
  }

  @Test
  fun removingThePhoto_deletesIt_andShowsTheInitials() {
    photos.photos["u1"] = jpeg
    val vm = viewModel(withPhoto)

    vm.removePhoto()
    assertEquals(Busy.REMOVING, vm.photoState().busy)
    settle()

    assertEquals(EditPhotoState(hasPhoto = false), vm.photoState())
    assertNull(vm.photo.value)
    assertNull(photos.photos["u1"])
  }

  @Test
  fun removingWithoutAPhoto_doesNothing() {
    val vm = viewModel()

    vm.removePhoto()

    assertNull(vm.photoState().busy)
  }

  @Test
  fun anOfflineUpload_changesNothing_andTryAgainSendsTheSamePhotoWithoutPreparingItAgain() {
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)
    photos.setFailure = SetProfilePhotoResult.NetworkError
    val vm = viewModel()

    vm.photoPicked(picked)
    settle()
    assertEquals(Problem.OFFLINE, vm.photoState().problem)
    assertTrue(vm.photoState().retry is Retry.Upload)
    assertFalse(vm.photoState().hasPhoto)
    assertNull(vm.photo.value)
    assertNull(photos.photos["u1"])

    photos.setFailure = null
    vm.retryPhoto()
    assertEquals(Busy.SAVING, vm.photoState().busy)
    assertNull(vm.photoState().problem)
    settle()

    assertEquals(EditPhotoState(hasPhoto = true), vm.photoState())
    assertEquals(listOf(picked), preparer.prepared)
    assertEquals(2, photos.setPhotos.size)
    assertArrayEquals(jpeg, photos.photos["u1"])
  }

  @Test
  fun aFailedUpload_offersTryAgain_untilItSaves() {
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)
    photos.setFailure = SetProfilePhotoResult.UnexpectedError
    val vm = viewModel()

    vm.photoPicked(picked)
    settle()
    assertEquals(Problem.FAILED, vm.photoState().problem)

    vm.retryPhoto()
    settle()
    assertEquals(Problem.FAILED, vm.photoState().problem)

    photos.setFailure = null
    vm.retryPhoto()
    settle()
    assertTrue(vm.photoState().hasPhoto)
    assertNull(vm.photoState().problem)
  }

  @Test
  fun anOfflineOrFailedRemoval_keepsThePhoto_andTryAgainRemovesIt() {
    for (failure in
        listOf(RemoveProfilePhotoResult.NetworkError, RemoveProfilePhotoResult.UnexpectedError)) {
      photos.photos["u1"] = jpeg
      photos.removeFailure = failure
      val vm = viewModel(withPhoto)

      vm.removePhoto()
      settle()
      val expected =
          if (failure == RemoveProfilePhotoResult.NetworkError) Problem.OFFLINE else Problem.FAILED
      assertEquals("$failure", expected, vm.photoState().problem)
      assertEquals(Retry.Remove, vm.photoState().retry)
      assertTrue(vm.photoState().hasPhoto)
      assertArrayEquals(jpeg, vm.photo.value?.jpeg)

      photos.removeFailure = null
      vm.retryPhoto()
      assertEquals(Busy.REMOVING, vm.photoState().busy)
      settle()
      assertEquals(EditPhotoState(hasPhoto = false), vm.photoState())
      assertNull(photos.photos["u1"])
    }
  }

  @Test
  fun anImageThatCannotBeRead_isRefused_withoutUploading() {
    for (result in
        listOf(PrepareProfilePhotoResult.Unreadable, PrepareProfilePhotoResult.TooLarge)) {
      preparer.results[picked] = result
      val vm = viewModel()

      vm.photoPicked(picked)
      settle()

      assertEquals("$result", Problem.INVALID_IMAGE, vm.photoState().problem)
      assertNull(vm.photoState().retry)
      assertEquals(emptyList<ByteArray>(), photos.setPhotos)
    }
  }

  @Test
  fun aPreparationThatFails_isAFailure_withoutTryAgain_orUploading() {
    preparer.results[picked] = PrepareProfilePhotoResult.UnexpectedError
    val vm = viewModel()

    vm.photoPicked(picked)
    settle()

    // Nothing was prepared to try again with: choosing the photo again is the way out.
    assertEquals(Problem.FAILED, vm.photoState().problem)
    assertNull(vm.photoState().retry)
    assertEquals(emptyList<ByteArray>(), photos.setPhotos)
    assertFalse(vm.photoState().hasPhoto)
  }

  @Test
  fun aPhotoTheRepositoryRefuses_isAnInvalidImage_withoutTryAgain() {
    preparer.results[picked] =
        PrepareProfilePhotoResult.Prepared(ByteArray(PROFILE_PHOTO_MAX_BYTES + 1))
    val vm = viewModel()

    vm.photoPicked(picked)
    settle()

    assertEquals(Problem.INVALID_IMAGE, vm.photoState().problem)
    assertNull(vm.photoState().retry)
    assertFalse(vm.photoState().hasPhoto)
  }

  @Test
  fun anUnexpectedException_isAFailure_notACrash() {
    val failing =
        object : ProfilePhotoPreparer {
          override suspend fun prepare(uri: Uri): PrepareProfilePhotoResult =
              throw IllegalStateException("decoder")
        }
    val vm = viewModel(prepare = failing)

    vm.photoPicked(picked)
    settle()

    assertEquals(Problem.FAILED, vm.photoState().problem)
    assertNull(vm.photoState().busy)
  }

  @Test
  fun anotherAccount_neverGetsThePhoto() {
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)
    val vm = viewModel()
    auth.user = AuthUser("u2", "b@epfl.ch", isEmailVerified = true)

    vm.photoPicked(picked)
    settle()

    assertEquals(Problem.FAILED, vm.photoState().problem)
    assertEquals(emptyList<ByteArray>(), photos.setPhotos)
  }

  @Test
  fun whileAPhotoSaves_theFormAndOtherPhotosWait() {
    val gate = CompletableDeferred<Unit>()
    preparer.gate = gate
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)
    val vm = viewModel()
    vm.photoPicked(picked)
    settle()

    vm.section("EL")
    vm.photoPicked(Uri.parse("content://media/picked/2"))
    assertNull(vm.cameraTarget())
    vm.save()
    settle()

    assertEquals("IN", vm.form().section)
    assertEquals(listOf(picked), preparer.prepared)
    assertEquals(0, camera.creates)
    gate.complete(Unit)
    settle()
    assertTrue(vm.photoState().hasPhoto)
  }

  @Test
  fun aPhotoTakenWhileTheFormSaves_isDropped_andItsFileDeleted() {
    val vm = viewModel()
    vm.section("EL")
    vm.save()
    assertTrue(vm.form().saving)

    vm.photoTaken(picked, saved = true)
    settle()

    assertEquals(1, camera.deletes)
    assertEquals(emptyList<Uri>(), preparer.prepared)
  }

  @Test
  fun aPhotoSavedBeforeTheFirstReadAnswers_isTheOneShown() {
    photos.photos["u1"] = byteArrayOf(9)
    val slow = CompletableDeferred<Unit>()
    photos.readGate = slow
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)
    val vm = viewModel(withPhoto)

    photos.readGate = null
    vm.photoPicked(picked)
    settle()
    assertArrayEquals(jpeg, photos.photos["u1"])
    // The read still waiting downloads the version it asked for: the old photo.
    photos.photos["u1"] = byteArrayOf(9)
    slow.complete(Unit)
    settle()

    assertArrayEquals(jpeg, vm.photo.value?.jpeg)
  }

  @Test
  fun aFailedFirstRead_leavesTheInitials_butKeepsChangeAndRemove() {
    photos.readFailure = ProfilePhotoResult.NetworkError

    val vm = viewModel(withPhoto)

    assertNull(vm.photo.value)
    assertTrue(vm.photoState().hasPhoto)
  }

  @Test
  fun aCameraThatSavedNoUsablePhoto_asksForAnother_andDeletesItsFile() {
    val vm = viewModel()
    val target = vm.cameraTarget()!!

    vm.photoTaken(target, saved = true)
    settle()

    assertEquals(listOf(target), preparer.prepared)
    assertEquals(Problem.INVALID_IMAGE, vm.photoState().problem)
    assertEquals(1, camera.deletes)
    assertEquals(emptyList<ByteArray>(), photos.setPhotos)
  }

  @Test
  fun leavingEditProfileWhileATakenPhotoIsPrepared_sendsNothing_andDeletesTheCamerasFile() {
    val vm = viewModel()
    val target = vm.cameraTarget()!!
    preparer.results[target] = PrepareProfilePhotoResult.Prepared(jpeg)
    val gate = CompletableDeferred<Unit>()
    preparer.gate = gate
    vm.photoTaken(target, saved = true)
    settle()

    ViewModelStore().apply {
      put("edit_profile", vm)
      clear()
    }
    gate.complete(Unit)
    settle()

    assertEquals(1, camera.deletes)
    assertEquals(emptyList<ByteArray>(), photos.setPhotos)
    assertNull(vm.photoState().busy)
  }

  @Test
  fun anotherAccount_neverRemovesThePhoto() {
    photos.photos["u1"] = jpeg
    val vm = viewModel(withPhoto)
    auth.user = AuthUser("u2", "b@epfl.ch", isEmailVerified = true)
    photos.currentUid = "u2"
    photos.photos["u2"] = byteArrayOf(8)

    vm.removePhoto()
    settle()

    assertEquals(Problem.FAILED, vm.photoState().problem)
    assertArrayEquals(byteArrayOf(8), photos.photos["u2"])
    assertTrue(vm.photoState().hasPhoto)
  }

  @Test
  fun whileTheFormSaves_thePhotoIsNeitherRemovedNorTriedAgain() {
    photos.photos["u1"] = jpeg
    photos.removeFailure = RemoveProfilePhotoResult.NetworkError
    val vm = viewModel(withPhoto)
    vm.removePhoto()
    settle()
    assertEquals(Retry.Remove, vm.photoState().retry)
    photos.removeFailure = null

    vm.section("EL")
    vm.save()
    vm.retryPhoto()
    vm.removePhoto()
    assertNull(vm.photoState().busy)
    settle()

    assertTrue(vm.form().saved)
    assertArrayEquals(jpeg, photos.photos["u1"])
  }

  @Test
  fun anExceptionWhileRemoving_offersTryAgain_whichRemovesIt() {
    photos.photos["u1"] = jpeg
    var broken = true
    val throwing =
        object : ProfilePhotoRepository by photos {
          override suspend fun removePhoto(): RemoveProfilePhotoResult =
              if (broken) throw IllegalStateException("storage") else photos.removePhoto()
        }
    val vm = viewModel(withPhoto, repository = throwing)

    vm.removePhoto()
    settle()
    assertEquals(Problem.FAILED, vm.photoState().problem)
    assertNull(vm.photoState().busy)

    broken = false
    vm.retryPhoto()
    settle()

    assertEquals(EditPhotoState(hasPhoto = false), vm.photoState())
    assertNull(photos.photos["u1"])
  }
}
