package com.example.aichat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.aichat.R
import com.example.aichat.ai.ChatMessage
import com.example.aichat.data.ChatStore
import com.example.aichat.data.PersonaRepository

/** 编辑器里的一条消息，id 只用于列表 key，和存储无关 */
private data class ContextMessage(val id: Long, val role: String, val content: String)

/**
 * 开发者模式：修改当前角色的对话上下文。
 * 只编辑 user / assistant 的对话记录，system 人格提示词保持人格卡原样；
 * 保存时写入当前角色的存档并通知聊天页刷新。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContextEditorScreen(
  role: String,
  roleTitle: String,
  onSaved: () -> Unit,
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  val resources = LocalResources.current
  val persona = remember { PersonaRepository(context) }
  val store = remember { ChatStore(context) }

  // 读当前会话：保留人格 system，只取对话记录；读失败时页面上给出提示
  val loaded = remember(role) {
    runCatching {
      val origin = persona.buildOrigin(role)
      val result = store.load(origin, role)
      origin to result.messages.filter {
        it.role == ChatMessage.USER || it.role == ChatMessage.ASSISTANT
      }
    }
  }

  val origin = loaded.getOrNull()?.first
  var items by remember(role) {
    mutableStateOf(
      loaded.getOrNull()?.second.orEmpty().mapIndexed { index, message ->
        ContextMessage(index.toLong(), message.role, message.content)
      }
    )
  }
  var nextId by remember(role) { mutableStateOf((loaded.getOrNull()?.second?.size ?: 0).toLong()) }
  var status by remember { mutableStateOf("") }

  fun addMessage(messageRole: String) {
    items = items + ContextMessage(nextId, messageRole, "")
    nextId += 1
    status = ""
  }

  fun updateMessage(id: Long, content: String) {
    items = items.map { if (it.id == id) it.copy(content = content) else it }
  }

  fun deleteMessage(id: Long) {
    items = items.filterNot { it.id == id }
    status = ""
  }

  fun save() {
    val system = origin?.firstOrNull() ?: return

    if (items.any { it.content.isBlank() }) {
      status = resources.getString(R.string.context_error_empty)
      return
    }

    // 和读档规则保持一致：连续的 user / assistant 会合并成一条
    val merged = ChatStore.normalize(
      listOf(system) + items.map { ChatMessage(it.role, it.content.trim()) }
    )

    // 存档里最后一条不能是 user：下次读档会把它当成没发完的消息丢掉
    if (merged.size > 1 && merged.last().role == ChatMessage.USER) {
      status = resources.getString(R.string.context_error_last_user)
      return
    }

    try {
      store.save(merged, role)
    } catch (error: Exception) {
      status = resources.getString(
        R.string.context_save_failed,
        error.message ?: resources.getString(R.string.unknown_error),
      )
      return
    }

    onSaved()
    onBack()
  }

  BackHandler { onBack() }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(stringResource(R.string.developer_context_title)) },
        navigationIcon = {
          TextButton(onClick = onBack) { Text(stringResource(R.string.action_back)) }
        },
      )
    },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .imePadding(),
      contentPadding = PaddingValues(20.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            text = stringResource(R.string.developer_role_info, roleTitle.ifEmpty { role }, role),
            style = MaterialTheme.typography.titleSmall,
          )
          Text(
            text = stringResource(R.string.developer_context_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      val loadError = loaded.exceptionOrNull()

      if (loadError != null) {
        item {
          Text(
            text = resources.getString(
              R.string.context_load_failed,
              loadError.message ?: resources.getString(R.string.unknown_error),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
          )
        }
      } else {
        if (items.isEmpty()) {
          item {
            Text(
              text = stringResource(R.string.context_empty),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        items(items, key = { it.id }) { message ->
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = if (message.role == ChatMessage.USER) {
                  stringResource(R.string.context_role_user)
                } else {
                  stringResource(R.string.context_role_assistant)
                },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = if (message.role == ChatMessage.USER) {
                  MaterialTheme.colorScheme.primary
                } else {
                  MaterialTheme.colorScheme.tertiary
                },
              )
              TextButton(onClick = { deleteMessage(message.id) }) {
                Text(stringResource(R.string.context_delete))
              }
            }

            OutlinedTextField(
              value = message.content,
              onValueChange = { updateMessage(message.id, it) },
              modifier = Modifier.fillMaxWidth(),
              minLines = 1,
              maxLines = 6,
            )
          }
        }

        item {
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { addMessage(ChatMessage.USER) }) {
              Text(stringResource(R.string.context_add_user))
            }
            OutlinedButton(onClick = { addMessage(ChatMessage.ASSISTANT) }) {
              Text(stringResource(R.string.context_add_assistant))
            }
          }
        }

        if (status.isNotEmpty()) {
          item {
            Text(
              text = status,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
            )
          }
        }

        item {
          Button(
            onClick = { save() },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(stringResource(R.string.context_save))
          }
        }
      }
    }
  }
}
