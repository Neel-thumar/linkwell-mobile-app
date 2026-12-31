package com.linkwell.app.ui.voice

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.VoiceLook
import com.linkwell.app.voice.Hearing
import com.linkwell.app.voice.PackState
import com.linkwell.app.voice.Times
import com.linkwell.app.voice.Voice
import com.linkwell.app.voice.VoicePack

// Voice mode with made-up content. The page wears its own look in light and dark mode; the settings do not.

private const val HEARD = "Check the deploy status and tell me if anything failed"
private const val SAID = "The deploy is finished, and everything looks good. Two tests were slow, but nothing failed. Do you want the full report?"

@Composable private fun Show(v: VoiceView, handsFree: Boolean = false, level: Float = 0.6f, look: VoiceLook = VoiceLook.Galaxy) =
  LinkWellTheme(darkTheme = false) { VoiceContent("Office PC", v, handsFree, true, { level }, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, look) }

@Preview(widthDp = 360, heightDp = 760) @Composable internal fun VoiceIdle() = Show(VoiceView())
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun VoiceListening() = Show(VoiceView(VoicePhase.Listening, HEARD), handsFree = true)
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun VoiceWaiting() = Show(VoiceView(VoicePhase.Thinking, HEARD, slow = true, times = Times(1000, 1400, 2000)))
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun VoiceSpeaking() = Show(VoiceView(VoicePhase.Speaking, HEARD, SAID, times = Times(1000, 1400, 2000, 7200, 7700)), handsFree = true)
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun VoiceNoMic() = Show(VoiceView(note = "LinkWell needs the microphone to hear you.", needsMic = true))
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable internal fun VoiceSpeakingBig() = Show(VoiceView(VoicePhase.Speaking, HEARD, SAID, times = Times(1000, 1400, 2000, 7200, 7700)), handsFree = true)

private val Talking = VoiceView(VoicePhase.Speaking, HEARD, SAID, times = Times(1000, 1400, 2000, 7200, 7700))
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun VoiceAurora() = Show(Talking, look = VoiceLook.Aurora)
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun VoiceOcean() = Show(Talking, look = VoiceLook.Ocean)
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun VoiceLava() = Show(Talking, look = VoiceLook.Lava)
@Preview(widthDp = 360, heightDp = 760) @Composable internal fun VoiceInk() = Show(Talking, handsFree = true, look = VoiceLook.Ink)

@Composable private fun Settings(dark: Boolean) = LinkWellTheme(darkTheme = dark) {
  VoiceSettingsContent(
    Voice.Kristin, null, mapOf(VoicePack.Kristin to PackState.Ready, VoicePack.John to PackState.Missing, VoicePack.Supertonic to PackState.Downloading(0.42f)),
    offline = true, { "${it / 1_000_000} MB" }, 1f, true, false, true, false, null, {}, {}, {}, {}, {}, {}, {}, {}, {},
    ears = Ears(Hearing.English, mapOf(Hearing.Phone to PackState.Ready, Hearing.English to PackState.Ready, Hearing.Gujarati to PackState.Downloading(0.3f)), { 38_000_000 }, {}, {}, {}),
  )
}
@Preview(widthDp = 360, heightDp = 2000) @Composable internal fun VoiceSettingsLight() = Settings(false)
@Preview(widthDp = 360, heightDp = 2000) @Composable internal fun VoiceSettingsDark() = Settings(true)
@Preview(widthDp = 360, heightDp = 2300, fontScale = 2f) @Composable internal fun VoiceSettingsBig() = Settings(false)
