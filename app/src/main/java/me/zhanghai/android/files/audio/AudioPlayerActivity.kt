/*
 * Copyright (c) 2026.
 * All Rights Reserved.
 */

package me.zhanghai.android.files.audio

import android.content.ComponentName
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.SeekBar
import androidx.media3.common.MediaItem
import me.zhanghai.android.files.app.AppActivity
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.AudioPlayerActivityBinding
import me.zhanghai.android.files.databinding.AudioPlayerQueueItemBinding
import java.util.concurrent.Executors

/**
 * Native "now playing" screen. [AudioPlaybackService] owns the queue and background
 * playback; this activity is only a controller attached through [MediaController].
 */
class AudioPlayerActivity : AppActivity() {
    private lateinit var binding: AudioPlayerActivityBinding
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val queueAdapter = QueueAdapter()
    private var isUserSeeking = false
    private var progressLoopStarted = false
    private var coverLoadToken = 0

    private val controllerListener: Player.Listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            updatePlayer()
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_MEDIA_METADATA_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED
                )
            ) {
                queueAdapter.notifyDataSetChanged()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // The service already advances past broken items; surface a lightweight
            // message so the user knows why playback jumped.
            binding.title.text = getString(R.string.audio_player_playback_error)
        }
    }

    private val progressUpdater = object : Runnable {
        override fun run() {
            updateProgress()
            if (!isFinishing && !isDestroyed) {
                binding.root.postDelayed(this, PROGRESS_UPDATE_INTERVAL_MS)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = AudioPlayerActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.queue.layoutManager = LinearLayoutManager(this)
        binding.queue.adapter = queueAdapter
        binding.playPause.setOnClickListener { togglePlayPause() }
        binding.previous.setOnClickListener { controller?.seekToPreviousMediaItem() }
        binding.next.setOnClickListener { controller?.seekToNextMediaItem() }
        binding.rewind.setOnClickListener { controller?.seekBack() }
        binding.forward.setOnClickListener { controller?.seekForward() }
        binding.shuffle.setOnClickListener {
            val player = controller ?: return@setOnClickListener
            player.shuffleModeEnabled = !player.shuffleModeEnabled
            updatePlayer()
        }
        binding.repeat.setOnClickListener { cycleRepeatMode() }
        binding.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) {
                isUserSeeking = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                controller?.seekTo(seekBar.progress.toLong())
                isUserSeeking = false
            }

            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    binding.position.text = formatTime(progress.toLong())
                }
            }
        })
        val token = SessionToken(this, ComponentName(this, AudioPlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync().also { future ->
            future.addListener({
                runCatching { future.get() }.onSuccess { mediaController ->
                    controller = mediaController
                    mediaController.addListener(controllerListener)
                    updatePlayer()
                    queueAdapter.notifyDataSetChanged()
                }
            }, MoreExecutors.directExecutor())
        }
    }

    private fun togglePlayPause() {
        val player = controller ?: return
        if (player.isPlaying) {
            player.pause()
        } else {
            player.play()
        }
        updatePlayer()
    }

    private fun cycleRepeatMode() {
        val player = controller ?: return
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        updatePlayer()
    }

    private fun updatePlayer() {
        val current = controller ?: return
        val metadata = current.mediaMetadata
        val uri = current.currentMediaItem?.localConfiguration?.uri
            ?: current.currentMediaItem?.requestMetadata?.mediaUri
        val tag = uri?.let { AudioTagLoader.get(it) }
        if (uri != null && tag == null) {
            AudioTagLoader.loadAsync(this, uri) {
                binding.root.post { if (!isDestroyed) updatePlayer() }
            }
        }
        binding.title.text = tag?.title
            ?: metadata.title
            ?: uri?.lastPathSegment
            ?: getString(R.string.audio_player_title)
        binding.artist.text = listOfNotNull(
            metadata.artist?.toString()?.takeIf { it.isNotBlank() },
            tag?.artist,
            metadata.albumTitle?.toString()?.takeIf { it.isNotBlank() },
            tag?.album
        ).distinct().joinToString(" · ").ifEmpty { getString(R.string.audio_player_unknown_artist) }
        binding.playPause.setImageResource(
            if (current.isPlaying) R.drawable.player_icon_pause_24dp
            else R.drawable.player_icon_play_24dp
        )
        binding.shuffle.alpha = if (current.shuffleModeEnabled) 1f else 0.4f
        when (current.repeatMode) {
            Player.REPEAT_MODE_ONE -> {
                binding.repeat.setImageResource(R.drawable.player_icon_repeat_one_24dp)
                binding.repeat.alpha = 1f
            }
            Player.REPEAT_MODE_ALL -> {
                binding.repeat.setImageResource(R.drawable.player_icon_repeat_24dp)
                binding.repeat.alpha = 1f
            }
            else -> {
                binding.repeat.setImageResource(R.drawable.player_icon_repeat_24dp)
                binding.repeat.alpha = 0.4f
            }
        }
        updateProgress()
        loadCover(current.currentMediaItem)
    }

    private fun updateProgress() {
        val current = controller ?: return
        val duration = current.duration.takeIf { it > 0 } ?: 0L
        val position = current.currentPosition.coerceAtLeast(0L)
        binding.seekBar.max = duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        if (!isUserSeeking) {
            binding.seekBar.progress = position.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }
        binding.position.text = formatTime(position)
        binding.duration.text = formatTime(duration)
    }

    /** Best-effort embedded cover art; never blocks the UI thread. */
    private fun loadCover(item: MediaItem?) {
        val uri = item?.localConfiguration?.uri ?: item?.requestMetadata?.mediaUri ?: return
        val token = ++coverLoadToken
        binding.cover.setImageResource(R.drawable.player_icon_album_48dp)
        COVER_EXECUTOR.execute {
            var retriever: MediaMetadataRetriever? = null
            val bitmap = runCatching {
                retriever = MediaMetadataRetriever()
                retriever!!.setDataSource(applicationContext, uri)
                retriever!!.embeddedPicture?.let { bytes ->
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }.getOrNull()
            runCatching { retriever?.release() }
            binding.root.post {
                if (token == coverLoadToken && bitmap != null && !isDestroyed) {
                    binding.cover.setImageBitmap(bitmap)
                    binding.cover.scaleType = ImageView.ScaleType.CENTER_CROP
                }
            }
        }
    }

    private fun formatTime(milliseconds: Long): String {
        val totalSeconds = (milliseconds / 1000).coerceAtLeast(0)
        return String.format(java.util.Locale.ROOT, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
    }

    override fun onStart() {
        super.onStart()
        if (!progressLoopStarted) {
            progressLoopStarted = true
            binding.root.post(progressUpdater)
        }
    }

    override fun onStop() {
        binding.root.removeCallbacks(progressUpdater)
        progressLoopStarted = false
        super.onStop()
    }

    override fun onDestroy() {
        controller?.removeListener(controllerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        controllerFuture = null
        super.onDestroy()
    }

    private inner class QueueAdapter : RecyclerView.Adapter<QueueAdapter.Holder>() {
        inner class Holder(val binding: AudioPlayerQueueItemBinding) :
            RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(
                AudioPlayerQueueItemBinding.inflate(
                    LayoutInflater.from(parent.context), parent, false
                )
            )

        override fun getItemCount(): Int = controller?.mediaItemCount ?: 0

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val player = controller ?: return
            val item = player.getMediaItemAt(position)
            val metadata = item.mediaMetadata
            val isCurrent = position == player.currentMediaItemIndex
            val uri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri
            val tag = uri?.let { AudioTagLoader.get(it) }
            // 当前曲目优先用播放器实时元数据（Media3 边播边提取），其余行用标签缓存。
            val title = tag?.title
                ?: (if (isCurrent) player.mediaMetadata.title else null)
                ?: metadata.title
                ?: uri?.lastPathSegment
                ?: "?"
            val artist = (if (isCurrent) player.mediaMetadata.artist else null)
                ?: tag?.artist
                ?: metadata.artist
                ?: tag?.album
                ?: ""
            holder.binding.index.text = (position + 1).toString()
            holder.binding.title.text = title
            holder.binding.artist.text = artist
            holder.binding.title.alpha = if (isCurrent) 1f else 0.7f
            holder.binding.index.alpha = if (isCurrent) 1f else 0.5f
            if (uri != null && tag == null) {
                AudioTagLoader.loadAsync(holder.binding.root.context, uri) {
                    // 队列很短，整表刷新即可，避免 holder 复用导致的错位更新
                    binding.root.post {
                        if (!isDestroyed) {
                            queueAdapter.notifyDataSetChanged()
                        }
                    }
                }
            }
            holder.binding.root.setOnClickListener {
                controller?.let {
                    it.seekToDefaultPosition(position)
                    it.play()
                }
            }
        }
    }

    companion object {
        private const val PROGRESS_UPDATE_INTERVAL_MS = 500L
        private val COVER_EXECUTOR = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "audio-cover").apply { isDaemon = true }
        }
    }
}
