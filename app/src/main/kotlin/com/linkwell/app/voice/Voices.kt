package com.linkwell.app.voice

import android.os.Build
import android.os.Process

private const val MODELS = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"

/** A downloadable voice model. [sha256] is GitHub's digest of the archive. */
enum class VoicePack(val file: String, val bytes: Long, val sha256: String) {
  Kristin("vits-piper-en_US-kristin-medium", 67_259_230, "c2206f572df2956c50b1ae3367eebce3853c663e890cba8048cd62b1e4dbe6c7"),
  John("vits-piper-en_US-john-medium", 67_249_181, "d90362cfa48e429d3096f644785184446145b6e38216f2eaf4c0601b8aad5a36"),
  Supertonic("sherpa-onnx-supertonic-3-tts-int8-2026-05-11", 128_774_318, "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427");

  val url: String get() = "$MODELS$file.tar.bz2"
}

enum class VoiceGroup(val title: String) { Fast("Fastest"), Good("Good"), Phone("Phone's own voice") }

/** [speaker]: number inside the pack. [steps]: Supertonic only, more steps sound better and take longer. [id] is saved: never rename. */
enum class Voice(val id: String, val title: String, val detail: String, val group: VoiceGroup, val pack: VoicePack?, val speaker: Int = 0, val steps: Int = 0) {
  Kristin("kristin", "Kristin", "Woman, American", VoiceGroup.Fast, VoicePack.Kristin),
  John("john", "John", "Man, American", VoiceGroup.Fast, VoicePack.John),
  SupertonicWoman("supertonic-0", "Supertonic woman", "Quick", VoiceGroup.Good, VoicePack.Supertonic, 0, 2),
  SupertonicMan("supertonic-6", "Supertonic man", "Quick", VoiceGroup.Good, VoicePack.Supertonic, 6, 2),
  SupertonicWomanBetter("supertonic-0-better", "Supertonic woman, better sound", "Slower, may pause between sentences", VoiceGroup.Good, VoicePack.Supertonic, 0, 5),
  Phone("phone", "Phone's voice", "No download", VoiceGroup.Phone, null);

  companion object {
    fun of(id: String?): Voice = entries.firstOrNull { it.id == id } ?: Phone
    /** The engine is only built in for 64-bit phones (app/build.gradle.kts). */
    val offlineWorks: Boolean get() = Process.is64Bit() && Build.SUPPORTED_64_BIT_ABIS.firstOrNull() in setOf("arm64-v8a", "x86_64")
  }
}
