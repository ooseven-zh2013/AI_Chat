package com.example.aichat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.aichat.BuildConfig
import com.example.aichat.R
import com.example.aichat.ai.AiConfig
import com.example.aichat.ai.ChatMessage
import com.example.aichat.ai.ErrorTranslator
import com.example.aichat.ai.OpenAiClient
import com.example.aichat.data.SettingsStore
import com.example.aichat.voice.VoiceCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 隐藏入口密码：设置页版本号连点 7 次后输入 */
private const val DEVELOPER_PASSWORD = "112358"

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

  var showDeveloper by remember { mutableStateOf(false) }

  if (showDeveloper) {
    DeveloperScreen(
      role = role,
      roleTitle = roleTitle,
      onBack = { showDeveloper = false },
      onExit = {
        store.developerMode = false
        showDeveloper = false
      },
    )
    return
  }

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
  var voiceLanguage by remember { mutableStateOf(store.voiceLanguage) }
  var showLanguages by remember { mutableStateOf(false) }
  var showPreview by remember { mutableStateOf(false) }

  var developerMode by remember { mutableStateOf(store.developerMode) }
  var showDeveloperPassword by remember { mutableStateOf(false) }
  var developerPassword by remember { mutableStateOf("") }
  var developerPasswordWrong by remember { mutableStateOf(false) }
  var versionTaps by remember { mutableStateOf(0) }
  var lastVersionTapAt by remember { mutableStateOf(0L) }

  val voiceId = VoiceCatalog.resolveVoice(role, roleTitle)
  var supportedLanguages by remember {
    mutableStateOf(VoiceCatalog.supportedLanguages(voiceId))
  }
  var detectingLanguages by remember { mutableStateOf(false) }

  // 进入设置页就自动探测当前角色音色支持哪些语言（失败用内置表兜底）
  LaunchedEffect(role, roleTitle) {
    detectingLanguages = true
    try {
      supportedLanguages = VoiceCatalog.detectLanguages(context, voiceApiKey.trim(), role, roleTitle)
    } finally {
      detectingLanguages = false
    }
  }

  // 存档里选的语言如果当前角色音色不支持，实际按自动处理
  val effectiveLanguage = if (voiceLanguage == "auto" || voiceLanguage in supportedLanguages) {
    voiceLanguage
  } else {
    "auto"
  }

  fun languageText(code: String): String = when (code) {
    "auto" -> resources.getString(R.string.settings_voice_language_auto)
    "zh" -> resources.getString(R.string.language_zh)
    "ja" -> resources.getString(R.string.language_ja)
    else -> code.uppercase()
  }

  fun persist() {
    store.save(baseUrl, apiKey, model)
    store.saveVoice(voiceApiKey, voiceAutoPlay, voiceLanguage)
  }

  /** 用当前表单的值建客户端，测的是「还没保存的」配置 */
  fun draftClient(requireModel: Boolean): Result<OpenAiClient> =
    AiConfig.create(context, baseUrl, apiKey, model, requireModel).map { OpenAiClient(it, context) }

  // 版本号连点 7 次（停顿超过 1.5 秒重新计数）弹出密码框
  fun onVersionClick() {
    if (developerMode) return

    val now = System.currentTimeMillis()
    val count = if (now - lastVersionTapAt > 1500L) 1 else versionTaps + 1
    lastVersionTapAt = now

    if (count >= 7) {
      versionTaps = 0
      developerPassword = ""
      developerPasswordWrong = false
      showDeveloperPassword = true
    } else {
      versionTaps = count
    }
  }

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
            voiceLanguage = store.voiceLanguage
            developerMode = store.developerMode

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

      Text(
        text = if (detectingLanguages) {
          stringResource(R.string.settings_voice_language_detecting)
        } else {
          stringResource(
            R.string.settings_voice_language_info,
            voiceId,
            supportedLanguages.joinToString(" / ") { languageText(it) },
          )
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = stringResource(R.string.settings_voice_language_label),
          modifier = Modifier.weight(1f),
          style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedButton(
          onClick = { showLanguages = true },
          enabled = !detectingLanguages,
        ) { Text(languageText(effectiveLanguage)) }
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
        Text(text = stringResource(R.string.settings_voice_auto_play), style = MaterialTheme.typography.bodyMedium)
      }

      OutlinedButton(onClick = { showPreview = true }) {
        Text(stringResource(R.string.voice_preview_open))
      }

      if (developerMode) {
        OutlinedButton(onClick = { showDeveloper = true }) {
          Text(stringResource(R.string.developer_entry))
        }
      }

      Text(
        text = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = 12.dp)
          .clickable { onVersionClick() },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
    }
  }

  if (showLanguages) {
    AlertDialog(
      onDismissRequest = { showLanguages = false },
      title = { Text(stringResource(R.string.settings_voice_language_dialog_title)) },
      text = {
        Column {
          (listOf("auto") + supportedLanguages).forEach { option ->
            TextButton(
              onClick = {
                voiceLanguage = option
                showLanguages = false
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = if (option == effectiveLanguage) {
                  stringResource(R.string.language_option_selected, languageText(option))
                } else {
                  stringResource(R.string.language_option_unselected, languageText(option))
                },
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Start,
              )
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showLanguages = false }) { Text(stringResource(R.string.action_close)) }
      },
    )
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

  if (showPreview) {
    VoicePreviewDialog(
      apiKey = voiceApiKey,
      initialVoice = voiceId,
      initialLanguage = effectiveLanguage,
      onDismiss = { showPreview = false },
    )
  }

  if (showDeveloperPassword) {
    AlertDialog(
      onDismissRequest = { showDeveloperPassword = false },
      title = { Text(stringResource(R.string.developer_password_title)) },
      text = {
        Column {
          OutlinedTextField(
            value = developerPassword,
            onValueChange = {
              developerPassword = it
              developerPasswordWrong = false
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.developer_password_label)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          )
          if (developerPasswordWrong) {
            Text(
              text = stringResource(R.string.developer_password_wrong),
              modifier = Modifier.padding(top = 8.dp),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
            )
          }
        }
      },
      confirmButton = {
        TextButton(onClick = {
          if (developerPassword == DEVELOPER_PASSWORD) {
            store.developerMode = true
            developerMode = true
            showDeveloperPassword = false
            showDeveloper = true
          } else {
            developerPasswordWrong = true
          }
        }) { Text(stringResource(R.string.developer_password_confirm)) }
      },
      dismissButton = {
        TextButton(onClick = { showDeveloperPassword = false }) {
          Text(stringResource(R.string.action_cancel))
        }
      },
    )
  }
}
