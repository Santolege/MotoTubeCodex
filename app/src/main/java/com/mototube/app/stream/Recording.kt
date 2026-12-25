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
    fun durationMs(file: File): Long? = inspect(file).first

    private fun inspect(file: File): Pair<Long?, String?> {
        var stage = "init"
        return runCatching {
            stage = "file"
            require(file.isFile && file.length() > 0) { "empty" }
            val sample = ByteBuffer.allocateDirect(2 * 1024 * 1024)
            val durations = listOf("video/", "audio/").map { prefix ->
                val reader = MediaExtractor()
                try {
                    stage = "${prefix}open"
                    reader.setDataSource(file.absolutePath)
                    stage = "${prefix}track"
                    val index = (0 until reader.trackCount).first { i ->
                        reader.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true
                    }
                    stage = "${prefix}dur"
                    val duration = reader.getTrackFormat(index).getLong(MediaFormat.KEY_DURATION)
                    require(duration >= 1000) { "dur=$duration" }
                    reader.selectTrack(index)
                    stage = "${prefix}first"
                    sample.clear()
                    val t0 = reader.sampleTime
                    val n0 = reader.readSampleData(sample, 0)
                    require(t0 != -1L && n0 > 0) { "t0=$t0 n0=$n0" }
                    stage = "${prefix}seek"
                    val seekTarget = (duration - 100_000L).coerceAtLeast(0L)
                    reader.seekTo(seekTarget, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    if (reader.sampleTime == -1L) {
                        reader.seekTo(seekTarget, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    }
                    sample.clear()
                    val t1 = reader.sampleTime
                    val n1 = reader.readSampleData(sample, 0)
                    require(t1 != -1L && n1 > 0) { "t1=$t1 n1=$n1 dur=$duration" }
                    duration
                } finally { reader.release() }
            }
            (durations.minOrNull()!! / 1000L) to null
        }.getOrElse { e ->
            null to "$stage:${e.javaClass.simpleName}:${e.message}"
        }
    }

    fun verify(file: File, stopped: Boolean): Long? {
        val (duration, err) = if (stopped) inspect(file) else (null to "not_stopped")
        val msg = "MP4 stop=$stopped durationMs=$duration bytes=${file.length()}" + (if (err != null) " err=$err" else "")
        StreamLog.note(msg)
        android.util.Log.i("MotoAV", msg)
        return duration
    }
}
