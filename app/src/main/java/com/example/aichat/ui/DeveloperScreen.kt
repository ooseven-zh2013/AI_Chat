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
 * 对话页顶栏的「改上下文」入口也在开发者模式下显示；后续功能继续往这里加。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeveloperScreen(
  role: String,
  roleTitle: String,
  onBack: () -> Unit,
  onExit: () -> Unit,
) {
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
        text = if (role.isEmpty()) {
          stringResource(R.string.context_no_role)
        } else {
          stringResource(R.string.developer_role_info, roleTitle.ifEmpty { role }, role)
        },
        style = MaterialTheme.typography.titleSmall,
      )

      Text(
        text = stringResource(R.string.developer_placeholder),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      OutlinedButton(onClick = onExit) {
        Text(stringResource(R.string.developer_exit))
      }
    }
  }
}
