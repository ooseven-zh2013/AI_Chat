package com.example.aichat.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.aichat.R
import com.example.aichat.ai.AiConfig
import com.example.aichat.ai.ChatMessage
import com.example.aichat.ai.ChatStreamEvent
import com.example.aichat.ai.ErrorTranslator
import com.example.aichat.ai.OpenAiClient
import com.example.aichat.ai.TimeContext
import com.example.aichat.ai.ToolCall
import com.example.aichat.data.AppState
import com.example.aichat.data.ChatStore
import com.example.aichat.data.OpenedSession
import com.example.aichat.data.PersonaRepository
import com.example.aichat.data.SessionRepository
import com.example.aichat.data.SettingsStore
import com.example.aichat.tools.ToolRegistry
import com.example.aichat.voice.SpeechPlan
import com.example.aichat.voice.VoiceCatalog
import com.example.aichat.voice.VoiceClient
import com.example.aichat.voice.VoiceException
import com.example.aichat.voice.VoicePlayer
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
  /** 正在朗读的可见消息下标（不含 system），null 表示没在播 */
  val speakingIndex: Int? = null,
  /** 正在等语音接口返回结果（还没开始放声） */
  val speakingLoading: Boolean = false,
  /** 自动朗读逐句显示时，正在朗读的消息只露出前几个气泡；null 表示全部显示 */
  val speakingReveal: Int? = null,
  /** 自动朗读时等待语音结果的占位状态：下一条还没上屏，用转圈占位 */
  val awaitingVoice: Boolean = false,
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
  private val voicePlayer = VoicePlayer(application)
  private var voiceJob: Job? = null

  private fun str(resId: Int, vararg args: Any): String =
    getApplication<Application>().getString(resId, *args)

  private var configResult: Result<AiConfig> = settings.toConfig()
  private var client: OpenAiClient? = configResult.getOrNull()?.let { OpenAiClient(it, application) }

  var ui by mutableStateOf(ChatUiState())
    private set

  private var session: OpenedSession? = null
  private var streamJob: Job? = null
  private var cancelRequested = false

  init {
    bootstrap()
    probeVoiceLanguages()
  }

  /** 后台探测当前语音平台各音色支持的语言，失败不打扰用户（有内置表兜底） */
  private fun probeVoiceLanguages() {
    val key = settings.voiceApiKey.trim()
    if (key.isEmpty()) return
    val role = session?.role ?: return
    val title = ui.displayName
    viewModelScope.launch {
      VoiceCatalog.detectLanguages(getApplication(), key, role, title)
    }
  }

  // ==================== 初始化 ====================

  /**
   * 设置页改完配置回来时调用：重建客户端。
   * 之前因为配置不全没起来的话，这里补一次初始化。
   */
  fun reloadConfig() {
    stopSpeaking()

    // 先把旧客户端上的流掐掉，再换新的
    streamJob?.cancel()
    client?.cancelStream()

    configResult = settings.toConfig()
    client = configResult.getOrNull()?.let {
      OpenAiClient(it, getApplication<Application>())
    }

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

    probeVoiceLanguages()
  }

  /** 开发者改完当前角色的上下文存档后调用：重新读档并刷新聊天页 */
  fun reloadContext() {
    val current = session ?: return

    stopSpeaking()
    streamJob?.cancel()
    client?.cancelStream()
    cancelRequested = false

    val opened = try {
      SessionRepository.open(persona, store, current.role)
    } catch (error: Exception) {
      ui = ui.copy(
        busy = false,
        streaming = "",
        error = error.message ?: str(R.string.session_open_failed),
      )
      return
    }

    session = opened

    ui = ui.copy(
      messages = opened.visibleMessages(),
      streaming = "",
      busy = false,
      error = null,
      pendingText = null,
      notice = null,
      speakingIndex = null,
      speakingLoading = false,
      speakingReveal = null,
      awaitingVoice = false,
    )
  }

  private fun bootstrap() {
    configResult.exceptionOrNull()?.let { failure ->
      ui = ui.copy(loading = false, configError = failure.message)
      return
    }

    val roles = persona.listRoles()

    if (roles.isEmpty()) {
      ui = ui.copy(loading = false, configError = str(R.string.persona_dir_empty))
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
      ui = ui.copy(loading = false, configError = error.message ?: str(R.string.session_open_failed))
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
      speakingIndex = null,
      speakingLoading = false,
      speakingReveal = null,
      awaitingVoice = false,
      notice = when {
        opened.reset -> str(R.string.notice_persona_changed)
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

    stopSpeaking()

    val sent = current.copy(messages = current.messages + ChatMessage.user(userText))

    // 先落盘：用户输入不丢
    store.save(sent.messages, current.role)
    session = sent

    val autoVoice = settings.voiceAutoPlay && settings.voiceApiKey.isNotBlank()

    ui = ui.copy(
      messages = sent.messages.filter { it.role != ChatMessage.SYSTEM },
      streaming = "",
      busy = true,
      awaitingVoice = autoVoice,
      speakingReveal = null,
      error = null,
      pendingText = null,
      notice = null,
    )

    runStream(sent, userText)
  }

  /** 用户点「停止」：取消协程并关 socket，让阻塞中的读立刻返回 */
  fun cancel() {
    cancelRequested = true
    streamJob?.cancel()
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

    stopSpeaking()

    val cleared = store.clear(current.origin, current.role)

    session = current.copy(messages = cleared)

    ui = ui.copy(
      messages = emptyList(),
      streaming = "",
      error = null,
      pendingText = null,
      notice = str(R.string.notice_context_cleared),
    )
  }

  /** 切换角色，对应 Python 版的 /chat */
  fun switchRole(role: String) {
    if (role == ui.role) return

    stopSpeaking()
    streamJob?.cancel()
    client?.cancelStream()
    cancelRequested = false

    openRole(role, notice = null)
  }

  fun consumeNotice() {
    if (ui.notice != null) ui = ui.copy(notice = null)
  }

  // ==================== 语音朗读 ====================

  /** 点某条 assistant 消息的「朗读」；再点一次停止 */
  fun toggleSpeak(index: Int) {
    if (ui.busy) return

    if (ui.speakingIndex == index) {
      stopSpeaking()
      return
    }

    val message = ui.messages.getOrNull(index) ?: return

    if (message.role != ChatMessage.ASSISTANT) return

    startSpeaking(index, message.content)
  }

  fun stopSpeaking() {
    voiceJob?.cancel()
    voiceJob = null
    voicePlayer.stop()

    if (ui.speakingIndex != null || ui.speakingLoading || ui.speakingReveal != null || ui.awaitingVoice) {
      ui = ui.copy(
        speakingIndex = null,
        speakingLoading = false,
        speakingReveal = null,
        awaitingVoice = false,
      )
    }
  }

  /**
   * 自动朗读时已经提前合成好的第一句（以及后续要用的计划与客户端），
   * 传进来就能直接接着放，不用再等一次接口。
   */
  private class PreparedSpeech(
    val plan: SpeechPlan,
    val client: VoiceClient,
    val firstFile: java.io.File,
  )

  private fun startSpeaking(
    index: Int,
    text: String,
    prepared: PreparedSpeech? = null,
    progressive: Boolean = false,
  ) {
    val apiKey = settings.voiceApiKey.trim()

    if (apiKey.isEmpty()) {
      ui = ui.copy(error = str(R.string.voice_key_missing_go_settings))
      return
    }

    val app = getApplication<Application>()
    val role = ui.role
    val roleTitle = ui.displayName

    voiceJob?.cancel()
    voicePlayer.stop()
    voiceJob = null

    // 还没拿到第一句语音结果时先转圈，界面不显示「停止朗读」
    ui = ui.copy(
      speakingIndex = index,
      speakingLoading = prepared == null,
      speakingReveal = if (progressive) {
        (prepared?.plan?.bubbleIndices?.firstOrNull() ?: 0) + 1
      } else {
        null
      },
      awaitingVoice = false,
      error = null,
    )

    voiceJob = viewModelScope.launch {
      try {
        val ready = prepared ?: run {
          val plan = VoiceCatalog.prepareSpeech(
            app, role, roleTitle, text,
            preferredLanguage = settings.voiceLanguage,
          )
          val client = VoiceClient(apiKey, app)
          val first = VoiceCatalog.ensureSentence(app, client, plan, 0)
          PreparedSpeech(plan, client, first)
        }

        if (ui.speakingIndex != index) return@launch

        // 一句（气泡行）一句来：放完当前这句，再去请求下一句的语音
        for (i in ready.plan.sentences.indices) {
          if (ui.speakingIndex != index) return@launch

          val bubbleIndex = ready.plan.bubbleIndices[i]

          val file = if (i == 0) {
            ready.firstFile
          } else {
            // 自动朗读时：下一句还没拿到语音结果前只在气泡流里占位，朗读按钮不转圈
            ui = if (progressive) {
              ui.copy(awaitingVoice = true)
            } else {
              ui.copy(speakingLoading = true)
            }
            val fetched = VoiceCatalog.ensureSentence(app, ready.client, ready.plan, i)
            if (ui.speakingIndex != index) return@launch
            fetched
          }

          ui = if (progressive) {
            ui.copy(
              speakingLoading = false,
              awaitingVoice = false,
              speakingReveal = bubbleIndex + 1,
            )
          } else {
            ui.copy(speakingLoading = false)
          }

          voicePlayer.play(listOf(file))
        }

        VoiceCatalog.prune(ready.plan)

        if (ui.speakingIndex == index) {
          ui = ui.copy(
            speakingIndex = null,
            speakingLoading = false,
            speakingReveal = null,
            awaitingVoice = false,
          )
        }
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (error: Exception) {
        if (ui.speakingIndex == index) {
          val message = when (error) {
            is VoiceException -> error.message.orEmpty()
            else -> ErrorTranslator.describe(app, error)
          }
          ui = ui.copy(
            speakingIndex = null,
            speakingLoading = false,
            speakingReveal = null,
            awaitingVoice = false,
            error = str(R.string.voice_speak_failed, message),
          )
        }
      }
    }
  }

  // ==================== 一轮对话 ====================

  private fun runStream(sent: OpenedSession, userText: String) {
    val api = client ?: return
    val role = sent.role
    // 开了自动朗读就不实时显示半截回复，免得整段先冒出来、等语音时又消失
    val autoVoice = settings.voiceAutoPlay && settings.voiceApiKey.isNotBlank()

    // 发给模型的是裁剪后的副本，存档不动
    // 再补一条「当前时间」的 system 上下文，只影响这次请求
    val chain = TimeContext.inject(ChatStore.trim(sent.messages)).toMutableList()

    cancelRequested = false

    streamJob = viewModelScope.launch {
      var reply = ""
      var replyReady = false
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
                if (!autoVoice) ui = ui.copy(streaming = text.toString())
              }

              is ChatStreamEvent.Finished -> toolCalls = event.toolCalls
            }
          }

          if (session !== sent) return@launch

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

        if (session !== sent) return@launch

        if (cancelRequested) {
          cancelRequested = false
          rollback(sent, userText, notice = str(R.string.notice_stopped))
          return@launch
        }

        // 接口没给内容就别往存档里塞空回复
        if (reply.isEmpty()) {
          rollback(sent, userText, error = str(R.string.error_empty_reply))
          return@launch
        }

        replyReady = true

        val withReply = sent.messages + ChatMessage.assistant(reply)
        val visible = withReply.filter { it.role != ChatMessage.SYSTEM }
        val lastIndex = visible.lastIndex
        val autoSpeak = autoVoice &&
          lastIndex >= 0 && visible[lastIndex].role == ChatMessage.ASSISTANT &&
          reply.any { it.isLetterOrDigit() }

        if (autoSpeak) {
          // 开了自动朗读：回复先不上屏，等语音接口把第一句结果送回来再显示
          ui = ui.copy(streaming = "", awaitingVoice = true)

          val app = getApplication<Application>()
          var prepared: PreparedSpeech? = null
          var prepareError: String? = null

          try {
            val plan = VoiceCatalog.prepareSpeech(
              app, role, ui.displayName, reply,
              preferredLanguage = settings.voiceLanguage,
            )
            val voice = VoiceClient(settings.voiceApiKey.trim(), app)
            val first = VoiceCatalog.ensureSentence(app, voice, plan, 0)
            prepared = PreparedSpeech(plan, voice, first)
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (error: Exception) {
            prepareError = when (error) {
              is VoiceException -> error.message.orEmpty()
              else -> ErrorTranslator.describe(app, error)
            }
          }

          if (session !== sent) return@launch

          store.save(withReply, role)
          session = sent.copy(messages = withReply)

          ui = ui.copy(
            messages = visible,
            streaming = "",
            busy = false,
            awaitingVoice = false,
          )

          if (prepared != null) {
            // 第一句已经就绪，从第一行开始逐句显示、逐句朗读
            startSpeaking(lastIndex, reply, prepared, progressive = true)
          } else if (prepareError != null) {
            ui = ui.copy(error = str(R.string.voice_speak_failed, prepareError))
          }
        } else {
          store.save(withReply, role)
          session = sent.copy(messages = withReply)

          ui = ui.copy(
            messages = visible,
            streaming = "",
            busy = false,
            awaitingVoice = false,
          )
        }
      } catch (cancelled: CancellationException) {
        if (replyReady && session === sent && reply.isNotEmpty()) {
          // 回复已经拿到，只是等语音时被停止：把回复收下，不再朗读
          val saved = sent.messages + ChatMessage.assistant(reply)
          store.save(saved, role)
          session = sent.copy(messages = saved)
          cancelRequested = false

          ui = ui.copy(
            messages = saved.filter { it.role != ChatMessage.SYSTEM },
            streaming = "",
            busy = false,
            awaitingVoice = false,
            speakingIndex = null,
            speakingLoading = false,
            speakingReveal = null,
          )
        } else {
          rollback(sent, userText, notice = str(R.string.notice_stopped))
        }
        throw cancelled
      } catch (error: Exception) {
        rollback(sent, userText, error = ErrorTranslator.describe(getApplication(), error))
      }
    }
  }

  /**
   * 撤回没被回复的那条 user，否则下一轮存档里会出现连续两条 user，接口会拒收。
   * 对应 Python 版 give_up()。
   */
  private fun rollback(
    sent: OpenedSession,
    userText: String,
    error: String? = null,
    notice: String? = null,
  ) {
    // 中途切过角色 / 清空过 / 又发了一条，就别动新会话。
    // 用对象身份而不是角色名判断：切走再切回同一角色也不能误删。
    if (session !== sent) return

    val withoutUser = sent.messages.dropLast(1)

    store.save(withoutUser, sent.role)
    session = sent.copy(messages = withoutUser)
    cancelRequested = false

    ui = ui.copy(
      messages = withoutUser.filter { it.role != ChatMessage.SYSTEM },
      streaming = "",
      busy = false,
      awaitingVoice = false,
      speakingReveal = null,
      error = error,
      pendingText = userText,
      notice = notice,
    )
  }

  private fun OpenedSession.visibleMessages(): List<ChatMessage> =
    messages.filter { it.role != ChatMessage.SYSTEM }

  override fun onCleared() {
    super.onCleared()
    voiceJob?.cancel()
    voicePlayer.stop()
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
