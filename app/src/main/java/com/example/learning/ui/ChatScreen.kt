package com.example.learning.ui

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.learning.ai.ChatMessage

/**
 * 对话页。Python 版的 REPL 在这里被彻底换掉：
 * 滚动消息流 + 输入框 + 顶栏动作，没有 /命令，动作全在顶栏和按钮上。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(onOpenSettings: () -> Unit, viewModel: ChatViewModel = viewModel()) {
  val ui = viewModel.ui

  var input by rememberSaveable { mutableStateOf("") }
  var showRoles by remember { mutableStateOf(false) }
  var showClear by remember { mutableStateOf(false) }
  var editingIndex by remember { mutableStateOf<Int?>(null) }
  var draft by remember { mutableStateOf("") }

  val listState = rememberLazyListState()

  // 新消息或流式增量进来就贴底
  LaunchedEffect(ui.messages.size, ui.streaming.length) {
    val count = listState.layoutInfo.totalItemsCount

    if (count > 0) listState.scrollToItem(count - 1)
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = ui.displayName.ifEmpty { "对话" },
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
          TextButton(onClick = { showRoles = true }) { Text("角色") }
          TextButton(onClick = onOpenSettings) { Text("设置") }
          TextButton(onClick = { showClear = true }, enabled = !ui.busy) { Text("清空") }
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
            Text("配置有问题", style = MaterialTheme.typography.titleSmall)
            Text(configError, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onOpenSettings) { Text("去设置") }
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
        if (ui.messages.isEmpty() && ui.streaming.isEmpty()) {
          item { EmptyHint(ui.displayName) }
        }

        itemsIndexed(ui.messages) { index, message ->
          val isUser = message.role == ChatMessage.USER

          MessageBubble(
            text = message.content,
            isUser = isUser,
            speaking = ui.speakingIndex == index,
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
            text = "这条没发出去",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          TextButton(onClick = viewModel::retry) { Text("重发") }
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
          placeholder = { Text("说点什么…") },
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
          Text(if (ui.busy) "停止" else "发送")
        }
      }
    }
  }

  if (showRoles) {
    AlertDialog(
      onDismissRequest = { showRoles = false },
      title = { Text("切换角色") },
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
                text = if (option.role == ui.role) "● ${option.title}" else "   ${option.title}",
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Start,
              )
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showRoles = false }) { Text("关闭") }
      },
    )
  }

  if (showClear) {
    AlertDialog(
      onDismissRequest = { showClear = false },
      title = { Text("清空上下文？") },
      text = {
        Text("会删掉和「${ui.displayName}」的全部聊天记录，只留人格卡。找不回来的。")
      },
      confirmButton = {
        TextButton(
          onClick = {
            viewModel.clearContext()
            showClear = false
          },
        ) { Text("清空") }
      },
      dismissButton = {
        TextButton(onClick = { showClear = false }) { Text("取消") }
      },
    )
  }

  val editTarget = editingIndex

  if (editTarget != null) {
    val dropped = ui.messages.size - editTarget - 1

    AlertDialog(
      onDismissRequest = { editingIndex = null },
      title = { Text("修改这条消息") },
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
              "保存后从这里重新开始，后面的 $dropped 条记录会被删掉。"
            } else {
              "保存后用这条重新生成回复。"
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
        ) { Text("保存并重发") }
      },
      dismissButton = {
        TextButton(onClick = { editingIndex = null }) { Text("取消") }
      },
    )
  }
}

@Composable
private fun MessageBubble(
  text: String,
  isUser: Boolean,
  streaming: Boolean = false,
  speaking: Boolean = false,
  onEdit: (() -> Unit)? = null,
  onSpeak: (() -> Unit)? = null,
) {
  // 按换行拆成多个气泡。纯展示：存档和请求里仍然是这一整条，模型看不到拆分
  val segments = remember(text) { text.toBubbles() }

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
        text = "修改",
        modifier = Modifier
          .clickable(onClick = onEdit)
          .padding(horizontal = 8.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
      )
    }

    if (onSpeak != null) {
      Text(
        text = if (speaking) "停止朗读" else "朗读",
        modifier = Modifier
          .clickable(onClick = onSpeak)
          .padding(horizontal = 8.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
      )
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
      text = if (displayName.isEmpty()) "还没有聊天记录" else "和「$displayName」还没有聊天记录",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = "上面的「角色」可以换人，「设置」里填接口和测连接。",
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
