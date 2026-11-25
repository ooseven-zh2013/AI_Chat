package com.example.learning.data

import android.content.Context

/**
 * 运行时状态。对应 Python 版 state.py。
 *
 * Android 上没必要自己写 JSON，SharedPreferences 就是干这个的。
 * 目前只存「上次用的角色」，重开 App 直接接着上次的人聊。
 */
class AppState(context: Context) {

  private val prefs = context.getSharedPreferences("app_state", Context.MODE_PRIVATE)

  var lastRole: String?
    get() = prefs.getString(KEY_LAST_ROLE, null)
    set(value) {
      prefs.edit().putString(KEY_LAST_ROLE, value).apply()
    }

  private companion object {
    const val KEY_LAST_ROLE = "last_role"
  }
}
