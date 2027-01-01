import groovy.json.JsonSlurper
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
    versionCode = 10
    versionName = "1.8.1"
    // Server the app suggests on the sign-in screen. Debug builds point at the
    // local hub (adb reverse tcp:3000 tcp:3000 makes it reachable on any device).
    buildConfigField("String", "DEFAULT_HUB_URL", "\"https://communication-hub.onrender.com\"")
  }

  // Notifications (Firebase): four values out of the git-ignored .local/google-services.json, without the Google services plugin
  // (see app/push/_CONTEXT.md). No file, or not this app in it: the values stay empty and the app has no push.
  val firebase = firebaseValues(rootProject.file(".local/google-services.json"), "com.linkwell.app")
  defaultConfig { firebase.forEach { (name, value) -> buildConfigField("String", name, "\"$value\"") } }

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
    // The voice engine is about 25 MB per CPU type: only 64-bit phones get it, others use the phone's own voice (voice/Voices.kt).
    jniLibs { excludes += listOf("lib/armeabi-v7a/libsherpa-onnx-jni.so", "lib/x86/libsherpa-onnx-jni.so", "lib/x86/libonnxruntime.so") }
  }
}

// TinyASR (voice mode understands English, Hindi and Gujarati by itself), built by tools/build_tinyasr.sh. Without it the choice is not shown.
android.sourceSets.getByName("main").jniLibs.directories.add("libs/jni")

val voiceEngine = file("libs/sherpa-onnx-1.13.8.aar")
check(voiceEngine.exists()) { "The voice engine is missing: run tools/fetch_voice_engine.sh once." }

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
  // Terminal proof (src/debug only for now): draws the terminal. Adds about 1 MB per CPU type.
  implementation(libs.termlib)

  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)

  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.ktx)
  ksp(libs.androidx.room.compiler)

  implementation(libs.zxing.core)
  implementation(libs.play.services.code.scanner)
  // "Continue with Google": the phone's own account dialog (ui/auth/GoogleSignIn.kt).
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.google.id)
  // Voice calls: peer-to-peer audio (the hub only passes the set-up). Adds about 10 MB per CPU type.
  implementation(libs.webrtc)
  // Notifications while the app is closed. Without analytics and without the Google services plugin.
  implementation(libs.firebase.messaging)

  // Voice mode: offline voices (sherpa-onnx, fetched by tools/fetch_voice_engine.sh) and unpacking their .tar.bz2 files.
  implementation(files(voiceEngine))
  implementation(libs.commons.compress)

  testImplementation(libs.junit)
}

fun firebaseValues(file: File, packageName: String): Map<String, String> {
  val root = if (file.exists()) JsonSlurper().parse(file) as Map<*, *> else emptyMap<String, Any>()
  val project = root["project_info"] as? Map<*, *>
  val client = (root["client"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().firstOrNull {
    ((it["client_info"] as? Map<*, *>)?.get("android_client_info") as? Map<*, *>)?.get("package_name") == packageName
  }
  val values = mapOf(
    "FIREBASE_APP_ID" to (client?.get("client_info") as? Map<*, *>)?.get("mobilesdk_app_id"),
    "FIREBASE_API_KEY" to ((client?.get("api_key") as? List<*>)?.firstOrNull() as? Map<*, *>)?.get("current_key"),
    "FIREBASE_PROJECT_ID" to project?.get("project_id"),
    "FIREBASE_SENDER_ID" to project?.get("project_number"),
  ).mapValues { it.value?.toString().orEmpty() }
  return if (values.values.any { it.isEmpty() }) values.mapValues { "" } else values
}
