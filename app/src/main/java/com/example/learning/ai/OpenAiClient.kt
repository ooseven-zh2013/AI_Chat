package com.example.learning.ai

import android.content.Context
import com.example.learning.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * OpenAI 兼容接口的客户端。对应 Python 版 llm.py。
 *
 * 有意关掉 OkHttp 的自动重试：一次调用就是一次请求，重不重试交给上层决定，
 * 否则界面会毫无反馈地卡住，重试次数也对不上。
 */
class OpenAiClient(private val config: AiConfig, private val context: Context) {

  private val jsonType = "application/json; charset=utf-8".toMediaType()

  private val http = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false)
    .build()

  @Volatile
  private var streamingCall: Call? = null

  /**
   * 轻量探活：只拉模型列表。不产生 token，也不占生成配额。
   * 对应 Python 版 ping()。
   */
  suspend fun ping(timeoutMs: Long = 10_000): ProbeResult = withContext(Dispatchers.IO) {
    val probe = http.newBuilder()
      .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
      .build()

    val request = Request.Builder()
      .url(config.modelsUrl)
      .header("Authorization", "Bearer ${config.apiKey}")
      .get()
      .build()

    val started = System.nanoTime()

    try {
      probe.newCall(request).execute().use { response ->
        if (response.isSuccessful) {
          val elapsed = (System.nanoTime() - started) / 1_000_000
          ProbeResult(true, context.getString(R.string.connection_ok, elapsed))
        } else {
          val body = response.body?.string()
          ProbeResult(false, ErrorTranslator.forHttp(context, response.code, body).message.orEmpty())
        }
      }
    } catch (error: IOException) {
      ProbeResult(false, ErrorTranslator.describe(context, error))
    }
  }

  /**
   * 拉可用模型列表。对应 Python 版 ping() 里那次 models.list，
   * 但这里把返回的 id 都取出来，给设置页选。
   */
  suspend fun listModels(timeoutMs: Long = 15_000): List<String> = withContext(Dispatchers.IO) {
    val probe = http.newBuilder()
      .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
      .build()

    val request = Request.Builder()
      .url(config.modelsUrl)
      .header("Authorization", "Bearer ${config.apiKey}")
      .get()
      .build()

    probe.newCall(request).execute().use { response ->
      val text = response.body?.string().orEmpty()

      if (!response.isSuccessful) {
        throw ErrorTranslator.forHttp(context, response.code, text)
      }

      val data = try {
        JSONObject(text).optJSONArray("data")
      } catch (error: JSONException) {
        null
      } ?: return@withContext emptyList()

      (0 until data.length()).mapNotNull { index ->
        data.optJSONObject(index)?.optString("id")?.takeIf { it.isNotEmpty() }
      }
    }
  }

  /**
   * 真实发一条最小对话，验证鉴权 / 模型名 / 链路。对应 Python 版 check_api()。
   * 内容不写进任何存档。
   */
  suspend fun chat(
    messages: List<ChatMessage>,
    maxTokens: Int = 16,
    timeoutMs: Long = 30_000,
  ): String = withContext(Dispatchers.IO) {
    val probe = http.newBuilder()
      .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
      .build()

    val body = buildRequestBody(messages, stream = false, maxTokens = maxTokens)

    probe.newCall(buildChatRequest(body)).execute().use { response ->
      val text = response.body?.string().orEmpty()

      if (!response.isSuccessful) {
        throw ErrorTranslator.forHttp(context, response.code, text)
      }

      extractContent(text) ?: throw AiException(
        context.getString(R.string.response_empty_content, text.take(200))
      )
    }
  }

  /**
   * 流式请求，边收边产出事件。
   *
   * 工具调用也是流式下发的：delta.tool_calls 里每个分片带 index，
   * 同一次调用的 id / name / arguments 会被切成好几段，必须按 index 拼起来。
   *
   * 停止方式：调 [cancelStream]。socket 被关掉后，阻塞中的读会抛 IOException，
   * 这里识别成「用户主动停止」并安静结束，不当成错误弹给用户。
   */
  fun streamChat(
    messages: List<ChatMessage>,
    tools: List<ToolSpec> = emptyList(),
  ): Flow<ChatStreamEvent> = flow {
    currentCoroutineContext().ensureActive()

    val call = http.newCall(
      buildChatRequest(buildRequestBody(messages, stream = true, tools = tools))
    )

    streamingCall = call
    currentCoroutineContext().ensureActive()

    val text = StringBuilder()
    val builders = LinkedHashMap<Int, ToolCallBuilder>()

    try {
      call.execute().use { response ->
        if (!response.isSuccessful) {
          throw ErrorTranslator.forHttp(context, response.code, response.body?.string())
        }

        val source = response.body?.source()
          ?: throw AiException(context.getString(R.string.response_body_empty))

        while (currentCoroutineContext().isActive) {
          val line = source.readUtf8Line() ?: break

          // SSE 只认 data: 开头的行；event:、空行、心跳注释全跳过
          if (!line.startsWith("data:")) continue

          val payload = line.removePrefix("data:").trim()

          if (payload.isEmpty()) continue
          if (payload == "[DONE]") break

          val delta = parseDelta(payload) ?: continue

          if (delta.content.isNotEmpty()) {
            text.append(delta.content)
            emit(ChatStreamEvent.Text(delta.content))
          }

          delta.toolDeltas.forEach { fragment ->
            builders.getOrPut(fragment.index) { ToolCallBuilder() }.append(fragment)
          }
        }
      }
    } catch (error: IOException) {
      if (call.isCanceled()) return@flow
      throw error
    } finally {
      if (streamingCall === call) streamingCall = null
    }

    emit(
      ChatStreamEvent.Finished(
        text = text.toString(),
        toolCalls = builders.values.mapNotNull { it.build() },
      )
    )
  }.flowOn(Dispatchers.IO)

  /** 用户点「停止」时调用。关掉 socket，让阻塞中的读立刻返回。 */
  fun cancelStream() {
    streamingCall?.cancel()
  }

  // ==================== 内部 ====================

  /** 一个流式分片里我们关心的部分 */
  private class Delta(
    val content: String,
    val toolDeltas: List<ToolDelta>,
  )

  private class ToolDelta(
    val index: Int,
    val id: String?,
    val name: String?,
    val arguments: String?,
  )

  /** 把同一次工具调用被切碎的分片拼回完整的 ToolCall */
  private class ToolCallBuilder {
    private var id = ""
    private var name = ""
    private val arguments = StringBuilder()

    fun append(fragment: ToolDelta) {
      fragment.id?.takeIf { it.isNotEmpty() }?.let { id = it }
      fragment.name?.takeIf { it.isNotEmpty() }?.let { name = it }
      fragment.arguments?.let { arguments.append(it) }
    }

    fun build(): ToolCall? {
      if (name.isEmpty()) return null

      return ToolCall(
        id = id.ifEmpty { name },
        name = name,
        arguments = arguments.toString().ifEmpty { "{}" },
      )
    }
  }

  private fun buildChatRequest(body: String): Request = Request.Builder()
    .url(config.chatUrl)
    .header("Authorization", "Bearer ${config.apiKey}")
    .header("Accept", "text/event-stream, application/json")
    .post(body.toRequestBody(jsonType))
    .build()

  private fun buildRequestBody(
    messages: List<ChatMessage>,
    stream: Boolean,
    maxTokens: Int? = null,
    tools: List<ToolSpec> = emptyList(),
  ): String {
    val array = JSONArray()

    messages.forEach { array.put(it.toJson()) }

    return JSONObject()
      .put("model", config.model)
      .put("messages", array)
      .put("stream", stream)
      .apply {
        if (maxTokens != null) put("max_tokens", maxTokens)
        if (tools.isNotEmpty()) {
          put("tools", JSONArray().apply { tools.forEach { put(it.toJson()) } })
        }
      }
      .toString()
  }

  /** 非流式：choices[0].message.content */
  private fun extractContent(raw: String): String? = try {
    val message = JSONObject(raw)
      .optJSONArray("choices")
      ?.optJSONObject(0)
      ?.optJSONObject("message")
      ?: return null

    if (message.isNull("content")) null else message.optString("content").takeIf { it.isNotEmpty() }
  } catch (error: JSONException) {
    null
  }

  /** 流式分片：content + 可能存在的 tool_calls 片段 */
  private fun parseDelta(payload: String): Delta? = try {
    val choices = JSONObject(payload).optJSONArray("choices")

    val delta = if (choices == null || choices.length() == 0) {
      null
    } else {
      choices.optJSONObject(0)?.optJSONObject("delta")
    }

    if (delta == null) {
      null
    } else {
      val content = if (delta.isNull("content")) "" else delta.optString("content")

      val calls = delta.optJSONArray("tool_calls")
      val fragments = if (calls == null) {
        emptyList()
      } else {
        (0 until calls.length()).mapNotNull { indexInArray ->
          val item = calls.optJSONObject(indexInArray) ?: return@mapNotNull null
          val function = item.optJSONObject("function")

          ToolDelta(
            index = item.optInt("index", indexInArray),
            id = item.optString("id").takeIf { it.isNotEmpty() },
            name = function?.optString("name")?.takeIf { it.isNotEmpty() },
            arguments = function?.optString("arguments")?.takeIf { it.isNotEmpty() },
          )
        }
      }

      if (content.isEmpty() && fragments.isEmpty()) null else Delta(content, fragments)
    }
  } catch (error: JSONException) {
    null
  }
}
