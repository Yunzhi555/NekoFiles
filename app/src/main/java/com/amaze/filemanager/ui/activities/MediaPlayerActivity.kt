/*
 * Copyright (C) 2014-2026 Arpit Khurana <arpitkh96@gmail.com>, Vishal Nehra <vishalmeham2@gmail.com>,
 * Emmanuel Messulam<emmanuelbendavid@gmail.com>, Raymond Lai <airwave209gt at gmail.com> and Contributors.
 *
 * This file is part of NekoFiles (based on Amaze File Manager).
 *
 * NekoFiles is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.amaze.filemanager.ui.activities

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.amaze.filemanager.R
import com.amaze.filemanager.filesystem.files.FileUtils
import com.amaze.filemanager.ui.media.AudioVideoSplitDialog
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import com.amaze.filemanager.ui.dialogs.chooser.NekoChooserSheet
import com.amaze.filemanager.ui.icons.MimeTypes
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Built-in audio/video player. Uses Media3 ExoPlayer with FFmpeg software decoders (nextlib) as a
 * fallback when the platform codecs cannot decode a format, so a wide range of containers and
 * codecs (MKV, FLV, TS, AC3, DTS, FLAC, ALAC, Opus, etc.) play without external apps.
 *
 * Features: playlist navigation in the current folder, auto-hiding overlay controls, playback speed,
 * aspect ratio switching, rotation, gesture seeking/brightness/volume, double-tap seek, external
 * subtitle discovery (same-name .srt/.vtt/.ass/.ssa) and a clear fallback to "Open with" on errors.
 */
@OptIn(UnstableApi::class)
class MediaPlayerActivity : ThemedActivity() {

    private lateinit var playerView: PlayerView
    private lateinit var player: ExoPlayer
    private lateinit var gestureLayer: View
    private lateinit var topBar: LinearLayout
    private lateinit var bottomControls: LinearLayout
    private lateinit var audioPlaceholder: LinearLayout
    private lateinit var audioTitle: TextView
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var buffering: ProgressBar
    private lateinit var seekBar: SeekBar
    private lateinit var timeCurrent: TextView
    private lateinit var timeDuration: TextView
    private lateinit var playPause: ImageButton
    private lateinit var prevButton: ImageButton
    private lateinit var nextButton: ImageButton
    private lateinit var speedButton: TextView
    private lateinit var aspectButton: ImageButton
    private lateinit var backButton: ImageButton
    private lateinit var splitButton: ImageButton
    private lateinit var rotateButton: ImageButton
    private lateinit var osdView: TextView
    private lateinit var errorOverlay: LinearLayout
    private lateinit var errorText: TextView
    private lateinit var errorDetail: TextView
    private lateinit var errorRetry: TextView
    private lateinit var errorOpenWith: TextView

    private data class MediaEntry(
        val name: String,
        val file: File?,
        val uri: Uri,
        val isAudio: Boolean,
    )

    private val playlist = ArrayList<MediaEntry>()
    private var index = 0
    private var userSeeking = false
    private var controlsVisible = true
    private var errorShowing = false
    private var playbackSpeed = 1.0f
    private var resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT

    private val handler = Handler(Looper.getMainLooper())
    private var audioManager: AudioManager? = null
    private var startBrightness = -1f
    private var startVolume = 0

    private val ticker =
        object : Runnable {
            override fun run() {
                updateProgress()
                handler.postDelayed(this, 500)
            }
        }

    private val hideControlsRunnable = Runnable { hideControls() }

    private val osdHideRunnable = Runnable {
        osdView.animate().alpha(0f).setDuration(180).withEndAction {
            osdView.visibility = View.GONE
        }.start()
    }

    private val playerListener =
        object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        buffering.visibility = View.VISIBLE
                        if (!errorShowing) showControls(autoHide = false)
                    }
                    Player.STATE_READY -> {
                        buffering.visibility = View.GONE
                        errorShowing = false
                        errorOverlay.visibility = View.GONE
                        updateProgress()
                        updatePlayIcon(player.playWhenReady)
                        if (player.playWhenReady) scheduleHideControls() else showControls(autoHide = false)
                    }
                    Player.STATE_ENDED -> {
                        buffering.visibility = View.GONE
                        updatePlayIcon(false)
                        showControls(autoHide = false)
                        updateProgress()
                    }
                    Player.STATE_IDLE -> {
                        buffering.visibility = View.GONE
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePlayIcon(isPlaying)
                if (isPlaying) {
                    handler.removeCallbacks(ticker)
                    handler.post(ticker)
                    scheduleHideControls()
                } else {
                    handler.removeCallbacks(hideControlsRunnable)
                    if (!errorShowing) showControls(autoHide = false)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                buffering.visibility = View.GONE
                errorShowing = true
                NekoLog.w(
                    LogTag.UI,
                    "media playback error code=${error.errorCodeName} item=${currentEntry()?.name}",
                    error,
                )
                showError(error)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_media_player)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        hideSystemBars()

        bindViews()
        applyInsets()

        val path = intent.getStringExtra(EXTRA_PATH)
        val uriString = intent.getStringExtra(EXTRA_URI)
        val extraName = intent.getStringExtra(EXTRA_NAME)
        buildPlaylist(path, uriString, extraName)
        if (playlist.isEmpty()) {
            Toast.makeText(this, R.string.media_player_no_media, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setupPlayer()
        setupControls()
        setupGestures()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    finish()
                }
            },
        )

        loadIndex(index.coerceIn(0, playlist.size - 1))
    }

    private fun bindViews() {
        playerView = findViewById(R.id.media_player_view)
        gestureLayer = findViewById(R.id.media_gesture_layer)
        topBar = findViewById(R.id.media_top_bar)
        bottomControls = findViewById(R.id.media_bottom_controls)
        audioPlaceholder = findViewById(R.id.media_audio_placeholder)
        audioTitle = findViewById(R.id.media_audio_title)
        titleView = findViewById(R.id.media_title)
        subtitleView = findViewById(R.id.media_subtitle)
        buffering = findViewById(R.id.media_buffering)
        seekBar = findViewById(R.id.media_seek)
        timeCurrent = findViewById(R.id.media_time_current)
        timeDuration = findViewById(R.id.media_time_duration)
        playPause = findViewById(R.id.media_play_pause)
        prevButton = findViewById(R.id.media_prev)
        nextButton = findViewById(R.id.media_next)
        speedButton = findViewById(R.id.media_speed)
        aspectButton = findViewById(R.id.media_aspect)
        backButton = findViewById(R.id.media_back)
        splitButton = findViewById(R.id.media_split)
        rotateButton = findViewById(R.id.media_rotate)
        osdView = findViewById(R.id.media_osd)
        errorOverlay = findViewById(R.id.media_error_overlay)
        errorText = findViewById(R.id.media_error_text)
        errorDetail = findViewById(R.id.media_error_detail)
        errorRetry = findViewById(R.id.media_error_retry)
        errorOpenWith = findViewById(R.id.media_error_open_with)
    }

    private fun applyInsets() {
        val topPadding = topBar.paddingTop
        val bottomPadding = bottomControls.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.media_root)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            topBar.setPadding(
                topBar.paddingLeft,
                topPadding + bars.top,
                topBar.paddingRight,
                topBar.paddingBottom,
            )
            bottomControls.setPadding(
                bottomControls.paddingLeft,
                bottomControls.paddingTop,
                bottomControls.paddingRight,
                bottomPadding + bars.bottom,
            )
            insets
        }
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun setupPlayer() {
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val renderersFactory =
            NextRenderersFactory(this).setExtensionRendererMode(
                DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
            )
        val audioAttributes =
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()
        player =
            ExoPlayer.Builder(this, renderersFactory)
                .setSeekBackIncrementMs(SEEK_MS)
                .setSeekForwardIncrementMs(SEEK_MS)
                .setAudioAttributes(audioAttributes, true)
                .setHandleAudioBecomingNoisy(true)
                .build()
        player.addListener(playerListener)
        playerView.player = player
        playerView.resizeMode = resizeMode
    }

    private fun setupControls() {
        backButton.setOnClickListener { finish() }
        playPause.setOnClickListener {
            if (errorShowing) return@setOnClickListener
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0)
                }
                player.play()
            }
            scheduleHideControls()
        }
        prevButton.setOnClickListener {
            if (index > 0) {
                loadIndex(index - 1)
            } else {
                player.seekTo(0)
                showOsd(getString(R.string.media_player_restarted))
            }
        }
        nextButton.setOnClickListener {
            if (index < playlist.size - 1) {
                loadIndex(index + 1)
            } else {
                showOsd(getString(R.string.media_player_last))
            }
        }
        splitButton.setOnClickListener {
            val entry = currentEntry() ?: return@setOnClickListener
            val file = entry.file ?: return@setOnClickListener
            AudioVideoSplitDialog.show(this, file)
        }
        rotateButton.setOnClickListener {
            val landscape =
                resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            requestedOrientation =
                if (landscape) {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
        }
        aspectButton.setOnClickListener {
            resizeMode =
                when (resizeMode) {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            playerView.resizeMode = resizeMode
            showOsd(
                getString(
                    when (resizeMode) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM ->
                            R.string.media_player_aspect_zoom
                        AspectRatioFrameLayout.RESIZE_MODE_FILL ->
                            R.string.media_player_aspect_fill
                        else -> R.string.media_player_aspect_fit
                    },
                ),
            )
        }
        speedButton.setOnClickListener { showSpeedDialog() }
        errorRetry.setOnClickListener {
            if (errorShowing) {
                errorShowing = false
                errorOverlay.visibility = View.GONE
                buffering.visibility = View.VISIBLE
                player.prepare()
                player.play()
            }
        }
        errorOpenWith.setOnClickListener { openCurrentWithExternal() }
        seekBar.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val duration = safeDuration()
                        if (duration > 0) {
                            val target = duration * progress / 1000L
                            timeCurrent.text = formatTime(target)
                        }
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {
                    userSeeking = true
                    handler.removeCallbacks(hideControlsRunnable)
                }

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    userSeeking = false
                    val duration = safeDuration()
                    if (duration > 0) {
                        val target = duration * (seekBar?.progress ?: 0) / 1000L
                        player.seekTo(target)
                        timeCurrent.text = formatTime(target)
                    }
                    scheduleHideControls()
                }
            },
        )
        showControls(autoHide = false)
    }

    private fun setupGestures() {
        val slop = 24f * resources.displayMetrics.density
        val doubleTapSlop = 100f * resources.displayMetrics.density
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var lastY = 0f
        var dragMode = 0 // 0 none, 1 seek, 2 brightness, 3 volume
        var seekTarget = 0L
        var lastTapTime = 0L
        var lastTapX = 0f
        var lastTapY = 0f
        var doubleTapHandled = false

        gestureLayer.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    lastX = event.x
                    lastY = event.y
                    dragMode = 0
                    doubleTapHandled = false
                    val now = System.currentTimeMillis()
                    val dist = kotlin.math.hypot((event.x - lastTapX).toDouble(), (event.y - lastTapY).toDouble())
                    if (now - lastTapTime < 280 && dist < doubleTapSlop) {
                        doubleTapHandled = true
                        lastTapTime = 0L
                        handleDoubleTap(event.x)
                    } else {
                        lastTapTime = now
                        lastTapX = event.x
                        lastTapY = event.y
                    }
                    startBrightness = currentBrightness()
                    startVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (doubleTapHandled) return@setOnTouchListener true
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (dragMode == 0 && (abs(dx) > slop || abs(dy) > slop)) {
                        dragMode =
                            when {
                                abs(dx) > abs(dy) -> 1
                                downX < gestureLayer.width / 2f -> 2
                                else -> 3
                            }
                        handler.removeCallbacks(hideControlsRunnable)
                    }
                    when (dragMode) {
                        1 -> {
                            val duration = safeDuration()
                            if (duration > 0) {
                                val span = min(duration, 180_000L)
                                val delta = (dx / max(1, gestureLayer.width) * span).toLong()
                                seekTarget = (player.currentPosition + delta).coerceIn(0L, duration)
                                val sign = if (delta >= 0) "+" else "-"
                                showOsd(
                                    getString(
                                        R.string.media_player_seek_preview,
                                        sign + formatTime(abs(delta)),
                                        formatTime(seekTarget),
                                    ),
                                    autoHide = false,
                                )
                            }
                        }
                        2 -> {
                            val delta = (downY - event.y) / max(1, gestureLayer.height) * 1.6f
                            val value = (startBrightness + delta).coerceIn(0.01f, 1f)
                            val attrs = window.attributes
                            attrs.screenBrightness = value
                            window.attributes = attrs
                            showOsd(
                                getString(R.string.media_player_brightness, (value * 100).toInt()),
                                autoHide = false,
                            )
                        }
                        3 -> {
                            val delta = (downY - event.y) / max(1, gestureLayer.height)
                            val maxVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
                            if (maxVol > 0) {
                                val value = (startVolume + (delta * maxVol).toInt()).coerceIn(0, maxVol)
                                audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
                                showOsd(
                                    getString(
                                        R.string.media_player_volume,
                                        (value * 100 / maxVol),
                                    ),
                                    autoHide = false,
                                )
                            }
                        }
                    }
                    lastX = event.x
                    lastY = event.y
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    when (dragMode) {
                        1 -> {
                            if (safeDuration() > 0) player.seekTo(seekTarget)
                            hideOsdSoon()
                            scheduleHideControls()
                        }
                        2, 3 -> {
                            hideOsdSoon()
                            scheduleHideControls()
                        }
                        else -> {
                            if (!doubleTapHandled && event.actionMasked == MotionEvent.ACTION_UP) {
                                if (controlsVisible) hideControls() else showControls()
                            }
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun handleDoubleTap(x: Float) {
        if (errorShowing) return
        val w = max(1, gestureLayer.width)
        when {
            x < w / 3f -> {
                val target = (player.currentPosition - SEEK_MS).coerceAtLeast(0L)
                player.seekTo(target)
                showOsd(getString(R.string.media_player_rewind, SEEK_MS / 1000))
                scheduleHideControls()
            }
            x > w * 2 / 3f -> {
                val duration = safeDuration()
                val target =
                    if (duration > 0) {
                        (player.currentPosition + SEEK_MS).coerceAtMost(duration)
                    } else {
                        player.currentPosition + SEEK_MS
                    }
                player.seekTo(target)
                showOsd(getString(R.string.media_player_forward, SEEK_MS / 1000))
                scheduleHideControls()
            }
            else -> {
                if (player.isPlaying) player.pause() else player.play()
            }
        }
    }

    private fun currentBrightness(): Float {
        val current = window.attributes.screenBrightness
        if (current >= 0f) return current
        return try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        } catch (e: Exception) {
            0.5f
        }
    }

    private fun showSpeedDialog() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val labels = speeds.map { String.format(Locale.getDefault(), "%.2fx", it).replace(".00", ".0") }
        val checked = speeds.indexOfFirst { abs(it - playbackSpeed) < 0.01f }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.media_player_speed_title)
            .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, which ->
                playbackSpeed = speeds[which]
                player.setPlaybackSpeed(playbackSpeed)
                speedButton.text = labels[which]
                dialog.dismiss()
                showOsd(getString(R.string.media_player_speed_toast, labels[which]))
                scheduleHideControls()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun buildPlaylist(path: String?, uriString: String?, extraName: String?) {
        playlist.clear()
        if (!path.isNullOrEmpty()) {
            val current = File(path)
            val parent = current.parentFile
            val siblings =
                try {
                    parent?.listFiles()
                } catch (e: Exception) {
                    null
                }
            if (siblings != null) {
                val files = siblings.filter { it.isFile && FileUtils.isMediaName(it.name) }
                val sorted = files.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                for (f in sorted) {
                    playlist.add(
                        MediaEntry(
                            name = f.name,
                            file = f,
                            uri = Uri.fromFile(f),
                            isAudio = FileUtils.isAudioName(f.name),
                        ),
                    )
                }
            }
            if (playlist.none { it.file?.absolutePath == current.absolutePath }) {
                playlist.clear()
                playlist.add(
                    MediaEntry(
                        name = extraName ?: current.name,
                        file = current,
                        uri = Uri.fromFile(current),
                        isAudio = FileUtils.isAudioName(current.name),
                    ),
                )
            }
            val found = playlist.indexOfFirst { it.file?.absolutePath == current.absolutePath }
            index = if (found >= 0) found else 0
        } else if (!uriString.isNullOrEmpty()) {
            val uri = Uri.parse(uriString)
            val mime =
                try {
                    contentResolver.getType(uri)
                } catch (e: Exception) {
                    null
                }
            val name = extraName ?: uri.lastPathSegment ?: getString(R.string.media_player_title)
            val audio =
                mime?.startsWith("audio/") == true || FileUtils.isAudioName(name)
            playlist.add(MediaEntry(name, null, uri, audio))
            index = 0
        }
    }

    private fun currentEntry(): MediaEntry? = playlist.getOrNull(index)

    private fun loadIndex(newIndex: Int) {
        if (newIndex !in playlist.indices) return
        index = newIndex
        val entry = playlist[index]
        errorShowing = false
        errorOverlay.visibility = View.GONE
        buffering.visibility = View.VISIBLE
        seekBar.progress = 0
        userSeeking = false
        timeCurrent.text = formatTime(0)
        timeDuration.text = formatTime(0)
        titleView.text = entry.name
        audioTitle.text = entry.name
        splitButton.visibility =
            if (!entry.isAudio && entry.file != null && FileUtils.isVideoName(entry.name)) {
                View.VISIBLE
            } else {
                View.GONE
            }
        subtitleView.text =
            if (playlist.size > 1) {
                getString(R.string.media_player_index, index + 1, playlist.size)
            } else {
                getString(if (entry.isAudio) R.string.media_player_audio else R.string.media_player_video)
            }
        audioPlaceholder.visibility = if (entry.isAudio) View.VISIBLE else View.GONE
        prevButton.alpha = if (index > 0) 1f else 0.3f
        nextButton.alpha = if (index < playlist.size - 1) 1f else 0.3f
        updatePlayIcon(true)

        val builder = MediaItem.Builder().setUri(entry.uri).setMediaId(entry.name)
        findSubtitle(entry)?.let { (subFile, mime) ->
            val config =
                MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subFile))
                    .setMimeType(mime)
                    .setLanguage("und")
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
            builder.setSubtitleConfigurations(listOf(config))
        }
        try {
            player.setMediaItem(builder.build())
            player.setPlaybackSpeed(playbackSpeed)
            player.prepare()
            player.playWhenReady = true
            showControls(autoHide = false)
        } catch (e: Exception) {
            buffering.visibility = View.GONE
            NekoLog.w(LogTag.UI, "failed to load media: ${entry.name}", e)
            showError(null)
        }
    }

    private fun findSubtitle(entry: MediaEntry): Pair<File, String>? {
        val file = entry.file ?: return null
        val parent = file.parentFile ?: return null
        val base = file.nameWithoutExtension
        val candidates =
            listOf(
                "srt" to "application/x-subrip",
                "vtt" to "text/vtt",
                "ass" to "text/x-ssa",
                "ssa" to "text/x-ssa",
            )
        return try {
            val files = parent.listFiles() ?: return null
            for ((ext, mime) in candidates) {
                val match =
                    files.firstOrNull {
                        it.isFile && it.nameWithoutExtension.equals(base, ignoreCase = true) &&
                            it.extension.equals(ext, ignoreCase = true)
                    }
                if (match != null) return match to mime
            }
            null
        } catch (e: Exception) {
            null
        }
    }

    private fun showError(error: PlaybackException?) {
        errorShowing = true
        buffering.visibility = View.GONE
        handler.removeCallbacks(hideControlsRunnable)
        topBar.visibility = View.VISIBLE
        topBar.alpha = 1f
        bottomControls.visibility = View.INVISIBLE
        val (titleRes, detailRes) =
            when (error?.errorCode) {
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ->
                    R.string.media_player_error_decode to R.string.media_player_error_decode_detail
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                    R.string.media_player_error_not_found to R.string.media_player_error_not_found_detail
                else -> R.string.media_player_error to R.string.media_player_error_detail
            }
        errorText.setText(titleRes)
        errorDetail.setText(detailRes)
        errorOverlay.visibility = View.VISIBLE
        errorOverlay.alpha = 0f
        errorOverlay.animate().alpha(1f).setDuration(180).start()
    }

    private fun openCurrentWithExternal() {
        val entry = currentEntry() ?: return
        val uri =
            try {
                if (entry.file != null) {
                    FileProvider.getUriForFile(this, packageName, entry.file)
                } else {
                    entry.uri
                }
            } catch (e: Exception) {
                entry.uri
            }
        val mime =
            entry.file?.let { MimeTypes.getMimeType(it.absolutePath, false) }
                ?: contentResolver.getType(entry.uri)
                ?: "*/*"
        NekoChooserSheet.showOpen(this, arrayListOf(uri), mime, useNewStack = false)
    }

    private fun updatePlayIcon(playing: Boolean) {
        playPause.setImageResource(
            if (playing) R.drawable.ic_pause_black_36dp else R.drawable.ic_play_arrow_black_36dp,
        )
        playPause.contentDescription =
            getString(if (playing) R.string.media_player_pause else R.string.media_player_play)
    }

    private fun updateProgress() {
        val duration = safeDuration()
        val position = try {
            player.currentPosition.coerceAtLeast(0L)
        } catch (e: Exception) {
            0L
        }
        if (!userSeeking) {
            if (duration > 0) {
                seekBar.progress = (position * 1000L / duration).toInt().coerceIn(0, 1000)
                timeCurrent.text = formatTime(position)
                timeDuration.text = formatTime(duration)
            } else {
                seekBar.progress = 0
                timeCurrent.text = formatTime(position)
                timeDuration.text = "00:00"
            }
        }
        // Buffered secondary progress
        try {
            val buffered = player.bufferedPosition
            if (duration > 0) {
                seekBar.secondaryProgress = (buffered * 1000L / duration).toInt().coerceIn(0, 1000)
            }
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun safeDuration(): Long {
        val d = try {
            player.duration
        } catch (e: Exception) {
            C.TIME_UNSET
        }
        return if (d == C.TIME_UNSET || d < 0) 0L else d
    }

    private fun showControls(autoHide: Boolean = true) {
        controlsVisible = true
        topBar.visibility = View.VISIBLE
        bottomControls.visibility = View.VISIBLE
        topBar.animate().alpha(1f).setDuration(150).start()
        bottomControls.animate().alpha(1f).setDuration(150).start()
        if (autoHide) scheduleHideControls() else handler.removeCallbacks(hideControlsRunnable)
    }

    private fun hideControls() {
        if (!player.isPlaying || userSeeking || errorShowing) return
        controlsVisible = false
        handler.removeCallbacks(hideControlsRunnable)
        topBar.animate().alpha(0f).setDuration(200).withEndAction {
            if (!controlsVisible) topBar.visibility = View.INVISIBLE
        }.start()
        bottomControls.animate().alpha(0f).setDuration(200).withEndAction {
            if (!controlsVisible) bottomControls.visibility = View.INVISIBLE
        }.start()
        hideSystemBars()
    }

    private fun scheduleHideControls() {
        handler.removeCallbacks(hideControlsRunnable)
        if (player.isPlaying && !errorShowing) {
            handler.postDelayed(hideControlsRunnable, 4000)
        }
    }

    private fun showOsd(text: String, autoHide: Boolean = true) {
        osdView.text = text
        osdView.visibility = View.VISIBLE
        osdView.alpha = 1f
        handler.removeCallbacks(osdHideRunnable)
        if (autoHide) handler.postDelayed(osdHideRunnable, 1200)
    }

    private fun hideOsdSoon() {
        handler.removeCallbacks(osdHideRunnable)
        handler.postDelayed(osdHideRunnable, 350)
    }

    private fun formatTime(ms: Long): String {
        val totalSeconds = (ms / 1000).coerceAtLeast(0)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    override fun onStop() {
        super.onStop()
        try {
            if (player.isPlaying) {
                player.pause()
            }
        } catch (e: Exception) {
            // ignore
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            player.removeListener(playerListener)
            player.release()
        } catch (e: Exception) {
            // ignore
        }
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_PATH = "nekofiles_media_path"
        private const val EXTRA_URI = "nekofiles_media_uri"
        private const val EXTRA_NAME = "nekofiles_media_name"
        private const val SEEK_MS = 10_000L

        fun open(context: Context, path: String, name: String?) {
            val intent =
                Intent(context, MediaPlayerActivity::class.java).apply {
                    putExtra(EXTRA_PATH, path)
                    if (!name.isNullOrEmpty()) putExtra(EXTRA_NAME, name)
                }
            context.startActivity(intent)
        }

        fun openUri(context: Context, uri: Uri, name: String?) {
            val intent =
                Intent(context, MediaPlayerActivity::class.java).apply {
                    putExtra(EXTRA_URI, uri.toString())
                    if (!name.isNullOrEmpty()) putExtra(EXTRA_NAME, name)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            context.startActivity(intent)
        }
    }
}
