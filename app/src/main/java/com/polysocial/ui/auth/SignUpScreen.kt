// Contributors: OpenAI Codex (GPT-6.2 Sol, high; preserved restored onboarding on entry, #303).
// Contributors: Claude Opus 5.5 (threaded a reminder notification's pending event ID to the
// signed-in app, #123's second PR review).
// Contributors: OpenAI Codex (reconciled the shared logout callback on rebase, #125).
// Contributors: OpenAI Codex (preserve association entry and offline retry, #125).
// Contributors: OpenAI Codex (association-specific invalid email feedback, #125).
// Contributors: OpenAI Codex (approved association shell handoff, #140).
// Contributors: OpenAI Codex (association email validation feedback, #125).
// Contributors: Claude (Log out from the app-start error, through the shared activity logout that
// clears the cache first, #208).
// Contributors: OpenAI Codex (shared association signup/setup routing and form review fixes, #125).
// Contributors: OpenAI Codex (fresh signed-out forms, shared reset action and Welcome after
// logout, #109).
// Contributors: OpenAI Codex (Google startup, shared profile callbacks and integration for #107).
// Contributors: OpenAI Codex (GPT-6.1 Sol, medium; translated the Figma sign-up form to Compose
// Foundation, reusing the shared app theme; connected login and added the official Google
// placeholder button; connected the welcome entry screen and app-start/profile routing;
// preserved submission handoffs on Back and aligned form hints, loading and recovery layout);
// Claude (injectable signed-in content, so tests run without Hilt, #105; signed-out back stack,
// profile step, sign-out and Figma start states, #74; the pending association app, #127; the
// full name limit message, test-first, #143, as a plural after review).
// OpenAI Codex (verification routing, Back sign-out and replacement-session
// entry and stable current-model callbacks for #31);
// OpenAI Codex (password recovery destination and Back routing for #164).
// Contributors: Claude (Opus 5.5, Anthropic) opened Welcome with "Account deleted" after a
// deletion, #207; Mohamed Khellaf (reviewed and revised).
// Contributors: Claude (Opus 5.5, Anthropic) left Verify Email only once its account is deleted,
// #225; Mohamed Khellaf (reviewed and revised).
// Contributors: Claude (Opus 5.5, Anthropic) wired Verify Email's Log out anyway, #225 review.
// Contributors: Claude (Sonnet 5.5, Anthropic) (keyboard Next and Done actions on the Sign up
// fields, #381).
// Contributors: Claude Opus 5.5 (passed the signed-in UID to the shell, #501); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (passed the Chats icon's dot to the shell, #458).
package com.polysocial.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polysocial.R
import com.polysocial.model.auth.*
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.MAX_DISPLAY_NAME_LENGTH
import com.polysocial.ui.association.AssociationSetupRoute
import com.polysocial.ui.association.PendingAssociationApp
import com.polysocial.ui.chat.chatsUnreadDot
import com.polysocial.ui.common.ErrorAction
import com.polysocial.ui.common.ErrorState
import com.polysocial.ui.common.LoadingState
import com.polysocial.ui.login.LoginScreen
import com.polysocial.ui.login.LoginViewModel
import com.polysocial.ui.navigation.AppShell
import com.polysocial.ui.profile.ActivityLogout
import com.polysocial.ui.profile.ProfileSetupScreen
import com.polysocial.ui.profile.ProfileSetupViewModel
import com.polysocial.ui.profile.ProfileViewModel
import com.polysocial.ui.start.AppStartViewModel
import com.polysocial.ui.start.StartDestination
import com.polysocial.ui.theme.Accent
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Disabled
import com.polysocial.ui.theme.Success
import kotlinx.coroutines.launch

/** Stable tags for form inputs, validation feedback and handoff actions. */
object SignUpTags {
  const val Screen = "sign_up_screen"
  const val Google = "sign_up_google"
  const val Submit = "sign_up_submit"
  const val LoadingSpinner = "sign_up_loading_spinner"
  const val BackendError = "sign_up_backend_error"
  const val LogInInstead = "sign_up_log_in_instead"
  const val LogIn = "sign_up_log_in"
  const val Back = "sign_up_back"
  const val VerifyEmailDestination = VerifyEmailTags.Screen
  const val LengthRule = "sign_up_length_rule"
  const val NumberRule = "sign_up_number_rule"

  fun input(field: SignUpField) = "sign_up_${field.name}"

  fun error(field: SignUpField) = "sign_up_${field.name}_error"

  fun visibility(field: SignUpField) = "sign_up_${field.name}_visibility"
}

@Composable
private fun SignUpSpinner() {
  val transition = rememberInfiniteTransition(label = "Sign-up loading")
  val rotation by
      transition.animateFloat(
          initialValue = 0f,
          targetValue = 360f,
          animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing)),
          label = "Spinner rotation",
      )
  Image(
      painterResource(R.drawable.signup_spinner),
      contentDescription = null,
      colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimary),
      modifier =
          Modifier.size(18.dp).rotate(rotation).progressSemantics().semantics {
            testTag = SignUpTags.LoadingSpinner
          },
  )
}

private enum class AuthDestination {
  Loading,
  Error,
  ProfileSetup,
  Welcome,
  SignUp,
  VerifyEmail,
  LogIn,
  PasswordRecovery,
  /** An association an admin hasn't verified yet, in its own tabs (#127). */
  PendingAssociation,
  SignedIn,
  AssociationSetup,
  Association,
}

/** Saves the signed-out back stack as the destinations' names. */
private val BackStackSaver =
    listSaver<List<AuthDestination>, String>(
        save = { stack -> stack.map { it.name } },
        restore = { names -> names.map(AuthDestination::valueOf) },
    )

/** Keeps profile completion and both Back paths bound to the same session controllers. */
private class ProfileSetupCallbacks(
    private val welcome: WelcomeViewModel,
    private val login: LoginViewModel,
    private val signup: SignUpViewModel,
    private val start: AppStartViewModel,
) {
  fun leave() {
    welcome.reset()
    login.reset()
    signup.reset()
    start.logOut()
  }

  fun saved() = start.onProfileCreated()
}

/** Keeps setup actions bound to its startup owner without recomposition captures. */
private class AssociationSetupCallbacks(start: AppStartViewModel) {
  val back = start::logOut
  val saved = start::refresh
}

/**
 * The app's entry point (#74): follows [AppStartViewModel] to the app-start loading or error state,
 * Verify Email, the profile step or the app shell, and moves between the signed-out screens
 * (Welcome, Sign up and Log in). Verify Email is #31's screen, with its own ViewModel.
 *
 * The signed-out screens keep a small back stack, so Back returns to the screen the user came from.
 * Opening a screen that is already in the stack goes back to it instead of adding it again (Sign up
 * and Log in link to each other). Leaving the signed-out screens clears the stack, so Back from
 * Verify Email or the app never returns to a form that would redirect again.
 *
 * Back on the profile step signs out through [AppStartViewModel.logOut]. Profile logout (#109) and
 * the app-start error's Log out (#208) clear the cache and sign out before invoking the signed-out
 * callback. All these paths reset the retained auth screen state and return to Welcome with an
 * empty stack. Verify Email's Back and Change address first delete the unverified account (#225)
 * and move on only once [VerifyEmailUiState.exit] is set: Back to Welcome, Change address to Sign
 * up with the address prefilled.
 *
 * @param signedInContent the app once the user is signed in. Tests replace it, because the real
 *   [AppShell] needs Hilt.
 * @param pendingAssociationContent the app of an association an admin hasn't verified yet (#127),
 *   given what to do once it has logged out. Tests replace it too.
 * @param logoutViewModel the logout of the app-start error's Log out link (#208); the activity's by
 *   default, shared with the pending association app. Tests that reach the error pass one.
 */
@Composable
fun AuthFlow(
    viewModel: SignUpViewModel,
    onExit: () -> Unit,
    loginViewModel: LoginViewModel = hiltViewModel(),
    startViewModel: AppStartViewModel = hiltViewModel(),
    verificationViewModel: VerifyEmailViewModel = hiltViewModel(),
    profileSetupViewModel: ProfileSetupViewModel = hiltViewModel(),
    welcomeViewModel: WelcomeViewModel = hiltViewModel(),
    profileContent: @Composable (() -> Unit, () -> Unit) -> Unit = { onBack, onSaved ->
      ProfileSetupScreen(onBack, onSaved, viewModel = profileSetupViewModel)
    },
    recoveryViewModel: PasswordRecoveryViewModel? = null,
    logoutViewModel: ProfileViewModel? = null,
    pendingAssociationContent: @Composable (() -> Unit) -> Unit = { done ->
      PendingAssociationApp(onLoggedOut = done)
    },
    associationSetupContent: @Composable (() -> Unit, () -> Unit) -> Unit = { back, saved ->
      AssociationSetupRoute(back, saved)
    },
    associationContent: @Composable (Boolean, () -> Unit) -> Unit = { verified, done ->
      if (verified) AppShell(accountType = AccountType.ASSOCIATION, onLoggedOut = done)
      else PendingAssociationApp(onLoggedOut = done)
    },
    /**
     * The event ID of a reminder notification that opened or resumed [com.polysocial.MainActivity]
     * (second PR of #123's review), for [signedInContent]'s default [AppShell] to navigate to once
     * signed in. Null for an ordinary launch, or once [onPendingReminderEventIdConsumed] is called.
     */
    pendingReminderEventId: String? = null,
    onPendingReminderEventIdConsumed: () -> Unit = {},
    signedInContent: @Composable (() -> Unit) -> Unit = { done ->
      AppShell(
          onLoggedOut = done,
          signedInUid = startViewModel::signedInUid,
          // After the reset, so the notice survives it (Figma "Delete account · done", #207).
          onAccountDeleted = {
            done()
            welcomeViewModel.onAccountDeleted()
          },
          pendingEventId = pendingReminderEventId,
          onPendingEventIdConsumed = onPendingReminderEventIdConsumed,
          chatsUnread = { chatsUnreadDot() },
      )
    },
) {
  val associationCallbacks = remember(startViewModel) { AssociationSetupCallbacks(startViewModel) }
  val profileCallbacks =
      ProfileSetupCallbacks(welcomeViewModel, loginViewModel, viewModel, startViewModel)
  val welcomeState by welcomeViewModel.uiState.collectAsStateWithLifecycle()
  val accountDeleted by welcomeViewModel.accountDeleted.collectAsStateWithLifecycle()
  val context = LocalContext.current
  LaunchedEffect(welcomeState.result) {
    if (welcomeState.result is GoogleSignInResult.Success) startViewModel.refresh()
  }
  // A session that needs no profile read is resolved at once, so it opens on its screen instead
  // of showing "Loading your profile…" for the first frame.
  var destination by rememberSaveable {
    mutableStateOf(
        when (startViewModel.destination.value) {
          StartDestination.Login -> AuthDestination.Welcome
          StartDestination.VerifyEmail -> AuthDestination.VerifyEmail
          else -> AuthDestination.Loading
        }
    )
  }
  var backStack by
      rememberSaveable(stateSaver = BackStackSaver) { mutableStateOf(emptyList<AuthDestination>()) }
  var startupApplied by rememberSaveable { mutableStateOf(false) }
  // Whether the start destination last applied was Login (null before the first), to tell a
  // sign-out (a move to Login) from a recreation, which applies the current one again.
  var lastStartWasLogin by rememberSaveable { mutableStateOf<Boolean?>(null) }
  // Retained navigation callbacks must reset the current models after a model is replaced.
  val latestWelcomeViewModel by rememberUpdatedState(welcomeViewModel)
  val latestSignUpViewModel by rememberUpdatedState(viewModel)
  val latestLoginViewModel by rememberUpdatedState(loginViewModel)
  val latestVerificationViewModel by rememberUpdatedState(verificationViewModel)
  val latestProfileSetupViewModel by rememberUpdatedState(profileSetupViewModel)
  fun resetSessionState() {
    latestWelcomeViewModel.reset()
    latestSignUpViewModel.reset()
    latestLoginViewModel.reset()
    latestVerificationViewModel.reset()
    latestProfileSetupViewModel.reset()
    backStack = emptyList()
  }
  val startDestination by startViewModel.destination.collectAsStateWithLifecycle()
  LaunchedEffect(startDestination) {
    val wasLogin = lastStartWasLogin
    lastStartWasLogin = startDestination == StartDestination.Login
    if (startDestination == StartDestination.Login && wasLogin == false) {
      // Signed out: nothing of the previous account may stay in the forms or the profile step.
      resetSessionState()
      destination = AuthDestination.Welcome
      return@LaunchedEffect
    }
    // Preserve the active auth screen on recreation, including Back from verification.
    // Fresh launches still resolve the session.
    if (
        !startupApplied ||
            (startDestination != StartDestination.Login &&
                startDestination != StartDestination.VerifyEmail) ||
            destination == AuthDestination.Loading ||
            destination == AuthDestination.SignedIn ||
            destination == AuthDestination.Association ||
            destination == AuthDestination.PendingAssociation
    ) {
      val target =
          when (startDestination) {
            StartDestination.Loading -> AuthDestination.Loading
            StartDestination.Login -> AuthDestination.Welcome
            StartDestination.VerifyEmail -> AuthDestination.VerifyEmail
            StartDestination.ProfileSetup -> AuthDestination.ProfileSetup
            StartDestination.AssociationSetup -> AuthDestination.AssociationSetup
            StartDestination.AssociationMain -> AuthDestination.Association
            StartDestination.Main -> AuthDestination.SignedIn
            StartDestination.PendingAssociation -> AuthDestination.PendingAssociation
            StartDestination.Error -> AuthDestination.Error
          }
      if (target == AuthDestination.ProfileSetup) profileSetupViewModel.open()
      destination = target
      backStack = emptyList()
      if (startDestination in setOf(StartDestination.Main, StartDestination.ProfileSetup)) {
        welcomeViewModel.reset()
        loginViewModel.reset()
        viewModel.reset()
      }
      if (startDestination != StartDestination.Loading) startupApplied = true
    }
  }
  val verificationState by verificationViewModel.uiState.collectAsStateWithLifecycle()
  LaunchedEffect(verificationViewModel) {
    if (latestVerificationViewModel.takeStartupVerification())
        destination = AuthDestination.VerifyEmail
  }
  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner, verificationViewModel) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME)
          latestVerificationViewModel.checkVerified(manual = false)
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  LaunchedEffect(destination, verificationViewModel) {
    if (destination == AuthDestination.VerifyEmail) latestVerificationViewModel.enter()
  }
  LaunchedEffect(verificationState.verified) {
    if (verificationState.verified) startViewModel.refresh()
  }
  var recoveryInitialized by rememberSaveable { mutableStateOf(false) }
  val backFromVerification = { latestVerificationViewModel.leave(VerificationLeave.Back) }
  // Verify Email deletes its account before signing out (#225), so the way out waits for it.
  LaunchedEffect(verificationState.exit) {
    when (val exit = verificationState.exit) {
      null -> Unit
      VerificationExit.Welcome -> {
        resetSessionState()
        startViewModel.refresh()
        destination = AuthDestination.Welcome
      }
      is VerificationExit.SignUp -> {
        val currentSignup = latestSignUpViewModel.uiState.value
        // A retained startup hint can belong to an earlier signup on this device.
        val accountType =
            if (currentSignup.status is SignUpStatus.SignedUp) currentSignup.form.accountType
            else startViewModel.accountType.value
        resetSessionState()
        latestSignUpViewModel.reset(accountType, exit.email)
        destination = AuthDestination.SignUp
      }
    }
  }
  fun open(target: AuthDestination) {
    // A double tap reports the same screen twice; it must not be stacked on itself.
    if (target == destination) return
    backStack =
        if (target in backStack) backStack.takeWhile { it != target } else backStack + destination
    destination = target
  }
  fun back() {
    destination = backStack.lastOrNull() ?: AuthDestination.Welcome
    backStack = backStack.dropLast(1)
  }
  fun verifyEmail() {
    backStack = emptyList()
    destination = AuthDestination.VerifyEmail
    // Also routes the start there, so a sign-out from Verify Email is a move to Login like any
    // other.
    startViewModel.onVerificationNeeded()
  }
  val afterLogout = {
    resetSessionState()
    destination = AuthDestination.Welcome
    startViewModel.refresh()
  }
  BackHandler(destination == AuthDestination.Welcome) { onExit() }
  BackHandler(
      destination != AuthDestination.Welcome &&
          destination != AuthDestination.SignedIn &&
          destination != AuthDestination.PendingAssociation &&
          destination != AuthDestination.Association
  ) {
    when (destination) {
      AuthDestination.SignUp,
      AuthDestination.LogIn -> back()
      AuthDestination.ProfileSetup -> profileCallbacks.leave()
      AuthDestination.AssociationSetup -> startViewModel.logOut()
      AuthDestination.VerifyEmail -> backFromVerification()
      AuthDestination.PasswordRecovery -> back()
      else -> onExit()
    }
  }
  when (destination) {
    AuthDestination.Loading ->
        LoadingState(stringResource(R.string.app_start_loading), Modifier.background(Bg))
    AuthDestination.Error -> {
      val logout = logoutViewModel ?: hiltViewModel<ProfileViewModel>()
      ErrorState(
          title = stringResource(R.string.app_start_error_title),
          message = stringResource(R.string.app_start_error_message),
          onRetry = startViewModel::refresh,
          modifier = Modifier.background(Bg),
          secondaryAction =
              ErrorAction(stringResource(R.string.app_start_log_out), logout::requestLogout),
      )
      // Like the signed-in apps: the cache is cleared, then the account signed out (#109).
      ActivityLogout(logout, afterLogout)
    }
    AuthDestination.ProfileSetup ->
        profileContent(
            {
              profileCallbacks.leave()
              destination = AuthDestination.Welcome
            },
            profileCallbacks::saved,
        )
    AuthDestination.Welcome -> {
      BackHandler(welcomeState.busy) {}
      val error = welcomeState.error
      if (error != null) {
        BackHandler { welcomeViewModel.reset() }
        GoogleAuthErrorScreen(
            error,
            onBack = welcomeViewModel::reset,
            onRetry = { welcomeViewModel.onGoogle(context) },
        )
      } else
          WelcomeScreen(
              onGoogle = { welcomeViewModel.onGoogle(context) },
              busy = welcomeState.busy,
              onSignUp = {
                if (viewModel.uiState.value.form.accountType != AccountType.STUDENT)
                    viewModel.reset()
                open(AuthDestination.SignUp)
              },
              onAssociationSignUp = {
                if (viewModel.uiState.value.form.accountType != AccountType.ASSOCIATION)
                    viewModel.reset(AccountType.ASSOCIATION)
                open(AuthDestination.SignUp)
              },
              onLogIn = { open(AuthDestination.LogIn) },
              message = if (accountDeleted) stringResource(R.string.delete_account_done) else null,
              onMessageShown = welcomeViewModel::onAccountDeletedShown,
          )
    }
    AuthDestination.SignUp ->
        SignUpRoute(
            viewModel,
            onSignedUp = { verifyEmail() },
            onLogIn = { open(AuthDestination.LogIn) },
            onBack = ::back,
        )
    AuthDestination.VerifyEmail ->
        VerifyEmailScreen(
            verificationState,
            onBack = backFromVerification,
            onChangeAddress = {
              latestVerificationViewModel.leave(VerificationLeave.ChangeAddress)
            },
            onRetry = { latestVerificationViewModel.retryLeave() },
            onLogOutAnyway = { latestVerificationViewModel.logOutAnyway() },
            onContinue = { latestVerificationViewModel.checkVerified() },
            onResend = { latestVerificationViewModel.resend() },
            onSnackbarShown = { latestVerificationViewModel.snackbarShown() },
        )
    AuthDestination.LogIn ->
        LoginScreen(
            onBack = ::back,
            onLoggedIn = startViewModel::refresh,
            onNeedsVerification = ::verifyEmail,
            onCreateAccount = { open(AuthDestination.SignUp) },
            viewModel = loginViewModel,
            onForgotPassword = {
              recoveryInitialized = false
              open(AuthDestination.PasswordRecovery)
            },
        )
    AuthDestination.PasswordRecovery -> {
      // Resolve only on entry, so other auth routes and their non-Hilt tests need no recovery
      // model.
      val recovery = recoveryViewModel ?: hiltViewModel<PasswordRecoveryViewModel>()
      LaunchedEffect(recovery) {
        if (!recoveryInitialized) {
          recovery.open(loginViewModel.uiState.value.email)
          recoveryInitialized = true
        }
      }
      PasswordRecoveryRoute(recovery, onBack = ::back)
    }
    AuthDestination.AssociationSetup ->
        associationSetupContent(associationCallbacks.back, associationCallbacks.saved)
    AuthDestination.Association -> associationContent(true, afterLogout)
    AuthDestination.SignedIn -> signedInContent(afterLogout)
    AuthDestination.PendingAssociation -> pendingAssociationContent(afterLogout)
  }
}

@Composable
fun SignUpRoute(
    viewModel: SignUpViewModel,
    onSignedUp: (AuthUser) -> Unit,
    onLogIn: () -> Unit,
    onBack: () -> Unit,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  // Keep the success effect in composition while the request and handoff finish.
  BackHandler(state.status is SignUpStatus.Loading || state.status is SignUpStatus.SignedUp) {}
  val signedUp = state.status as? SignUpStatus.SignedUp
  val latestOnSignedUp by rememberUpdatedState(onSignedUp)
  LaunchedEffect(signedUp) { signedUp?.let { latestOnSignedUp(it.user) } }
  SignUpScreen(state, viewModel::update, viewModel::markTouched, viewModel::signUp, onLogIn, onBack)
}

@Composable
fun SignUpScreen(
    state: SignUpUiState,
    onChange: (SignUpField, String) -> Unit,
    onBlur: (SignUpField) -> Unit,
    onSubmit: () -> Unit,
    onLogIn: () -> Unit,
    onBack: () -> Unit,
) {
  val association = state.form.accountType == AccountType.ASSOCIATION
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val notAvailable = stringResource(R.string.not_available_yet)
  BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
    val viewportHeight = maxHeight
    val editingEnabled =
        state.status !is SignUpStatus.Loading && state.status !is SignUpStatus.SignedUp
    val backendError = (state.status as? SignUpStatus.Error)?.reason
    Column(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .then(if (association) Modifier.heightIn(min = viewportHeight) else Modifier)
            .padding(horizontal = 20.dp)
            .semantics { testTag = SignUpTags.Screen }
    ) {
      Box(
          Modifier.padding(top = 10.dp)
              .size(48.dp)
              .clip(MaterialTheme.shapes.large)
              .clickable(enabled = editingEnabled, role = Role.Button, onClick = onBack)
              .semantics {
                testTag = SignUpTags.Back
                contentDescription = ""
              },
          contentAlignment = Alignment.CenterStart,
      ) {
        Image(
            painterResource(R.drawable.signup_back),
            stringResource(R.string.signup_back),
            Modifier.size(22.dp),
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface),
        )
      }
      Spacer(Modifier.height(10.dp))
      Label(
          stringResource(
              if (association) R.string.association_account_title else R.string.signup_title
          ),
          style = MaterialTheme.typography.headlineMedium,
      )
      Spacer(Modifier.height(8.dp))
      Label(
          stringResource(
              if (association) R.string.association_account_description
              else R.string.signup_description
          ),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.widthIn(max = 300.dp),
      )
      Spacer(Modifier.height(18.dp))
      SignUpFields(state, editingEnabled, onChange, onBlur, onLogIn, onSubmit)
      if (
          backendError != null &&
              backendError !in listOf(SignUpResult.AlreadyInUse, SignUpResult.InvalidDomain)
      ) {
        ErrorLabel(stringResource(backendError.message()), SignUpTags.BackendError)
        Spacer(Modifier.height(12.dp))
      }
      Spacer(Modifier.height(10.dp))
      if (!association) {
        StudentGoogleOption(editingEnabled) {
          scope.launch { snackbarHostState.showSnackbar(notAvailable) }
        }
      } else Spacer(Modifier.weight(1f))
      val submitLabel =
          stringResource(
              if (state.status is SignUpStatus.Loading) R.string.signup_creating
              else R.string.signup_create
          )
      Box(
          Modifier.fillMaxWidth()
              .heightIn(min = 52.dp)
              .clip(MaterialTheme.shapes.large)
              .background(
                  if (state.canSubmit || state.status is SignUpStatus.Loading)
                      MaterialTheme.colorScheme.primary
                  else Disabled
              )
              .clickable(enabled = state.canSubmit, role = Role.Button, onClick = onSubmit)
              .semantics { testTag = SignUpTags.Submit }
              .padding(12.dp),
          contentAlignment = Alignment.Center,
      ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (state.status is SignUpStatus.Loading) SignUpSpinner()
          Label(
              submitLabel,
              color =
                  if (state.canSubmit || state.status is SignUpStatus.Loading)
                      MaterialTheme.colorScheme.onPrimary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              style = MaterialTheme.typography.titleSmall,
          )
        }
      }
      Spacer(Modifier.height(16.dp))
      Row(
          Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.Center,
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Label(
            stringResource(R.string.signup_already_have_account),
            style = MaterialTheme.typography.bodyMedium,
            color = if (association) Accent else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Link(
            stringResource(R.string.signup_log_in),
            SignUpTags.LogIn,
            onLogIn,
            enabled = editingEnabled,
            color = if (association) Accent else MaterialTheme.colorScheme.onErrorContainer,
        )
      }
      Spacer(Modifier.height(20.dp))
    }
    SnackbarHost(
        snackbarHostState,
        Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
      Snackbar(
          it,
          shape = RoundedCornerShape(14.dp),
          containerColor = MaterialTheme.colorScheme.onSurface,
          contentColor = MaterialTheme.colorScheme.background,
      )
    }
  }
}

@Composable
private fun SignUpFields(
    state: SignUpUiState,
    editingEnabled: Boolean,
    onChange: (SignUpField, String) -> Unit,
    onBlur: (SignUpField) -> Unit,
    onLogIn: () -> Unit,
    onSubmit: () -> Unit,
) {
  val association = state.form.accountType == AccountType.ASSOCIATION
  val backendError = (state.status as? SignUpStatus.Error)?.reason
  Column(Modifier.alpha(if (state.status is SignUpStatus.Loading) 0.5f else 1f)) {
    val fields = SignUpField.entries.filter { !association || it != SignUpField.FullName }
    fields.forEach { field ->
      val fieldError = state.visibleError(field)
      val isEmailFailure =
          field == SignUpField.Email &&
              backendError in listOf(SignUpResult.AlreadyInUse, SignUpResult.InvalidDomain)
      FormField(
          field,
          state.form,
          fieldError != null || isEmailFailure,
          editingEnabled,
          { onChange(field, it) },
          { onBlur(field) },
          field == fields.last(),
          onSubmit,
      )
      if (fieldError != null) {
        ErrorLabel(fieldError.text(), SignUpTags.error(field))
      }
      if (field == SignUpField.Email) {
        when {
          isEmailFailure -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
              ErrorLabel(
                  stringResource(backendError!!.message()),
                  SignUpTags.BackendError,
                  Modifier.weight(1f),
              )
              if (backendError == SignUpResult.AlreadyInUse) {
                Link(
                    stringResource(R.string.signup_log_in_instead),
                    SignUpTags.LogInInstead,
                    onLogIn,
                )
              }
            }
          }
          !association &&
              state.form.email.isNotEmpty() &&
              state.form.error(SignUpField.Email) == null ->
              Rule(
                  stringResource(R.string.signup_epfl_address),
                  true,
                  "sign_up_epfl_address",
              )
        }
      }
      if (field == SignUpField.Password) SignUpPasswordHint(state.form)
      Spacer(Modifier.height(14.dp))
    }
  }
}

@Composable
private fun SignUpPasswordHint(form: SignUpForm) {
  Spacer(Modifier.height(8.dp))
  if (form.accountType == AccountType.ASSOCIATION) {
    Label(
        stringResource(R.string.association_signup_password_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  } else {
    Rule(
        stringResource(R.string.signup_minimum_length),
        form.hasMinimumLength,
        SignUpTags.LengthRule,
    )
    Rule(stringResource(R.string.signup_contains_number), form.hasNumber, SignUpTags.NumberRule)
  }
}

@Composable
private fun StudentGoogleOption(enabled: Boolean, onClick: () -> Unit) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.outline))
    Label(
        stringResource(R.string.signup_or),
        Modifier.padding(horizontal = 12.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Box(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.outline))
  }
  Spacer(Modifier.height(16.dp))
  GoogleSignInButton(tag = SignUpTags.Google, enabled = enabled, onClick = onClick)
  Spacer(Modifier.height(16.dp))
}

@Composable
private fun FormField(
    field: SignUpField,
    form: SignUpForm,
    isError: Boolean,
    enabled: Boolean,
    onChange: (String) -> Unit,
    onBlur: () -> Unit,
    isLast: Boolean,
    onSubmit: () -> Unit,
) {
  val label =
      stringResource(
          when (field) {
            SignUpField.FullName -> R.string.signup_full_name
            SignUpField.Email ->
                if (form.accountType == AccountType.ASSOCIATION) R.string.association_email
                else R.string.signup_email
            SignUpField.Password -> R.string.signup_password
            SignUpField.ConfirmPassword -> R.string.signup_confirm_password
          }
      )
  val value =
      when (field) {
        SignUpField.FullName -> form.fullName
        SignUpField.Email -> form.email
        SignUpField.Password -> form.password
        SignUpField.ConfirmPassword -> form.confirmPassword
      }
  val passwordField = field == SignUpField.Password || field == SignUpField.ConfirmPassword
  var visible by remember { mutableStateOf(false) }
  var focused by remember { mutableStateOf(false) }
  Label(
      label,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
  Spacer(Modifier.height(6.dp))
  BasicTextField(
      value,
      onChange,
      enabled = enabled,
      singleLine = true,
      textStyle =
          MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
      keyboardOptions =
          KeyboardOptions(
              keyboardType =
                  when {
                    passwordField -> KeyboardType.Password
                    field == SignUpField.Email -> KeyboardType.Email
                    else -> KeyboardType.Text
                  },
              // Next moves to the following field by itself; the last one submits the form.
              imeAction = if (isLast) ImeAction.Done else ImeAction.Next,
          ),
      keyboardActions = KeyboardActions(onDone = { onSubmit() }),
      visualTransformation =
          if (passwordField && !visible) PasswordVisualTransformation()
          else VisualTransformation.None,
      modifier =
          Modifier.fillMaxWidth()
              .heightIn(min = 50.dp)
              .onFocusChanged {
                if (focused && !it.isFocused) onBlur()
                focused = it.isFocused
              }
              .semantics {
                testTag = SignUpTags.input(field)
                contentDescription = label
              },
      decorationBox = { input ->
        Row(
            Modifier.border(
                    if (focused || isError) 2.dp else 1.dp,
                    if (isError) MaterialTheme.colorScheme.error
                    else if (focused) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                    MaterialTheme.shapes.extraSmall,
                )
                .padding(start = 14.dp, end = if (passwordField) 2.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
            if (value.isEmpty() && field == SignUpField.FullName) {
              Label(
                  stringResource(R.string.signup_full_name_placeholder),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            input()
          }
          if (passwordField) {
            val action =
                stringResource(
                    if (visible) R.string.signup_hide_password else R.string.signup_show_password
                )
            Box(
                Modifier.size(48.dp)
                    .clip(MaterialTheme.shapes.large)
                    .clickable(enabled = enabled, role = Role.Button) { visible = !visible }
                    .semantics {
                      testTag = SignUpTags.visibility(field)
                      contentDescription = action
                    },
                contentAlignment = Alignment.Center,
            ) {
              Image(
                  painterResource(
                      if (visible) R.drawable.signup_eye_closed else R.drawable.signup_eye
                  ),
                  null,
                  Modifier.size(20.dp),
                  colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant),
              )
            }
          }
        }
      },
  )
}

@Composable
private fun Rule(text: String, satisfied: Boolean, tag: String) {
  val ruleState =
      stringResource(if (satisfied) R.string.signup_rule_met else R.string.signup_rule_unmet)
  Row(
      Modifier.semantics {
        testTag = tag
        stateDescription = ruleState
      },
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.size(14.dp)) {
      if (satisfied)
          Image(
              painterResource(R.drawable.signup_check),
              null,
              Modifier.size(14.dp),
              colorFilter = ColorFilter.tint(Success),
          )
    }
    Spacer(Modifier.width(6.dp))
    Label(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (satisfied) Success else MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun ErrorLabel(text: String, tag: String, modifier: Modifier = Modifier) {
  Row(
      modifier.padding(top = 6.dp).semantics(mergeDescendants = true) {
        testTag = tag
        liveRegion = LiveRegionMode.Polite
        error(text)
      },
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Image(
        painterResource(R.drawable.signup_error),
        null,
        Modifier.size(14.dp),
        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onErrorContainer),
    )
    Spacer(Modifier.width(6.dp))
    Label(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onErrorContainer,
    )
  }
}

@Composable
private fun Link(
    text: String,
    tag: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.onErrorContainer,
) {
  Label(
      text,
      Modifier.heightIn(min = 48.dp)
          .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
          .semantics { testTag = tag }
          .padding(horizontal = 6.dp, vertical = 14.dp),
      style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
      color = color,
      decoration = TextDecoration.Underline,
  )
}

@Composable
private fun Label(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = MaterialTheme.colorScheme.onSurface,
    decoration: TextDecoration? = null,
) {
  BasicText(text, modifier, style = style.copy(color = color, textDecoration = decoration))
}

/** The message under a field: only the too-long one takes an argument, the limit. */
@Composable
private fun FieldError.text(): String =
    when (this) {
      FieldError.Required -> stringResource(R.string.signup_required)
      FieldError.InvalidEmail -> stringResource(R.string.association_invalid_email)
      FieldError.InvalidDomain -> stringResource(R.string.signup_invalid_domain)
      FieldError.PasswordRules -> stringResource(R.string.signup_password_rules)
      FieldError.PasswordMismatch -> stringResource(R.string.signup_password_mismatch)
      FieldError.TooLong ->
          pluralStringResource(
              R.plurals.full_name_too_long,
              MAX_DISPLAY_NAME_LENGTH,
              MAX_DISPLAY_NAME_LENGTH,
          )
    }

private fun SignUpResult.Failure.message(): Int =
    when (this) {
      SignUpResult.InvalidEmail -> R.string.association_invalid_email
      SignUpResult.InvalidDomain -> R.string.signup_invalid_domain
      SignUpResult.AlreadyInUse -> R.string.signup_duplicate_email
      SignUpResult.NetworkError -> R.string.signup_network_error
      SignUpResult.InvalidPassword -> R.string.signup_password_rules
      SignUpResult.TooManyRequests -> R.string.signup_too_many_requests
      SignUpResult.DisplayNameError -> R.string.signup_display_name_error
      SignUpResult.UnexpectedError -> R.string.signup_unknown_error
    }
