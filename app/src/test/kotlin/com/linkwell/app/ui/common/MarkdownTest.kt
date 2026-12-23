package com.linkwell.app.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
  private fun lines(s: String) = markdown(s, Color.Blue)

  @Test fun `headings, bullets and gaps`() {
    val l = lines("# Trains\n\n- **7:05** direct\n#1 is best")
    assertEquals("Trains", (l[0] as MdLine.Heading).text.text)
    assertEquals(MdLine.Gap, l[1])
    assertEquals("7:05 direct", (l[2] as MdLine.Bullet).text.text)
    assertEquals("#1 is best", (l[3] as MdLine.Plain).text.text)
  }

  @Test fun `code keeps its lines and its signs, also when the answer was cut off`() {
    assertEquals(listOf(MdLine.Code("  a = `b`\n# no heading")), lines("```sh\n  a = `b`\n# no heading\n```"))
    assertEquals(MdLine.Code("ls"), lines("Try:\n```\nls")[1])
  }

  @Test fun `both kinds of links can be tapped, and only web links`() {
    val t = (lines("See [the plan](https://a.example/p) or https://b.example")[0] as MdLine.Plain).text
    assertEquals("See the plan or https://b.example", t.text)
    assertEquals(listOf("https://a.example/p", "https://b.example"), t.getLinkAnnotations(0, t.length).map { (it.item as LinkAnnotation.Url).url })
    val bad = (lines("[tap](intent://x)")[0] as MdLine.Plain).text
    assertTrue(bad.getLinkAnnotations(0, bad.length).isEmpty())
    assertEquals("[tap](intent://x)", bad.text)
  }
}
