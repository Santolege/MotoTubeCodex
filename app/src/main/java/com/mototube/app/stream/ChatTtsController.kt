package com.mototube.app.stream

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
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
    private val isChatTtsEnabled: () -> Boolean,
    private val isFunnyNicknamesEnabled: () -> Boolean = { false }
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
    private val cachedVoices = ConcurrentHashMap<String, Voice>()

    fun init() {
        tts?.shutdown()
        isReady = false
        cachedVoices.clear()
        tts = TextToSpeech(context.applicationContext) { status ->
            android.util.Log.i("MotoCheck", "TTS init=$status")
            if (status == TextToSpeech.SUCCESS) {
                tts?.setSpeechRate(0.96f)
                tts?.setPitch(1.0f)
                val appLang = Locale.getDefault().language
                val targetLocale = when (appLang) {
                    "uk" -> Locale("uk", "UA")
                    "en" -> Locale.US
                    else -> Locale("ru", "RU")
                }
                isReady = applyBestVoice(tts, targetLocale)
                if (!isReady) {
                    isReady = applyBestVoice(tts, Locale("ru", "RU"))
                }
                if (!isReady) {
                    isReady = applyBestVoice(tts, Locale.US)
                }
                val bestSummary = listOf(Locale("ru", "RU"), Locale("uk", "UA"), Locale.US).map { loc ->
                    val v = findBestVoice(tts, loc)
                    "${loc.language}=${v?.name ?: "default"}(q=${v?.quality ?: 0},net=${v?.isNetworkConnectionRequired ?: false})"
                }
                android.util.Log.i("MotoCheck", "ready=$isReady bestVoices=$bestSummary")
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

    private fun hasInternet(): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    private fun findBestVoice(engine: TextToSpeech?, locale: Locale, forceLocal: Boolean = false): Voice? {
        if (engine == null) return null
        val online = !forceLocal && hasInternet()
        val cacheKey = "${locale.language}_${if (online) "net" else "loc"}"
        cachedVoices[cacheKey]?.let { return it }

        val voices = runCatching { engine.voices }.getOrNull() ?: return null
        val candidates = voices.filter { v ->
            v.locale.language.equals(locale.language, ignoreCase = true) &&
                (v.features == null || !v.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) &&
                (online || !v.isNetworkConnectionRequired)
        }
        if (candidates.isEmpty()) return null

        val best = candidates.maxByOrNull { v ->
            var score = v.quality * 10
            // Prefer Google's neural network voices when online for natural prosody & accurate RU/UK stress
            if (online && v.isNetworkConnectionRequired) score += 2500
            if (v.name.contains("network", ignoreCase = true) && online) score += 800
            // Prefer exact region match (ru-RU, uk-UA, en-US)
            if (v.locale.country.equals(locale.country, ignoreCase = true)) score += 300
            // Lower latency tie-breaker
            score -= v.latency
            score
        }
        if (best != null) cachedVoices[cacheKey] = best
        return best
    }

    private fun applyBestVoice(engine: TextToSpeech?, locale: Locale, forceLocal: Boolean = false): Boolean {
        if (engine == null) return false
        val best = findBestVoice(engine, locale, forceLocal)
        if (best != null) {
            val vRes = runCatching { engine.setVoice(best) }.getOrDefault(TextToSpeech.ERROR)
            if (vRes == TextToSpeech.SUCCESS) return true
        }
        val res = engine.setLanguage(locale)
        return res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
    }

    private fun normalizeForNaturalSpeech(raw: String, lang: String): String {
        val linkWord = when (lang) {
            "uk" -> "посилання"
            "en" -> "link"
            else -> "ссылка"
        }
        var s = raw.replace(Regex("https?://\\S+"), linkWord)
        // Strip emoticon parentheses spam like ")))" / "(((" and excessive repeated punctuation
        s = s.replace(Regex("[)(]{2,}"), " ")
        s = s.replace(Regex("!{2,}"), "!")
        s = s.replace(Regex("\\?{2,}"), "?")
        s = s.replace(Regex("\\.{3,}"), ".")
        // Collapse stretched chat letters ("привееееет" -> "привет", "круууто" -> "круто") for accurate word stress
        s = s.replace(Regex("([\\p{L}])\\1{2,}", RegexOption.IGNORE_CASE), "$1")
        // Lowercase ALL-CAPS words (>= 4 letters) so neural TTS places normal Russian/Ukrainian stress instead of spelling
        s = Regex("\\b[\\p{Lu}]{4,}\\b").replace(s) { it.value.lowercase(Locale.ROOT) }
        // Remove standalone emojis/symbols that break sentence intonation while keeping letters, digits & basic punctuation
        s = s.replace(Regex("[^\\p{L}\\p{N}\\s.,!?;:\\-—'’\"]"), " ")
        return s.replace(Regex("\\s+"), " ").trim().take(180)
    }

    fun speakWarning(text: String) {
        val engine = tts ?: return
        if (!isReady) return
        applyBestVoice(engine, Locale.getDefault())
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "streamWarning")
    }

    fun speakWithDetectedLanguage(text: String, detectSourceText: String, utteranceId: String) {
        val engine = tts ?: return
        if (!isReady) return
        val target = detectSpeechLocale(detectSourceText)
        if (!applyBestVoice(engine, target)) {
            val fallback = if (target.language == "uk") Locale("ru", "RU") else Locale.US
            applyBestVoice(engine, fallback)
        }
        isSpeaking = true
        engine.speak(normalizeForNaturalSpeech(text, target.language), TextToSpeech.QUEUE_ADD, null, utteranceId)
    }

    private suspend fun speakAndWait(
        text: String,
        locale: Locale,
        utteranceId: String,
        forceLocal: Boolean = false
    ): Boolean {
        val engine = tts ?: return false
        if (!isReady || text.isBlank()) return false
        if (!applyBestVoice(engine, locale, forceLocal)) {
            val fallback = if (locale.language == "uk") Locale("ru", "RU") else Locale.US
            applyBestVoice(engine, fallback, forceLocal)
        }
        val usedNetwork = engine.voice?.isNetworkConnectionRequired == true
        val done = CompletableDeferred<Boolean>()
        pendingSpeech[utteranceId] = done
        isSpeaking = true
        val ok: Boolean?
        try {
            if (engine.speak(text, TextToSpeech.QUEUE_ADD, null, utteranceId) == TextToSpeech.ERROR) {
                completeSpeech(utteranceId, false)
            }
            ok = withTimeoutOrNull(12_000L) { done.await() }
            if (ok == null) {
                engine.stop()
                isSpeaking = false
            }
        } finally {
            pendingSpeech.remove(utteranceId)
        }
        // If a network neural voice hiccuped during RTMPS upload, retry immediately with local voice
        if (ok != true && usedNetwork && !forceLocal) {
            android.util.Log.w("MotoCheck", "TTS network fallback to local for ${utteranceId.take(6)} (${locale.language})")
            return speakAndWait(text, locale, "${utteranceId}_loc", forceLocal = true)
        }
        return ok == true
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
                if (SystemClock.elapsedRealtime() - nextMsg.queuedAt > MAX_QUEUE_AGE_MS) continue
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
                if (SystemClock.elapsedRealtime() - nextMsg.queuedAt > MAX_QUEUE_AGE_MS) continue
                readComment(nextMsg.message, demo = false)
                // 4.5 second pause before reading the next comment
                delay(4500L)
            }
        }
    }

    private suspend fun readComment(
        nextMsg: LiveChatMessage,
        demo: Boolean
    ) {
        val rawMessage = nextMsg.message.trim()
        if (rawMessage.isBlank()) return
        val msgLocale = detectSpeechLocale(rawMessage)
        val writesWord = when (msgLocale.language) {
            "uk" -> "пише"
            "en" -> "writes"
            else -> "пишет"
        }
        val cleanText = normalizeForNaturalSpeech(rawMessage, msgLocale.language)
        if (cleanText.isBlank()) return

        // Once we start reading a comment, never abort mid-comment on age — finish both author and text!
        val authorClean = nextMsg.author.trim().trimStart('@').trim()
        if (authorClean.isNotBlank()) {
            val authorLocale = detectSpeechLocale(authorClean)
            val funnyTag = if (isFunnyNicknamesEnabled()) pickFunnyNickname(msgLocale.language) else null
            val tailPhrase = if (funnyTag != null) "$funnyTag, $writesWord" else writesWord
            if (authorLocale.language == msgLocale.language) {
                val fullLead = if (funnyTag != null) "$authorClean, $tailPhrase" else "$authorClean $writesWord"
                speakAndWait(fullLead, msgLocale, "chat_a_${System.currentTimeMillis()}")
            } else {
                speakAndWait(authorClean, authorLocale, "chat_n_${System.currentTimeMillis()}")
                if (!demo && !isChatTtsEnabled()) return
                speakAndWait(tailPhrase, msgLocale, "chat_w_${System.currentTimeMillis()}")
            }
            if (!demo && !isChatTtsEnabled()) return
            // 1.0 second pause between "<author> пишет" and the actual comment text
            delay(1000L)
        }

        if (!demo && !isChatTtsEnabled()) return
        speakAndWait(cleanText, msgLocale, "chat_m_${System.currentTimeMillis()}")
    }

    fun enqueue(msg: LiveChatMessage) {
        if (!isChatTtsEnabled()) return
        // Use local arrival time so YouTube server clock skew never drops fresh comments
        val now = SystemClock.elapsedRealtime()
        synchronized(chatTtsQueue) {
            while (chatTtsQueue.size >= 25) {
                chatTtsQueue.removeFirst()
            }
            chatTtsQueue.addLast(SpeechEntry(msg, now))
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

    private var lastFunnyPair: String = ""
    private val funnyRnd = kotlin.random.Random(SystemClock.elapsedRealtime())

    private fun pickFunnyNickname(lang: String): String {
        repeat(4) {
            val pair = when (lang) {
                "uk" -> when (funnyRnd.nextInt(3)) {
                    0 -> "${UK_ADJ_M[funnyRnd.nextInt(UK_ADJ_M.size)]} ${UK_NOUN_M[funnyRnd.nextInt(UK_NOUN_M.size)]}"
                    1 -> "${UK_ADJ_F[funnyRnd.nextInt(UK_ADJ_F.size)]} ${UK_NOUN_F[funnyRnd.nextInt(UK_NOUN_F.size)]}"
                    else -> "${UK_ADJ_N[funnyRnd.nextInt(UK_ADJ_N.size)]} ${UK_NOUN_N[funnyRnd.nextInt(UK_NOUN_N.size)]}"
                }
                "en" -> "${EN_ADJ[funnyRnd.nextInt(EN_ADJ.size)]} ${EN_NOUN[funnyRnd.nextInt(EN_NOUN.size)]}"
                else -> when (funnyRnd.nextInt(3)) {
                    0 -> "${RU_ADJ_M[funnyRnd.nextInt(RU_ADJ_M.size)]} ${RU_NOUN_M[funnyRnd.nextInt(RU_NOUN_M.size)]}"
                    1 -> "${RU_ADJ_F[funnyRnd.nextInt(RU_ADJ_F.size)]} ${RU_NOUN_F[funnyRnd.nextInt(RU_NOUN_F.size)]}"
                    else -> "${RU_ADJ_N[funnyRnd.nextInt(RU_ADJ_N.size)]} ${RU_NOUN_N[funnyRnd.nextInt(RU_NOUN_N.size)]}"
                }
            }
            if (pair != lastFunnyPair) {
                lastFunnyPair = pair
                return pair
            }
        }
        return lastFunnyPair
    }

    companion object {
        private const val SPEECH_THRESHOLD = 2400
        private const val SPEECH_SILENCE_MS = 1500L
        private const val CHAT_TTS_WAIT_TIMEOUT_MS = 5000L
        private const val MAX_QUEUE_AGE_MS = 90_000L

        // Grammatically gender-matched funny adjective + noun dictionaries (RU / UK / EN)
        private val RU_ADJ_M = arrayOf(
            "сливной", "короткий", "бешеный", "помятый", "задумчивый", "скользкий",
            "плюшевый", "реактивный", "усатый", "космический", "хрустящий", "подозрительный",
            "дикий", "хитрый", "летучий", "мокрый", "бодрый", "загадочный",
            "гламурный", "пушистый", "суровый", "весёлый", "сонный", "кучерявый",
            "задорный", "резкий", "медный", "прыгучий", "важный", "солнечный"
        )
        private val RU_NOUN_M = arrayOf(
            "бачок", "пельмень", "чайник", "тапок", "огурец", "пирожок",
            "кабачок", "валенок", "сухарик", "кактус", "компот", "бублик",
            "пряник", "банан", "блинчик", "трактор", "ёжик", "хомяк",
            "чебурек", "самовар", "матрас", "пончик", "кефир", "помидор",
            "шашлык", "батон", "голубь", "диван", "арбуз", "сырок"
        )
        private val RU_ADJ_F = arrayOf(
            "короткая", "сливная", "бешеная", "помятая", "задумчивая", "скользкая",
            "плюшевая", "реактивная", "усатая", "космическая", "хрустящая", "подозрительная",
            "весёлая", "хитрая", "летучая", "мокрая", "бодрая", "загадочная",
            "гламурная", "пушистая", "суровая", "сонная", "кучерявая", "резкая", "дикая"
        )
        private val RU_NOUN_F = arrayOf(
            "сосиска", "котлета", "табуретка", "батарейка", "картошка", "булочка",
            "селёдка", "сковородка", "морковка", "печенька", "матрёшка", "тарелка",
            "кастрюля", "подушка", "сарделька", "резинка", "лампочка", "тыква",
            "шаурма", "плюшка", "гусеница", "улитка", "лопата", "гармошка", "варежка"
        )
        private val RU_ADJ_N = arrayOf(
            "сливное", "короткое", "реактивное", "подозрительное", "плюшевое", "космическое",
            "хрустящее", "сонное", "гламурное", "весёлое", "загадочное", "хитрое",
            "мокрое", "дикое", "пушистое", "бодрое"
        )
        private val RU_NOUN_N = arrayOf(
            "ведро", "корыто", "полено", "яблоко", "одеяло", "зеркало",
            "печенье", "облако", "кресло", "крыльцо", "мыло", "колесо", "чучело", "эскимо"
        )

        private val UK_ADJ_M = arrayOf(
            "зливний", "короткий", "шалений", "пом'ятий", "задумливий", "слизький",
            "плюшевий", "реактивний", "вусатий", "космічний", "хрусткий", "підозрілий",
            "хитрий", "летючий", "мокрий", "бадьорий", "загадковий", "гламурний",
            "пухнастий", "суворий", "веселий", "сонний", "кучерявий", "запальний"
        )
        private val UK_NOUN_M = arrayOf(
            "бачок", "вареник", "чайник", "капець", "огірок", "пиріжок",
            "кабачок", "сухарик", "кактус", "компот", "бублик", "пряник",
            "банан", "млинець", "трактор", "їжачок", "хом'як", "чебурек",
            "матрац", "пончик", "кефір", "помідор", "батон", "голуб", "кавун"
        )
        private val UK_ADJ_F = arrayOf(
            "коротка", "зливна", "шалена", "пом'ята", "задумлива", "слизька",
            "плюшева", "реактивна", "вусата", "космічна", "хрустка", "підозріла",
            "весела", "хитра", "летюча", "мокра", "бадьора", "загадкова",
            "гламурна", "пухнаста", "сувора", "сонна", "кучерява"
        )
        private val UK_NOUN_F = arrayOf(
            "сосиска", "котлета", "табуретка", "батарейка", "картопля", "булочка",
            "макітра", "пательня", "морквина", "печенька", "тарілка", "каструля",
            "подушка", "сарделька", "лампочка", "гарбузина", "шаурма", "плюшка",
            "гусінь", "гуска", "лопата", "гармошка", "рукавиця"
        )
        private val UK_ADJ_N = arrayOf(
            "зливне", "коротке", "реактивне", "підозріле", "плюшеве", "космічне",
            "хрустке", "сонне", "гламурне", "веселе", "загадкове", "хитре", "пухнасте"
        )
        private val UK_NOUN_N = arrayOf(
            "відро", "корито", "поліно", "яблуко", "покривало", "дзеркало",
            "печиво", "відерце", "крісло", "мило", "колесо", "опудало"
        )

        private val EN_ADJ = arrayOf(
            "crispy", "turbo", "sleepy", "fluffy", "sneaky", "glorious", "bouncy",
            "cosmic", "spicy", "wobbly", "short", "mysterious", "mighty", "slippery",
            "glamorous", "grumpy", "cheerful", "fuzzy", "flying", "legendary"
        )
        private val EN_NOUN = arrayOf(
            "sausage", "toaster", "pickle", "dumpling", "potato", "teapot", "waffle",
            "slipper", "noodle", "pancake", "cactus", "muffin", "banana", "hamster",
            "bucket", "pillow", "donut", "cucumber", "watermelon", "tractor"
        )

        private val UKRAINIAN_MARKER_WORDS = setOf(
            "що", "це", "але", "вже", "дуже", "треба", "дякую", "ласка",
            "гарно", "гарний", "чудово", "також", "чому", "який", "яка",
            "яке", "такий", "така", "таке", "десь", "хто", "хтось", "щось",
            "трохи", "мабуть", "напевно", "добре", "файно", "смачного",
            "будь", "нема", "мов", "аби", "адже", "бо", "чи", "ще"
        )
    }
}
