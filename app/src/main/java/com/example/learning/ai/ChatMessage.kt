package com.example.learning.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * 一条对话消息，字段名和 OpenAI 接口一致。
 *
 * 工具相关的两条：
 * - assistant 带 [toolCalls]：模型说「我要调这些工具」，content 可能为空
 * - tool 带 [toolCallId]：工具的执行结果，必须能对上某次调用
 */
data class ChatMessage(
  val role: String,
  val content: String = "",
  val toolCalls: List<ToolCall> = emptyList(),
  val toolCallId: String? = null,
) {

  fun toJson(): JSONObject = JSONObject().apply {
    put("role", role)

    if (toolCalls.isEmpty()) {
      put("content", content)
    } else {
      // 带 tool_calls 的 assistant 消息，content 允许为 null
      put("content", if (content.isEmpty()) JSONObject.NULL else content)
      put("tool_calls", JSONArray().apply { toolCalls.forEach { put(it.toJson()) } })
    }

    toolCallId?.let { put("tool_call_id", it) }
  }

  companion object {
    const val SYSTEM = "system"
    const val USER = "user"
    const val ASSISTANT = "assistant"
    const val TOOL = "tool"

    fun system(content: String) = ChatMessage(SYSTEM, content)

    fun user(content: String) = ChatMessage(USER, content)

    fun assistant(content: String) = ChatMessage(ASSISTANT, content)
  }
}
