package com.example.learning.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

class TimeContextTest {

  private fun utcDate(year: Int, month: Int, day: Int, hour: Int, minute: Int): Date =
    Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
      clear()
      set(year, month, day, hour, minute, 0)
    }.time

  @Test
  fun message_formatsTimeWeekdayAndPositiveOffset() {
    val now = utcDate(2026, Calendar.DECEMBER, 19, 12, 0)

    val message = TimeContext.message(now, TimeZone.getTimeZone("Asia/Shanghai"))

    assertEquals(ChatMessage.SYSTEM, message.role)
    assertTrue(message.content.contains("2026-12-19 20:00:00"))
    assertTrue(message.content.contains("周六"))
    assertTrue(message.content.contains("GMT+08:00"))
  }

  @Test
  fun message_formatsNegativeOffset() {
    val now = utcDate(2026, Calendar.DECEMBER, 19, 12, 0)

    val message = TimeContext.message(now, TimeZone.getTimeZone("GMT-03:30"))

    assertTrue(message.content.contains("2026-12-19 08:30:00"))
    assertTrue(message.content.contains("周六"))
    assertTrue(message.content.contains("GMT-03:30"))
  }

  @Test
  fun inject_insertsContextBeforeLastUserMessage() {
    val original = listOf(
      ChatMessage.system("sys"),
      ChatMessage.user("u1"),
      ChatMessage.assistant("a1"),
      ChatMessage.user("u2"),
    )

    val injected = TimeContext.inject(original)

    assertEquals(5, injected.size)
    assertEquals(listOf("sys", "u1", "a1"), injected.take(3).map { it.content })
    assertEquals(ChatMessage.SYSTEM, injected[3].role)
    assertTrue(injected[3].content.startsWith("[系统上下文]"))
    assertEquals("u2", injected[4].content)
  }

  @Test
  fun inject_appendsContextWhenNoUserMessage() {
    assertEquals(emptyList<ChatMessage>(), TimeContext.inject(emptyList()))

    val injected = TimeContext.inject(listOf(ChatMessage.system("sys"), ChatMessage.assistant("a")))

    assertEquals(3, injected.size)
    assertEquals(ChatMessage.SYSTEM, injected.last().role)
    assertTrue(injected.last().content.startsWith("[系统上下文]"))
  }
}
