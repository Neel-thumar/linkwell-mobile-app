package com.linkwell.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/** Text needs 4.5:1 and visible edges 3:1 (WCAG AA), in light and dark. Calculated, so a colour change cannot slip through. */
class ThemeContrastTest {
  private fun ratio(a: Color, b: Color): Float {
    val x = a.luminance(); val y = b.luminance()
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
  }

  private fun pairs(c: LwColors): List<Triple<String, Pair<Color, Color>, Float>> = buildList {
    fun text(n: String, fg: Color, bg: Color) { add(Triple(n, fg to bg, 4.5f)) }
    fun edge(n: String, fg: Color, bg: Color) { add(Triple(n, fg to bg, 3f)) }
    val surfaces = mapOf("paper" to c.paper, "raised" to c.raised, "sunken" to c.sunken, "chat" to c.chatBackground)
    for ((n, s) in surfaces) {
      text("ink on $n", c.ink, s); text("inkSoft on $n", c.inkSoft, s); text("accent on $n", c.accent, s); text("danger on $n", c.danger, s)
      edge("lineStrong on $n", c.lineStrong, s); text("online on $n", c.online, s) // also the word "Online"
    }
    // No rule asks for this one; below about 1.3 a quiet button is not seen as a button.
    for ((n, s) in surfaces + mapOf("theirs" to c.theirs)) add(Triple("control stands off $n", c.control to s, 1.3f))
    text("ink on control", c.ink, c.control)
    text("onAccent", c.onAccent, c.accent); text("onAccentSoft", c.onAccentSoft, c.accentSoft)
    text("onMine", c.onMine, c.mine); text("onMineSoft", c.onMineSoft, c.mine)
    text("onMine inset", c.onMine, c.mineInset); text("onMineSoft inset", c.onMineSoft, c.mineInset)
    text("onTheirs", c.onTheirs, c.theirs); text("onTheirsSoft", c.onTheirsSoft, c.theirs)
    text("onTheirsSoft inset", c.onTheirsSoft, c.theirsInset); text("accent on theirs", c.accent, c.theirs)
    text("accent on theirsInset", c.accent, c.theirsInset); text("danger on theirs", c.danger, c.theirs)
    edge("voice track on mine", c.voiceTrack(true), c.mine); edge("voice track on theirs", c.voiceTrack(false), c.theirs)
    add(Triple("heard apart from unheard, mine", c.onMine to c.voiceTrack(true), 2f)); add(Triple("heard apart from unheard, theirs", c.onTheirs to c.voiceTrack(false), 2f))
    text("onDangerSoft", c.onDangerSoft, c.dangerSoft)
    text("onInverse", c.onInverse, c.inverse); text("inverseAccent", c.inverseAccent, c.inverse)
    c.people.forEachIndexed { i, p ->
      text("person $i letters", p.onSoft, p.soft)
      for ((n, s) in surfaces) text("person $i name on $n", p.name, s)
      text("person $i name on theirs", p.name, c.theirs); text("person $i name on inset", p.name, c.theirsInset)
    }
  }

  private val fixed = listOf(
    Triple("call text", CallColors.on to CallColors.background, 4.5f), Triple("call soft", CallColors.onSoft to CallColors.background, 4.5f),
    Triple("call control", CallColors.on to CallColors.control, 4.5f), Triple("call answer", CallColors.on to CallColors.answer, 4.5f),
    Triple("call end", CallColors.on to CallColors.end, 4.5f), Triple("logo mine", Brand.Marigold to Brand.Leaf, 4.5f),
    Triple("logo theirs", Brand.Petal to Brand.Leaf, 4.5f),
  ) + VoiceLook.entries.flatMap { l ->
    listOf(l.top, l.bottom).flatMap { g -> listOf(Triple("${l.id} text", l.on to g, 4.5f), Triple("${l.id} soft", l.onSoft to g, 4.5f)) } + listOf(
      Triple("${l.id} control", l.on to l.control, 4.5f), Triple("${l.id} control on", l.onControlOn to l.controlOn, 4.5f), Triple("${l.id} sign", l.onCore to l.core, 3f))
  }

  @Test fun everyPairIsReadable() {
    val all = pairs(LightColors).map { Triple("light " + it.first, it.second, it.third) } +
      pairs(DarkColors).map { Triple("dark " + it.first, it.second, it.third) } + fixed
    all.map { (n, p, min) -> Triple(n, ratio(p.first, p.second), min) }.sortedBy { it.second / it.third }.forEach { println("%-34s %5.2f (min %.1f)".format(it.first, it.second, it.third)) }
    val bad = all.filter { (_, p, min) -> ratio(p.first, p.second) < min }
    assertTrue("Too low: " + bad.joinToString { "${it.first} ${"%.2f".format(ratio(it.second.first, it.second.second))}" }, bad.isEmpty())
  }
}
