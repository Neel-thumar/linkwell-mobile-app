// Pure Kotlin (JVM) module: hub API client, message protocol, encryption, sync logic.
// No Android imports here, so its tests run fast on the JVM.
plugins {
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(17) }

dependencies {
  api(libs.kotlinx.coroutines.core)
  api(libs.kotlinx.serialization.json)
  api(libs.okhttp)
  // SSH to the user's own computer (core/terminal). Newer ones need a newer Kotlin compiler than ours.
  implementation(libs.sshlib)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.okhttp.mockwebserver)
}
