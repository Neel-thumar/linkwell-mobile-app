package com.linkwell.app.ui.calls

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import com.linkwell.app.calls.SoundKind
import com.linkwell.app.calls.SoundPlace
import com.linkwell.app.calls.SoundState
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.core.calls.CallEnd

// Every state of the call screen with made-up content. It looks the same in light and dark mode.

private const val WHO = "Priya Shah"
private val ringing = CallView(CallPhase.Ringing, WHO, "Voice call", note = askText(WHO, listOf(android.Manifest.permission.RECORD_AUDIO)))
private val talking = CallView(CallPhase.On, WHO, "12:40", muted = true)
private val speaker = SoundPlace(SoundKind.Speaker, "Speaker")
private val onSpeaker = SoundState(listOf(speaker), speaker)
private val buds = SoundPlace(SoundKind.Bluetooth, "Buds")
private val nobody = CallView(CallPhase.Over, WHO, endText(CallEnd.OFFLINE, WHO, true), offerMessage = true)

@Composable private fun Show(v: CallView, mine: Boolean = false) = CallContent(
  v, CallEvents(), { Avatar(v.name, Sizes.avatarHero) },
  big = { if (v.picture) Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF6F9FC4), Color(0xFFD9B48A), Color(0xFF4F6B4A))))) },
  mine = if (mine) ({ Box(Modifier.fillMaxSize().background(Color(0xFFB9C7BE))) }) else null,
)

@Preview(widthDp = 360, heightDp = 760) @Composable internal fun CallRinging() = Show(ringing)
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun CallTalking() = Show(talking)
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun CallTalkingBuds() = Show(talking.copy(sound = SoundState(listOf(speaker, buds), buds)))
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun CallNobody() = Show(nobody)
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun CallVideo() = Show(talking.copy(video = true, picture = true, muted = false, sound = onSpeaker), mine = true)
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun CallVideoTheirCameraOff() = Show(talking.copy(video = true, cameraOn = false, note = "$WHO turned their camera off"))
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable internal fun CallRingingBig() = Show(ringing)
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable internal fun CallVideoBig() = Show(talking.copy(video = true, cameraOn = false))
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable internal fun CallNobodyBig() = Show(nobody)
// On its own page over the lock screen, with the app lock on.
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun CallRingingHidden() = Show(CallView(CallPhase.Ringing, com.linkwell.app.calls.SOMEONE, "Voice call"))
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable internal fun CallTooLateBig() = CallOver()
// A computer: its whole screen, and no camera of mine.
private const val PC = "Office PC"
private val pc = talking.copy(name = PC, video = true, camera = false, muted = false, sound = onSpeaker)
@Composable private fun ShowPc(v: CallView) = CallContent(v, CallEvents(), { Avatar(v.name, Sizes.avatarHero) },
  big = { if (v.picture) Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) { Box(Modifier.aspectRatio(16f / 9f).background(Brush.linearGradient(listOf(Color(0xFF274060), Color(0xFF6F9FC4))))) } }, gestures = Modifier)
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun CallComputerScreen() = ShowPc(pc.copy(picture = true))
@Preview(widthDp = 760, heightDp = 360) @Composable internal fun CallComputerScreenWide() = ShowPc(pc.copy(picture = true))
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun CallComputerNotSharing() = ShowPc(pc.copy(note = "$PC isn't showing its screen"))
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun CallComputerNotReady() = Show(CallView(CallPhase.Over, PC, endText(CallEnd.OFFLINE, PC, true, computer = true), offerMessage = true))
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable internal fun CallComputerNoServerBig() = Show(CallView(CallPhase.Over, PC, endText(CallEnd.UNAVAILABLE, PC, true, computer = true), offerMessage = true))
