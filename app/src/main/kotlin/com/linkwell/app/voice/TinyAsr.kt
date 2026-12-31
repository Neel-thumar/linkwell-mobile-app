package com.linkwell.app.voice

/**
 * TinyASR's native functions (app/src/main/cpp/tinyasr_jni.c). The numbers are native pointers: 0 is none, each is freed once,
 * and everything is called from one thread ([OwnEar]). The names are part of the native library: never rename.
 */
internal object TinyAsr {
  /** False when tools/build_tinyasr.sh was not run for this build, or on a 32-bit phone. */
  val there: Boolean by lazy { try { System.loadLibrary("tinyasr_jni"); true } catch (e: LinkageError) { false } }

  /** Keeps this thread on the fast cores; how many there are, 0: unknown. */
  external fun pin(): Int
  external fun load(model: String, vad: String, threads: Int): Long
  external fun free(models: Long)
  external fun open(models: Long, language: String): Long
  external fun push(file: Long, pcm: FloatArray, from: Int, n: Int)
  external fun finish(file: Long)
  external fun next(file: Long): ByteArray?
  external fun close(file: Long)
  external fun lidLoad(model: String, vad: String, threads: Int): Long
  external fun lidFree(lid: Long)
  external fun detect(lid: Long, pcm: FloatArray, n: Int, candidates: String): ByteArray?
  external fun speech(lid: Long, pcm: FloatArray, from: Int, n: Int): Int
}
