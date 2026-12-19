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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.learning.R
import com.example.learning.ai.AiConfig
import com.example.learning.ai.ChatMessage
import com.example.learning.ai.ErrorTranslator
import com.example.learning.ai.OpenAiClient
import com.example.learning.data.SettingsStore
import com.example.learning.voice.VoiceCatalog
import com.example.learning.voice.VoiceException
import com.example.learning.voice.VoicePlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 设置页。原来那个「接口自检」页的功能全部并到这里了：
 * 编辑配置、拉模型列表、测连接，一个页面解决。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, role: String = "", roleTitle: String = "") {
  val context = LocalContext.current
  val resources = LocalResources.current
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
  var voiceAutoPlay by remember { mutableStateOf(store.voiceAutoPlay) }

  val player = remember { VoicePlayer(context) }

  DisposableEffect(Unit) {
    onDispose { player.stop() }
  }

  fun persist() {
    store.save(baseUrl, apiKey, model)
    store.saveVoice(voiceApiKey, voiceAutoPlay)
  }

  /** 用当前表单的值建客户端，测的是「还没保存的」配置 */
  fun draftClient(requireModel: Boolean): Result<OpenAiClient> =
    AiConfig.create(context, baseUrl, apiKey, model, requireModel).map { OpenAiClient(it, context) }

  // 系统返回键和顶栏「返回」保持一致：保存并回聊天页，别直接退出 App
  BackHandler {
    persist()
    onBack()
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(stringResource(R.string.action_settings)) },
        navigationIcon = {
          TextButton(
            onClick = {
              persist()
              onBack()
            },
          ) { Text(stringResource(R.string.action_back)) }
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
        text = stringResource(R.string.settings_intro),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      OutlinedTextField(
        value = baseUrl,
        onValueChange = { baseUrl = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.settings_base_url_label)) },
        placeholder = { Text(stringResource(R.string.settings_base_url_placeholder)) },
        singleLine = true,
      )

      OutlinedTextField(
        value = apiKey,
        onValueChange = { apiKey = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.settings_api_key_label)) },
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
          label = { Text(stringResource(R.string.settings_model_label)) },
          singleLine = true,
        )

        OutlinedButton(
          onClick = {
            scope.launch {
              busy = true
              ok = null
              status = resources.getString(R.string.settings_models_loading)

              try {
                val api = draftClient(requireModel = false).getOrThrow()
                val list = api.listModels()

                models = list
                status = if (list.isEmpty()) {
                  resources.getString(R.string.settings_models_empty)
                } else {
                  resources.getString(R.string.settings_models_loaded, list.size)
                }
                ok = list.isNotEmpty()

                if (list.isNotEmpty()) showModels = true
              } catch (cancelled: CancellationException) {
                throw cancelled
              } catch (error: Exception) {
                status = ErrorTranslator.describe(context, error)
                ok = false
              } finally {
                busy = false
              }
            }
          },
          enabled = !busy,
          modifier = Modifier.padding(top = 8.dp),
        ) { Text(stringResource(R.string.settings_models_button)) }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
          onClick = {
            scope.launch {
              busy = true
              ok = null
              status = resources.getString(R.string.settings_test_chat_loading)

              try {
                val api = draftClient(requireModel = true).getOrThrow()
                val reply = api.chat(listOf(ChatMessage.user("hi")), maxTokens = 16)

                status = resources.getString(R.string.settings_test_chat_ok, reply.trim())
                ok = true
              } catch (cancelled: CancellationException) {
                throw cancelled
              } catch (error: Exception) {
                status = ErrorTranslator.describe(context, error)
                ok = false
              } finally {
                busy = false
              }
            }
          },
          enabled = !busy,
        ) { Text(stringResource(R.string.settings_test_chat_button)) }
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
            status = resources.getString(R.string.settings_saved)
            ok = true
          },
        ) { Text(stringResource(R.string.action_save)) }

        OutlinedButton(
          onClick = {
            store.reset()

            baseUrl = store.baseUrl
            apiKey = store.apiKey
            model = store.model
            voiceApiKey = store.voiceApiKey
            voiceAutoPlay = store.voiceAutoPlay

            status = resources.getString(R.string.settings_reset_done)
            ok = true
          },
        ) { Text(stringResource(R.string.action_reset)) }
      }

      Text(
        text = stringResource(R.string.settings_voice_section),
        modifier = Modifier.padding(top = 12.dp),
        style = MaterialTheme.typography.titleSmall,
      )

      OutlinedTextField(
        value = voiceApiKey,
        onValueChange = { voiceApiKey = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.settings_voice_api_key_label)) },
        singleLine = true,
      )

      Text(
        text = stringResource(R.string.settings_voice_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Switch(
          checked = voiceAutoPlay,
          onCheckedChange = { voiceAutoPlay = it },
        )
        Text(text = stringResource(R.string.settings_voice_auto_play), style = MaterialTheme.typography.bodyMedium)
      }

      OutlinedButton(
        onClick = {
          scope.launch {
            busy = true
            ok = null
            status = resources.getString(R.string.settings_voice_testing)

            try {
              val key = voiceApiKey.trim()

              if (key.isEmpty()) throw VoiceException(resources.getString(R.string.voice_key_missing))

              val files = VoiceCatalog.synthesizeAll(
                context,
                key,
                role,
                roleTitle,
                resources.getString(R.string.voice_test_sentence),
              )

              player.stop()
              player.play(files)

              status = resources.getString(
                R.string.settings_voice_test_ok,
                VoiceCatalog.resolveVoice(role, roleTitle),
              )
              ok = true
            } catch (cancelled: CancellationException) {
              throw cancelled
            } catch (error: Exception) {
              status = VoiceCatalog.describe(context, error)
              ok = false
            } finally {
              busy = false
            }
          }
        },
        enabled = !busy,
      ) { Text(stringResource(R.string.settings_voice_test_button)) }
    }
  }

  if (showModels) {
    AlertDialog(
      onDismissRequest = { showModels = false },
      title = { Text(stringResource(R.string.settings_models_dialog_title, models.size)) },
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
                text = if (id == model) stringResource(R.string.model_option_selected, id) else id,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Start,
              )
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showModels = false }) { Text(stringResource(R.string.action_close)) }
      },
    )
  }
}
