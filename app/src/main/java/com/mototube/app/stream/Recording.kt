package com.mototube.app.stream

import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteBuffer

object Recording {
    fun space(dir: File): Space = runCatching {
        recordingSpace(dir.usableSpace)
    }.getOrDefault(Space.STOP)

    // Check the container and actual media samples, without decoding the whole file.
    fun durationMs(file: File): Long? = runCatching {
        require(file.isFile && file.length() > 0)
        val sample = ByteBuffer.allocateDirect(2 * 1024 * 1024)
        val durations = listOf("video/", "audio/").map { prefix ->
            val reader = MediaExtractor()
            try {
                reader.setDataSource(file.absolutePath)
                val index = (0 until reader.trackCount).first { i ->
                    reader.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true
                }
                val duration = reader.getTrackFormat(index).getLong(MediaFormat.KEY_DURATION)
                require(duration >= 1000)
                reader.selectTrack(index)
                require(reader.sampleTime >= 0 && reader.readSampleData(sample, 0) > 0)
                reader.seekTo(duration - 1, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                sample.clear()
                require(reader.sampleTime >= 0 && reader.readSampleData(sample, 0) > 0)
                duration
            } finally { reader.release() }
        }
        durations.minOrNull()!! / 1000L
    }.getOrNull()

    fun verify(file: File, stopped: Boolean): Long? {
        val duration = if (stopped) durationMs(file) else null
        StreamLog.note("MP4 stop=$stopped durationMs=$duration bytes=${file.length()}")
        return duration
    }
}
