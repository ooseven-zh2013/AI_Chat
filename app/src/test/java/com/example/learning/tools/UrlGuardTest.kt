package com.example.learning.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class UrlGuardTest {

  @Test
  fun check_rejectsInvalidSchemesAndLocalHostnames() {
    listOf(
      "file:///etc/passwd",
      "ftp://example.com/a",
      "http://localhost/",
      "http://printer.local/",
      "http://foo.localhost/",
    ).forEach { url ->
      assertThrows(url, ToolException::class.java) { UrlGuard.check(url) }
    }
  }

  @Test
  fun check_rejectsPrivateAndReservedIpLiterals() {
    listOf(
      "http://127.0.0.1/",
      "http://10.0.0.1/",
      "http://172.16.0.1/",
      "http://192.168.1.1/",
      "http://169.254.169.254/",
      "http://100.64.0.1/",
      "http://0.0.0.0/",
      "http://224.0.0.1/",
      "http://[::1]/",
      "http://[fc00::1]/",
      "http://[::ffff:127.0.0.1]/",
      "http://[::ffff:10.0.0.1]/",
    ).forEach { url ->
      assertThrows(url, ToolException::class.java) { UrlGuard.check(url) }
    }
  }

  @Test
  fun check_allowsPublicIpLiteral() {
    val url = UrlGuard.check("https://8.8.8.8/dns-query")
    assertEquals("8.8.8.8", url.host)
  }
}
