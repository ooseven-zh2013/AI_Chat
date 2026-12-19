package com.example.learning.tools

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Inet6Address

/** 工具执行失败，message 会原样作为工具结果回给模型 */
class ToolException(message: String) : Exception(message)

/**
 * 抓取地址的白名单校验，防 SSRF。
 *
 * 工具是模型调用的，而模型的输入里有不可信的网页内容 —— 一旦被注入，
 * 它可能让你去抓 http://10.0.2.2:10808、file:///data/... 这类内网地址。
 * 所以只放行 http/https 的公网地址。
 *
 * 除了看字面量，还会真正解析一遍域名（挡住 router、127.1、十进制 IP、
 * 指向内网的域名以及 IPv4-mapped IPv6 这些绕过写法）。OkHttp 客户端也挂了
 * [Dns]，连接时再校验一次，降低 DNS rebinding 的风险。
 */
object UrlGuard {

  fun check(raw: String): HttpUrl {
    val url = raw.trim().toHttpUrlOrNull()
      ?: throw ToolException("不是合法的 http/https 地址：$raw")

    val host = url.host.lowercase()

    if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) {
      throw ToolException("拒绝访问本机地址：$host")
    }

    resolve(host)

    return url
  }

  /** 解析域名并拒绝任何内网 / 回环 / 保留地址；OkHttp 的 Dns 也复用这里 */
  fun resolve(host: String): List<InetAddress> {
    val cleanHost = host.removePrefix("[").removeSuffix("]")

    val addresses = try {
      InetAddress.getAllByName(cleanHost).toList()
    } catch (error: Exception) {
      throw ToolException("域名解析失败：$host")
    }

    if (addresses.isEmpty() || addresses.any { isPrivateAddress(it) }) {
      throw ToolException("拒绝访问内网地址：$host")
    }

    return addresses
  }

  /** 按 IP 字节判断，覆盖字面量 IP 的各种简写与 IPv4-mapped IPv6 */
  private fun isPrivateAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress ||
      address.isLoopbackAddress ||
      address.isLinkLocalAddress ||
      address.isSiteLocalAddress ||
      address.isMulticastAddress
    ) {
      return true
    }

    val bytes = address.address

    return when (address) {
      is Inet4Address -> isPrivateIpv4(bytes, 0)
      is Inet6Address -> {
        val first = bytes[0].toInt() and 0xff

        // fc00::/7 唯一本地地址
        if ((first and 0xfe) == 0xfc) return true

        // ::ffff:a.b.c.d 映射的 IPv4
        val mapped = bytes.take(10).all { it == 0.toByte() } &&
          bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()
        if (mapped) return isPrivateIpv4(bytes, 12)

        // ::a.b.c.d 兼容写法（排除已单独判断的 :: 和 ::1）
        val compatible = bytes.take(12).all { it == 0.toByte() }
        if (compatible) return isPrivateIpv4(bytes, 12)

        false
      }
      else -> false
    }
  }

  private fun isPrivateIpv4(bytes: ByteArray, offset: Int): Boolean {
    val a = bytes[offset].toInt() and 0xff
    val b = bytes[offset + 1].toInt() and 0xff
    val c = bytes[offset + 2].toInt() and 0xff

    return when {
      a == 0 || a == 10 || a == 127 -> true
      a == 169 && b == 254 -> true
      a == 172 && b in 16..31 -> true
      a == 192 && b == 168 -> true
      a == 192 && b == 0 && c == 0 -> true   // 192.0.0.0/24 保留
      a == 100 && b in 64..127 -> true       // CGNAT
      a == 198 && b in 18..19 -> true        // 基准测试
      a >= 224 -> true                       // 组播 / 保留
      else -> false
    }
  }
}
