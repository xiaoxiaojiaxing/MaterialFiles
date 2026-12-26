/*
 * Copyright (c) 2026.
 * All Rights Reserved.
 */

package me.zhanghai.android.files.audio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.fileProviderUri

/** Opens a list of files with the app's own provider and hands playback to the media service. */
object AudioPlayback {
    fun play(context: Context, files: List<FileItem>, startIndex: Int = 0) {
        val audioFiles = files.filter { !it.attributes.isDirectory && it.mimeType.type == "audio" }
            .distinctBy { it.path }
        if (audioFiles.isEmpty()) return
        val safeStartIndex = startIndex.coerceIn(0, audioFiles.lastIndex)
        val token = SessionToken(
            context,
            ComponentName(context, AudioPlaybackService::class.java)
        )
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            runCatching { future.get() }.onSuccess { controller ->
                try {
                    val items = audioFiles.map { file ->
                        AudioPlaybackService.mediaItem(
                            file.path.fileProviderUri,
                            file.path.fileName?.toString() ?: file.path.toString()
                        )
                    }
                    controller.setMediaItems(items, safeStartIndex, 0L)
                    controller.prepare()
                    controller.play()
                    context.startActivity(Intent(context, AudioPlayerActivity::class.java))
                } finally {
                    MediaController.releaseFuture(future)
                }
            }
        }, MoreExecutors.directExecutor())
    }
}
