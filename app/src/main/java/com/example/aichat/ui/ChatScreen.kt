package com.example.aichat.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.aichat.R
import com.example.aichat.ai.ChatMessage
import com.example.aichat.data.SettingsStore

/**
 * 对话页。Python 版的 REPL 在这里被彻底换掉：
 * 滚动消息流 + 输入框 + 顶栏动作，没有 /命令，动作全在顶栏和按钮上。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
  onOpenSettings: () -> Unit,
  viewModel: ChatViewModel = viewModel(),
  onOpenContextEditor: () -> Unit = {},
) {
  val ui = viewModel.ui
  val fallbackTitle = stringResource(R.string.chat_title_fallback)
  // 开发者模式下顶栏才显示「改上下文」入口
  val context = LocalContext.current
  val developerMode = remember { SettingsStore(context).developerMode }

  var input by rememberSaveable { mutableStateOf("") }
  var showRoles by remember { mutableStateOf(false) }
  var showClear by remember { mutableStateOf(false) }
  var editingIndex by remember { mutableStateOf<Int?>(null) }
  var draft by remember { mutableStateOf("") }

  val listState = rememberLazyListState()

  // 新消息或流式增量进来就贴底
  LaunchedEffect(ui.messages.size, ui.streaming.length, ui.awaitingVoice, ui.speakingReveal) {
    val count = listState.layoutInfo.totalItemsCount

    if (count > 0) listState.scrollToItem(count - 1)
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = ui.displayName.ifEmpty { fallbackTitle },
              style = MaterialTheme.typography.titleMedium,
            )
            if (ui.role.isNotEmpty()) {
              Text(
                text = ui.role,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        },
        actions = {
          if (developerMode && ui.role.isNotEmpty()) {
            TextButton(onClick = onOpenContextEditor) { Text(stringResource(R.string.action_context)) }
          }
          TextButton(onClick = { showRoles = true }) { Text(stringResource(R.string.action_roles)) }
          TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.action_settings)) }
          TextButton(onClick = { showClear = true }, enabled = !ui.busy) { Text(stringResource(R.string.action_clear)) }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .imePadding(),
    ) {
      if (ui.loading) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
          contentAlignment = Alignment.Center,
        ) {
          CircularProgressIndicator()
        }
        return@Column
      }

      val configError = ui.configError

      if (configError != null) {
        Card(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
          ),
        ) {
          Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.config_error_title), style = MaterialTheme.typography.titleSmall)
            Text(configError, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.action_go_settings)) }
          }
        }
        return@Column
      }

      LazyColumn(
        state = listState,
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (ui.messages.isEmpty() && ui.streaming.isEmpty() && !ui.awaitingVoice) {
          item { EmptyHint(ui.displayName) }
        }

        itemsIndexed(ui.messages) { index, message ->
          val isUser = message.role == ChatMessage.USER

          MessageBubble(
            text = message.content,
            isUser = isUser,
            speaking = ui.speakingIndex == index,
            speakingLoading = ui.speakingLoading,
            revealLines = if (index == ui.speakingIndex) ui.speakingReveal else null,
            onEdit = if (isUser && !ui.busy) {
              {
                editingIndex = index
                draft = message.content
              }
            } else {
              null
            },
            onSpeak = if (!isUser && message.role == ChatMessage.ASSISTANT && !ui.busy) {
              { viewModel.toggleSpeak(index) }
            } else {
              null
            },
          )
        }

        if (ui.streaming.isNotEmpty()) {
          item { MessageBubble(text = ui.streaming, isUser = false, streaming = true) }
        }

        if (ui.awaitingVoice) {
          item { VoicePendingBubble() }
        }
      }

      ui.notice?.let { notice ->
        Text(
          text = notice,
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      ui.error?.let { message ->
        Card(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
          colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
          ),
        ) {
          Text(
            text = message,
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodySmall,
          )
        }
      }

      if (ui.pendingText != null) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = stringResource(R.string.message_not_sent),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          TextButton(onClick = viewModel::retry) { Text(stringResource(R.string.action_resend)) }
        }
      }

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(12.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = input,
          onValueChange = { input = it },
          modifier = Modifier.weight(1f),
          placeholder = { Text(stringResource(R.string.chat_input_placeholder)) },
          maxLines = 4,
        )

        Button(
          onClick = {
            if (ui.busy) {
              viewModel.cancel()
            } else {
              viewModel.send(input)
              input = ""
            }
          },
          enabled = ui.busy || input.isNotBlank(),
        ) {
          Text(if (ui.busy) stringResource(R.string.action_stop) else stringResource(R.string.action_send))
        }
      }
    }
  }

  if (showRoles) {
    AlertDialog(
      onDismissRequest = { showRoles = false },
      title = { Text(stringResource(R.string.role_dialog_title)) },
      text = {
        Column {
          ui.roles.forEach { option ->
            TextButton(
              onClick = {
                viewModel.switchRole(option.role)
                showRoles = false
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = if (option.role == ui.role) {
                  stringResource(R.string.role_option_selected, option.title)
                } else {
                  stringResource(R.string.role_option_unselected, option.title)
                },
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Start,
              )
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showRoles = false }) { Text(stringResource(R.string.action_close)) }
      },
    )
  }

  if (showClear) {
    AlertDialog(
      onDismissRequest = { showClear = false },
      title = { Text(stringResource(R.string.clear_dialog_title)) },
      text = {
        Text(stringResource(R.string.clear_dialog_message, ui.displayName))
      },
      confirmButton = {
        TextButton(
          onClick = {
            viewModel.clearContext()
            showClear = false
          },
        ) { Text(stringResource(R.string.action_clear)) }
      },
      dismissButton = {
        TextButton(onClick = { showClear = false }) { Text(stringResource(R.string.action_cancel)) }
      },
    )
  }

  val editTarget = editingIndex

  if (editTarget != null) {
    val dropped = ui.messages.size - editTarget - 1

    AlertDialog(
      onDismissRequest = { editingIndex = null },
      title = { Text(stringResource(R.string.edit_dialog_title)) },
      text = {
        Column {
          OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            maxLines = 6,
          )

          Text(
            text = if (dropped > 0) {
              stringResource(R.string.edit_dialog_dropped, dropped)
            } else {
              stringResource(R.string.edit_dialog_confirm_hint)
            },
            modifier = Modifier.padding(top = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      },
      confirmButton = {
        TextButton(
          onClick = {
            viewModel.editAndResend(editTarget, draft)
            editingIndex = null
          },
          enabled = draft.isNotBlank(),
        ) { Text(stringResource(R.string.action_save_resend)) }
      },
      dismissButton = {
        TextButton(onClick = { editingIndex = null }) { Text(stringResource(R.string.action_cancel)) }
      },
    )
  }
}

@Composable
private fun VoicePendingBubble() {
  val transition = rememberInfiniteTransition(label = "typing-dots")

  Box(
    modifier = Modifier.fillMaxWidth(),
    contentAlignment = Alignment.CenterStart,
  ) {
    Surface(
      color = MaterialTheme.colorScheme.surfaceVariant,
      shape = RoundedCornerShape(16.dp),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        repeat(3) { index ->
          val alpha by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
              animation = tween(durationMillis = 420, delayMillis = index * 140),
              repeatMode = RepeatMode.Reverse,
            ),
            label = "typing-dot-$index",
          )

          Box(
            modifier = Modifier
              .size(7.dp)
              .alpha(alpha)
              .background(MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
          )
        }
      }
    }
  }
}

@Composable
private fun MessageBubble(
  text: String,
  isUser: Boolean,
  streaming: Boolean = false,
  speaking: Boolean = false,
  speakingLoading: Boolean = false,
  revealLines: Int? = null,
  onEdit: (() -> Unit)? = null,
  onSpeak: (() -> Unit)? = null,
) {
  // 按换行拆成多个气泡。纯展示：存档和请求里仍然是这一整条，模型看不到拆分
  val allSegments = remember(text) { text.toBubbles() }
  // 自动朗读时按气泡逐行露出；没开始朗读或朗读结束后恢复整条显示
  val segments = if (revealLines != null && revealLines < allSegments.size) {
    allSegments.take(revealLines.coerceAtLeast(1))
  } else {
    allSegments
  }

  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    segments.forEachIndexed { index, segment ->
      Surface(
        color = if (isUser) {
          MaterialTheme.colorScheme.primary
        } else {
          MaterialTheme.colorScheme.surfaceVariant
        },
        contentColor = if (isUser) {
          MaterialTheme.colorScheme.onPrimary
        } else {
          MaterialTheme.colorScheme.onSurfaceVariant
        },
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.widthIn(max = 320.dp),
      ) {
        Text(
          text = if (streaming && index == segments.lastIndex) "$segment▍" else segment,
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
          style = MaterialTheme.typography.bodyMedium,
        )
      }
    }

    if (onEdit != null) {
      Text(
        text = stringResource(R.string.action_edit),
        modifier = Modifier
          .clickable(onClick = onEdit)
          .padding(horizontal = 8.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
      )
    }

    if (onSpeak != null) {
      if (speaking && speakingLoading) {
        // 还在等语音接口返回，先转圈；点一下仍然可以取消
        Box(
          modifier = Modifier
            .clickable(onClick = onSpeak)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
          CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
          )
        }
      } else {
        Text(
          text = if (speaking) stringResource(R.string.action_stop_speaking) else stringResource(R.string.action_speak),
          modifier = Modifier
            .clickable(onClick = onSpeak)
            .padding(horizontal = 8.dp, vertical = 6.dp),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }
  }
}

@Composable
private fun EmptyHint(displayName: String) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(top = 48.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Text(
      text = if (displayName.isEmpty()) {
        stringResource(R.string.empty_chat_no_name)
      } else {
        stringResource(R.string.empty_chat_with_name, displayName)
      },
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = stringResource(R.string.empty_chat_hint),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

/**
 * 按换行把一条消息拆成多个气泡。
 *
 * 只影响显示：存档里仍是一条完整内容，发给模型的也是带 \n 的原文，
 * 所以不需要给模型任何关于「分条」的提示词。
 *
 * 空行直接丢掉，否则连续换行会渲染成一堆空白气泡。
 */
private fun String.toBubbles(): List<String> =
  split('\n')
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .ifEmpty { listOf(this) }
