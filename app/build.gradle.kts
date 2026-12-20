import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.ksp)
}

android {
  namespace = "com.linkwell.app"
  // Compose 1.13 needs compileSdk 37.1 or newer (AAR metadata check).
  compileSdk {
    version = release(37) { minorApiLevel = 2 }
  }
  defaultConfig {
    applicationId = "com.linkwell.app"
    minSdk = 26
    targetSdk = 37
    versionCode = 4
    versionName = "1.3.0"
    // Server the app suggests on the sign-in screen. Debug builds point at the
    // local hub (adb reverse tcp:3000 tcp:3000 makes it reachable on any device).
    buildConfigField("String", "DEFAULT_HUB_URL", "\"https://communication-hub.onrender.com\"")
  }

  // Release key lives in the git-ignored .local/ folder (see _context/release.md). Without it, release builds are unsigned.
  val signingProps = rootProject.file(".local/release-signing.properties")
  signingConfigs {
    if (signingProps.exists()) {
      create("release") {
        val p = Properties().apply { signingProps.inputStream().use { load(it) } }
        storeFile = rootProject.file(".local/" + p.getProperty("storeFile"))
        storePassword = p.getProperty("storePassword")
        keyAlias = p.getProperty("keyAlias")
        keyPassword = p.getProperty("keyPassword")
      }
    }
  }

  buildTypes {
    debug {
      applicationIdSuffix = ".debug"
      buildConfigField("String", "DEFAULT_HUB_URL", "\"http://127.0.0.1:3000\"")
    }
    release {
      signingConfigs.findByName("release")?.let { signingConfig = it }
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  // Lint's release check runs out of memory under the laptop's 1.5 GB Gradle heap; run `./gradlew :app:lint` separately when needed.
  lint { checkReleaseBuilds = false }
  packaging {
    resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
  }
}

kotlin { jvmToolchain(17) }

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
  implementation(project(":core"))

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.core.splashscreen)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.lifecycle.process)
  implementation(libs.kotlinx.coroutines.android)

  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons)
  debugImplementation(libs.androidx.compose.ui.tooling)

  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)

  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.ktx)
  ksp(libs.androidx.room.compiler)

  implementation(libs.zxing.core)
  implementation(libs.play.services.code.scanner)
  // Voice calls: peer-to-peer audio (the hub only passes the set-up). Adds about 10 MB per CPU type.
  implementation(libs.webrtc)

  testImplementation(libs.junit)
}
