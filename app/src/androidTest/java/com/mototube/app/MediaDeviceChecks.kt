package com.mototube.app

import android.media.*
import com.mototube.app.data.*
import com.mototube.app.stream.*
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.runBlocking

private data class Sample(val data: ByteArray, val time: Long, val flags: Int)
private data class Track(val format: MediaFormat, val samples: List<Sample>)

// Encode black video and silent PCM on the device. Do not request capture permissions.
private fun encode(video: Boolean): Track {
    val format = if (video) MediaFormat.createVideoFormat("video/avc", 320, 240).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        setInteger(MediaFormat.KEY_FRAME_RATE, 10)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        setInteger(MediaFormat.KEY_BIT_RATE, 300000)
    } else MediaFormat.createAudioFormat("audio/mp4a-latm", 48000, 1).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, 64000)
    }
    val input = if (video) ByteArray(320*240*3/2) { if (it < 320*240) 16 else -128 } else ByteArray(2048)
    val codec = MediaCodec.createEncoderByType(format.getString(MediaFormat.KEY_MIME)!!)
    try {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val samples = mutableListOf<Sample>()
        val info = MediaCodec.BufferInfo()
        val total = if (video) 12 else 56
        var n = 0
        repeat(500) {
            if (n <= total) {
                val index = codec.dequeueInputBuffer(10000)
                if (index >= 0) {
                    val pts = if (video) n*100000L else n*1024000000L/48000L
                    if (n < total) {
                        codec.getInputBuffer(index)!!.put(input)
                        codec.queueInputBuffer(index,0,input.size,pts,0)
                    } else codec.queueInputBuffer(index,0,0,pts,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    n++
                }
            }
            val out = codec.dequeueOutputBuffer(info, 10000)
            if (out >= 0) {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val bytes = ByteArray(info.size)
                    codec.getOutputBuffer(out)!!.get(bytes)
                    samples.add(Sample(bytes, info.presentationTimeUs, info.flags))
                }
                codec.releaseOutputBuffer(out, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    check(samples.size > 1)
                    return Track(codec.outputFormat, samples)
                }
            }
        }
        error("Encoder timeout")
    } finally { codec.release() }
}

private fun writeMovie(file: File, tracks: List<Track>) {
    val mux = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    try {
        val ids = tracks.map { mux.addTrack(it.format) }
        mux.start()
        tracks.forEachIndexed { i, track ->
            track.samples.forEach { s ->
                val info = MediaCodec.BufferInfo()
                info.set(0, s.data.size, s.time, s.flags)
                mux.writeSampleData(ids[i], ByteBuffer.wrap(s.data), info)
            }
        }
        mux.stop()
    } finally { mux.release() }
}

fun checkMedia(cache: File) {
    val file = File.createTempFile("av-test-", ".mp4", cache)
    try {
        val video = encode(true)
        val audio = encode(false)
        writeMovie(file, listOf(video, audio))
        check((Recording.durationMs(file) ?: 0) in 800L..1600L) { "Invalid duration" }
        check(Recording.verify(file, false) == null)
        file.writeBytes(file.readBytes().copyOf(64))
        check(Recording.durationMs(file) == null)
        writeMovie(file, listOf(video))
        check(Recording.durationMs(file) == null)
    } finally { file.delete() }

    runBlocking {
        var refreshes = 0
        val pages = mutableListOf<Boolean>()
        val states = mutableListOf<ChatState>()
        val feed = ChatFeed(
            token = { if (++refreshes == 1) "recovered" else null },
            fetch = { token ->
                if (token == "broken") throw java.io.IOException("test")
                val next = when (token) {
                    "initial" -> "broken"
                    "recovered" -> "live"
                    else -> null
                }
                YouTubeApi.LiveChatPage(listOf(LiveChatMessage(token,"a","b")), next, 2000L)
            },
            evidence = { Evidence.ENDED },
            wait = { check(it >= 1000L) }
        )
        feed.collect("initial", { states.add(it) }) { _, history -> pages.add(history) }
        check(pages == listOf(true, true, false))
        check(ChatState.RETRY in states && states.last() == ChatState.ENDED)
    }
}
