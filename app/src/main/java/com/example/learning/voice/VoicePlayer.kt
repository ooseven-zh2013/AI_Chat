package com.example.learning.voice

import android.content.Context
import android.media.MediaPlayer
import com.example.learning.R
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resumeWithException

/** 按顺序播放本地 mp3 文件；配合协程取消做「停止朗读」 */
class VoicePlayer(private val context: Context) {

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
      continuation.resumeWithException(
        VoiceException(
          context.getString(
            R.string.voice_file_play_failed,
            error.message ?: context.getString(R.string.unknown_error),
          )
        )
      )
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
        continuation.resumeWithException(
          VoiceException(context.getString(R.string.voice_play_failed, what, extra))
        )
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
