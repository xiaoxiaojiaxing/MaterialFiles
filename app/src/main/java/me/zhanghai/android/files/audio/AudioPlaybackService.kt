/*
 * Copyright (c) 2026.
 * All Rights Reserved.
 */

package me.zhanghai.android.files.audio

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures

/**
 * Process-wide audio playback owner.
 *
 * The service keeps the [ExoPlayer] instance (and therefore the queue) alive across
 * activity navigation and app switching; [MediaSessionService] derives the media
 * notification and system media controls from the session automatically.
 */
class AudioPlaybackService : MediaSessionService() {
    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val exoPlayer = ExoPlayer.Builder(this)
            // true: transient focus loss ducks, permanent loss pauses, gain resumes.
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            // Pause when headphones are unplugged / Bluetooth is disconnected.
            .setHandleAudioBecomingNoisy(true)
            // Keep Wi-Fi/CPU alive while streaming from WebDAV / OpenList / SMB in background.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player = exoPlayer
        exoPlayer.addListener(PlayerEventListener())
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, AudioPlayerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        mediaSession = MediaSession.Builder(this, exoPlayer)
            .setCallback(PlaybackCallback())
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = player
        // Swiping the app away from recents: keep audio playing (that is what a music
        // player is for) unless nothing is actually playing any more.
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        player?.release()
        mediaSession?.release()
        mediaSession = null
        player = null
        super.onDestroy()
    }

    /** Keeps playback resilient: a broken track must not stall the whole queue. */
    private inner class PlayerEventListener : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            val player = player ?: return
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            } else {
                player.stop()
            }
        }
    }

    private class PlaybackCallback : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ) = Futures.immediateFuture(
            mediaItems.map { item ->
                val uri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri
                if (uri == null) item else item.buildUpon()
                    .setMediaId("mf_audio:${uri}")
                    .setUri(uri)
                    .setRequestMetadata(
                        item.requestMetadata.buildUpon().setMediaUri(uri).build()
                    )
                    .setMediaMetadata(
                        item.mediaMetadata.buildUpon()
                            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                            .setTitle(item.mediaMetadata.title ?: uri.lastPathSegment ?: "Audio")
                            .build()
                    )
                    .build()
            }
        )
    }

    companion object {
        fun mediaItem(uri: Uri, title: String, subtitle: String? = null): MediaItem =
            MediaItem.Builder()
                .setMediaId("mf_audio:${uri}")
                .setUri(uri)
                .setRequestMetadata(
                    MediaItem.RequestMetadata.Builder().setMediaUri(uri).build()
                )
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(title)
                        .setArtist(subtitle)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                        .build()
                )
                .build()
    }
}
