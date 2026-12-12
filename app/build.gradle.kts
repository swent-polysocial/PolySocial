// Contributors: OpenAI Codex (GPT-6.2 Sol, high; included shared Kotlin tests in ktfmt, #479).
// Contributors: OpenAI Codex (Mapbox dependencies and local public-token resource, #50).
// Contributors: OpenAI Codex (Credential Manager integration for #106).
// Contributors: Claude (Hilt, KSP and Hilt testing setup, JaCoCo on Hilt-rewritten classes, #70;
// Navigation Compose dependency, #41; MockK and kotlinx-coroutines-play-services, #32; emulator
// tests only with -Pemulator and no protobuf-lite in instrumented tests, #117; -Pemulator=all for
// CI, #159; unit tests in parallel forks and coverage of sharded device tests, #192; fakes shared
// with instrumented tests and Hilt in instrumented tests, #136);
// OpenAI Codex (sign-up test dependencies, review cleanup and Android UI-test MockK binding);
// Claude Opus 5.5 (WorkManager for event reminders, #123).
// Contributors: Claude (Opus 5.5, Anthropic) made unit tests rerun when the Cloud Function source
// changes, #206; Mohamed Khellaf (reviewed and revised).
// Contributors: Claude (Opus 5.5, Anthropic) (the Firebase Storage dependency for the album,
// #424); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude Opus 5.5 (ZXing core for drawing the friend QR code, #339); Konstantinos
// Perdikeas (directed, reviewed and owns it).
import com.ncorti.ktfmt.gradle.tasks.KtfmtCheckTask
import com.ncorti.ktfmt.gradle.tasks.KtfmtFormatTask
import java.util.Properties

plugins {
  alias(libs.plugins.androidApplication)
  alias(libs.plugins.kotlinCompose)
  alias(libs.plugins.ktfmt)
  alias(libs.plugins.sonar)
  alias(libs.plugins.googleServices)
  alias(libs.plugins.ksp)
  alias(libs.plugins.hilt)
  id("jacoco")
}

// Both test variants compile these fakes. Format them once through the unit-test tasks.
val sharedTestDir = "src/sharedTest/java"
val sharedTestSources = layout.projectDirectory.dir(sharedTestDir)

tasks.named<KtfmtCheckTask>("ktfmtCheckTest") { source(sharedTestSources) }

tasks.named<KtfmtFormatTask>("ktfmtFormatTest") { source(sharedTestSources) }

val mapboxProperties =
    Properties().apply {
      val file = rootProject.file("local.properties")
      if (file.exists()) file.inputStream().use { load(it) }
    }
val mapboxToken = mapboxProperties.getProperty("MAPBOX_ACCESS_TOKEN", "").trim()

require(mapboxToken.isEmpty() || mapboxToken.matches(Regex("pk\\.[A-Za-z0-9._-]+"))) {
  "MAPBOX_ACCESS_TOKEN must be a public pk. token; secret tokens must never enter the app"
}

android {
  namespace = "com.polysocial"
  compileSdk = 37

  defaultConfig {
    applicationId = "com.polysocial"
    minSdk = 28
    targetSdk = 37
    versionCode = 1
    versionName = "1.0"
    resValue("string", "mapbox_access_token", mapboxToken)

    testInstrumentationRunner = "com.polysocial.HiltTestRunner"
    // Tests marked @EmulatorTest need the Firebase emulators (see docs/Operations.md). Without
    // -Pemulator (or with -Pemulator=false) they are skipped; -Pemulator (or -Pemulator=true) runs
    // only them; -Pemulator=all runs every instrumented test, as CI does inside
    // `firebase emulators:exec`.
    val emulatorTest = "com.polysocial.emulator.EmulatorTest"
    when (providers.gradleProperty("emulator").orNull) {
      null,
      "false" -> testInstrumentationRunnerArguments["notAnnotation"] = emulatorTest
      "all" -> {}
      else -> testInstrumentationRunnerArguments["annotation"] = emulatorTest
    }
    vectorDrawables { useSupportLibrary = true }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(
          getDefaultProguardFile("proguard-android-optimize.txt"),
          "proguard-rules.pro",
      )
    }

    debug {
      enableUnitTestCoverage = true
      enableAndroidTestCoverage = true
    }
  }

  testCoverage { jacocoVersion = "0.8.15" }

  buildFeatures {
    compose = true
    resValues = true
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      isReturnDefaultValues = true
      // Runs test classes in parallel JVMs (2 on CI's 4 cores), which share no state. At most 4,
      // since each Robolectric JVM needs about 1 GB and laptops also run an IDE and an emulator.
      all {
        it.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
        // AccountDeletionRegionTest reads the Cloud Function's source: rerun it when that changes,
        // instead of reusing a cached result.
        it.inputs
            .files(rootProject.fileTree("firebase/functions") { include("*.js") })
            .withPropertyName("cloudFunctionSources")
            .withPathSensitivity(PathSensitivity.RELATIVE)
      }
    }
  }

  // Robolectric needs to be run only in debug. But its tests are placed in the shared source set
  // (test)
  // The next lines transfers the src/test/* from shared to the testDebug one
  //
  // This prevent errors from occurring during unit tests
  sourceSets.getByName("testDebug") {
    val test = sourceSets.getByName("test")

    java.directories.addAll(test.java.directories)
    res.directories.addAll(test.res.directories)
    resources.directories.addAll(test.resources.directories)
    kotlin.directories.add(sharedTestDir)
  }

  // The fakes in src/sharedTest serve both the unit tests and the instrumented tests (#136).
  sourceSets.getByName("androidTest") { kotlin.directories.add(sharedTestDir) }

  sourceSets.getByName("test") {
    java.directories.clear()
    res.directories.clear()
    resources.directories.clear()
  }
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

sonar {
  properties {
    property("sonar.projectKey", "swent-polysocial_PolySocial")
    property("sonar.projectName", "PolySocial")
    property("sonar.organization", "swent-polysocial")
    property("sonar.host.url", "https://sonarcloud.io")
    // Comma-separated paths to the various directories containing the *.xml JUnit report files.
    // Each path may be absolute or relative to the project base directory.
    property(
        "sonar.junit.reportPaths",
        "${project.layout.buildDirectory.get()}/test-results/testDebugUnitTest/",
    )
    // Paths to xml files with Android Lint issues. If the main flavor is changed, this file will
    // have to be changed too.
    property(
        "sonar.androidLint.reportPaths",
        "${project.layout.buildDirectory.get()}/reports/lint-results-debug.xml",
    )
    // Paths to JaCoCo XML coverage report files.
    property(
        "sonar.coverage.jacoco.xmlReportPaths",
        "${project.layout.buildDirectory.get()}/reports/jacoco/jacocoTestReport/jacocoTestReport.xml",
    )
  }
}

// When a library is used both by robolectric and connected tests, use this function
fun DependencyHandlerScope.globalTestImplementation(dep: Any) {
  androidTestImplementation(dep)
  testImplementation(dep)
}

dependencies {
  implementation(libs.compose.foundation)
  testImplementation(libs.coroutines.test)
  androidTestImplementation(libs.mockk.android)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.appcompat)
  implementation(libs.material)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(platform(libs.compose.bom))
  testImplementation(libs.junit)
  globalTestImplementation(libs.androidx.junit)
  globalTestImplementation(libs.androidx.espresso.core)

  // ------------- Jetpack Compose ------------------
  val composeBom = platform(libs.compose.bom)
  implementation(composeBom)
  globalTestImplementation(composeBom)

  implementation(libs.compose.ui)
  implementation(libs.compose.ui.graphics)
  // Material Design 3
  implementation(libs.compose.material3)
  // Integration with activities
  implementation(libs.compose.activity)
  // Integration with ViewModels
  implementation(libs.compose.viewmodel)
  // Navigation between screens and tabs
  implementation(libs.compose.navigation)
  // Draws the student's friend QR code (#339); pure Java, no Android or network code
  implementation(libs.zxing.core)
  // Scans a friend's QR code (#359): CameraX shows the camera and hands frames to ML Kit's bundled
  // barcode model, which reads them on the device (no image leaves it, works offline)
  implementation(libs.camera.camera2)
  implementation(libs.camera.lifecycle)
  implementation(libs.camera.view)
  implementation(libs.mlkit.barcode.scanning)
  // Android Studio Preview support
  implementation(libs.compose.preview)
  debugImplementation(libs.compose.tooling)
  // UI Tests
  globalTestImplementation(libs.compose.test.junit)
  debugImplementation(libs.compose.test.manifest)

  // ------------- Mapbox ------------------
  implementation(libs.mapbox.android)
  implementation(libs.mapbox.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)

  // ------------- Firebase ------------------
  implementation(platform(libs.firebase.bom))
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.firebase.auth)
  implementation(libs.firebase.firestore)
  // The event album's photos (#424), read only through the Storage rules
  implementation(libs.firebase.storage)
  // Task.await() for Firebase calls in coroutines
  implementation(libs.kotlinx.coroutines.play.services)

  // ------------- Hilt (dependency injection) ------------------
  implementation(libs.hilt.android)
  ksp(libs.hilt.compiler)
  implementation(libs.hilt.lifecycle.viewmodel.compose)
  testImplementation(libs.hilt.android.testing)
  kspTest(libs.hilt.compiler)
  androidTestImplementation(libs.hilt.android.testing)
  kspAndroidTest(libs.hilt.compiler)

  // --------- Kaspresso test framework ----------
  globalTestImplementation(libs.kaspresso)
  globalTestImplementation(libs.kaspresso.compose)

  // ----------       Robolectric     ------------
  testImplementation(libs.robolectric)

  // ----------         MockK         ------------
  testImplementation(libs.mockk)

  // ------- WorkManager (event reminders) -------
  implementation(libs.work.runtime)
  testImplementation(libs.work.testing)
}

tasks.withType<Test> {
  // Configure Jacoco for each tests
  configure<JacocoTaskExtension> {
    isIncludeNoLocationClasses = true
    excludes = listOf("jdk.internal.*")
  }
}

// Espresso's accessibility checks bring the old protobuf-lite 3.0.1, whose classes shadow
// Firestore's protobuf-javalite in the test APK and crash Firestore in instrumented tests.
// No test enables AccessibilityChecks today; one that does may need this revisited, since the
// checker was built against protobuf-lite.
configurations
    .matching { it.name.contains("AndroidTest") }
    .configureEach { exclude(group = "com.google.protobuf", module = "protobuf-lite") }

dependencyLocking { lockAllConfigurations() }

tasks.register("jacocoTestReport", JacocoReport::class) {
  mustRunAfter("testDebugUnitTest", "connectedDebugAndroidTest")

  reports {
    xml.required = true
    html.required = true
  }

  val fileFilter =
      listOf(
          "**/R.class",
          "**/R$*.class",
          "**/BuildConfig.*",
          "**/Manifest*.*",
          "**/*Test*.*",
          "android/**/*.*",
      )

  // Read the classes after Hilt's bytecode rewrite: those are the ones the tests run, so
  // @AndroidEntryPoint and @HiltAndroidApp classes match the coverage data. Hilt's generated
  // classes are excluded.
  val debugTree =
      fileTree(
          "${project.layout.buildDirectory.get()}/intermediates/classes/debug/transformDebugClassesWithAsm/dirs"
      ) {
        include("com/polysocial/**")
        exclude(fileFilter)
        exclude(
            "**/Hilt_*",
            "**/Dagger*",
            "**/*_Hilt*",
            "**/*_Factory*",
            "**/*Module_*Factory*",
            "**/*_MembersInjector*",
            "**/*_GeneratedInjector*",
            "**/*_ComponentTreeDeps*",
        )
      }

  val mainSrc = "${project.layout.projectDirectory}/src/main/java"
  sourceDirectories.setFrom(files(mainSrc))
  classDirectories.setFrom(files(debugTree))
  executionData.setFrom(
      fileTree(project.layout.buildDirectory.get()) {
        include("outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec")
        // At any depth: CI puts each shard's coverage of the device tests in its own folder
        include("outputs/code_coverage/debugAndroidTest/connected/**/coverage.ec")
      }
  )
}
