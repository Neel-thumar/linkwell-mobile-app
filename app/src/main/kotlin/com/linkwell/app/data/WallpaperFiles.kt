package com.linkwell.app.data

import java.io.File

/**
 * The user's own wallpaper pictures (`files/wallpapers`). A setting names one as "image:<path>"; the format
 * is described in ui/chat/Wallpapers.kt. They are private photos: they go with the chat, and all on sign-out.
 */
class WallpaperFiles(private val dir: File) {
  /**
   * Deletes the pictures of a removed chat: the one its [setting] names, and earlier ones picked for it (their
   * names start with the chat id). Never one that [inUse] (the settings of other chats, the default) names too.
   */
  fun deleteOf(chatId: String, setting: String?, inUse: Collection<String?>) {
    val keep = inUse.mapNotNull(::picture).toSet()
    val own = dir.canonicalFile.listFiles { f -> f.name.startsWith("$chatId-") }.orEmpty().toList() + listOfNotNull(picture(setting))
    for (f in own) if (f !in keep) f.delete()
  }

  fun deleteAll() { dir.deleteRecursively() }

  /** Null for presets, and for anything outside the folder. */
  private fun picture(setting: String?): File? =
    setting?.takeIf { it.startsWith(IMAGE) }?.let { File(it.removePrefix(IMAGE)).canonicalFile }?.takeIf { it.parentFile == dir.canonicalFile }

  companion object {
    private const val IMAGE = "image:"
    fun isPicture(setting: String?) = setting?.startsWith(IMAGE) == true
  }
}
