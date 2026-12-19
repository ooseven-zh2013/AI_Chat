package com.example.learning.voice

import com.example.learning.ai.ErrorTranslator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** 蔚蓝陪伴语音服务调用失败，message 已是可直接展示的中文 */
class VoiceException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class VoiceInfo(
  val id: String,
  val name: String,
  val languages: List<String>,
)

private fun describeVoiceError(error: Throwable): String = when (error) {
  is VoiceException -> error.message.orEmpty()
  else -> ErrorTranslator.describe(error)
}

/**
 * 蔚蓝陪伴 TTS 客户端。
 *
 * 文档：https://platform.weilanpeiban.com/docs
 * 根地址 https://api.weilanpeiban.com，鉴权 Bearer 平台 API key。
 * 语音合成 POST /v1/audio/speech，音色列表 GET /v1/voices（公开）。
 */
class VoiceClient(private val apiKey: String) {

  private val jsonType = "application/json; charset=utf-8".toMediaType()

  private val http = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(90, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false)
    .build()

  suspend fun listVoices(): List<VoiceInfo> = withContext(Dispatchers.IO) {
    val request = Request.Builder()
      .url("$BASE_URL/v1/voices?limit=100")
      .get()
      .build()

    http.newCall(request).execute().use { response ->
      val text = response.body?.string().orEmpty()

      if (!response.isSuccessful) {
        throw VoiceException(parseError(text, response.code))
      }

      val data = try {
        JSONObject(text).optJSONArray("data")
      } catch (error: JSONException) {
        null
      } ?: return@withContext emptyList()

      (0 until data.length()).mapNotNull { index ->
        val item = data.optJSONObject(index) ?: return@mapNotNull null
        val id = item.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val name = item.optString("name").takeIf { it.isNotEmpty() } ?: id
        val languages = item.optJSONArray("languages")?.let { array ->
          (0 until array.length()).mapNotNull { array.optString(it).takeIf { s -> s.isNotEmpty() } }
        } ?: emptyList()

        VoiceInfo(id, name, languages)
      }
    }
  }

  /** 合成一段文本（≤1000 字），返回 mp3 字节。cache=true 时命中服务端缓存不计额度。 */
  suspend fun synthesize(text: String, voice: String): ByteArray = withContext(Dispatchers.IO) {
    val payload = JSONObject()
      .put("input", text)
      .put("voice", voice)
      .put("response_format", "mp3")
      .put("cache", true)

    val request = Request.Builder()
      .url("$BASE_URL/v1/audio/speech")
      .header("Authorization", "Bearer $apiKey")
      .post(payload.toString().toRequestBody(jsonType))
      .build()

    http.newCall(request).execute().use { response ->
      val body = response.body

      if (!response.isSuccessful) {
        throw VoiceException(parseError(body?.string().orEmpty(), response.code))
      }

      body?.bytes() ?: throw VoiceException("语音服务返回了空响应")
    }
  }

  private fun parseError(body: String, code: Int): String {
    val message = try {
      JSONObject(body).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
    } catch (error: JSONException) {
      null
    }

    return message ?: "语音服务请求失败（HTTP $code）"
  }

  companion object {
    const val BASE_URL = "https://api.weilanpeiban.com"
    const val MAX_CHUNK_CHARS = 1000
  }
}

/** 人格卡角色 → 默认音色（设置里没指定音色时用） */
object VoiceCatalog {

  private val ROLE_VOICES = mapOf(
    "Hayase_Yuuka" to "yuuka",
    "Sorasaki_Hina" to "hina",
    "Tendou_Aris" to "alice",
  )

  fun resolveVoice(role: String, configured: String): String =
    configured.trim().ifEmpty { ROLE_VOICES[role].orEmpty() }

  /** 去掉模型回复里的 Markdown 噪音，避免朗读出星号和反引号 */
  fun clean(text: String): String {
    var result = text

    result = Regex("(?s)```.*?```").replace(result, " ")
    result = Regex("!\\[[^]]*\\]\\([^)]*\\)").replace(result, " ")
    result = Regex("\\[[^]]*\\]\\([^)]*\\)").replace(result) { it.value.substringAfter('[').substringBefore(']') }
    result = result.replace(Regex("[*`#>_~]"), "")

    return result.lines()
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .joinToString("\n")
  }

  /**
   * 按标点切成 ≤ maxChars 的块。
   * 接口单次上限 1000 字，超长回复必须分段合成再顺序播放。
   */
  fun splitText(raw: String, maxChars: Int = VoiceClient.MAX_CHUNK_CHARS): List<String> {
    val text = raw.trim()

    if (text.isEmpty()) return emptyList()
    if (text.length <= maxChars) return listOf(text)

    val sentences = Regex("[^。！？!?…\\n]+[。！？!?…\\n]*")
      .findAll(text)
      .map { it.value.trim() }
      .filter { it.isNotEmpty() }
      .toList()
      .ifEmpty { listOf(text) }

    val chunks = mutableListOf<String>()
    val current = StringBuilder()

    fun flush() {
      val chunk = current.toString().trim()
      if (chunk.isNotEmpty()) chunks.add(chunk)
      current.clear()
    }

    for (sentence in sentences) {
      if (sentence.length > maxChars) {
        flush()
        var start = 0
        while (start < sentence.length) {
          val end = minOf(start + maxChars, sentence.length)
          val part = sentence.substring(start, end).trim()
          if (part.isNotEmpty()) chunks.add(part)
          start = end
        }
        continue
      }

      if (current.length + sentence.length > maxChars) flush()
      current.append(sentence)
    }

    flush()
    return chunks
  }

  /**
   * 把整段文本合成到缓存目录，返回按顺序排列的 mp3 文件。
   * 命中本地缓存直接复用（文本 + 音色相同），不重复请求。
   */
  suspend fun synthesizeAll(context: android.content.Context, apiKey: String, voice: String, text: String): List<File> {
    val chunks = splitText(clean(text))

    if (chunks.isEmpty()) throw VoiceException("没有可朗读的文字")

    val client = VoiceClient(apiKey)
    val dir = File(context.cacheDir, "tts").apply { mkdirs() }
    val safeVoice = voice.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifEmpty { "voice" }

    return chunks.map { chunk ->
      val name = safeVoice + "_" + Integer.toHexString((voice + "|" + chunk).hashCode()) + "_" + chunk.length + ".mp3"
      val file = File(dir, name)

      if (file.isFile && file.length() > 0) {
        file
      } else {
        val bytes = client.synthesize(chunk, voice)

        if (bytes.isEmpty()) throw VoiceException("语音服务返回了空音频")

        val temp = File(dir, file.name + ".tmp")
        temp.writeBytes(bytes)

        if (!temp.renameTo(file)) {
          file.delete()
          temp.renameTo(file)
        }

        file
      }
    }
  }

  fun describe(error: Throwable): String = describeVoiceError(error)
}
