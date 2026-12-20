package com.example.aichat.data

import android.content.Context
import com.example.aichat.BuildConfig
import com.example.aichat.ai.AiConfig

/**
 * 接口配置的读写。
 *
 * 优先级：App 里保存过的值 > ai.properties 打进来的 BuildConfig 默认值。
 * 对应 Python 版从 .env 读配置，区别是这里改完不用重新打包。
 */
class SettingsStore(private val context: Context) {

  private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

  var baseUrl: String
    get() = prefs.getString(KEY_BASE_URL, null) ?: BuildConfig.AI_BASE_URL
    set(value) {
      prefs.edit().putString(KEY_BASE_URL, value.trim()).apply()
    }

  /**
   * API Key 只由用户填，构建包里不带任何密钥。
   * 第一次装完是空的，界面会提示去「设置」补。
   */
  var apiKey: String
    get() = prefs.getString(KEY_API_KEY, null) ?: ""
    set(value) {
      prefs.edit().putString(KEY_API_KEY, value.trim()).apply()
    }

  var model: String
    get() = prefs.getString(KEY_MODEL, null) ?: BuildConfig.AI_MODEL
    set(value) {
      prefs.edit().putString(KEY_MODEL, value.trim()).apply()
    }

  fun save(baseUrl: String, apiKey: String, model: String) {
    prefs.edit()
      .putString(KEY_BASE_URL, baseUrl.trim())
      .putString(KEY_API_KEY, apiKey.trim())
      .putString(KEY_MODEL, model.trim())
      .apply()
  }

  /** 蔚蓝陪伴语音：API Key 与聊天接口无关，单独填 */
  var voiceApiKey: String
    get() = prefs.getString(KEY_VOICE_API_KEY, null) ?: ""
    set(value) {
      prefs.edit().putString(KEY_VOICE_API_KEY, value.trim()).apply()
    }

  var voiceAutoPlay: Boolean
    get() = prefs.getBoolean(KEY_VOICE_AUTO_PLAY, false)
    set(value) {
      prefs.edit().putBoolean(KEY_VOICE_AUTO_PLAY, value).apply()
    }

  /** 朗读语言：auto 按角色音色与文本自动判断，或 zh / ja 等语言代码 */
  var voiceLanguage: String
    get() = prefs.getString(KEY_VOICE_LANGUAGE, null) ?: "auto"
    set(value) {
      prefs.edit().putString(KEY_VOICE_LANGUAGE, value.trim().ifEmpty { "auto" }).apply()
    }

  fun saveVoice(apiKey: String, autoPlay: Boolean, language: String = "auto") {
    prefs.edit()
      .putString(KEY_VOICE_API_KEY, apiKey.trim())
      .putBoolean(KEY_VOICE_AUTO_PLAY, autoPlay)
      .putString(KEY_VOICE_LANGUAGE, language.trim().ifEmpty { "auto" })
      .apply()
  }

  /** 开发者模式：设置页版本号连点 7 次并输入密码后开启，持久保存 */
  var developerMode: Boolean
    get() = prefs.getBoolean(KEY_DEVELOPER_MODE, false)
    set(value) {
      prefs.edit().putBoolean(KEY_DEVELOPER_MODE, value).apply()
    }

  /** 清掉用户改动，回到 ai.properties 的默认值 */
  fun reset() {
    prefs.edit().clear().apply()
  }

  /** 转成调用层要的配置；缺项直接失败，别带着空 key 去请求 */
  fun toConfig(): Result<AiConfig> = AiConfig.create(context, baseUrl, apiKey, model)

  private companion object {
    const val KEY_BASE_URL = "base_url"
    const val KEY_API_KEY = "api_key"
    const val KEY_MODEL = "model"
    const val KEY_VOICE_API_KEY = "voice_api_key"
    const val KEY_VOICE_AUTO_PLAY = "voice_auto_play"
    const val KEY_VOICE_LANGUAGE = "voice_language"
    const val KEY_DEVELOPER_MODE = "developer_mode"
  }
}
