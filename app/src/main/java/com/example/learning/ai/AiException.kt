package com.example.learning.ai

import android.content.Context
import com.example.learning.R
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

  fun forHttp(context: Context, code: Int, body: String?): AiException {
    val hint = when (code) {
      401, 403 -> context.getString(R.string.error_http_auth)
      404 -> context.getString(R.string.error_http_not_found)
      429 -> context.getString(R.string.error_http_rate_limit)
      in 500..599 -> context.getString(R.string.error_http_server)
      else -> context.getString(R.string.error_http_generic, code)
    }

    val detail = body?.trim()?.take(200)?.takeIf { it.isNotEmpty() }

    return AiException(if (detail == null) hint else "$hint\n$detail")
  }

  fun describe(context: Context, error: Throwable): String = when (error) {
    is AiException -> error.message.orEmpty()
    is SocketTimeoutException -> context.getString(R.string.error_timeout)
    is UnknownHostException -> context.getString(R.string.error_unknown_host)
    is ConnectException -> context.getString(R.string.error_connect)
    is IOException -> context.getString(
      R.string.error_io,
      error.message ?: error.javaClass.simpleName,
    )
    else -> "${error.javaClass.simpleName}: ${error.message}"
  }
}
