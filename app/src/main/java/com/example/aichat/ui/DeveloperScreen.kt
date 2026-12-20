package com.example.aichat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.aichat.R

/**
 * 开发者模式页面。入口：设置页版本号连点 7 次并输入密码。
 * 目前只是占位，具体功能后续再加；这里负责进入/退出开发者模式。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeveloperScreen(onBack: () -> Unit, onExit: () -> Unit) {
  // 系统返回键回到设置页，不关闭开发者模式
  BackHandler { onBack() }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(stringResource(R.string.developer_title)) },
        navigationIcon = {
          TextButton(onClick = onBack) { Text(stringResource(R.string.action_back)) }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = stringResource(R.string.developer_placeholder),
        style = MaterialTheme.typography.bodyMedium,
      )

      OutlinedButton(onClick = onExit) {
        Text(stringResource(R.string.developer_exit))
      }
    }
  }
}
