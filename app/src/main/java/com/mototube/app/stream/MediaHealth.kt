package com.mototube.app.stream

import kotlin.math.abs

enum class AudioIssue { OK, ENCODER, TRANSPORT, DRIFT }

// Sliding signed PTS offset. This measures encoder timing, not acoustic lip sync.
class MediaHealth {
    private val samples = LongArray(120)
    private var cursor = 0
    private var count = 0
    private var sum = 0L
    private var videoAt = -1L
    private var firstVideo = -1L
    private var audioAt = -1L
    private var sentAt = -1L
    private var sent = 0L
    private var driftAt = -1L
    private var videoPts = -1L
    private var audioPts = -1L
    private var peak = 0L
    private var segment = 0
    private var issue = AudioIssue.OK

    @Synchronized fun reset() {
        firstVideo = -1
        videoAt = -1
        audioAt = -1
        audioPts = -1
        videoPts = -1
        segment = 0
        restartWindow()
    }

    private fun restartWindow() {
        sum = 0
        cursor = 0
        count = 0
        peak = 0
        driftAt = -1
        sentAt = -1
        issue = AudioIssue.OK
    }

    @Synchronized fun connected(now: Long, frames: Long) {
        segment++
        restartWindow()
        sent = frames
        sentAt = now
    }

    @Synchronized fun audio(now: Long, pts: Long) {
        if (pts >= 0 && pts != audioPts) {
            audioPts = pts
            audioAt = now
        }
    }

    @Synchronized fun video(now: Long, pts: Long) {
        if (pts < 0 || pts == videoPts) return
        if (firstVideo < 0) firstVideo = now
        videoPts = pts
        videoAt = now
        if (audioAt < 0 || now - audioAt > 1000) {
            driftAt = -1
            return
        }
        val delta = (pts - audioPts) / 1000
        sum += delta - if (count == samples.size) samples[cursor] else 0
        samples[cursor] = delta
        cursor = (cursor + 1) % samples.size
        if (count < samples.size) count++
        peak = maxOf(peak, abs(delta))
        if (count >= 12 && abs(sum / count) >= 250) {
            if (driftAt < 0) driftAt = now
        } else driftAt = -1
    }

    @Synchronized fun poll(now: Long, frames: Long? = null): AudioIssue? {
        if (frames == null) sentAt = -1
        else if (sentAt < 0 || frames != sent) {
            sentAt = now
            sent = frames
        }
        val next = when {
            videoAt < 0 || now - videoAt >= 2500 -> AudioIssue.OK
            now - maxOf(firstVideo, audioAt) >= 5000 -> AudioIssue.ENCODER
            sentAt >= 0 && now - sentAt >= 5000 -> AudioIssue.TRANSPORT
            driftAt >= 0 && now - driftAt >= 5000 -> AudioIssue.DRIFT
            else -> AudioIssue.OK
        }
        if (issue == next) return null
        issue = next
        return next
    }

    @Synchronized fun report(now: Long): String =
        "segment=$segment audioMs=${audioPts / 1000} videoMs=${videoPts / 1000} " +
        "audioAgeMs=${if (audioAt < 0) -1 else now - audioAt} meanMs=${sum / maxOf(count,1)} " +
        "peakMs=$peak n=$count driftMs=${if (driftAt < 0) 0 else now - driftAt} issue=$issue"
}

enum class Space { OK, LOW, STOP }
fun recordingSpace(bytes: Long): Space = when {
    bytes < 32L * 1024 * 1024 -> Space.STOP
    bytes < 64L * 1024 * 1024 -> Space.LOW
    else -> Space.OK
}

class SpeechEntry<T>(val message: T, val queuedAt: Long) {
    fun fresh(now: Long) = now - queuedAt in 0L until 30000L
}
