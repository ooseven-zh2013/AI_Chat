package com.example.learning.tools

/**
 * 极简 HTML → 文本。只求把正文抠出来给模型看，不追求排版正确。
 *
 * 正则处理 HTML 不严谨，但这里输入是不可信的外部页面、输出只喂给模型，
 * 抽错几个标签不影响结果，比引入 jsoup 值得。
 */
object Html {

  private val DROPPED_BLOCKS = Regex("(?is)<(script|style|noscript|svg|iframe|head)[^>]*>.*?</\\1>")
  private val BLOCK_BREAK = Regex("(?i)<(br|hr)\\s*/?>|</(p|div|li|tr|h[1-6]|section|article)>")
  private val TAG = Regex("(?s)<[^>]+>")
  private val MANY_BLANKS = Regex("\n{3,}")
  private val MANY_SPACES = Regex("[ \\t\\u00A0]{2,}")
  private val NUMERIC_ENTITY = Regex("&#(x?)([0-9a-fA-F]+);")

  fun toText(html: String): String {
    var text = html

    text = DROPPED_BLOCKS.replace(text, " ")
    text = BLOCK_BREAK.replace(text, "\n")
    text = TAG.replace(text, "")
    text = decodeEntities(text)

    return text
      .replace('\u00A0', ' ')
      .lines()
      .joinToString("\n") { it.trim() }
      .replace(MANY_SPACES, " ")
      .replace(MANY_BLANKS, "\n\n")
      .trim()
  }

  fun decodeEntities(text: String): String {
    // 先解数字实体，再解命名实体，&amp; 放最后：
    // 否则 &amp;lt; 会被二次解码成 <，把网页里的字面量改坏。
    var result = NUMERIC_ENTITY.replace(text) { match ->
      val (hexFlag, digits) = match.destructured
      val code = digits.toIntOrNull(if (hexFlag.isEmpty()) 10 else 16)

      if (code == null || code <= 0 || code > 0x10FFFF) {
        match.value
      } else {
        String(Character.toChars(code))
      }
    }

    result = result
      .replace("&nbsp;", " ")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace("&apos;", "'")
      .replace("&#39;", "'")
      .replace("&amp;", "&")

    return result
  }
}
