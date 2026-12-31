package com.linkwell.app.voice

private const val MODELS = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/"

/** A file of TinyASR. [bytes] and [sha256] are of the packed download. */
enum class EarPack(val file: String, val bytes: Long, val sha256: String) {
  English("en-ru-uk.tzf", 33_400_935, "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53"),
  Hindi("hi-mr-ur.tzf", 31_845_582, "e3e961db0dfb0fc7508b70015280a1e7aae97d5a458840ca08b7d475e59a94ed"),
  Gujarati("gu-bn-pa-si-or-as.tzf", 38_290_793, "5199fb8981ed019731d7baa1b078043607814b9c10ee76f0ef741a4583d9c83d"),
  /** Tells speech from noise. */
  Vad("silero_vad.onnx", 1_936_861, "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13"),
  /** Tells the languages apart. */
  Languages("tinylid.bin", 3_877_996, "40237963d6012b31ac8a62a3efe887f0a1a1a07ed6dd99bf0b3e48b739029876");

  val url: String get() = "$MODELS$file.gz"
}

/** Who listens in voice mode, and to which language. [id] is saved: never rename. [languages]: TinyASR's code to its pack. */
enum class Hearing(val id: String, val title: String, val detail: String, val languages: Map<String, EarPack>) {
  Phone("phone", "Phone's own", "English", emptyMap()),
  English("tiny-en", "English", "Works without internet", mapOf("en" to EarPack.English)),
  Hindi("tiny-hi", "Hindi", "Works without internet", mapOf("hi" to EarPack.Hindi)),
  Gujarati("tiny-gu", "Gujarati", "Works without internet", mapOf("gu" to EarPack.Gujarati)),
  All("tiny-all", "All three", "Finds the language by itself. Short sentences in Gujarati may be taken for Hindi", mapOf("en" to EarPack.English, "hi" to EarPack.Hindi, "gu" to EarPack.Gujarati));

  /** Everything it needs. */
  val packs: Set<EarPack> get() = if (languages.isEmpty()) emptySet() else languages.values.toSet() + EarPack.Vad + EarPack.Languages

  companion object { fun of(id: String?): Hearing = entries.firstOrNull { it.id == id } ?: Phone }
}
