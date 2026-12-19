package com.example.learning.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlTest {

  @Test
  fun toText_dropsScriptsStylesAndHead() {
    val html = """<html><head><title>页面标题</title><style>body{}</style></head><body><script>alert(1)</script><p>Hello <b>world</b></p><div>第二段</div></body></html>"""

    val text = Html.toText(html)

    assertFalse(text.contains("alert"))
    assertFalse(text.contains("页面标题"))
    assertTrue(text.contains("Hello world"))
    assertTrue(text.contains("第二段"))
  }

  @Test
  fun decodeEntities_decodesNamedAndNumericOnce() {
    assertEquals(
      "A & B < C > D \"E\" 'F'",
      Html.decodeEntities("A &amp; B &lt; C &gt; D &quot;E&quot; &apos;F&apos;"),
    )
    assertEquals("A &lt; B", Html.decodeEntities("A &amp;lt; B"))
    assertEquals("中", Html.decodeEntities("&#x4E2D;"))
    assertEquals("!!!", Html.decodeEntities("&#33;&#x21;&#x21;"))
    assertEquals("a b", Html.decodeEntities("a&nbsp;b"))
  }

  @Test
  fun decodeEntities_leavesInvalidNumericEntitiesAlone() {
    assertEquals("&#x110000;", Html.decodeEntities("&#x110000;"))
    assertEquals("&#0;", Html.decodeEntities("&#0;"))
    assertEquals("&#xZZ;", Html.decodeEntities("&#xZZ;"))
  }

  @Test
  fun toText_collapsesWhitespaceAndBlankLines() {
    val html = "<p>a&nbsp;&nbsp;b</p><br><br><br><p>c</p>"

    assertEquals("a b\n\nc", Html.toText(html))
  }
}
