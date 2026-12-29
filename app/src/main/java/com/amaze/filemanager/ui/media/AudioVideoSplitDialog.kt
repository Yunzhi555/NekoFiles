/*
 * Copyright (C) 2014-2026 NekoFiles contributors
 *
 * This file is part of Amaze File Manager / NekoFiles.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.amaze.filemanager.ui.media

import android.content.DialogInterface
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.amaze.filemanager.R
import com.amaze.filemanager.ui.activities.MediaPlayerActivity
import java.io.File

/**
 * Entry UI for the audio/video separation feature. Shows a mode chooser, runs
 * [AudioVideoSplitter] on a worker thread with a progress dialog and reports the result (with
 * quick playback buttons). The source file is never modified.
 */
object AudioVideoSplitDialog {

    fun show(activity: AppCompatActivity, source: File, onFinished: Runnable? = null) {
        if (!source.isFile) {
            Toast.makeText(activity, R.string.split_av_err_source, Toast.LENGTH_SHORT).show()
            return
        }
        val modes =
            arrayOf(
                activity.getString(R.string.split_av_mode_audio),
                activity.getString(R.string.split_av_mode_video),
                activity.getString(R.string.split_av_mode_both),
            )
        var selected = 2
        AlertDialog.Builder(activity)
            .setTitle(R.string.split_av_title)
            .setMessage(activity.getString(R.string.split_av_message, source.name))
            .setSingleChoiceItems(modes, selected) { _, which -> selected = which }
            .setNegativeButton(R.string.split_av_cancel, null)
            .setPositiveButton(R.string.split_av_start) { _, _ ->
                start(activity, source, AudioVideoSplitter.optionMode(selected), onFinished)
            }
            .show()
    }

    private fun start(
        activity: AppCompatActivity,
        source: File,
        mode: AvSplitMode,
        onFinished: Runnable?,
    ) {
        val density = activity.resources.displayMetrics.density
        val padding = (24 * density).toInt()
        val container =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, padding / 2, padding, 0)
            }
        val progressText =
            TextView(activity).apply {
                text = activity.getString(R.string.split_av_progress, 0)
            }
        val progressBar =
            ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = 0
            }
        container.addView(progressText)
        container.addView(
            progressBar,
            LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = (12 * density).toInt() },
        )

        var cancelled = false
        val dialog =
            AlertDialog.Builder(activity)
                .setTitle(R.string.split_av_progress_title)
                .setView(container)
                .setCancelable(false)
                .setNegativeButton(R.string.split_av_cancel, null)
                .create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_NEGATIVE)?.setOnClickListener {
                cancelled = true
                dialog.dismiss()
            }
        }
        dialog.show()

        val mainHandler = Handler(Looper.getMainLooper())
        Thread(
                {
                    try {
                        val result =
                            AudioVideoSplitter.split(
                                source = source,
                                mode = mode,
                                onProgress = { percent ->
                                    mainHandler.post {
                                        if (
                                            !activity.isFinishing &&
                                                !activity.isDestroyed &&
                                                dialog.isShowing
                                        ) {
                                            progressBar.progress = percent
                                            progressText.text =
                                                activity.getString(
                                                    R.string.split_av_progress,
                                                    percent,
                                                )
                                        }
                                    }
                                },
                                isCancelled = { cancelled },
                            )
                        mainHandler.post {
                            if (activity.isFinishing || activity.isDestroyed) return@post
                            if (dialog.isShowing) dialog.dismiss()
                            showResult(activity, result, onFinished)
                        }
                    } catch (e: AvSplitException) {
                        mainHandler.post {
                            if (activity.isFinishing || activity.isDestroyed) return@post
                            if (dialog.isShowing) dialog.dismiss()
                            if (e.code == AvSplitException.Code.CANCELLED) {
                                Toast.makeText(
                                        activity,
                                        R.string.split_av_cancelled,
                                        Toast.LENGTH_SHORT,
                                    )
                                    .show()
                            } else {
                                showError(activity, e, onFinished)
                            }
                        }
                    } catch (e: Throwable) {
                        mainHandler.post {
                            if (activity.isFinishing || activity.isDestroyed) return@post
                            if (dialog.isShowing) dialog.dismiss()
                            showError(
                                activity,
                                AvSplitException(AvSplitException.Code.MUX_FAILED, e),
                                onFinished,
                            )
                        }
                    }
                },
                "neko-av-split",
            )
            .start()
    }

    private fun showResult(
        activity: AppCompatActivity,
        result: AudioVideoSplitter.Result,
        onFinished: Runnable?,
    ) {
        val audio = result.audioFile
        val video = result.videoFile
        val lines = ArrayList<String>()
        if (audio != null) {
            lines.add(activity.getString(R.string.split_av_result_audio_line, audio.name))
        }
        if (video != null) {
            lines.add(activity.getString(R.string.split_av_result_video_line, video.name))
        }
        val builder =
            AlertDialog.Builder(activity)
                .setTitle(R.string.split_av_done_title)
                .setMessage(activity.getString(R.string.split_av_done_message, lines.joinToString("\n")))
                .setNegativeButton(R.string.split_av_ok, null)
                .setOnDismissListener { onFinished?.run() }
        if (audio != null) {
            builder.setPositiveButton(R.string.split_av_play_audio) { _, _ ->
                MediaPlayerActivity.open(activity, audio.absolutePath, audio.name)
            }
            if (video != null) {
                builder.setNeutralButton(R.string.split_av_play_video) { _, _ ->
                    MediaPlayerActivity.open(activity, video.absolutePath, video.name)
                }
            }
        } else if (video != null) {
            builder.setPositiveButton(R.string.split_av_play_video) { _, _ ->
                MediaPlayerActivity.open(activity, video.absolutePath, video.name)
            }
        }
        builder.show()
    }

    private fun showError(
        activity: AppCompatActivity,
        error: AvSplitException,
        onFinished: Runnable?,
    ) {
        val message =
            when (error.code) {
                AvSplitException.Code.SOURCE_MISSING -> activity.getString(R.string.split_av_err_source)
                AvSplitException.Code.NO_AUDIO_TRACK ->
                    activity.getString(R.string.split_av_err_no_audio)
                AvSplitException.Code.NO_VIDEO_TRACK ->
                    activity.getString(R.string.split_av_err_no_video)
                AvSplitException.Code.NO_TRACKS -> activity.getString(R.string.split_av_err_no_tracks)
                AvSplitException.Code.UNSUPPORTED ->
                    activity.getString(R.string.split_av_err_unsupported)
                AvSplitException.Code.IO_ERROR ->
                    activity.getString(R.string.split_av_err_io, error.cause?.message ?: "")
                AvSplitException.Code.MUX_FAILED -> activity.getString(R.string.split_av_err_mux)
                AvSplitException.Code.AUDIO_FAILED ->
                    activity.getString(R.string.split_av_err_audio)
                AvSplitException.Code.CANCELLED -> activity.getString(R.string.split_av_cancelled)
            }
        AlertDialog.Builder(activity)
            .setTitle(R.string.split_av_failed_title)
            .setMessage(message)
            .setPositiveButton(R.string.split_av_ok, null)
            .setOnDismissListener { onFinished?.run() }
            .show()
    }
}
