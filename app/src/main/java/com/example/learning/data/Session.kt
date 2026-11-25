package com.example.learning.data

import com.example.learning.ai.ChatMessage

/** 一次打开的角色会话。对应 Python 版 session.py 的 Session。 */
data class OpenedSession(
  val role: String,
  val origin: List<ChatMessage>,
  val messages: List<ChatMessage>,
  val reset: Boolean,
)

/** 打开会话：读人格卡 → 读存档 → 立刻回写一次（把规范化后的结果落盘）。 */
object SessionRepository {

  fun open(persona: PersonaRepository, store: ChatStore, role: String): OpenedSession {
    val origin = persona.buildOrigin(role)
    val loaded = store.load(origin, role)

    store.save(loaded.messages, role)

    return OpenedSession(
      role = role,
      origin = origin,
      messages = loaded.messages,
      reset = loaded.reset,
    )
  }
}
