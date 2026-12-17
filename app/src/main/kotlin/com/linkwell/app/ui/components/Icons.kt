package com.linkwell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import com.linkwell.app.R

/**
 * App icons: Material Symbols Rounded as vector drawables (res/drawable/ic_*.xml).
 * Add one with `python3 -I tools/fetch_icons.py <name>` and a line here.
 */
object LwIcons {
  val Add: Painter @Composable get() = painterResource(R.drawable.ic_add)
  val AddComment: Painter @Composable get() = painterResource(R.drawable.ic_add_comment)
  val AddReaction: Painter @Composable get() = painterResource(R.drawable.ic_add_reaction)
  val ArrowBack: Painter @Composable get() = painterResource(R.drawable.ic_arrow_back)
  val ArrowForward: Painter @Composable get() = painterResource(R.drawable.ic_arrow_forward)
  val ChatBubble: Painter @Composable get() = painterResource(R.drawable.ic_chat_bubble_fill)
  val Check: Painter @Composable get() = painterResource(R.drawable.ic_check)
  val Close: Painter @Composable get() = painterResource(R.drawable.ic_close)
  val CloudOff: Painter @Composable get() = painterResource(R.drawable.ic_cloud_off)
  val Copy: Painter @Composable get() = painterResource(R.drawable.ic_content_copy)
  val Delete: Painter @Composable get() = painterResource(R.drawable.ic_delete)
  val Devices: Painter @Composable get() = painterResource(R.drawable.ic_devices)
  val DoneAll: Painter @Composable get() = painterResource(R.drawable.ic_done_all)
  val Edit: Painter @Composable get() = painterResource(R.drawable.ic_edit)
  val Error: Painter @Composable get() = painterResource(R.drawable.ic_error)
  val Forum: Painter @Composable get() = painterResource(R.drawable.ic_forum)
  val Group: Painter @Composable get() = painterResource(R.drawable.ic_group)
  val GroupAdd: Painter @Composable get() = painterResource(R.drawable.ic_group_add)
  val Info: Painter @Composable get() = painterResource(R.drawable.ic_info)
  val Key: Painter @Composable get() = painterResource(R.drawable.ic_key)
  val ArrowDown: Painter @Composable get() = painterResource(R.drawable.ic_keyboard_arrow_down)
  val Link: Painter @Composable get() = painterResource(R.drawable.ic_link)
  val Lock: Painter @Composable get() = painterResource(R.drawable.ic_lock_fill)
  val Logout: Painter @Composable get() = painterResource(R.drawable.ic_logout)
  val More: Painter @Composable get() = painterResource(R.drawable.ic_more_vert)
  val Person: Painter @Composable get() = painterResource(R.drawable.ic_person)
  val PersonAdd: Painter @Composable get() = painterResource(R.drawable.ic_person_add)
  val QrCode: Painter @Composable get() = painterResource(R.drawable.ic_qr_code_2)
  val Scan: Painter @Composable get() = painterResource(R.drawable.ic_qr_code_scanner)
  val Reply: Painter @Composable get() = painterResource(R.drawable.ic_reply)
  val Schedule: Painter @Composable get() = painterResource(R.drawable.ic_schedule)
  val Search: Painter @Composable get() = painterResource(R.drawable.ic_search)
  val Send: Painter @Composable get() = painterResource(R.drawable.ic_send_fill)
  val Settings: Painter @Composable get() = painterResource(R.drawable.ic_settings)
  val Shield: Painter @Composable get() = painterResource(R.drawable.ic_shield)
  val Visibility: Painter @Composable get() = painterResource(R.drawable.ic_visibility)
  val VisibilityOff: Painter @Composable get() = painterResource(R.drawable.ic_visibility_off)
}
