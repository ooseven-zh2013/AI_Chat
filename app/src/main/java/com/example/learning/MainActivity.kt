package com.example.learning

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.learning.ui.ChatScreen
import com.example.learning.ui.ChatViewModel
import com.example.learning.ui.SettingsScreen
import com.example.learning.ui.theme.LearningTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      LearningTheme {
        val chatViewModel: ChatViewModel = viewModel()

        var showSettings by rememberSaveable { mutableStateOf(false) }

        if (showSettings) {
          SettingsScreen(
            role = chatViewModel.ui.role,
            roleTitle = chatViewModel.ui.displayName,
            onBack = {
              // 设置可能改过 base_url / key / model，回来必须重建客户端
              chatViewModel.reloadConfig()
              showSettings = false
            },
          )
        } else {
          ChatScreen(
            viewModel = chatViewModel,
            onOpenSettings = { showSettings = true },
          )
        }
      }
    }
  }
}
