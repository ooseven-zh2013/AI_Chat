package com.example.aichat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.aichat.R
import com.example.aichat.voice.VoiceCatalog
import com.example.aichat.voice.VoiceClient
import com.example.aichat.voice.VoiceInfo
import com.example.aichat.voice.VoicePlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 试听音色弹窗：自选音色 + 语言 + 自定义朗读文本。
 * 用设置页输入框里当前的值（没保存也能试）调语音接口，播放由弹窗自己的播放器负责，
 * 关闭/返回/停止都会立刻停掉声音。
 */
@Composable
fun VoicePreviewDialog(
  apiKey: String,
  initialVoice: String,
  initialLanguage: String,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val resources = LocalResources.current
  val scope = rememberCoroutineScope()
  val player = remember { VoicePlayer(context) }

  var voices by remember { mutableStateOf<List<VoiceInfo>>(emptyList()) }
  var loadingVoices by remember { mutableStateOf(true) }
  var voicesError by remember { mutableStateOf("") }
  var showVoices by remember { mutableStateOf(false) }
  var showLanguages by remember { mutableStateOf(false) }

  fun languageText(code: String): String = when (code) {
    "zh" -> resources.getString(R.string.language_zh)
    "ja" -> resources.getString(R.string.language_ja)
    else -> code.uppercase()
  }

  fun languagesFor(voice: String): List<String> =
    voices.firstOrNull { it.id == voice }?.languages?.filter { it.isNotBlank() }.orEmpty()
      .ifEmpty { VoiceCatalog.supportedLanguages(voice) }

  fun defaultLanguage(voice: String, preferred: String): String {
    val available = languagesFor(voice)
    val chosen = preferred.trim().lowercase()
    return when {
      chosen.isNotEmpty() && chosen != "auto" && chosen in available -> chosen
      "zh" in available -> "zh"
      available.isNotEmpty() -> available.first()
      else -> "zh"
    }
  }

  fun voiceText(voice: String, withLanguages: Boolean = false): String {
    val info = voices.firstOrNull { it.id == voice }
    val name = when {
      info == null -> voice
      info.name == info.id -> info.id
      else -> resources.getString(R.string.voice_label_with_id, info.name, info.id)
    }
    val langs = info?.languages?.filter { it.isNotBlank() }.orEmpty()
    return if (withLanguages && langs.isNotEmpty()) {
      resources.getString(R.string.voice_label_with_languages, name, langs.joinToString(" / ") { languageText(it) })
    } else {
      name
    }
  }

  var selectedVoice by rememberSaveable { mutableStateOf(initialVoice) }
  var selectedLanguage by rememberSaveable {
    mutableStateOf(defaultLanguage(initialVoice, initialLanguage))
  }
  var text by rememberSaveable { mutableStateOf(resources.getString(R.string.voice_test_sentence)) }
  var running by remember { mutableStateOf(false) }
  var status by remember { mutableStateOf("") }
  var ok by remember { mutableStateOf<Boolean?>(null) }
  var previewJob by remember { mutableStateOf<Job?>(null) }

  fun stopPreview() {
    previewJob?.cancel()
    previewJob = null
    player.stop()
    running = false
  }

  fun close() {
    stopPreview()
    onDismiss()
  }

  // 打开弹窗时拉一次音色列表（/v1/voices 是公开接口，没填 key 也能拿）
  LaunchedEffect(Unit) {
    loadingVoices = true
    voicesError = ""
    try {
      val list = VoiceClient(apiKey, context).listVoices()
      voices = list

      if (list.isEmpty()) {
        voicesError = resources.getString(R.string.voice_preview_voices_empty)
      } else {
        if (list.none { it.id == selectedVoice }) {
          selectedVoice = list.first().id
          selectedLanguage = defaultLanguage(selectedVoice, initialLanguage)
        }
        if (selectedLanguage !in languagesFor(selectedVoice)) {
          selectedLanguage = defaultLanguage(selectedVoice, initialLanguage)
        }
      }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (error: Exception) {
      voicesError = VoiceCatalog.describe(context, error)
    } finally {
      loadingVoices = false
    }
  }

  DisposableEffect(Unit) {
    onDispose { player.stop() }
  }

  fun startPreview() {
    val key = apiKey.trim()

    if (key.isEmpty()) {
      status = resources.getString(R.string.voice_key_missing)
      ok = false
      return
    }

    val voice = selectedVoice
    val language = selectedLanguage
    val content = text

    status = resources.getString(R.string.voice_preview_generating)
    ok = null
    running = true

    // LAZY 启动：先记下 job 再开始跑，避免同步抛出时 finish 分支对不上
    val job = scope.launch(start = CoroutineStart.LAZY) {
      try {
        val plan = VoiceCatalog.preparePreview(context, content, voice, language)
        val client = VoiceClient(key, context)

        for (index in plan.sentences.indices) {
          VoiceCatalog.ensureSentence(context, client, plan, index)
        }
        VoiceCatalog.prune(plan)

        if (previewJob !== coroutineContext[Job]) return@launch

        status = resources.getString(
          R.string.voice_preview_playing,
          voiceText(voice),
          languageText(language),
        )
        ok = true
        player.play(plan.files)

        if (previewJob === coroutineContext[Job]) {
          status = resources.getString(R.string.voice_preview_done)
          ok = true
        }
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (error: Exception) {
        if (previewJob === coroutineContext[Job]) {
          status = VoiceCatalog.describe(context, error)
          ok = false
        }
      } finally {
        if (previewJob === coroutineContext[Job]) {
          previewJob = null
          running = false
        }
      }
    }
    previewJob = job
    job.start()
  }

  fun resetStatus() {
    if (running) stopPreview()
    status = ""
    ok = null
  }

  AlertDialog(
    onDismissRequest = { close() },
    title = { Text(stringResource(R.string.voice_preview_title)) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = stringResource(R.string.voice_preview_voice_label),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
          )
          OutlinedButton(
            onClick = { showVoices = true },
            enabled = voices.isNotEmpty(),
          ) { Text(voiceText(selectedVoice)) }
        }

        when {
          loadingVoices -> Text(
            text = stringResource(R.string.voice_preview_voices_loading),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          voicesError.isNotEmpty() -> Text(
            text = voicesError,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = stringResource(R.string.voice_preview_language_label),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
          )
          OutlinedButton(onClick = { showLanguages = true }) { Text(languageText(selectedLanguage)) }
        }

        OutlinedTextField(
          value = text,
          onValueChange = {
            if (it != text) resetStatus()
            text = it
          },
          modifier = Modifier.fillMaxWidth(),
          label = { Text(stringResource(R.string.voice_preview_text_label)) },
          minLines = 2,
          maxLines = 4,
        )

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
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (running) {
            stopPreview()
            status = ""
            ok = null
          } else {
            startPreview()
          }
        },
      ) {
        Text(
          stringResource(
            if (running) R.string.voice_preview_stop else R.string.voice_preview_play,
          )
        )
      }
    },
    dismissButton = {
      TextButton(onClick = { close() }) { Text(stringResource(R.string.action_close)) }
    },
  )

  if (showVoices) {
    AlertDialog(
      onDismissRequest = { showVoices = false },
      title = { Text(stringResource(R.string.voice_preview_voice_dialog_title, voices.size)) },
      text = {
        LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
          items(voices, key = { it.id }) { info ->
            TextButton(
              onClick = {
                resetStatus()
                selectedVoice = info.id
                if (selectedLanguage !in languagesFor(info.id)) {
                  selectedLanguage = defaultLanguage(info.id, "")
                }
                showVoices = false
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              val label = voiceText(info.id, withLanguages = true)
              Text(
                text = if (info.id == selectedVoice) {
                  stringResource(R.string.voice_option_selected, label)
                } else {
                  stringResource(R.string.voice_option_unselected, label)
                },
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Start,
              )
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showVoices = false }) { Text(stringResource(R.string.action_close)) }
      },
    )
  }

  if (showLanguages) {
    AlertDialog(
      onDismissRequest = { showLanguages = false },
      title = { Text(stringResource(R.string.voice_preview_language_dialog_title)) },
      text = {
        Column {
          languagesFor(selectedVoice).forEach { option ->
            TextButton(
              onClick = {
                resetStatus()
                selectedLanguage = option
                showLanguages = false
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = if (option == selectedLanguage) {
                  stringResource(R.string.voice_option_selected, languageText(option))
                } else {
                  stringResource(R.string.voice_option_unselected, languageText(option))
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
}
