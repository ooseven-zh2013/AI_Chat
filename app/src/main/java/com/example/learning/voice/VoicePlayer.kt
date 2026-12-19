package com.example.learning.voice

import android.media.MediaPlayer
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resumeWithException

/** 按顺序播放本地 mp3 文件；配合协程取消做「停止朗读」 */
class VoicePlayer {

  private var player: MediaPlayer? = null

  suspend fun play(files: List<File>) {
    for (file in files) {
      playOne(file)
    }
  }

  private suspend fun playOne(file: File) = suspendCancellableCoroutine<Unit> { continuation ->
    stop()

    val media = MediaPlayer()
    player = media

    try {
      media.setDataSource(file.absolutePath)
    } catch (error: Exception) {
      if (player === media) player = null
      runCatching { media.release() }
      continuation.resumeWithException(VoiceException("音频文件无法播放：${error.message ?: "未知错误"}"))
      return@suspendCancellableCoroutine
    }

    media.setOnPreparedListener { mp ->
      if (!continuation.isActive) return@setOnPreparedListener
      mp.start()
    }

    media.setOnCompletionListener { mp ->
      if (player === mp) player = null
      runCatching { mp.release() }
      if (continuation.isActive) continuation.resumeWith(Result.success(Unit))
    }

    media.setOnErrorListener { mp, what, extra ->
      if (player === mp) player = null
      runCatching { mp.release() }
      if (continuation.isActive) {
        continuation.resumeWithException(VoiceException("播放失败（$what/$extra）"))
      }
      true
    }

    continuation.invokeOnCancellation {
      if (player === media) player = null
      runCatching { media.stop() }
      runCatching { media.release() }
    }

    media.prepareAsync()
  }

  fun stop() {
    val current = player ?: return
    player = null
    runCatching { if (current.isPlaying) current.stop() }
    runCatching { current.reset() }
    runCatching { current.release() }
  }
}
