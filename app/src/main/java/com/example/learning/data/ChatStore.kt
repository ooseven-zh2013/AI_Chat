package com.example.learning.data

import android.content.Context
import com.example.learning.ai.ChatMessage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 读档结果。reset=true 表示人格卡变了，旧记录已备份并弃用。 */
data class LoadResult(val messages: List<ChatMessage>, val reset: Boolean)

/**
 * 对话存档。对应 Python 版 history.py。
 *
 * 每个角色一个 JSON：filesDir/chat/<角色>.json，人格卡变更时备份成 <角色>.prev.json。
 * 写盘走「临时文件 + 改名」，避免写一半被杀留下坏文件。
 */
class ChatStore(context: Context) {

  private val dir = File(context.filesDir, "chat")

  private fun chatFile(role: String) = File(dir, "$role.json")

  private fun backupFile(role: String) = File(dir, "$role.prev.json")

  /** 整体覆盖写 */
  fun save(messages: List<ChatMessage>, role: String) {
    dir.mkdirs()

    val target = chatFile(role)
    val temp = File(dir, "$role.tmp")

    temp.writeText(encode(messages), Charsets.UTF_8)

    if (!temp.renameTo(target)) {
      target.delete()
      temp.renameTo(target)
    }
  }

  /**
   * 读某角色的存档。
   * - 文件不存在 / 格式不对 / 首条不是 system：退回 origin，不算重置
   * - 首条 system 内容变了（人格卡改过）：备份旧档，退回 origin，reset=true
   * - 末尾残留没被回复的 user（进程被杀）：丢掉
   */
  fun load(origin: List<ChatMessage>, role: String): LoadResult {
    val file = chatFile(role)

    if (!file.isFile) return LoadResult(origin, false)

    val messages = try {
      decode(file.readText(Charsets.UTF_8))
    } catch (error: Exception) {
      return LoadResult(origin, false)
    } ?: return LoadResult(origin, false)

    if (messages.isEmpty() || messages.first().role != ChatMessage.SYSTEM) {
      return LoadResult(origin, false)
    }

    // 改过角色卡就别接着旧上下文了，否则人格和聊天记录会串味
    if (messages.first().content != origin.first().content) {
      dir.mkdirs()
      runCatching { file.copyTo(backupFile(role), overwrite = true) }

      return LoadResult(origin, true)
    }

    var fixed = normalize(messages)

    if (fixed.size > 1 && fixed.last().role == ChatMessage.USER) {
      fixed = fixed.dropLast(1)
    }

    return LoadResult(fixed, false)
  }

  /** 清空上下文，只留 system */
  fun clear(origin: List<ChatMessage>, role: String): List<ChatMessage> {
    save(origin, role)
    return origin
  }

  // ==================== 内部 ====================

  private fun encode(messages: List<ChatMessage>): String {
    val array = JSONArray()

    messages.forEach { array.put(it.toJson()) }

    return JSONObject().put("messages", array).toString(2)
  }

  private fun decode(raw: String): List<ChatMessage>? {
    val array = JSONObject(raw).optJSONArray("messages") ?: return null

    return (0 until array.length()).mapNotNull { index ->
      val item = array.optJSONObject(index) ?: return@mapNotNull null
      val role = item.optString("role").ifEmpty { return@mapNotNull null }

      ChatMessage(role, item.optString("content"))
    }
  }

  companion object {

    const val MAX_MESSAGES = 40
    const val MAX_CHARS = 24_000

    /**
     * 合并连续的同角色消息。对应 Python 版 history.normalize。
     * 进程被强杀时来不及回滚，存档里可能留下连续两条 user，多数接口会拒收。
     */
    fun normalize(messages: List<ChatMessage>): List<ChatMessage> {
      if (messages.isEmpty()) return messages

      val merged = mutableListOf(messages.first())

      messages.drop(1).forEach { message ->
        val previous = merged.last()

        if (message.role == previous.role && message.role != ChatMessage.SYSTEM) {
          merged[merged.lastIndex] = previous.copy(content = previous.content + "\n" + message.content)
        } else {
          merged.add(message)
        }
      }

      return merged
    }

    /**
     * 发给模型的副本：system + 最近若干条，并且必须从 user 起头。
     * 只影响本次请求，存档不动。对应 Python 版 history.trim。
     */
    fun trim(
      messages: List<ChatMessage>,
      maxMessages: Int = MAX_MESSAGES,
      maxChars: Int = MAX_CHARS,
    ): List<ChatMessage> {
      if (messages.size <= 1) return messages

      val system = messages.first()
      val kept = ArrayDeque<ChatMessage>()
      var totalChars = 0

      for (message in messages.drop(1).asReversed()) {
        val reached = kept.size >= maxMessages || totalChars + message.content.length > maxChars

        if (kept.isNotEmpty() && reached) break

        kept.addFirst(message)
        totalChars += message.content.length
      }

      // 从 assistant 中间截断会让部分接口报错，往前推到 user 边界
      while (kept.isNotEmpty() && kept.first().role != ChatMessage.USER) {
        kept.removeFirst()
      }

      return listOf(system) + kept.toList()
    }
  }
}
