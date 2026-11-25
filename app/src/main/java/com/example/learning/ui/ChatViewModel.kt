package com.example.learning.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.learning.ai.AiConfig
import com.example.learning.ai.ChatMessage
import com.example.learning.ai.ChatStreamEvent
import com.example.learning.ai.ErrorTranslator
import com.example.learning.ai.OpenAiClient
import com.example.learning.ai.TimeContext
import com.example.learning.ai.ToolCall
import com.example.learning.data.AppState
import com.example.learning.data.ChatStore
import com.example.learning.data.OpenedSession
import com.example.learning.data.PersonaRepository
import com.example.learning.data.SessionRepository
import com.example.learning.data.SettingsStore
import com.example.learning.tools.ToolRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 角色下拉项 */
data class RoleOption(val role: String, val title: String)

/** 对话页的全部界面状态，UI 只读它 */
data class ChatUiState(
  val loading: Boolean = true,
  val configError: String? = null,
  val role: String = "",
  val displayName: String = "",
  val roles: List<RoleOption> = emptyList(),
  val messages: List<ChatMessage> = emptyList(),
  val streaming: String = "",
  val busy: Boolean = false,
  val error: String? = null,
  val pendingText: String? = null,
  val notice: String? = null,
)

/**
 * 对话编排。对应 Python 版 main.py 的 chat_once / give_up / handle_command。
 *
 * 交互逻辑整个重写过：命令行那套「读一行 → 阻塞打印 → 按键中断」在移动端没有意义，
 * 这里换成「状态机 + 协程」：busy 表示在等回复，pendingText 表示这条没发出去可以重发。
 */
class ChatViewModel(application: Application) : AndroidViewModel(application) {

  private val persona = PersonaRepository(application)
  private val store = ChatStore(application)
  private val state = AppState(application)
  private val settings = SettingsStore(application)

  private var configResult: Result<AiConfig> = settings.toConfig()
  private var client: OpenAiClient? = configResult.getOrNull()?.let(::OpenAiClient)

  var ui by mutableStateOf(ChatUiState())
    private set

  private var session: OpenedSession? = null
  private var streamJob: Job? = null
  private var cancelRequested = false

  init {
    bootstrap()
  }

  // ==================== 初始化 ====================

  /**
   * 设置页改完配置回来时调用：重建客户端。
   * 之前因为配置不全没起来的话，这里补一次初始化。
   */
  fun reloadConfig() {
    // 先把旧客户端上的流掐掉，再换新的
    streamJob?.cancel()
    client?.cancelStream()

    configResult = settings.toConfig()
    client = configResult.getOrNull()?.let(::OpenAiClient)

    val failure = configResult.exceptionOrNull()

    if (failure != null) {
      ui = ui.copy(
        loading = false,
        configError = failure.message,
        busy = false,
        streaming = "",
      )
      return
    }

    ui = ui.copy(configError = null)

    if (session == null) {
      bootstrap()
    } else {
      ui = ui.copy(loading = false)
    }
  }

  private fun bootstrap() {
    configResult.exceptionOrNull()?.let { failure ->
      ui = ui.copy(loading = false, configError = failure.message)
      return
    }

    val roles = persona.listRoles()

    if (roles.isEmpty()) {
      ui = ui.copy(loading = false, configError = "assets/personality 里没有找到人格卡")
      return
    }

    // 优先沿用上次的角色，取不到再退回第一个
    val role = state.lastRole?.takeIf { it in roles } ?: roles.first()

    openRole(role, notice = null)
  }

  private fun openRole(role: String, notice: String?) {
    val opened = try {
      SessionRepository.open(persona, store, role)
    } catch (error: Exception) {
      ui = ui.copy(loading = false, configError = error.message ?: "打开会话失败")
      return
    }

    session = opened
    state.lastRole = role

    ui = ui.copy(
      loading = false,
      configError = null,
      role = role,
      displayName = persona.displayName(role),
      roles = persona.listRoles().map { RoleOption(it, persona.displayName(it)) },
      messages = opened.visibleMessages(),
      streaming = "",
      busy = false,
      error = null,
      pendingText = null,
      notice = when {
        opened.reset -> "人格卡已变更，旧记录不再载入（已备份）"
        else -> notice
      },
    )
  }

  // ==================== 对外动作 ====================

  fun send(text: String) {
    if (ui.busy) return

    val userText = text.trim()

    if (userText.isEmpty()) return

    val current = session ?: return

    val withUser = current.messages + ChatMessage.user(userText)

    // 先落盘：用户输入不丢
    store.save(withUser, current.role)
    session = current.copy(messages = withUser)

    ui = ui.copy(
      messages = withUser.filter { it.role != ChatMessage.SYSTEM },
      streaming = "",
      busy = true,
      error = null,
      pendingText = null,
      notice = null,
    )

    runStream(userText)
  }

  /** 用户点「停止」：关 socket，让阻塞中的读立刻返回 */
  fun cancel() {
    cancelRequested = true
    client?.cancelStream()
  }

  /** 重发上一条没发出去的消息，对应 Python 版的 /retry */
  fun retry() {
    val pending = ui.pendingText ?: return

    send(pending)
  }

  /**
   * 从某条用户消息处重新开始：把它和它后面的所有内容删掉，用新文本重发。
   *
   * [index] 是可见消息列表（不含 system）里的下标，和界面上的位置一一对应。
   */
  fun editAndResend(index: Int, text: String) {
    if (ui.busy) return

    val current = session ?: return
    val visible = current.messages.drop(1)

    if (index !in visible.indices) return
    if (visible[index].role != ChatMessage.USER) return

    val newText = text.trim()

    if (newText.isEmpty()) return

    // messages[0] 是 system，visible[i] 对应 messages[i + 1]，
    // 所以「这条之前」= take(index + 1)
    val truncated = current.messages.take(index + 1)

    session = current.copy(messages = truncated)
    store.save(truncated, current.role)

    ui = ui.copy(
      messages = truncated.drop(1),
      streaming = "",
      error = null,
      pendingText = null,
      notice = null,
    )

    send(newText)
  }

  /** 清空上下文，对应 Python 版的 /clear */
  fun clearContext() {
    val current = session ?: return

    if (ui.busy) {
      cancel()
      return
    }

    val cleared = store.clear(current.origin, current.role)

    session = current.copy(messages = cleared)

    ui = ui.copy(
      messages = emptyList(),
      streaming = "",
      error = null,
      pendingText = null,
      notice = "上下文已清除",
    )
  }

  /** 切换角色，对应 Python 版的 /chat */
  fun switchRole(role: String) {
    if (role == ui.role) return

    streamJob?.cancel()
    client?.cancelStream()
    cancelRequested = false

    openRole(role, notice = null)
  }

  fun consumeNotice() {
    if (ui.notice != null) ui = ui.copy(notice = null)
  }

  // ==================== 一轮对话 ====================

  private fun runStream(userText: String) {
    val api = client ?: return
    val current = session ?: return
    val role = current.role

    // 发给模型的是裁剪后的副本，存档不动
    // 再补一条「当前时间」的 system 上下文，只影响这次请求
    val chain = TimeContext.inject(ChatStore.trim(current.messages)).toMutableList()

    cancelRequested = false

    streamJob = viewModelScope.launch {
      var reply = ""
      var rounds = 0

      try {
        while (rounds < RUNAWAY_GUARD) {
          // 上一轮里用户按了停止，就别再发起下一轮
          if (cancelRequested) break

          rounds++

          // 不限制正常的检索轮数：查资料经常要顺着链接翻好几页。
          // 这里的 [RUNAWAY_GUARD] 只是防「模型抽风无限循环」的兜底，
          // 真撞上了就在最后一轮收走工具，逼它用现有资料作答。
          val lastChance = rounds >= RUNAWAY_GUARD
          val tools = if (lastChance) emptyList() else ToolRegistry.specs

          val text = StringBuilder()
          var toolCalls: List<ToolCall> = emptyList()

          api.streamChat(chain, tools).collect { event ->
            when (event) {
              is ChatStreamEvent.Text -> {
                text.append(event.value)
                ui = ui.copy(streaming = text.toString())
              }

              is ChatStreamEvent.Finished -> toolCalls = event.toolCalls
            }
          }

          if (!stillCurrent(role)) return@launch

          if (toolCalls.isEmpty()) {
            reply = text.toString()
            break
          }

          // 模型要调工具：把这一轮的过程从界面上抹掉，用户只看到最终回复
          ui = ui.copy(streaming = "")

          // 模型侧要补完整往返：assistant(tool_calls) + 每个工具的结果
          chain += ChatMessage(
            role = ChatMessage.ASSISTANT,
            content = text.toString(),
            toolCalls = toolCalls,
          )

          toolCalls.forEach { call ->
            chain += ChatMessage(
              role = ChatMessage.TOOL,
              content = ToolRegistry.execute(call),
              toolCallId = call.id,
            )
          }
        }

        if (!stillCurrent(role)) return@launch

        if (cancelRequested) {
          cancelRequested = false
          rollback(role, userText, notice = "已停止，可以点重发")
          return@launch
        }

        // 接口没给内容就别往存档里塞空回复
        if (reply.isEmpty()) {
          rollback(role, userText, error = "接口没有返回任何内容")
          return@launch
        }

        val withReply = current.messages + ChatMessage.assistant(reply)

        store.save(withReply, role)
        session = current.copy(messages = withReply)

        ui = ui.copy(
          messages = withReply.filter { it.role != ChatMessage.SYSTEM },
          streaming = "",
          busy = false,
        )
      } catch (cancelled: CancellationException) {
        rollback(role, userText, notice = "已停止，可以点重发")
        throw cancelled
      } catch (error: Exception) {
        rollback(role, userText, error = ErrorTranslator.describe(error))
      }
    }
  }

  /**
   * 撤回没被回复的那条 user，否则下一轮存档里会出现连续两条 user，接口会拒收。
   * 对应 Python 版 give_up()。
   */
  private fun rollback(
    role: String,
    userText: String,
    error: String? = null,
    notice: String? = null,
  ) {
    val current = session ?: return

    // 中途切过角色就别动新会话
    if (current.role != role) return

    val withoutUser = current.messages.dropLast(1)

    store.save(withoutUser, role)
    session = current.copy(messages = withoutUser)

    ui = ui.copy(
      messages = withoutUser.filter { it.role != ChatMessage.SYSTEM },
      streaming = "",
      busy = false,
      error = error,
      pendingText = userText,
      notice = notice,
    )
  }

  private fun stillCurrent(role: String): Boolean = session?.role == role

  private fun OpenedSession.visibleMessages(): List<ChatMessage> =
    messages.filter { it.role != ChatMessage.SYSTEM }

  override fun onCleared() {
    super.onCleared()
    client?.cancelStream()
  }

  private companion object {
    /**
     * 不是「检索轮数上限」，是防死循环的兜底。
     * 正常查资料不该被这个数字卡住，用户随时可以点停止。
     */
    const val RUNAWAY_GUARD = 40
  }
}
