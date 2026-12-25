package com.mototube.app.stream

import android.content.Context
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.mototube.app.data.LiveChatMessage
import com.mototube.app.ui.MotoCore
import com.pedro.encoder.input.audio.CustomAudioEffect
import com.pedro.library.rtmp.RtmpCamera2
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Isolated multilingual live-chat & alert TTS controller with zero-allocation read-only VAD.
 */
class ChatTtsController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val isChatTtsEnabled: () -> Boolean
) {
    private var tts: TextToSpeech? = null
    @Volatile var isReady: Boolean = false
        private set
    @Volatile var isSpeaking: Boolean = false
        private set
    @Volatile private var lastSpeechElapsedMs: Long = 0L

    private var chatTtsJob: Job? = null
    private var demoJob: Job? = null
    private val wakeChat = Channel<Unit>(Channel.CONFLATED)
    private val pendingSpeech = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val chatTtsQueue = ArrayDeque<SpeechEntry<LiveChatMessage>>()

    fun init() {
        tts?.shutdown()
        isReady = false
        tts = TextToSpeech(context.applicationContext) { status ->
            android.util.Log.i("MotoCheck", "TTS init=$status")
            if (status == TextToSpeech.SUCCESS) {
                val appLang = Locale.getDefault().language
                val targetLocale = when (appLang) {
                    "uk" -> Locale("uk", "UA")
                    "en" -> Locale.US
                    else -> Locale("ru", "RU")
                }
                val res = tts?.setLanguage(targetLocale)
                isReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
                if (!isReady) {
                    val ruRes = tts?.setLanguage(Locale("ru", "RU"))
                    isReady = ruRes != TextToSpeech.LANG_MISSING_DATA && ruRes != TextToSpeech.LANG_NOT_SUPPORTED
                }
                if (!isReady) {
                    isReady = (tts?.setLanguage(Locale.US) ?: -1) >= 0
                }
                android.util.Log.i(
                    "MotoCheck",
                    "ready=$isReady local=${
                        tts?.voices
                            ?.filter { !it.isNetworkConnectionRequired && it.locale.language in listOf("uk", "ru", "en") }
                            ?.map { it.locale.language }
                            ?.distinct()
                    }"
                )
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        isSpeaking = true
                    }

                    override fun onDone(utteranceId: String?) {
                        completeSpeech(utteranceId, true)
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        completeSpeech(utteranceId, false)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        completeSpeech(utteranceId, false)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        completeSpeech(utteranceId, false)
                    }
                })
            }
        }
        startWorker()
    }

    private fun completeSpeech(id: String?, success: Boolean) {
        isSpeaking = false
        if (id != null) pendingSpeech.remove(id)?.complete(success)
    }

    fun detectSpeechLocale(text: String): Locale {
        val lower = text.lowercase(Locale.ROOT)
        var uk = 0
        var ru = 0
        var balance = 0
        for (c in lower) when (c) {
            'і', 'ї', 'ґ', 'є' -> uk = 1
            'ы', 'э', 'ъ', 'ё' -> ru = 1
            in 'а'..'я' -> balance++
            in 'a'..'z' -> balance--
        }
        val marker = if (uk == 0 && ru == 0 && lower.any { it in 'а'..'я' } &&
            lower.split(Regex("[^а-я']+")).any { it in UKRAINIAN_MARKER_WORDS }
        ) 1 else 0
        return when (MotoCore.voice(uk, ru, marker, balance)) {
            2 -> Locale("uk", "UA")
            1 -> Locale("ru", "RU")
            else -> Locale.US
        }
    }

    fun speakWarning(text: String) {
        val engine = tts ?: return
        if (!isReady) return
        engine.setLanguage(Locale.getDefault())
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "streamWarning")
    }

    fun speakWithDetectedLanguage(text: String, detectSourceText: String, utteranceId: String) {
        val engine = tts ?: return
        if (!isReady) return
        val target = detectSpeechLocale(detectSourceText)
        val res = engine.setLanguage(target)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            val fallback = if (target.language == "uk") Locale("ru", "RU") else Locale.US
            engine.setLanguage(fallback)
        }
        isSpeaking = true
        engine.speak(text, TextToSpeech.QUEUE_ADD, null, utteranceId)
    }

    private suspend fun speakAndWait(text: String, locale: Locale, utteranceId: String) {
        val engine = tts ?: return
        if (!isReady || text.isBlank()) return
        val res = engine.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            val fallback = if (locale.language == "uk") Locale("ru", "RU") else Locale.US
            engine.setLanguage(fallback)
        }
        val done = CompletableDeferred<Boolean>()
        pendingSpeech[utteranceId] = done
        isSpeaking = true
        val demo = demoJob?.isActive == true
        if (demo) {
            android.util.Log.i(
                "MotoCheck",
                "start ${utteranceId.take(6)} target=${locale.language} voice=${engine.voice?.locale?.language} status=$res"
            )
        }
        try {
            if (engine.speak(text, TextToSpeech.QUEUE_ADD, null, utteranceId) == TextToSpeech.ERROR) {
                completeSpeech(utteranceId, false)
            }
            val ok = withTimeoutOrNull(15_000L) { done.await() }
            if (ok == null) {
                engine.stop()
                isSpeaking = false
            }
            if (demo) android.util.Log.i("MotoCheck", "end ${utteranceId.take(6)} ok=$ok")
        } finally {
            pendingSpeech.remove(utteranceId)
        }
    }

    fun stopDemo() {
        if (demoJob?.isActive == true) {
            demoJob?.cancel()
            tts?.stop()
            isSpeaking = false
        }
    }

    fun isDemoActive(): Boolean = demoJob?.isActive == true

    fun startDemo(isStreamingOrRecording: () -> Boolean) {
        demoJob = scope.launch {
            delay(50)
            for ((n, msg) in listOf(
                LiveChatMessage("1", "@Alex", "Привет! Как слышно?"),
                LiveChatMessage("2", "@Софія", "Дякую, звук чудовий!"),
                LiveChatMessage("3", "@Іван", "Hello! The sound is clear.")
            ).withIndex()) {
                if (isStreamingOrRecording()) break
                if (n > 0) delay(4500L)
                readComment(msg, demo = true)
            }
        }
    }

    fun startWorker() {
        chatTtsJob?.cancel()
        chatTtsJob = scope.launch {
            while (isActive) {
                val nextMsg = synchronized(chatTtsQueue) {
                    if (chatTtsQueue.isNotEmpty()) chatTtsQueue.removeFirst() else null
                }
                if (nextMsg == null) {
                    wakeChat.receive()
                    continue
                }
                if (!isChatTtsEnabled() || !isReady) continue
                if (!nextMsg.fresh(SystemClock.elapsedRealtime())) continue
                demoJob?.join()

                val speakWaitStart = SystemClock.elapsedRealtime()
                while (isActive && isSpeaking && SystemClock.elapsedRealtime() - speakWaitStart < 12_000L) {
                    delay(150L)
                }

                // Wait until streamer stops speaking (1.5s silence) OR 5-second timeout expires
                val waitStart = SystemClock.elapsedRealtime()
                while (isActive && SystemClock.elapsedRealtime() - waitStart < CHAT_TTS_WAIT_TIMEOUT_MS) {
                    val sinceSpeech = SystemClock.elapsedRealtime() - lastSpeechElapsedMs
                    if (lastSpeechElapsedMs == 0L || sinceSpeech >= SPEECH_SILENCE_MS) break
                    delay(200L)
                }

                if (!isChatTtsEnabled() || !isReady) continue
                if (!nextMsg.fresh(SystemClock.elapsedRealtime())) continue
                readComment(nextMsg.message, demo = false, entry = nextMsg)
                // 4.5 second pause before reading the next comment
                delay(4500L)
            }
        }
    }

    private suspend fun readComment(
        nextMsg: LiveChatMessage,
        demo: Boolean,
        entry: SpeechEntry<LiveChatMessage>? = null
    ) {
        val rawMessage = nextMsg.message.trim()
        if (rawMessage.isBlank()) return
        val msgLocale = detectSpeechLocale(rawMessage)
        val linkWord = when (msgLocale.language) {
            "uk" -> "посилання"
            "en" -> "link"
            else -> "ссылка"
        }
        val writesWord = when (msgLocale.language) {
            "uk" -> "пише"
            "en" -> "writes"
            else -> "пишет"
        }
        val cleanText = rawMessage
            .replace(Regex("https?://\\S+"), linkWord)
            .trim()
            .take(180)
        if (cleanText.isBlank()) return

        val authorClean = nextMsg.author.trim().trimStart('@').trim()
        if (authorClean.isNotBlank()) {
            val authorLocale = detectSpeechLocale(authorClean)
            if (authorLocale.language == msgLocale.language) {
                speakAndWait("$authorClean $writesWord", msgLocale, "chat_a_${System.currentTimeMillis()}")
            } else {
                speakAndWait(authorClean, authorLocale, "chat_n_${System.currentTimeMillis()}")
                if (!demo && (!isChatTtsEnabled() || entry?.fresh(SystemClock.elapsedRealtime()) == false)) return
                speakAndWait(writesWord, msgLocale, "chat_w_${System.currentTimeMillis()}")
            }
            if (!demo && (!isChatTtsEnabled() || entry?.fresh(SystemClock.elapsedRealtime()) == false)) return
            // 1.0 second pause between "<author> пишет" and the actual comment text
            delay(1000L)
        }

        if (!demo && (!isChatTtsEnabled() || entry?.fresh(SystemClock.elapsedRealtime()) == false)) return
        speakAndWait(cleanText, msgLocale, "chat_m_${System.currentTimeMillis()}")
    }

    fun enqueue(msg: LiveChatMessage) {
        if (!isChatTtsEnabled()) return
        val age = if (msg.sentAtMs > 0) (System.currentTimeMillis() - msg.sentAtMs).coerceAtLeast(0L) else 0L
        if (age >= 30_000L) return
        synchronized(chatTtsQueue) {
            while (chatTtsQueue.size >= 20) {
                chatTtsQueue.removeFirst()
            }
            chatTtsQueue.addLast(SpeechEntry(msg, SystemClock.elapsedRealtime() - age))
            wakeChat.trySend(Unit)
        }
    }

    fun reset() {
        stopDemo()
        chatTtsJob?.cancel()
        synchronized(chatTtsQueue) { chatTtsQueue.clear() }
        pendingSpeech.values.forEach { it.cancel() }
        pendingSpeech.clear()
        tts?.stop()
        isSpeaking = false
        startWorker()
    }

    fun attachSpeechDetector(cam: RtmpCamera2) {
        // Ultra-lightweight read-only VAD (zero allocations, zero PCM modification)
        cam.setCustomAudioEffect(object : CustomAudioEffect() {
            override fun process(pcmBuffer: ByteArray): ByteArray {
                var i = 0
                val len = pcmBuffer.size - 1
                while (i < len) {
                    val sample = ((pcmBuffer[i + 1].toInt() shl 8) or (pcmBuffer[i].toInt() and 0xFF)).toShort().toInt()
                    val abs = if (sample < 0) -sample else sample
                    if (abs > SPEECH_THRESHOLD) {
                        lastSpeechElapsedMs = SystemClock.elapsedRealtime()
                        break
                    }
                    i += 32
                }
                return pcmBuffer
            }
        })
    }

    fun release() {
        stopDemo()
        chatTtsJob?.cancel()
        pendingSpeech.values.forEach { it.cancel() }
        pendingSpeech.clear()
        tts?.stop()
        tts?.shutdown()
        tts = null
        isReady = false
        isSpeaking = false
    }

    companion object {
        private const val SPEECH_THRESHOLD = 2400
        private const val SPEECH_SILENCE_MS = 1500L
        private const val CHAT_TTS_WAIT_TIMEOUT_MS = 5000L

        private val UKRAINIAN_MARKER_WORDS = setOf(
            "що", "це", "але", "вже", "дуже", "треба", "дякую", "ласка",
            "гарно", "гарний", "чудово", "також", "чому", "який", "яка",
            "яке", "такий", "така", "таке", "десь", "хто", "хтось", "щось",
            "трохи", "мабуть", "напевно", "добре", "файно", "смачного",
            "будь", "нема", "мов", "аби", "адже", "бо", "чи", "ще"
        )
    }
}
