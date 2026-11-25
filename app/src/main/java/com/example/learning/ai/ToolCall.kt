package com.example.learning.ai

import org.json.JSONObject

/** 一次工具调用请求，字段名和 OpenAI 接口一致 */
data class ToolCall(
  val id: String,
  val name: String,
  val arguments: String,
) {
  fun toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("type", "function")
    .put("function", JSONObject().put("name", name).put("arguments", arguments))
}

/** 工具声明，发给模型看的那份 */
data class ToolSpec(
  val name: String,
  val description: String,
  val parameters: JSONObject,
) {
  fun toJson(): JSONObject = JSONObject()
    .put("type", "function")
    .put(
      "function",
      JSONObject()
        .put("name", name)
        .put("description", description)
        .put("parameters", parameters)
    )
}

/** 流式返回的事件：文本增量，或者整轮结束 */
sealed interface ChatStreamEvent {
  data class Text(val value: String) : ChatStreamEvent

  /** [toolCalls] 非空表示这一轮模型要求调工具，[text] 可能为空 */
  data class Finished(val text: String, val toolCalls: List<ToolCall>) : ChatStreamEvent
}
