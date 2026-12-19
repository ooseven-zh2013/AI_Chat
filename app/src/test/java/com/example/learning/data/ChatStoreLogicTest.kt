package com.example.learning.data

import com.example.learning.ai.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatStoreLogicTest {

  @Test
  fun normalize_mergesConsecutiveSameRoleExceptSystem() {
    val merged = ChatStore.normalize(
      listOf(
        ChatMessage.system("sys1"),
        ChatMessage.system("sys2"),
        ChatMessage.user("a"),
        ChatMessage.user("b"),
        ChatMessage.assistant("c"),
        ChatMessage.assistant("d"),
      )
    )

    assertEquals(
      listOf(ChatMessage.SYSTEM, ChatMessage.SYSTEM, ChatMessage.USER, ChatMessage.ASSISTANT),
      merged.map { it.role },
    )
    assertEquals("sys1", merged[0].content)
    assertEquals("sys2", merged[1].content)
    assertEquals("a\nb", merged[2].content)
    assertEquals("c\nd", merged[3].content)
  }

  @Test
  fun trim_keepsRecentHistoryAndStartsFromUser() {
    val messages = listOf(
      ChatMessage.system("sys"),
      ChatMessage.user("u1"),
      ChatMessage.assistant("a1"),
      ChatMessage.user("u2"),
      ChatMessage.assistant("a2"),
      ChatMessage.user("u3"),
      ChatMessage.assistant("a3"),
    )

    val trimmed = ChatStore.trim(messages, maxMessages = 4)

    assertEquals(ChatMessage.SYSTEM, trimmed.first().role)
    assertEquals("sys", trimmed.first().content)
    assertEquals(listOf("u2", "a2", "u3", "a3"), trimmed.drop(1).map { it.content })
  }

  @Test
  fun trim_respectsCharBudgetAndUserBoundary() {
    val messages = listOf(
      ChatMessage.system("sys"),
      ChatMessage.user("1111"),
      ChatMessage.assistant("2222"),
      ChatMessage.user("3333"),
      ChatMessage.assistant("4444"),
    )

    val trimmed = ChatStore.trim(messages, maxChars = 8)

    assertEquals(listOf("3333", "4444"), trimmed.drop(1).map { it.content })
  }

  @Test
  fun trim_handlesSingleSystemAndAssistantOnlyHistory() {
    val onlySystem = listOf(ChatMessage.system("sys"))
    assertEquals(onlySystem, ChatStore.trim(onlySystem))

    val assistantOnly = listOf(ChatMessage.system("sys"), ChatMessage.assistant("a"))
    assertEquals(listOf("sys"), ChatStore.trim(assistantOnly).map { it.content })
  }
}
