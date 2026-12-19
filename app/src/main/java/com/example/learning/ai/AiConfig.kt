package com.example.learning.ai

import android.content.Context
import com.example.learning.R

/**
 * 接口配置。对应 Python 版 config.py 的 Settings。
 *
 * 值不再写死在编译期：由 SettingsStore 提供（用户保存的值优先，
 * 没有就用 ai.properties 打进来的默认值），最后经 [create] 校验。
 */
data class AiConfig(
  val baseUrl: String,
  val apiKey: String,
  val model: String,
) {
  val chatUrl: String get() = "$baseUrl/chat/completions"

  val modelsUrl: String get() = "$baseUrl/models"

  /** 界面上显示的密钥，只露头尾 */
  val maskedKey: String
    get() = if (apiKey.length <= 10) "****" else "${apiKey.take(4)}…${apiKey.takeLast(4)}"

  companion object {

    /**
     * 校验并规范化。
     * [requireModel] 为 false 时允许模型名为空 —— 拉模型列表用不着模型名。
     */
    fun create(
      context: Context,
      baseUrl: String,
      apiKey: String,
      model: String,
      requireModel: Boolean = true,
    ): Result<AiConfig> {
      val missing = when {
        baseUrl.isBlank() -> context.getString(R.string.config_missing_base_url)
        apiKey.isBlank() -> context.getString(R.string.config_missing_api_key)
        requireModel && model.isBlank() -> context.getString(R.string.config_missing_model)
        else -> null
      }

      if (missing != null) {
        return Result.failure(
          AiException(context.getString(R.string.config_missing_message, missing))
        )
      }

      return Result.success(
        AiConfig(
          baseUrl = normalizeBaseUrl(baseUrl),
          apiKey = apiKey.trim(),
          model = model.trim(),
        )
      )
    }

    /** baseUrl 只应写到 /v1；有人习惯把 /chat/completions 也写进去，这里兜一下 */
    fun normalizeBaseUrl(raw: String): String =
      raw.trim().trimEnd('/').removeSuffix("/chat/completions")
  }
}
