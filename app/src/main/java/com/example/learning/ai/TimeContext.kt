package com.example.learning.ai

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * 每次请求前注入的「当前时间」上下文。
 *
 * 为什么用 system 而不是 tool：
 * OpenAI 协议要求 role="tool" 的消息必须跟在一条带 tool_calls 的 assistant 后面，
 * 没有配对就单独发一条 tool，多数服务端会直接 400。system 是最兼容的做法。
 *
 * 这条消息只加在请求副本里，不写进存档 —— 否则每次打开都会多出一条没用的记录。
 */
object TimeContext {

  private val WEEKDAYS = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

  fun message(now: Date = Date(), zone: TimeZone = TimeZone.getDefault()): ChatMessage {
    val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
      timeZone = zone
    }

    val calendar = Calendar.getInstance(zone, Locale.US).apply { time = now }

    val weekday = WEEKDAYS[calendar.get(Calendar.DAY_OF_WEEK) - 1]

    val offsetMinutes = zone.getOffset(now.time) / 60_000
    val sign = if (offsetMinutes < 0) '-' else '+'
    val absMinutes = abs(offsetMinutes)
    val offset = String.format(
      Locale.US,
      "GMT%c%02d:%02d",
      sign,
      absMinutes / 60,
      absMinutes % 60,
    )

    return ChatMessage.system(
      "[系统上下文] 当前时间：${timeFormat.format(now)}（$weekday），" +
        "时区 ${zone.id}（$offset）。" +
        "对话里涉及「现在」「今天」「刚才」这类相对时间时，以这条为准。"
    )
  }

  /**
   * 插在最后一条 user 消息之前。
   *
   * 放这个位置有两个理由：
   * 1. 它是「这次请求的」上下文，贴着最新一轮最合理；
   * 2. 前缀（人格卡 + 历史）保持不变，支持 prefix cache 的服务端还能命中缓存；
   *    要是插在 system 后面，整段前缀每次都变，缓存全废。
   */
  fun inject(messages: List<ChatMessage>): List<ChatMessage> {
    if (messages.isEmpty()) return messages

    val insertAt = messages.indexOfLast { it.role == ChatMessage.USER }
    val context = message()

    if (insertAt < 0) return messages + context

    return buildList {
      addAll(messages.subList(0, insertAt))
      add(context)
      addAll(messages.subList(insertAt, messages.size))
    }
  }
}
