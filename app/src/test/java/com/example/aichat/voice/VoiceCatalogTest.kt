package com.example.aichat.voice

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
  fun resolve_respectsPreferredLanguageWhenSupported() {
    // 优香支持中/日，手动选日语时中文文本会翻成日语
    val forcedJa = VoiceCatalog.resolve("Hayase_Yuuka", "早濑优香", "老师早上好", "ja")
    assertEquals("ja", forcedJa.language)
    assertTrue(forcedJa.translate)

    // 手动选中文时日语文本也按中文读
    val forcedZh = VoiceCatalog.resolve("Hayase_Yuuka", "早濑优香", "おはよう、先生", "zh")
    assertEquals("zh", forcedZh.language)
    assertTrue(forcedZh.translate)

    // 凯伊音色只支持日语，选中文时退回自动（仍为日语）
    val keiZh = VoiceCatalog.resolve("Tendou_Kei", "天童凯伊", "老师早上好", "zh")
    assertEquals("ja", keiZh.language)
    assertTrue(keiZh.translate)

    // 内置语言表兜底
    assertEquals(listOf("ja"), VoiceCatalog.supportedLanguages("kei"))
    assertEquals(listOf("zh"), VoiceCatalog.supportedLanguages("rin"))
    assertTrue("zh" in VoiceCatalog.supportedLanguages("yuuka"))
  }

  @Test
  fun previewSelection_usesExplicitVoiceAndDetectsTranslation() {
    val zh = VoiceCatalog.previewSelection("mika", "zh", "老师早上好")
    assertEquals("mika", zh.voice)
    assertEquals("zh", zh.language)
    assertFalse(zh.translate)

    // 日语和中文文本不匹配时开翻译
    val jaFromChinese = VoiceCatalog.previewSelection("kei", "ja", "老师早上好")
    assertEquals("ja", jaFromChinese.language)
    assertTrue(jaFromChinese.translate)

    val zhFromJapanese = VoiceCatalog.previewSelection("mika", "zh", "おはよう、先生")
    assertTrue(zhFromJapanese.translate)

    val ja = VoiceCatalog.previewSelection("mika", "ja", "おはよう、先生")
    assertFalse(ja.translate)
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
  fun splitSentences_splitsByNewlineLines() {
    assertEquals(
      listOf("第一行。", "第二行！"),
      VoiceCatalog.splitSentences("第一行。\n第二行！"),
    )
    // 同一行里的标点不拆
    assertEquals(
      listOf("第一句。第二句！"),
      VoiceCatalog.splitSentences("第一句。第二句！"),
    )
    assertEquals(emptyList<String>(), VoiceCatalog.splitSentences("   "))
    // 纯标点行不送去合成，避免得到无法播放的超短音频
    assertEquals(
      listOf("等一下"),
      VoiceCatalog.splitSentences("？\n等一下"),
    )

    val long = "很长的一句话".repeat(20)
    val parts = VoiceCatalog.splitSentences(long, maxChars = 30)
    assertTrue(parts.size > 1)
    assertTrue(parts.all { it.length <= 30 })
    assertEquals(long, parts.joinToString(""))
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