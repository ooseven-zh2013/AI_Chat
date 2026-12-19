package com.example.learning.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * 两个联网工具的实现。
 *
 * 选 Bing 不选 DuckDuckGo 的原因：实测本机网络访问 html.duckduckgo.com 走代理直接 502，
 * 而 bing.com 会 302 到 cn.bing.com 并正常返回结果，不需要任何 API Key。
 */
object WebTools {

  private const val UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

  private const val MAX_SEARCH_RESULTS = 6
  private const val MAX_FETCH_BYTES = 600_000L
  private const val MAX_TEXT_CHARS = 6_000
  private const val MAX_REDIRECTS = 5

  /** 连接时也走 UrlGuard 校验，防止解析到内网地址（DNS rebinding / 特殊域名） */
  private val guardedDns = object : Dns {
    override fun lookup(hostname: String): List<InetAddress> = try {
      UrlGuard.resolve(hostname)
    } catch (error: ToolException) {
      throw UnknownHostException(error.message)
    }
  }

  private val http = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .callTimeout(25, TimeUnit.SECONDS)
    .followRedirects(true)
    .followSslRedirects(true)
    .dns(guardedDns)
    .build()

  /** 抓网页单独用一个不自动跟跳转的客户端：每一跳都要过 UrlGuard，防止 302 到内网 */
  private val fetchHttp = http.newBuilder()
    .followRedirects(false)
    .followSslRedirects(false)
    .build()

  private val RESULT_BLOCK = Regex("<li[^>]*class=\"[^\"]*\\bb_algo\\b[^\"]*\"")
  private val HEADING = Regex("(?s)<h2[^>]*>(.*?)</h2>")
  private val LINK = Regex("(?s)<a[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>")
  private val SNIPPET = Regex("(?s)<p[^>]*>(.*?)</p>")
  private val TAG = Regex("(?s)<[^>]+>")

  suspend fun search(query: String): String = withContext(Dispatchers.IO) {
    val url = "https://cn.bing.com/search".toHttpUrl().newBuilder()
      .addQueryParameter("q", query)
      .addQueryParameter("setlang", "zh-Hans")
      .build()

    val request = Request.Builder()
      .url(url)
      .header("User-Agent", UA)
      .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
      .get()
      .build()

    val html = http.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        throw ToolException("搜索失败：HTTP ${response.code}")
      }
      readCapped(response.body, MAX_FETCH_BYTES)
    }

    val results = parseBing(html)

    if (results.isEmpty()) {
      "没有搜到结果（查询：$query）。可以换个关键词，或者用 web_fetch 直接打开已知网址。"
    } else {
      results.joinToString("\n\n")
    }
  }

  suspend fun fetch(rawUrl: String): String = withContext(Dispatchers.IO) {
    var url = UrlGuard.check(rawUrl)
    var hops = 0

    while (true) {
      val request = Request.Builder()
        .url(url)
        .header("User-Agent", UA)
        .header("Accept", "text/html,application/xhtml+xml,text/plain,application/json;q=0.9,*/*;q=0.8")
        .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        .get()
        .build()

      var nextUrl: HttpUrl? = null

      fetchHttp.newCall(request).execute().use { response ->
        if (response.isRedirect) {
          if (++hops > MAX_REDIRECTS) {
            throw ToolException("重定向次数过多")
          }

          val location = response.header("Location")
            ?: throw ToolException("重定向缺少目标地址")

          val resolved = url.resolve(location)
            ?: throw ToolException("无法解析重定向地址：$location")

          nextUrl = UrlGuard.check(resolved.toString())
          return@use
        }

        if (!response.isSuccessful) {
          throw ToolException("打开网页失败：HTTP ${response.code}")
        }

        val body = response.body ?: throw ToolException("响应为空")

        val type = body.contentType()?.let { "${it.type}/${it.subtype}" }.orEmpty()

        val textual = type.startsWith("text/") ||
          type.contains("json") ||
          type.contains("xml") ||
          type.isEmpty()

        if (!textual) {
          throw ToolException("这个地址不是文本内容（$type），打不开")
        }

        val raw = readCapped(body, MAX_FETCH_BYTES)

        val text = if (type.contains("html") || raw.trimStart().startsWith("<")) {
          Html.toText(raw)
        } else {
          raw
        }

        return@withContext if (text.isBlank()) {
          "这个页面没有可读的正文（可能是纯脚本渲染的）。"
        } else {
          text.take(MAX_TEXT_CHARS)
        }
      }

      url = nextUrl ?: throw ToolException("打开网页失败")
    }

    @Suppress("UNREACHABLE_CODE")
    "" // while(true) 只会在 return@withContext 或抛异常时退出
  }

  // ==================== 内部 ====================

  private fun parseBing(html: String): List<String> {
    val chunks = RESULT_BLOCK.split(html).drop(1).take(MAX_SEARCH_RESULTS + 4)

    return chunks.mapNotNull { chunk ->
      val block = chunk.substringBefore("</li>")

      val heading = HEADING.find(block)?.groupValues?.get(1) ?: return@mapNotNull null
      val link = LINK.find(heading) ?: return@mapNotNull null

      val url = Html.decodeEntities(link.groupValues[1])
      val title = Html.decodeEntities(TAG.replace(link.groupValues[2], "")).trim()

      if (url.isEmpty() || title.isEmpty()) return@mapNotNull null

      val snippet = SNIPPET.find(block)
        ?.groupValues?.get(1)
        ?.let { TAG.replace(it, "") }
        ?.let { Html.decodeEntities(it) }
        ?.replace(Regex("\\s+"), " ")
        ?.trim()
        .orEmpty()

      buildString {
        append(title)
        append('\n')
        append(url)
        if (snippet.isNotEmpty()) {
          append('\n')
          append(snippet.take(300))
        }
      }
    }.take(MAX_SEARCH_RESULTS)
  }

  /** 限制读取量：外部页面可能有几十 MB，全读进来会 OOM */
  private fun readCapped(body: ResponseBody?, maxBytes: Long): String {
    if (body == null) return ""

    val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    var total = 0L

    body.byteStream().use { stream ->
      while (total < maxBytes) {
        val read = stream.read(buffer)

        if (read < 0) break

        val take = minOf(read.toLong(), maxBytes - total).toInt()

        if (take <= 0) break

        output.write(buffer, 0, take)
        total += take
      }
    }

    return runCatching { output.toString(charset.name()) }.getOrDefault("")
  }

  /** 给模型传的参数是个 JSON 字符串，这里取单个字段 */
  fun parseArguments(arguments: String, key: String): String = try {
    JSONObject(arguments).optString(key).trim()
  } catch (error: Exception) {
    ""
  }
}
