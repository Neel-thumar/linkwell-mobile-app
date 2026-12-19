package com.linkwell.app.ui.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.linkwell.app.MainActivity
import com.linkwell.app.data.db.ChatRow
import com.linkwell.app.ui.components.initials
import com.linkwell.app.ui.theme.AvatarGradients
import com.linkwell.app.ui.theme.stableIndex

/**
 * Recent chats as Android shortcuts: long-press the app icon to jump into a chat,
 * and they appear as direct-share targets in the system share sheet (res/xml/shortcuts.xml).
 * Shortcut ids are "chat:<chatId>". Titles are local names only; no message text.
 */
object ChatShortcuts {
  const val EXTRA_CHAT_ID = "com.linkwell.app.CHAT_ID"
  private const val PREFIX = "chat:"
  private const val SHARE_CATEGORY = "com.linkwell.app.category.SHARE_TARGET"

  fun chatIdOf(shortcutId: String): String? = shortcutId.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)

  /** Publishes the newest usable chats (pinned first, as in the list). Call when the list changes. */
  fun update(context: Context, rows: List<ChatRow>) {
    val usable = rows.filter { !it.gone && !it.archived && !it.readOnly }
    val max = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context).coerceAtMost(4)
    val shortcuts = usable.take(max).mapIndexed { rank, row ->
      ShortcutInfoCompat.Builder(context, PREFIX + row.id)
        .setShortLabel(row.title.take(24))
        .setLongLabel(row.title)
        .setIcon(IconCompat.createWithAdaptiveBitmap(avatarBitmap(row.title)))
        .setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(EXTRA_CHAT_ID, row.id))
        .setCategories(setOf(SHARE_CATEGORY))
        .setLongLived(true)
        .setRank(rank)
        .build()
    }
    runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts) }
  }

  fun clear(context: Context) {
    runCatching { ShortcutManagerCompat.removeAllDynamicShortcuts(context) }
  }

  /** The in-app avatar (gradient + initials) as an adaptive-icon bitmap (108dp canvas, 72dp safe zone). */
  private fun avatarBitmap(name: String): Bitmap {
    val size = 216
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val colors = AvatarGradients[stableIndex(name, AvatarGradients.size)]
    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), colors[0].toArgb(), colors[1].toArgb(), Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bg)
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = android.graphics.Color.WHITE
      textSize = size * 0.26f
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
      textAlign = Paint.Align.CENTER
    }
    val y = size / 2f - (text.descent() + text.ascent()) / 2f
    canvas.drawText(initials(name), size / 2f, y, text)
    return bmp
  }
}
