package com.linkwell.app.ui.chat

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.tooling.preview.Preview
import com.linkwell.app.ChatExit
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.chat.Attachment

// Chat info, privacy, wallpaper, photos and files, photo viewer and starred messages with made-up content.

private val bar = SnackbarHostState()
@Composable private fun Info(s: ChatInfoState) = ChatInfoContent(s, bar, ChatInfoEvents())
@Composable private fun Privacy(s: ChatPrivacyState) = ChatPrivacyContent(s, bar, ChatPrivacyEvents())

private val friend = ChatInfoState(
  "Priya Shah", realName = "priya92", presence = "Last seen today at 14:05", canShowCode = true, starred = 3, messages = 412, alerts = alertsWords(null), exit = ChatExit.DELETE_FOR_EVERYONE,
)
private val trip = ChatInfoState(
  "Goa trip", kind = AvatarKind.Group, group = true, presence = "2 online", canRenameGroup = true, canShowCode = true, ownWallpaper = true, pinned = true, muted = true, alerts = "Muted until today at 18:30.", messages = 1280, exit = ChatExit.LEAVE,
  iAmOwner = true, people = listOf(InfoPerson("1", "neel", me = true, owner = true), InfoPerson("2", "Ravi", online = true), InfoPerson("3", "Aunt Meena", readOnly = true)),
)
private val left = ChatInfoState("Old flat", kind = AvatarKind.Group, group = true, gone = true, messages = 57, exit = ChatExit.REMOVE_FROM_PHONE)

@Preview(widthDp = 360, heightDp = 1300) @Composable internal fun InfoFriend() = LinkWellTheme(false, true) { Info(friend) }
@Preview(widthDp = 360, heightDp = 1450) @Composable internal fun InfoGroupDark() = LinkWellTheme(true, true) { Info(trip) }
@Preview(widthDp = 360, heightDp = 2000, fontScale = 2f) @Composable internal fun InfoGroupBig() = LinkWellTheme(false, true) { Info(trip) }
@Preview(widthDp = 360, heightDp = 900) @Composable internal fun InfoGone() = LinkWellTheme(false, true) { Info(left) }
@Preview(widthDp = 360, heightDp = 1200) @Composable internal fun InfoOffline() = LinkWellTheme(false, true) { Info(trip.copy(people = null, peopleFailed = true, exit = null, exitUnknown = true, privacy = ChatPrivacy.CodeChanged)) }

private val keys = ChatPrivacyState(keys = listOf("3f9a01c2", "b71e44d0"), mayMakeKey = true)
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun PrivacyPlain() = LinkWellTheme(false, true) { Privacy(keys) }
@Preview(widthDp = 360, heightDp = 1300) @Composable internal fun PrivacyAdvancedDark() = LinkWellTheme(true, true) { Privacy(keys.copy(advanced = true, shownKey = "Il1O0-made-up-for-this-picture-only-aaaaaaaa", someLocked = true)) }
@Preview(widthDp = 360, heightDp = 1250) @Composable internal fun PrivacyNotOwner() = LinkWellTheme(false, true) { Privacy(keys.copy(advanced = true, mayMakeKey = false, match = KeyMatch.NewerElsewhere)) }
@Preview(widthDp = 360, heightDp = 900) @Composable internal fun PrivacyLocked() = LinkWellTheme(false, true) { Privacy(ChatPrivacyState()) }
@Preview(widthDp = 360, heightDp = 2200, fontScale = 2f) @Composable internal fun PrivacyBig() = LinkWellTheme(false, true) { Privacy(keys.copy(advanced = true)) }

@Composable private fun Paper(spec: String) = WallpaperContent(spec, oneChat = true, followsDefault = false, busy = false, snackbar = bar, back = {}, onPhoto = {}, onPick = {})
@Preview(widthDp = 360, heightDp = 860) @Composable internal fun WallpaperLight() = LinkWellTheme(false, true) { Paper("preset:tint-moss") }
@Preview(widthDp = 360, heightDp = 860) @Composable internal fun WallpaperDark() = LinkWellTheme(true, true) { Paper("preset:tint-rose") }
@Preview(widthDp = 360, heightDp = 960) @Composable internal fun WallpaperRetired() = LinkWellTheme(false, true) { Paper("preset:sunset") }
@Preview(widthDp = 360, heightDp = 1150, fontScale = 2f) @Composable internal fun WallpaperBig() = LinkWellTheme(false, true) { Paper("preset:default") }

private fun shared(id: String, mime: String, name: String, size: Long, ms: Long = 0) = Attachment(id, "c", "", "", "", mime, size, name, durationMs = ms)
private val some = SharedItems(
  List(8) { shared("p$it", "image/jpeg", "", 1) },
  listOf(shared("1", "application/pdf", "Tickets Saturday.pdf", 340_000), shared("2", "audio/mp4", "", 58_000, 14_000), shared("3", "text/plain", "A very long file name about the train times to Goa in December.docx", 2_400_000)),
)
@Composable private fun Media(items: SharedItems, files: Boolean) = MediaFilesContent(items, "2", bar, {}, {}, {}, {}, files) { null as ImageBitmap? }
@Preview(widthDp = 360, heightDp = 700) @Composable internal fun MediaPhotos() = LinkWellTheme(false, true) { Media(some, false) }
@Preview(widthDp = 360, heightDp = 700) @Composable internal fun MediaFilesDark() = LinkWellTheme(true, true) { Media(some, true) }
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable internal fun MediaFilesBig() = LinkWellTheme(false, true) { Media(some, true) }
@Preview(widthDp = 360, heightDp = 700) @Composable internal fun MediaEmpty() = LinkWellTheme(false, true) { Media(SharedItems(emptyList(), emptyList()), false) }

@Composable private fun Photo(s: PhotoState) = PhotoContent(s, bar, {}, {}, {})
@Preview(widthDp = 360, heightDp = 700) @Composable internal fun PhotoShown() = LinkWellTheme(false, true) { Photo(PhotoState(ImageBitmap(400, 300), from = "Priya Shah", date = "Yesterday, 12:18", caption = "The beach!", canUse = true)) }
@Preview(widthDp = 360, heightDp = 700, fontScale = 2f) @Composable internal fun PhotoGoneBig() = LinkWellTheme(false, true) { Photo(PhotoState(missing = true, from = "Priya Shah", date = "Yesterday, 12:18")) }

private val stars = listOf(
  StarredRow("1", "a", "Ravi", "Ravi · Goa trip", "The train is at 7. Platform 4, coach B2. Please be there twenty minutes before, the gate closes early on Saturdays.", "Mon"),
  StarredRow("2", "b", "You", "You · Priya Shah", "Photo · the address", "12 Dec"), StarredRow("3", "b", "Priya Shah", "Priya Shah", "Door code 4417", "3 Nov"),
)
@Preview(widthDp = 360, heightDp = 600) @Composable internal fun StarredLight() = LinkWellTheme(false, true) { StarredContent(stars, bar, {}, {}, {}) }
@Preview(widthDp = 360, heightDp = 900, fontScale = 2f) @Composable internal fun StarredBigDark() = LinkWellTheme(true, true) { StarredContent(stars, bar, {}, {}, {}) }
@Preview(widthDp = 360, heightDp = 700) @Composable internal fun StarredEmpty() = LinkWellTheme(false, true) { StarredContent(emptyList(), bar, {}, {}, {}) }
