package com.example.learning.ai

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** 调用失败。message 已经翻成中文，界面直接显示即可。 */
class AiException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** 端口探测结果。对应 Python 版 llm.py 里 ping / check_api 的 (ok, detail) 返回值。 */
data class ProbeResult(val ok: Boolean, val detail: String)

/** 把异常翻成人话。对应 Python 版 explain_error / describe_error。 */
object ErrorTranslator {

  fun forHttp(code: Int, body: String?): AiException {
    val hint = when (code) {
      401, 403 -> "鉴权失败：API Key 不对或已失效"
      404 -> "路径或模型名不对"
      429 -> "被限流了，稍后再试"
      in 500..599 -> "服务端出错，稍后再试"
      else -> "请求失败（HTTP $code）"
    }

    val detail = body?.trim()?.take(200)?.takeIf { it.isNotEmpty() }

    return AiException(if (detail == null) hint else "$hint\n$detail")
  }

  fun describe(error: Throwable): String = when (error) {
    is AiException -> error.message.orEmpty()
    is SocketTimeoutException -> "请求超时：服务端太久没响应"
    is UnknownHostException -> "域名解析失败：检查网络连接或 baseUrl"
    is ConnectException -> "连不上服务器：检查网络连接或 baseUrl"
    is IOException -> "网络中断：${error.message ?: error.javaClass.simpleName}"
    else -> "${error.javaClass.simpleName}: ${error.message}"
  }
}
