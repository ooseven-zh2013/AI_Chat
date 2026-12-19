package com.example.learning.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCatalogTest {

  @Test
  fun resolveVoice_matchesKnownRolesAliasesAndTitles() {
    assertEquals("yuuka", VoiceCatalog.resolveVoice("Hayase_Yuuka"))
    assertEquals("hina", VoiceCatalog.resolveVoice("Sorasaki_Hina"))
    assertEquals("alice", VoiceCatalog.resolveVoice("Tendou_Aris"))
    assertEquals("kei", VoiceCatalog.resolveVoice("Tendou_Kei"))
    assertEquals("alice", VoiceCatalog.resolveVoice("New_Role_Aris"))
    assertEquals("mika", VoiceCatalog.resolveVoice("Whatever", "圣园未花"))
    assertEquals("yuuka", VoiceCatalog.resolveVoice("Unknown_Role", "无名"))
  }

  @Test
  fun resolve_choosesLanguageAndTranslation() {
    val japanese = VoiceCatalog.resolve("Tendou_Kei", "天童凯伊", "おはよう、先生")
    assertEquals("kei", japanese.voice)
    assertEquals("ja", japanese.language)
    assertFalse(japanese.translate)

    val translated = VoiceCatalog.resolve("Tendou_Kei", "天童凯伊", "老师早上好")
    assertEquals("kei", translated.voice)
    assertEquals("ja", translated.language)
    assertTrue(translated.translate)

    val chinese = VoiceCatalog.resolve("Hayase_Yuuka", "早濑优香", "老师早上好")
    assertEquals("yuuka", chinese.voice)
    assertEquals("zh", chinese.language)
    assertFalse(chinese.translate)
  }

  @Test
  fun clean_stripsMarkdownNoise() {
    val raw = """
      ## 标题
      **重点** 和 `code`
      [链接](https://example.com)
      ![图](x.png)
      ```kotlin
      val x = 1
      ```
    """.trimIndent()

    val clean = VoiceCatalog.clean(raw)

    assertFalse(clean.contains("**"))
    assertFalse(clean.contains("`"))
    assertFalse(clean.contains("https://"))
    assertFalse(clean.contains("val x = 1"))
    assertTrue(clean.contains("标题"))
    assertTrue(clean.contains("重点"))
    assertTrue(clean.contains("链接"))
  }

  @Test
  fun splitText_keepsShortTextAndChunksLongText() {
    assertEquals(listOf("你好"), VoiceCatalog.splitText("你好"))
    assertEquals(emptyList<String>(), VoiceCatalog.splitText("   "))

    val long = "第一句。".repeat(30)
    val chunks = VoiceCatalog.splitText(long, maxChars = 50)

    assertTrue(chunks.size >= 3)
    assertTrue(chunks.all { it.length <= 50 })
    assertEquals(long, chunks.joinToString(""))
  }
}