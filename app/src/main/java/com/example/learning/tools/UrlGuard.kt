package com.example.learning.tools

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 工具执行失败，message 会原样作为工具结果回给模型 */
class ToolException(message: String) : Exception(message)

/**
 * 抓取地址的白名单校验，防 SSRF。
 *
 * 工具是模型调用的，而模型的输入里有不可信的网页内容 —— 一旦被注入，
 * 它可能让你去抓 http://10.0.2.2:10808、file:///data/... 这类内网地址。
 * 所以只放行 http/https 的公网地址。
 */
object UrlGuard {

  fun check(raw: String): HttpUrl {
    val url = raw.trim().toHttpUrlOrNull()
      ?: throw ToolException("不是合法的 http/https 地址：$raw")

    val host = url.host.lowercase()

    if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) {
      throw ToolException("拒绝访问本机地址：$host")
    }

    if (isPrivateIp(host)) {
      throw ToolException("拒绝访问内网地址：$host")
    }

    return url
  }

  private fun isPrivateIp(host: String): Boolean {
    val ipv4 = host.split('.')

    if (ipv4.size == 4 && ipv4.all { part -> part.toIntOrNull()?.let { it in 0..255 } == true }) {
      val a = ipv4[0].toInt()
      val b = ipv4[1].toInt()

      return when {
        a == 0 || a == 10 || a == 127 -> true
        a == 169 && b == 254 -> true
        a == 172 && b in 16..31 -> true
        a == 192 && b == 168 -> true
        a == 100 && b in 64..127 -> true        // CGNAT
        a >= 224 -> true                        // 组播 / 保留
        else -> false
      }
    }

    val ipv6 = host.removePrefix("[").removeSuffix("]").lowercase()

    if (!ipv6.contains(':')) return false

    return ipv6 == "::1" || ipv6 == "::" ||
      ipv6.startsWith("fc") || ipv6.startsWith("fd") || ipv6.startsWith("fe80")
  }
}
