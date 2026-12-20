package com.example.aichat.voice

import android.content.Context
import com.example.aichat.R
import com.example.aichat.ai.ErrorTranslator
import kotlinx.coroutines.CancellationException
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

private fun describeVoiceError(context: Context, error: Throwable): String = when (error) {
  is VoiceException -> error.message.orEmpty()
  else -> ErrorTranslator.describe(context, error)
}

/**
 * 蔚蓝陪伴 TTS 客户端。
 *
 * 文档：https://platform.weilanpeiban.com/docs
 * 根地址 https://api.weilanpeiban.com，鉴权 Bearer 平台 API key。
 * 语音合成 POST /v1/audio/speech，音色列表 GET /v1/voices（公开）。
 */
class VoiceClient(private val apiKey: String, private val context: Context) {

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
  suspend fun synthesize(
    text: String,
    voice: String,
    language: String? = null,
    translate: Boolean = false,
  ): ByteArray = withContext(Dispatchers.IO) {
    val payload = JSONObject()
      .put("input", text)
      .put("voice", voice)
      .put("response_format", "mp3")
      .put("cache", true)
      .apply {
        if (!language.isNullOrBlank()) put("language", language)
        if (translate) put("translate", true)
      }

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

      body?.bytes() ?: throw VoiceException(context.getString(R.string.voice_empty_response))
    }
  }

  private fun parseError(body: String, code: Int): String {
    val message = try {
      JSONObject(body).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
    } catch (error: JSONException) {
      null
    }

    return message ?: context.getString(R.string.voice_http_failed, code)
  }

  companion object {
    const val BASE_URL = "https://api.weilanpeiban.com"
    const val MAX_CHUNK_CHARS = 1000
  }
}

/** 一次朗读的合成计划：按句切好，并映射到本地缓存文件 */
class SpeechPlan internal constructor(
  val sentences: List<String>,
  /** 每个朗读单位属于界面上的第几个气泡（按 \n 拆出来的行号，从 0 开始） */
  val bubbleIndices: List<Int>,
  val files: List<File>,
  val voice: String,
  val language: String,
  val translate: Boolean,
  internal val dir: File,
)

/** 人格卡角色 → 默认音色（设置里没指定音色时用） */
object VoiceCatalog {

  /** 人格卡角色名 → 平台音色 ID（优先精确映射） */
  private val ROLE_VOICES = mapOf(
    "Hayase_Yuuka" to "yuuka",
    "Sorasaki_Hina" to "hina",
    "Tendou_Aris" to "alice",
    "Tendou_Kei" to "kei",
    // 三一综合学园
    "Misono_Mika" to "mika",
    "Yurizono_Seia" to "seia",
    "Kirifuji_Nagisa" to "nagisa",
    "Shirasu_Azusa" to "azusa",
    "Shimoe_Koharu" to "koharu",
    "Urawa_Hanako" to "hanako",
    "Ajitani_Hifumi" to "hifumi",
    "Aomori_Mine" to "mine",
    "Washimi_Serina" to "serina",
    "Iochi_Mari" to "mari",
    "Uzawa_Reisa" to "reisa",
    "Nakamasa_Ichika" to "ichika",
    "Koseki_Ui" to "ui",
    "Yutori_Natsu" to "natsu",
    // 格黑娜学园
    "Hinomiya_Chinatsu" to "chinatsu",
    "Amau_Ako" to "ako",
    "Rikuhachima_Aru" to "aru",
    "Onikata_Kayoko" to "kayoko",
    "Igusa_Haruka" to "haruka",
    "Natsume_Iroha" to "iroha",
    "Hanuma_Makoto" to "zhenqin",
    "Motomiya_Chiaki" to "qianming",
    // 阿拜多斯
    "Takanashi_Hoshino" to "hoshino",
    "Sunaookami_Shiroko" to "shiroko",
    "Kuromi_Serika" to "serika",
  )

  /** 角色后缀 / 常见写法 → 平台音色 ID（给以后新增的人格卡自动识别用） */
  private val ALIASES = mapOf(
    "aris" to "alice",
    "yuka" to "yuuka",
    "shiroko_terror" to "shiroko-terror",
  )

  private val VOICE_IDS = setOf(
    "yuuka", "shiroko", "hina", "alice", "mika", "hoshino", "koyuki", "noa",
    "arona", "plana", "miyu", "seia", "aru", "shiroko-terror", "fubuki", "kisaki",
    "miyako", "karin", "hanako", "kayoko", "kanna", "kei", "rio", "rin", "reisa",
    "midori", "mari", "meidai", "mine", "misaki", "asuna", "neru", "qianming",
    "qianshi", "akane", "serina", "serika", "hifumi", "riju", "wakamo", "saori",
    "toki", "momoi", "natsu", "koharu", "chinatsu", "saki", "atsuko", "ako",
    "haruka", "ichika", "iroha", "ui", "yuzu", "maki", "zhenqin", "nagisa", "azusa",
  )

  private val VOICE_NAMES = mapOf(
    "优香" to "yuuka", "白子" to "shiroko", "日奈" to "hina", "爱丽丝" to "alice",
    "未花" to "mika", "星野" to "hoshino", "小雪" to "koyuki", "诺亚" to "noa",
    "阿洛娜" to "arona", "普拉娜" to "plana", "美游" to "miyu", "圣娅" to "seia",
    "爱露" to "aru", "宫子" to "miyako", "花凛" to "karin", "花子" to "hanako",
    "佳代子" to "kayoko", "康娜" to "kanna", "柯伊" to "kei", "莉音" to "rio",
    "凛" to "rin", "玲纱" to "reisa", "绿" to "midori", "玛丽" to "mari",
    "美代" to "meidai", "美弥" to "mine", "美咲" to "misaki", "明日奈" to "asuna",
    "妮禄" to "neru", "千明" to "qianming", "千世" to "qianshi", "茜" to "akane",
    "芹娜" to "serina", "芹香" to "serika", "日富美" to "hifumi", "日鞠" to "riju",
    "若藻" to "wakamo", "纱织" to "saori", "时" to "toki", "桃井" to "momoi",
    "夏" to "natsu", "小春" to "koharu", "小钩晴" to "chinatsu", "咲" to "saki",
    "亚津子" to "atsuko", "亚子" to "ako", "遥香" to "haruka", "一花" to "ichika",
    "伊吕波" to "iroha", "忧" to "ui", "柚子" to "yuzu", "真纪" to "maki",
    "真琴" to "zhenqin", "渚" to "nagisa", "梓" to "azusa",
  )

  /** 平台 /v1/voices 返回的各音色支持语言（内置兜底，运行时可用 listVoices 刷新） */
  private val VOICE_LANGUAGES = mapOf(
    "yuuka" to listOf("zh", "ja"), "shiroko" to listOf("zh", "ja"), "hina" to listOf("zh", "ja"),
    "alice" to listOf("zh", "ja"), "mika" to listOf("zh", "ja"), "hoshino" to listOf("zh", "ja"),
    "koyuki" to listOf("zh", "ja"), "noa" to listOf("zh", "ja"), "arona" to listOf("zh", "ja"),
    "plana" to listOf("zh", "ja"), "miyu" to listOf("zh", "ja"), "seia" to listOf("zh", "ja"),
    "aru" to listOf("ja"), "shiroko-terror" to listOf("ja"), "fubuki" to listOf("ja"),
    "kisaki" to listOf("ja"), "miyako" to listOf("zh", "ja"), "karin" to listOf("zh", "ja"),
    "hanako" to listOf("ja"), "kayoko" to listOf("zh", "ja"), "kanna" to listOf("ja"),
    "kei" to listOf("ja"), "rio" to listOf("ja"), "rin" to listOf("zh"),
    "reisa" to listOf("ja"), "midori" to listOf("zh", "ja"), "mari" to listOf("ja"),
    "meidai" to listOf("ja"), "mine" to listOf("ja"), "misaki" to listOf("zh", "ja"),
    "asuna" to listOf("ja"), "neru" to listOf("ja"), "qianming" to listOf("ja"),
    "qianshi" to listOf("ja"), "akane" to listOf("ja"), "serina" to listOf("zh", "ja"),
    "serika" to listOf("ja"), "hifumi" to listOf("ja"), "riju" to listOf("ja"),
    "wakamo" to listOf("ja"), "saori" to listOf("ja"), "toki" to listOf("ja"),
    "momoi" to listOf("zh", "ja"), "natsu" to listOf("ja"), "koharu" to listOf("ja"),
    "chinatsu" to listOf("zh", "ja"), "saki" to listOf("ja"), "atsuko" to listOf("zh", "ja"),
    "ako" to listOf("ja"), "haruka" to listOf("ja"), "ichika" to listOf("ja"),
    "iroha" to listOf("zh", "ja"), "ui" to listOf("zh", "ja"), "yuzu" to listOf("zh", "ja"),
    "maki" to listOf("zh", "ja"), "zhenqin" to listOf("ja"), "nagisa" to listOf("zh", "ja"),
    "azusa" to listOf("ja"),
  )

  /** 运行时从 /v1/voices 探测到的最新语言表，优先于内置兜底 */
  private val remoteLanguages = mutableMapOf<String, List<String>>()

  private const val DEFAULT_VOICE = "yuuka"

  private val KANA = Regex("[\\u3040-\\u30FF]")

  data class Selection(
    val voice: String,
    val language: String,
    val translate: Boolean,
  )

  /** 自动探测所有音色支持的语言，更新内存表后返回指定音色的语言列表 */
  suspend fun detectLanguages(
    context: android.content.Context,
    apiKey: String,
    role: String,
    title: String = "",
  ): List<String> {
    try {
      val voices = VoiceClient(apiKey, context).listVoices()

      if (voices.isNotEmpty()) {
        synchronized(remoteLanguages) {
          remoteLanguages.clear()
          voices.forEach { voice ->
            if (voice.languages.isNotEmpty()) remoteLanguages[voice.id] = voice.languages
          }
        }
      }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (_: Exception) {
      // 探测失败就用内置表兜底，不影响朗读
    }

    return supportedLanguages(resolveVoice(role, title))
  }

  /** 某个音色支持的语言；优先用探测结果，没有就用内置表 */
  fun supportedLanguages(voice: String): List<String> = synchronized(remoteLanguages) {
    remoteLanguages[voice]?.takeIf { it.isNotEmpty() }
  } ?: VOICE_LANGUAGES[voice]?.takeIf { it.isNotEmpty() } ?: listOf("zh", "ja")

  /** 按人格卡角色名 / 中文名自动选音色；识别不了就用默认音色兜底 */
  fun resolveVoice(role: String, title: String = ""): String {
    ROLE_VOICES[role]?.let { return it }

    val suffix = role.substringAfterLast('_').lowercase()
    if (suffix in VOICE_IDS) return suffix
    ALIASES[suffix]?.let { return it }

    val cleanTitle = title.trim()
    if (cleanTitle.isNotEmpty()) {
      VOICE_NAMES.entries
        .filter { cleanTitle.contains(it.key) }
        .maxByOrNull { it.key.length }
        ?.let { return it.value }
    }

    return DEFAULT_VOICE
  }

  /**
   * 选音色并决定语言：
   * - 用户选了语言且当前音色支持 → 直接用该语言
   * - 否则自动探测：音色只支持一种语言就用它；支持多语言时按回复里有没有假名判断
   * - 文本和所选语言的文字不一致时打开 translate，让平台先翻译再合成
   */
  fun resolve(
    role: String,
    title: String,
    text: String,
    preferredLanguage: String = "",
    supported: List<String>? = null,
  ): Selection {
    val voice = resolveVoice(role, title)
    val isKana = KANA.containsMatchIn(text)
    val available = (supported ?: supportedLanguages(voice)).filter { it.isNotBlank() }
    val preferred = preferredLanguage.trim().lowercase()
    val chosen = preferred.takeIf { it.isNotEmpty() && it != "auto" && it in available }

    val language = chosen ?: when {
      available.size == 1 -> available.first()
      isKana && "ja" in available -> "ja"
      "zh" in available -> "zh"
      available.isNotEmpty() -> available.first()
      else -> "zh"
    }

    val translate = when (language) {
      "ja" -> !isKana
      "zh" -> isKana
      else -> false
    }

    return Selection(voice, language, translate)
  }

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

  /** 按 \n 拆成气泡行：和界面上拆气泡的规则一致（空行丢掉） */
  private fun splitSpeechLines(raw: String): List<String> =
    raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

  /**
   * 只有标点/符号的行（如单独一个「？」「……」）不送去合成：
   * 平台会返回极短的无效音频（几十毫秒），部分设备的 MediaPlayer 直接报播放失败。
   */
  private fun isSpeakable(text: String): Boolean = text.any { it.isLetterOrDigit() }

  /**
   * 按换行切分朗读单位：一行（一个气泡）算一句，同一行里的句号不再拆开。
   * 单行超过接口上限时再硬切，保证每次请求都不超长。
   */
  fun splitSentences(raw: String, maxChars: Int = VoiceClient.MAX_CHUNK_CHARS): List<String> {
    val result = mutableListOf<String>()

    for (line in splitSpeechLines(raw)) {
      if (!isSpeakable(line)) continue

      if (line.length <= maxChars) {
        result.add(line)
        continue
      }

      var start = 0
      while (start < line.length) {
        val end = minOf(start + maxChars, line.length)
        val part = line.substring(start, end).trim()
        if (part.isNotEmpty() && isSpeakable(part)) result.add(part)
        start = end
      }
    }

    return result
  }

  /** 生成朗读计划：按 \n 行切分、选音色、算出每句对应的缓存文件（不发起网络请求） */
  fun prepareSpeech(
    context: android.content.Context,
    role: String,
    title: String,
    text: String,
    preferredLanguage: String = "",
    supported: List<String>? = null,
  ): SpeechPlan {
    val cleaned = clean(text)
    return buildPlan(context, cleaned, resolve(role, title, cleaned, preferredLanguage, supported))
  }

  /**
   * 试听工具用：按指定音色和语言生成朗读计划（不随角色变化）。
   * 文本文字和所选语言不一致时自动开翻译，和聊天朗读的规则一致。
   */
  fun preparePreview(
    context: android.content.Context,
    text: String,
    voice: String,
    language: String,
  ): SpeechPlan {
    val cleaned = clean(text)
    return buildPlan(context, cleaned, previewSelection(voice, language, cleaned))
  }

  internal fun previewSelection(voice: String, language: String, text: String): Selection {
    val isKana = KANA.containsMatchIn(text)
    val translate = when (language) {
      "ja" -> !isKana
      "zh" -> isKana
      else -> false
    }
    return Selection(voice, language, translate)
  }

  /** 按 \n 行切分文本并映射到本地缓存文件（不发起网络请求） */
  private fun buildPlan(context: android.content.Context, cleaned: String, selection: Selection): SpeechPlan {
    val lines = splitSpeechLines(cleaned)

    if (lines.isEmpty()) throw VoiceException(context.getString(R.string.voice_no_text))

    val sentences = mutableListOf<String>()
    val bubbleIndices = mutableListOf<Int>()

    lines.forEachIndexed { bubbleIndex, line ->
      // 纯标点行只显示不朗读，跳过但要保留它的气泡序号
      if (!isSpeakable(line)) return@forEachIndexed

      var start = 0
      while (start < line.length) {
        val end = minOf(start + VoiceClient.MAX_CHUNK_CHARS, line.length)
        val part = line.substring(start, end).trim()
        if (part.isNotEmpty() && isSpeakable(part)) {
          sentences.add(part)
          bubbleIndices.add(bubbleIndex)
        }
        start = end
      }
    }

    if (sentences.isEmpty()) throw VoiceException(context.getString(R.string.voice_no_text))

    // 用 filesDir 而不是 cacheDir：系统清缓存时不会把朗读结果一起清掉
    val dir = File(context.filesDir, "tts").apply { mkdirs() }
    val safeVoice = selection.voice.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifEmpty { "voice" }

    val files = sentences.map { sentence ->
      val key = selection.voice + "|" + selection.language + "|" + selection.translate + "|" + sentence
      val name = safeVoice + "_" + Integer.toHexString(key.hashCode()) + "_" + sentence.length + ".mp3"
      File(dir, name)
    }

    return SpeechPlan(sentences, bubbleIndices, files, selection.voice, selection.language, selection.translate, dir)
  }

  /** 取第 [index] 句的音频文件：本地命中缓存直接用，否则请求接口并落盘 */
  suspend fun ensureSentence(
    context: android.content.Context,
    client: VoiceClient,
    plan: SpeechPlan,
    index: Int,
  ): File {
    val file = plan.files[index]

    if (file.isFile && file.length() > 0) return file

    val bytes = client.synthesize(plan.sentences[index], plan.voice, plan.language, plan.translate)

    if (bytes.isEmpty()) throw VoiceException(context.getString(R.string.voice_empty_audio))

    val temp = File(plan.dir, file.name + ".tmp")
    temp.writeBytes(bytes)

    if (!temp.renameTo(file)) {
      file.delete()
      temp.renameTo(file)
    }

    return file
  }

  /**
   * 把整段文本合成到缓存目录，返回按顺序排列的 mp3 文件。
   * 音色和语言由角色自动识别；命中本地缓存直接复用。
   */
  suspend fun synthesizeAll(
    context: android.content.Context,
    apiKey: String,
    role: String,
    title: String,
    text: String,
    preferredLanguage: String = "",
    supported: List<String>? = null,
  ): List<File> {
    val plan = prepareSpeech(context, role, title, text, preferredLanguage, supported)
    val client = VoiceClient(apiKey, context)

    for (index in plan.sentences.indices) {
      ensureSentence(context, client, plan, index)
    }

    prune(plan)
    return plan.files
  }

  /** 清理持久缓存，保留这次朗读计划用到的文件 */
  fun prune(plan: SpeechPlan) {
    pruneCache(plan.dir, plan.files.map { it.name }.toSet())
  }

  /** 持久缓存上限，超出就按最久未使用删掉旧的 mp3（正在用的本次文件不删） */
  private const val MAX_CACHE_BYTES = 60L * 1024 * 1024

  private fun pruneCache(dir: File, keep: Set<String>) {
    val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".mp3") }
      ?.sortedBy { it.lastModified() }
      ?: return

    var total = files.sumOf { it.length() }

    for (file in files) {
      if (total <= MAX_CACHE_BYTES) break
      if (file.name in keep) continue
      val size = file.length()
      if (file.delete()) total -= size
    }
  }

  fun describe(context: Context, error: Throwable): String = describeVoiceError(context, error)
}
