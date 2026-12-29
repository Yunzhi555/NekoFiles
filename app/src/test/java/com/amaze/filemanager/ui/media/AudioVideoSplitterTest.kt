package com.amaze.filemanager.ui.media

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class AudioVideoSplitterTest {

    @Test
    fun optionModeMapsDialogChoices() {
        assertEquals(AvSplitMode.AUDIO_ONLY, AudioVideoSplitter.optionMode(0))
        assertEquals(AvSplitMode.VIDEO_ONLY, AudioVideoSplitter.optionMode(1))
        assertEquals(AvSplitMode.BOTH, AudioVideoSplitter.optionMode(2))
        assertEquals(AvSplitMode.BOTH, AudioVideoSplitter.optionMode(99))
    }

    @Test
    fun baseNameStripsOnlyLastExtension() {
        assertEquals("movie.final", AudioVideoSplitter.baseName("movie.final.mp4"))
        assertEquals("clip", AudioVideoSplitter.baseName("clip"))
        assertEquals(".nomedia", AudioVideoSplitter.baseName(".nomedia"))
        assertEquals("noext", AudioVideoSplitter.baseName("noext"))
    }

    @Test
    fun uniqueOutputFileAvoidsOverwriting() {
        val dir = File.createTempFile("neko_split_", "").let {
            it.delete()
            it.mkdirs()
            it
        }
        try {
            assertEquals(
                "clip_audio.mp3",
                AudioVideoSplitter.uniqueOutputFile(dir, "clip", "_audio", "mp3").name,
            )
            File(dir, "clip_audio.mp3").writeText("1")
            assertEquals(
                "clip_audio (1).mp3",
                AudioVideoSplitter.uniqueOutputFile(dir, "clip", "_audio", "mp3").name,
            )
            File(dir, "clip_audio (1).mp3").writeText("2")
            assertEquals(
                "clip_audio (2).mp3",
                AudioVideoSplitter.uniqueOutputFile(dir, "clip", "_audio", "mp3").name,
            )
            assertEquals(
                "clip_video.mp4",
                AudioVideoSplitter.uniqueOutputFile(dir, "clip", "_video", "mp4").name,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun splitMissingSourceThrowsSourceMissing() {
        val missing = File("/tmp/neko_split_missing_${System.nanoTime()}.mp4")
        try {
            AudioVideoSplitter.split(missing, AvSplitMode.BOTH)
            fail("expected AvSplitException")
        } catch (e: AvSplitException) {
            assertEquals(AvSplitException.Code.SOURCE_MISSING, e.code)
        }
    }
}
