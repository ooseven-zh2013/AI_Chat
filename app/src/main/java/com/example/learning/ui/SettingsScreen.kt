package com.example.learning.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.learning.ai.AiConfig
import com.example.learning.ai.ChatMessage
import com.example.learning.ai.ErrorTranslator
import com.example.learning.ai.OpenAiClient
import com.example.learning.data.SettingsStore
import com.example.learning.voice.VoiceCatalog
import com.example.learning.voice.VoiceClient
import com.example.learning.voice.VoiceException
import com.example.learning.voice.VoiceInfo
import com.example.learning.voice.VoicePlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 设置页。原来那个「接口自检」页的功能全部并到这里了：
 * 编辑配置、拉模型列表、测连接，一个页面解决。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
  val context = LocalContext.current
  val store = remember { SettingsStore(context) }
  val scope = rememberCoroutineScope()

  var baseUrl by remember { mutableStateOf(store.baseUrl) }
  var apiKey by remember { mutableStateOf(store.apiKey) }
  var model by remember { mutableStateOf(store.model) }

  var models by remember { mutableStateOf<List<String>>(emptyList()) }
  var showModels by remember { mutableStateOf(false) }
  var status by remember { mutableStateOf("") }
  var ok by remember { mutableStateOf<Boolean?>(null) }
  var busy by remember { mutableStateOf(false) }

  var voiceApiKey by remember { mutableStateOf(store.voiceApiKey) }
  var voiceId by remember { mutableStateOf(store.voiceId) }
  var voiceAutoPlay by remember { mutableStateOf(store.voiceAutoPlay) }
  var voices by remember { mutableStateOf<List<VoiceInfo>>(emptyList()) }
  var showVoices by remember { mutableStateOf(false) }

  val player = remember { VoicePlayer() }

  DisposableEffect(Unit) {
    onDispose { player.stop() }
  }

  fun persist() {
    store.save(baseUrl, apiKey, model)
    store.saveVoice(voiceApiKey, voiceId, voiceAutoPlay)
  }

  /** 用当前表单的值建客户端，测的是「还没保存的」配置 */
  fun draftClient(requireModel: Boolean): Result<OpenAiClient> =
    AiConfig.create(baseUrl, apiKey, model, requireModel).map { OpenAiClient(it) }

  // 系统返回键和顶栏「返回」保持一致：保存并回聊天页，别直接退出 App
  BackHandler {
    persist()
    onBack()
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("设置") },
        navigationIcon = {
          TextButton(
            onClick = {
              persist()
              onBack()
            },
          ) { Text("返回") }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .imePadding()
        .verticalScroll(rememberScrollState())
        .padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = "这里填的值会覆盖打包时的 ai.properties，「恢复默认」可以退回去。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      OutlinedTextField(
        value = baseUrl,
        onValueChange = { baseUrl = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("接口地址 base_url") },
        placeholder = { Text("https://api.openai.com/v1") },
        singleLine = true,
      )

      OutlinedTextField(
        value = apiKey,
        onValueChange = { apiKey = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("API Key") },
        singleLine = true,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = model,
          onValueChange = { model = it },
          modifier = Modifier.weight(1f),
          label = { Text("模型名 model") },
          singleLine = true,
        )

        OutlinedButton(
          onClick = {
            scope.launch {
              busy = true
              ok = null
              status = "拉取模型列表…"

              try {
                val api = draftClient(requireModel = false).getOrThrow()
                val list = api.listModels()

                models = list
                status = if (list.isEmpty()) "接口通了，但没返回模型" else "拿到 ${list.size} 个模型"
                ok = list.isNotEmpty()

                if (list.isNotEmpty()) showModels = true
              } catch (cancelled: CancellationException) {
                throw cancelled
              } catch (error: Exception) {
                status = ErrorTranslator.describe(error)
                ok = false
              } finally {
                busy = false
              }
            }
          },
          enabled = !busy,
          modifier = Modifier.padding(top = 8.dp),
        ) { Text("模型列表") }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
          onClick = {
            scope.launch {
              busy = true
              ok = null
              status = "发一条测试请求…"

              try {
                val api = draftClient(requireModel = true).getOrThrow()
                val reply = api.chat(listOf(ChatMessage.user("hi")), maxTokens = 16)

                status = "对话正常 · 回复「${reply.trim()}」"
                ok = true
              } catch (cancelled: CancellationException) {
                throw cancelled
              } catch (error: Exception) {
                status = ErrorTranslator.describe(error)
                ok = false
              } finally {
                busy = false
              }
            }
          },
          enabled = !busy,
        ) { Text("测试对话") }
      }

      if (status.isNotEmpty()) {
        Text(
          text = status,
          style = MaterialTheme.typography.bodySmall,
          color = when (ok) {
            null -> MaterialTheme.colorScheme.onSurfaceVariant
            true -> MaterialTheme.colorScheme.primary
            false -> MaterialTheme.colorScheme.error
          },
        )
      }

      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
          onClick = {
            persist()
            status = "已保存，返回后生效"
            ok = true
          },
        ) { Text("保存") }

        OutlinedButton(
          onClick = {
            store.reset()

            baseUrl = store.baseUrl
            apiKey = store.apiKey
            model = store.model
            voiceApiKey = store.voiceApiKey
            voiceId = store.voiceId
            voiceAutoPlay = store.voiceAutoPlay

            status = "已恢复默认值（语音设置也清空了）"
            ok = true
          },
        ) { Text("恢复默认") }
      }

      Text(
        text = "语音朗读 · 蔚蓝陪伴 TTS\n填平台 API Key 后可在每条回复下点「朗读」。",
        modifier = Modifier.padding(top = 12.dp),
        style = MaterialTheme.typography.titleSmall,
      )

      OutlinedTextField(
        value = voiceApiKey,
        onValueChange = { voiceApiKey = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("语音 API Key（sk-wlpb-…）") },
        singleLine = true,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = voiceId,
          onValueChange = { voiceId = it },
          modifier = Modifier.weight(1f),
          label = { Text("音色 ID") },
          placeholder = { Text("留空按角色自动选") },
          singleLine = true,
        )

        OutlinedButton(
          onClick = {
            scope.launch {
              busy = true
              ok = null
              status = "拉取音色列表…"

              try {
                val list = VoiceClient(voiceApiKey.trim()).listVoices()

                voices = list
                status = if (list.isEmpty()) "没返回音色" else "拿到 ${list.size} 个音色"
                ok = list.isNotEmpty()

                if (list.isNotEmpty()) showVoices = true
              } catch (cancelled: CancellationException) {
                throw cancelled
              } catch (error: Exception) {
                status = VoiceCatalog.describe(error)
                ok = false
              } finally {
                busy = false
              }
            }
          },
          enabled = !busy,
          modifier = Modifier.padding(top = 8.dp),
        ) { Text("音色列表") }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Switch(
          checked = voiceAutoPlay,
          onCheckedChange = { voiceAutoPlay = it },
        )
        Text(text = "每次回复自动朗读", style = MaterialTheme.typography.bodyMedium)
      }

      OutlinedButton(
        onClick = {
          scope.launch {
            busy = true
            ok = null
            status = "合成测试语音…"

            try {
              val key = voiceApiKey.trim()
              val voice = voiceId.trim()

              if (key.isEmpty()) throw VoiceException("还没填语音 API Key")
              if (voice.isEmpty()) throw VoiceException("还没填音色 ID，先点「音色列表」选一个")

              val files = VoiceCatalog.synthesizeAll(context, key, voice, "老师，今天也要一起加油哦！")

              player.stop()
              player.play(files)

              status = "语音合成正常"
              ok = true
            } catch (cancelled: CancellationException) {
              throw cancelled
            } catch (error: Exception) {
              status = VoiceCatalog.describe(error)
              ok = false
            } finally {
              busy = false
            }
          }
        },
        enabled = !busy,
      ) { Text("测试语音") }
    }
  }

  if (showModels) {
    AlertDialog(
      onDismissRequest = { showModels = false },
      title = { Text("选择模型（${models.size}）") },
      text = {
        LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
          items(models) { id ->
            TextButton(
              onClick = {
                model = id
                showModels = false
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = if (id == model) "● $id" else id,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Start,
              )
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showModels = false }) { Text("关闭") }
      },
    )
  }

  if (showVoices) {
    AlertDialog(
      onDismissRequest = { showVoices = false },
      title = { Text("选择音色（${voices.size}）") },
      text = {
        LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
          items(voices, key = { it.id }) { info ->
            val label = "${info.name}（${info.id}）"

            TextButton(
              onClick = {
                voiceId = info.id
                showVoices = false
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = if (info.id == voiceId) "● $label" else label,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Start,
              )
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showVoices = false }) { Text("关闭") }
      },
    )
  }
}
