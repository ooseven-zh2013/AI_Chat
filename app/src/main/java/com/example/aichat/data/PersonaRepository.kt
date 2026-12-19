package com.example.aichat.data

import android.content.Context
import com.example.aichat.R
import com.example.aichat.ai.ChatMessage
import java.io.IOException

/** 找不到人格卡，或资产读不出来。 */
class PersonaException(message: String) : Exception(message)

/**
 * 人格卡仓库。对应 Python 版 persona.py。
 *
 * 卡片是 Markdown，放在 assets/personality/<角色名>.md，
 * 第一行格式固定为「# 人格卡 · 天童凯伊」，中文名从这一行取。
 * 所有角色通用的约定放在 assets/common/rules.md，发给模型时拼在角色卡后面。
 */
class PersonaRepository(private val context: Context) {

  private val dir = "personality"
  private val commonRulesPath = "common/rules.md"

  /** assets 目录下的角色名（文件名去掉 .md），已排序 */
  fun listRoles(): List<String> =
    (context.assets.list(dir) ?: emptyArray())
      .filter { it.endsWith(SUFFIX) }
      .map { it.removeSuffix(SUFFIX) }
      .sorted()

  fun loadCard(role: String): String = try {
    context.assets.open("$dir/$role$SUFFIX").bufferedReader().use { it.readText() }
  } catch (error: IOException) {
    throw PersonaException(context.getString(R.string.persona_not_found, "$dir/$role$SUFFIX"))
  }

  /** 公共约定；读不到直接报错，免得角色提示词悄悄少一半 */
  fun loadCommonRules(): String = try {
    context.assets.open(commonRulesPath).bufferedReader().use { it.readText() }
  } catch (error: IOException) {
    throw PersonaException(context.getString(R.string.persona_not_found, commonRulesPath))
  }

  /** 对话历史的起点：只有一条 system = 角色专属提示词 + 公共约定。对应 Python 版的 build_origin */
  fun buildOrigin(role: String): List<ChatMessage> {
    val prompt = loadCard(role).trimEnd() + "\n\n" + loadCommonRules().trimStart()
    return listOf(ChatMessage.system(prompt))
  }

  /** 第一行「# 人格卡 · 天童凯伊」里的中文名，取不到返回 null */
  fun cardTitle(role: String): String? = try {
    context.assets.open("$dir/$role$SUFFIX").bufferedReader().use { reader ->
      val firstLine = reader.readLine()?.trim()

      if (firstLine != null && firstLine.contains(MARK)) {
        firstLine.substringAfter(MARK).trim()
      } else {
        null
      }
    }
  } catch (error: IOException) {
    null
  }

  /** 界面上显示的名字：优先人格卡里的中文名 */
  fun displayName(role: String): String = cardTitle(role) ?: role.replace("_", " ")

  /**
   * 把用户输入对上角色名。对应 Python 版 resolve_role：
   * '天童凯伊'、'Tendou Kei'、'tendou_kei' 都能命中同一个人。
   */
  fun resolveRole(text: String): String? {
    val wanted = text.trim().split(WHITESPACE).joinToString(" ").lowercase()

    if (wanted.isEmpty()) return null

    listRoles().forEach { role ->
      val candidates = setOf(
        role.lowercase(),
        role.replace('_', ' ').lowercase(),
      )

      val title = cardTitle(role)?.lowercase()

      if (wanted in candidates || wanted == title) {
        return role
      }
    }

    // 只输了名（「凯伊」对上「天童凯伊」）：只在中文输入时做，且必须唯一
    if (wanted.any { it.code > 127 }) {
      val hits = listRoles().filter { (cardTitle(it) ?: "").endsWith(wanted) }

      if (hits.size == 1) return hits.first()
    }

    return null
  }

  /** 给提示用的可读角色列表 */
  fun roleMenu(): String = listRoles().joinToString("、") { displayName(it) }

  private companion object {
    const val SUFFIX = ".md"
    const val MARK = "·"
    val WHITESPACE = Regex("\\s+")
  }
}
