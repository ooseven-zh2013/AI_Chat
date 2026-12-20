package com.example.aichat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.aichat.ui.ChatScreen
import com.example.aichat.ui.ChatViewModel
import com.example.aichat.ui.ContextEditorScreen
import com.example.aichat.ui.SettingsScreen
import com.example.aichat.ui.theme.AiChatTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      AiChatTheme {
        val chatViewModel: ChatViewModel = viewModel()

        var showSettings by rememberSaveable { mutableStateOf(false) }
        var showContextEditor by rememberSaveable { mutableStateOf(false) }

        when {
          showContextEditor -> {
            ContextEditorScreen(
              role = chatViewModel.ui.role,
              roleTitle = chatViewModel.ui.displayName,
              onSaved = { chatViewModel.reloadContext() },
              onBack = { showContextEditor = false },
            )
          }

          showSettings -> {
            SettingsScreen(
              role = chatViewModel.ui.role,
              roleTitle = chatViewModel.ui.displayName,
              onBack = {
                // 设置可能改过 base_url / key / model，回来必须重建客户端
                chatViewModel.reloadConfig()
                showSettings = false
              },
            )
          }

          else -> {
            ChatScreen(
              viewModel = chatViewModel,
              onOpenSettings = { showSettings = true },
              onOpenContextEditor = { showContextEditor = true },
            )
          }
        }
      }
    }
  }
}
