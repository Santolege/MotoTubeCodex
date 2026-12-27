package com.mototube.app.stream

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import com.mototube.app.MotoTubeApp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * High-definition sprite-atlas animated Anime Cat overlay:
 * - 51 unique hand-crafted poses in an 8x7 atlas (`cat_atlas.png`) played via a strict
 *   shuffle-bag (zero repeats until all 51 poses have been shown, completely random order).
 * - Dedicated 20-frame Screen-Lick cinematic sequence (`cat_lick_atlas.png`, lazy-loaded and
 *   recycled immediately after finishing) triggered roughly every 10 minutes (9-11 min):
 *   cat stands up, walks toward the viewer growing larger, and licks the screen up close.
 * - Infrequent soft meow (40s cooldown) and athletic mid-air projectile catching.
 */
class NewYearCatOverlay(
    private val width: Int,
    private val height: Int
) {
    // Exactly 51 unique poses (1:1 with the 51 tiles of cat_atlas.png) — zero visual duplicates!
    enum class CatBehavior(val col: Int, val row: Int, val defaultFacesRight: Boolean) {
        // Row 0 (0..7)
        WALK_AROUND(0, 0, false),
        RUN_ZOOMIES(1, 0, true),
        BAT_BUTTERFLY(2, 0, true),
        WIGGLE_POUNCE(3, 0, false),
        SLIDE_BRAKE(4, 0, true),
        WAVE_VIEWERS(5, 0, true),
        LICK_PAW(6, 0, true),
        SCRATCH_EAR(7, 0, true),

        // Row 1 (8..15)
        MEOW_HELLO(0, 1, true),
        STRETCH_ARCH(1, 1, false),
        PLAY_YARN(2, 1, true),
        ROLL_BELLY(3, 1, false),
        HISS_PLAYFUL(4, 1, false),
        JUMP_JOY(5, 1, true),
        CHASE_TAIL(6, 1, false),
        PROUD_FISH(7, 1, true),

        // Row 2 (16..23)
        SHAKE_SNOW(0, 2, true),
        KNEAD_BISCUITS(1, 2, true),
        PURR_HEARTS(2, 2, true),
        NAP_CURLED(3, 2, true),
        SNIFF_FLOWER(4, 2, false),
        SNEEZE_CUTE(5, 2, true),
        LICK_BUTT_1(6, 2, false),
        DRINK_MILK(7, 2, false),

        // Row 3 (24..31)
        SCRATCH_POST(0, 3, true),
        SIT_IN_BOX(1, 3, false),
        HIDE_PAPER_BAG(2, 3, true),
        PLAY_TRAIN(3, 3, true),
        RIDE_SKATEBOARD(4, 3, true),
        HOLD_UMBRELLA(5, 3, true),
        LISTEN_MUSIC(6, 3, true),
        PLAY_GAMEPAD(7, 3, true),

        // Row 4 (32..39)
        TYPE_LAPTOP(0, 4, true),
        READ_BOOK(1, 4, false),
        PAINT_EASEL(2, 4, true),
        PLAY_GUITAR(3, 4, true),
        SING_MIC(4, 4, true),
        PLAY_DRUM(5, 4, true),
        TAKE_PHOTO(6, 4, false),
        BLOW_BUBBLES(7, 4, true),

        // Row 5 (40..47)
        COOK_CHEF(0, 5, true),
        EAT_RAMEN(1, 5, false),
        CARRY_CAKE(2, 5, true),
        WATER_PLANT(3, 5, false),
        CATCH_LEAF(4, 5, true),
        BUILD_SNOWMAN(5, 5, true),
        RIDE_SLED(6, 5, true),
        CHRISTMAS_STOCKING(7, 5, true),

        // Row 6 (48..50)
        CHRISTMAS_LIGHTS(0, 6, true),
        UNWRAP_GIFT(1, 6, true),
        LICK_BUTT_2(2, 6, false)
    }

    private val s: Float = minOf(width, height) / 480f
    private val rnd = Random(SystemClock.elapsedRealtime())
    private val spriteSize: Float = 158f * s

    private val atlas: Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        MotoTubeApp.instance.assets.open("cat_atlas.png").use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()
    private val cellW: Int = (atlas?.width ?: 1792) / ATLAS_COLS
    private val cellH: Int = (atlas?.height ?: 1568) / ATLAS_ROWS

    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rectF = RectF()
    private val srcRect = Rect()
    private val prevSrcRect = Rect()
    private val dstRect = RectF()
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#241812")
        textSize = 15.5f * s
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    // Smooth continuous physics
    private val groundY: Float = height * 0.90f
    private var catX: Float = width * 0.5f
    private var catY: Float = groundY
    private var facingRight: Boolean = true
    private var lastFrameMs: Long = 0L

    // Behavior & non-repeating random shuffle-bag (active when chat has comments; idle otherwise)
    private val activeBag = ArrayDeque<CatBehavior>(ACTIVE_BEHAVIORS.size)
    @Volatile private var lastChatActivityMs: Long = 0L
    private var behavior: CatBehavior = pickIdleBehavior(null)
    private var prevCol: Int = behavior.col
    private var prevRow: Int = behavior.row
    private var prevFlipX: Boolean = false
    private var transitionStartMs: Long = 0L
    private var behaviorStartMs: Long = SystemClock.elapsedRealtime()
    private var behaviorDurationMs: Long = 5500L
    private var lastMeowMs: Long = 0L

    // Dedicated ~10-minute Screen-Lick sequence (20 sequential frames in cat_lick_atlas.png)
    private var lickAtlas: Bitmap? = null
    private var lickCellW: Int = 256
    private var lickCellH: Int = 256
    @Volatile private var lickActive: Boolean = false
    private var lickStartMs: Long = 0L
    private var lickStartX: Float = width * 0.5f
    private var nextLickAtMs: Long = SystemClock.elapsedRealtime() + nextLickDelayMs()

    // Dedicated 15-minute Fart sequence (20 sequential frames in cat_fart_atlas.png, 2.5x scale, slower expressive pacing)
    private var fartAtlas: Bitmap? = null
    private var fartCellW: Int = 256
    private var fartCellH: Int = 256
    @Volatile private var fartActive: Boolean = false
    private var fartStartMs: Long = 0L
    private var fartStartX: Float = width * 0.5f
    private var fartSoundPlayed: Boolean = false
    private var nextFartAtMs: Long = SystemClock.elapsedRealtime() + FART_INTERVAL_MS

    // Mid-air catch state
    @Volatile private var catchActive: Boolean = false
    private var catchStartMs: Long = 0L
    private var catchFlightMs: Long = 800L
    private var catchStartX: Float = 0f
    private var catchStartY: Float = 0f
    private var catchTargetX: Float = 0f
    private var catchTargetY: Float = 0f
    private var catchType: InteractiveEffectType = InteractiveEffectType.SNOWBALL
    private var catchSender: String = ""
    private var caughtUntilMs: Long = 0L

    @Volatile var soundEnabled: Boolean = true

    private fun nextLickDelayMs(): Long = 540_000L + rnd.nextLong(120_001L) // 9–11 minutes (~10 min)

    private fun isChatActive(now: Long): Boolean =
        lastChatActivityMs > 0L && (now - lastChatActivityMs) < CHAT_ACTIVE_WINDOW_MS

    fun onChatActivity() {
        val now = SystemClock.elapsedRealtime()
        val wasActive = isChatActive(now)
        lastChatActivityMs = now
        // Wake up immediately from idle (sleep / butt-licking) when a new chat comment arrives!
        if (!wasActive && behavior in IDLE_BEHAVIORS && !lickActive && !fartActive && !catchActive) {
            pickNextBehavior(now)
        }
    }

    private fun pickIdleBehavior(avoid: CatBehavior?): CatBehavior {
        val candidates = if (avoid != null) IDLE_BEHAVIORS.filter { it != avoid } else IDLE_BEHAVIORS
        return candidates[rnd.nextInt(candidates.size)]
    }

    private fun refillActiveBagAndPop(avoidFirst: CatBehavior?): CatBehavior {
        if (activeBag.isEmpty()) {
            val shuffled = ACTIVE_BEHAVIORS.toMutableList()
            shuffled.shuffle(rnd)
            if (avoidFirst != null && shuffled.size > 1 && shuffled[0] == avoidFirst) {
                val swapIdx = 1 + rnd.nextInt(shuffled.size - 1)
                val tmp = shuffled[0]
                shuffled[0] = shuffled[swapIdx]
                shuffled[swapIdx] = tmp
            }
            for (b in shuffled) activeBag.addLast(b)
        }
        return activeBag.removeFirst()
    }

    fun triggerScreenLick() {
        val now = SystemClock.elapsedRealtime()
        if (lickActive || fartActive || catchActive) return
        ensureLickAtlasLoaded()
        if (lickAtlas == null) return
        lickStartX = catX
        lickStartMs = now
        lickActive = true
        nextLickAtMs = now + LICK_TOTAL_MS + nextLickDelayMs()
    }

    fun triggerFartSequence() {
        val now = SystemClock.elapsedRealtime()
        if (fartActive || lickActive || catchActive) return
        ensureFartAtlasLoaded()
        if (fartAtlas == null) return
        fartStartX = catX
        fartStartMs = now
        fartSoundPlayed = false
        fartActive = true
        nextFartAtMs = now + FART_TOTAL_MS + FART_INTERVAL_MS
    }

    private fun ensureFartAtlasLoaded() {
        if (fartAtlas != null && !fartAtlas!!.isRecycled) return
        fartAtlas = runCatching {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            MotoTubeApp.instance.assets.open("cat_fart_atlas.png").use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()
        fartAtlas?.let {
            fartCellW = it.width / FART_ATLAS_COLS
            fartCellH = it.height / FART_ATLAS_ROWS
        }
    }

    private fun releaseFartAtlas() {
        fartAtlas?.let { if (!it.isRecycled) it.recycle() }
        fartAtlas = null
    }

    private fun ensureLickAtlasLoaded() {
        if (lickAtlas != null && !lickAtlas!!.isRecycled) return
        lickAtlas = runCatching {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            MotoTubeApp.instance.assets.open("cat_lick_atlas.png").use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()
        lickAtlas?.let {
            lickCellW = it.width / LICK_ATLAS_COLS
            lickCellH = it.height / LICK_ATLAS_ROWS
        }
    }

    private fun releaseLickAtlas() {
        lickAtlas?.let { if (!it.isRecycled) it.recycle() }
        lickAtlas = null
    }

    fun onProjectileLaunched(
        type: InteractiveEffectType,
        sender: String,
        targetX: Float,
        targetY: Float,
        flightMs: Long = 820L
    ) {
        if (lickActive || fartActive) return
        val now = SystemClock.elapsedRealtime()
        catchStartX = catX
        catchStartY = catY
        catchTargetX = targetX.coerceIn(width * 0.16f, width * 0.84f)
        catchTargetY = targetY.coerceIn(height * 0.26f, groundY)
        facingRight = catchTargetX >= catX
        catchType = type
        catchSender = sender.trim().trimStart('@').take(16)
        catchStartMs = now
        catchFlightMs = flightMs.coerceIn(550L, 1400L)
        caughtUntilMs = 0L
        catchActive = true
    }

    fun isCatching(): Boolean {
        val now = SystemClock.elapsedRealtime()
        return catchActive || now < caughtUntilMs
    }

    fun draw(canvas: Canvas) {
        val bmp = atlas ?: return
        if (bmp.isRecycled) return

        val now = SystemClock.elapsedRealtime()
        val dt = if (lastFrameMs == 0L) 0.066f else ((now - lastFrameMs).coerceIn(1L, 160L) / 1000f)
        lastFrameMs = now
        val t = (now - behaviorStartMs) / 1000f
        val minX = width * 0.16f
        val maxX = width * 0.84f

        if (lickActive) {
            drawScreenLickSequence(canvas, now)
            return
        }

        if (fartActive) {
            drawFartSequence(canvas, now)
            return
        }

        if (catchActive) {
            drawCatchLeap(canvas, bmp, now)
            return
        }

        if (now >= nextLickAtMs && now >= caughtUntilMs) {
            triggerScreenLick()
            if (lickActive) {
                drawScreenLickSequence(canvas, now)
                return
            }
        }

        if (now >= nextFartAtMs && now >= caughtUntilMs) {
            triggerFartSequence()
            if (fartActive) {
                drawFartSequence(canvas, now)
                return
            }
        }

        if (now < caughtUntilMs) {
            // Slide-brake landing (4,0) then proud wave (5,0)!
            val rem = caughtUntilMs - now
            catY += (groundY - catY) * (dt * 11f).coerceAtMost(1f)
            val useSlide = rem > 850L
            val col = if (useSlide) 4 else 5
            val row = 0
            val bounce = sin(now * 0.018).toFloat()
            drawSpritePose(
                canvas, bmp, col, row, catX, catY,
                flipX = !facingRight,
                scaleX = 1f + bounce * 0.03f,
                scaleY = 1f - bounce * 0.03f,
                tiltDeg = bounce * 3f,
                now = now
            )
            val label = localized("🐾 Поймал!", "🐾 Зловив!", "🐾 Caught!") +
                if (catchSender.isNotBlank()) " $catchSender" else ""
            drawSpeechBubble(canvas, catX, catY - spriteSize * 0.96f, label)
            return
        }

        catY += (groundY - catY) * (dt * 9f).coerceAtMost(1f)
        if (now - behaviorStartMs >= behaviorDurationMs) {
            pickNextBehavior(now)
        }

        var col = behavior.col
        var row = behavior.row
        var scaleX = 1f + sin(t * 3.2f) * 0.018f
        var scaleY = 1f - sin(t * 3.2f) * 0.018f
        var tiltDeg = 0f
        var offsetY = 0f

        when (behavior) {
            CatBehavior.WALK_AROUND -> {
                catX += (if (facingRight) 1f else -1f) * 58f * s * dt
                if (catX <= minX + 4f * s) { catX = minX + 4f * s; facingRight = true }
                if (catX >= maxX - 4f * s) { catX = maxX - 4f * s; facingRight = false }
                offsetY = -abs(sin(t * 8.5f)) * 5.5f * s
                tiltDeg = sin(t * 8.5f) * 2.5f
            }
            CatBehavior.RUN_ZOOMIES -> {
                catX += (if (facingRight) 1f else -1f) * 185f * s * dt
                if (catX >= maxX) { catX = maxX; facingRight = false }
                if (catX <= minX) { catX = minX; facingRight = true }
                offsetY = -abs(sin(t * 16f)) * 13f * s
                tiltDeg = (if (facingRight) 1f else -1f) * 5f
                drawSpeedLines(canvas, catX - (if (facingRight) 1f else -1f) * 64f * s, catY - 54f * s + offsetY, if (facingRight) -1f else 1f)
            }
            CatBehavior.SLIDE_BRAKE -> {
                val slide = (1f - (t / 2.2f).coerceIn(0f, 1f))
                catX = (catX + (if (facingRight) 1f else -1f) * 90f * s * slide * dt).coerceIn(minX, maxX)
                tiltDeg = (if (facingRight) -1f else 1f) * slide * 6f
            }
            CatBehavior.PROUD_FISH, CatBehavior.CARRY_CAKE -> {
                catX += (if (facingRight) 1f else -1f) * 62f * s * dt
                if (catX >= maxX) { catX = maxX; facingRight = false }
                if (catX <= minX) { catX = minX; facingRight = true }
                offsetY = -abs(sin(t * 9f)) * 6.5f * s
                tiltDeg = sin(t * 9f) * 3f
            }
            CatBehavior.RIDE_SKATEBOARD, CatBehavior.RIDE_SLED -> {
                val spd = if (behavior == CatBehavior.RIDE_SKATEBOARD) 155f else 140f
                catX += (if (facingRight) 1f else -1f) * spd * s * dt
                if (catX >= maxX) { catX = maxX; facingRight = false }
                if (catX <= minX) { catX = minX; facingRight = true }
                offsetY = -abs(sin(t * 7f)) * 3.5f * s
                tiltDeg = (if (facingRight) 1f else -1f) * (2.5f + sin(t * 7f) * 2.5f)
                drawSpeedLines(canvas, catX - (if (facingRight) 1f else -1f) * 68f * s, catY - 26f * s, if (facingRight) -1f else 1f)
            }
            CatBehavior.JUMP_JOY -> {
                val hop = abs(sin(t * 5.2f))
                offsetY = -hop * 44f * s
                tiltDeg = sin(t * 5.2f) * 7f
                scaleY = 1f + hop * 0.05f
                scaleX = 1f - hop * 0.04f
                if (hop > 0.65f) drawMiniSparkles(canvas, catX, catY - spriteSize * 0.85f + offsetY, t)
            }
            CatBehavior.BAT_BUTTERFLY, CatBehavior.CATCH_LEAF -> {
                val leap = abs(sin(t * 4.4f))
                offsetY = -leap * 38f * s
                tiltDeg = (if (facingRight) 1f else -1f) * (leap * 6f - 3f)
            }
            CatBehavior.PLAY_GUITAR, CatBehavior.SING_MIC, CatBehavior.PLAY_DRUM, CatBehavior.LISTEN_MUSIC -> {
                val beat = sin(t * 7.5f)
                tiltDeg = beat * 5.5f
                offsetY = -abs(beat) * 6f * s
                scaleY = 1f + abs(beat) * 0.03f
                if (behavior == CatBehavior.SING_MIC && beat > 0.15f) {
                    drawSpeechBubble(canvas, catX, catY - spriteSize * 0.96f, localized("♪ Мяу-мяу! ♪", "♪ Няв-няв! ♪", "♪ Meow-la-la! ♪"))
                }
            }
            CatBehavior.TAKE_PHOTO -> {
                tiltDeg = sin(t * 3.5f) * 2f
                val flashPhase = t % 1.8f
                if (flashPhase in 0.85f..1.05f) {
                    val alpha = ((1f - abs(flashPhase - 0.95f) / 0.1f) * 220).toInt().coerceIn(0, 220)
                    fxPaint.style = Paint.Style.FILL
                    fxPaint.color = Color.argb(alpha, 255, 255, 235)
                    canvas.drawCircle(catX + (if (facingRight) 18f else -18f) * s, catY - spriteSize * 0.42f, 38f * s, fxPaint)
                }
            }
            CatBehavior.SNEEZE_CUTE -> {
                val cycle = t % 1.7f
                if (cycle > 1.0f && cycle < 1.35f) {
                    scaleX = 1.06f; scaleY = 0.94f; tiltDeg = (if (facingRight) 1f else -1f) * 7f
                    drawSpeechBubble(canvas, catX, catY - spriteSize * 0.95f, localized("Апчхи! 🤧", "Апчхи! 🤧", "Achoo! 🤧"))
                } else {
                    tiltDeg = sin(t * 6f) * 2.5f
                }
            }
            CatBehavior.CHRISTMAS_LIGHTS -> {
                tiltDeg = sin(t * 4.5f) * 4f
                drawMiniSparkles(canvas, catX, catY - spriteSize * 0.45f, t * 1.4f)
            }
            CatBehavior.WIGGLE_POUNCE -> {
                val cycle = t % 2.4f
                if (cycle < 1.25f) {
                    col = 3; row = 0 // Crouch stalk
                    tiltDeg = sin(cycle * 22f) * 4.5f
                    scaleX = 1.04f
                    scaleY = 0.96f
                } else {
                    col = 2; row = 0 // Leap!
                    val p = ((cycle - 1.25f) / 1.15f).coerceIn(0f, 1f)
                    offsetY = -sin(p * PI).toFloat() * 48f * s
                    catX = (catX + (if (facingRight) 1f else -1f) * 95f * s * dt).coerceIn(minX, maxX)
                }
            }
            CatBehavior.CHASE_TAIL -> {
                tiltDeg = sin(t * 9f) * 8f
                offsetY = -abs(cos(t * 9f)) * 6f * s
            }
            CatBehavior.ROLL_BELLY -> {
                tiltDeg = sin(t * 6.5f) * 10f
            }
            CatBehavior.SHAKE_SNOW -> {
                tiltDeg = sin(t * 24f) * 6f
                drawMiniSparkles(canvas, catX, catY - spriteSize * 0.55f, t * 2f)
            }
            CatBehavior.NAP_CURLED -> {
                val breath = sin(t * 2.2f)
                scaleX = 1f + breath * 0.025f
                scaleY = 1f - breath * 0.025f
                val zp = (t * 0.55f) % 1f
                bubblePaint.alpha = ((1f - zp) * 230).toInt()
                bubblePaint.color = Color.WHITE
                canvas.drawText("Zzz", catX + 34f * s + zp * 16f * s, catY - spriteSize * 0.65f - zp * 28f * s, bubblePaint)
                bubblePaint.alpha = 255
                bubblePaint.color = Color.parseColor("#241812")
            }
            CatBehavior.PURR_HEARTS -> {
                val sway = sin(t * 4f)
                tiltDeg = sway * 3.5f
                for (i in 0 until 3) {
                    val phase = (t * 0.72f + i * 0.33f) % 1f
                    drawMiniHeart(canvas, catX + sin(t * 3f + i * 2f) * 28f * s, catY - spriteSize * 0.72f - phase * 48f * s, (7f + phase * 3.5f) * s, ((1f - phase) * 235).toInt())
                }
            }
            CatBehavior.MEOW_HELLO -> {
                val open = sin(t * 4.5f) > -0.1f
                scaleY = if (open) 1.03f else 0.99f
                if (open) {
                    drawSpeechBubble(canvas, catX, catY - spriteSize * 0.95f, localized("Мяу! 🐾", "Няв! 🐾", "Meow! 🐾"))
                }
            }
            CatBehavior.KNEAD_BISCUITS, CatBehavior.PLAY_YARN, CatBehavior.LICK_PAW,
            CatBehavior.SCRATCH_EAR, CatBehavior.LICK_BUTT_1, CatBehavior.LICK_BUTT_2,
            CatBehavior.STRETCH_ARCH, CatBehavior.SNIFF_FLOWER, CatBehavior.HISS_PLAYFUL,
            CatBehavior.WAVE_VIEWERS, CatBehavior.DRINK_MILK, CatBehavior.SCRATCH_POST,
            CatBehavior.SIT_IN_BOX, CatBehavior.HIDE_PAPER_BAG, CatBehavior.PLAY_TRAIN,
            CatBehavior.HOLD_UMBRELLA, CatBehavior.PLAY_GAMEPAD, CatBehavior.TYPE_LAPTOP,
            CatBehavior.READ_BOOK, CatBehavior.PAINT_EASEL, CatBehavior.BLOW_BUBBLES,
            CatBehavior.COOK_CHEF, CatBehavior.EAT_RAMEN, CatBehavior.WATER_PLANT,
            CatBehavior.BUILD_SNOWMAN, CatBehavior.CHRISTMAS_STOCKING, CatBehavior.UNWRAP_GIFT -> {
                tiltDeg = sin(t * 4.5f) * 2.5f
            }
        }

        val needFlip = (facingRight != behavior.defaultFacesRight)
        drawSpritePose(canvas, bmp, col, row, catX, catY + offsetY, needFlip, scaleX, scaleY, tiltDeg, now)
    }

    private fun drawCatchLeap(canvas: Canvas, bmp: Bitmap, now: Long) {
        val elapsed = (now - catchStartMs).coerceAtLeast(0L)
        val p = (elapsed / catchFlightMs.toFloat()).coerceIn(0f, 1f)
        val ease = 1f - (1f - p) * (1f - p)
        catX = catchStartX + (catchTargetX - catchStartX) * ease
        val linearY = catchStartY + (catchTargetY - catchStartY) * ease
        val extraArc = sin(p * PI).toFloat() * (height * 0.08f)
        catY = linearY - extraArc

        val tilt = (if (facingRight) 1f else -1f) * (12f - p * 18f)
        // Pose (2, 0) = Leaping up with paw outstretched!
        drawSpritePose(
            canvas, bmp, 2, 0, catX, catY + spriteSize * 0.25f,
            flipX = !facingRight,
            scaleX = 1.05f,
            scaleY = 1.05f,
            tiltDeg = tilt,
            now = now
        )
        if (p >= 1f) {
            catchActive = false
            caughtUntilMs = now + 1450L
            drawMiniSparkles(canvas, catchTargetX, catchTargetY, now * 0.01f)
        }
    }

    private fun drawSpritePose(
        canvas: Canvas,
        bmp: Bitmap,
        col: Int,
        row: Int,
        cx: Float,
        bottomY: Float,
        flipX: Boolean,
        scaleX: Float,
        scaleY: Float,
        tiltDeg: Float,
        now: Long
    ) {
        // Soft ambient ground shadow under paws
        fxPaint.style = Paint.Style.FILL
        fxPaint.color = Color.argb(60, 14, 18, 32)
        val shadowScale = (1f - ((groundY - bottomY).coerceAtLeast(0f) / (height * 0.45f))).coerceIn(0.35f, 1f)
        rectF.set(cx - 46f * s * shadowScale, groundY - 6f * s, cx + 46f * s * shadowScale, groundY + 7f * s)
        canvas.drawOval(rectF, fxPaint)

        val fadeProgress = ((now - transitionStartMs) / 180f).coerceIn(0f, 1f)
        val halfW = spriteSize * 0.5f

        // Smooth cross-fade from previous pose during first 180ms
        if (fadeProgress < 1f && (prevCol != col || prevRow != row)) {
            canvas.save()
            canvas.translate(cx, bottomY)
            if (prevFlipX) canvas.scale(-1f, 1f)
            prevSrcRect.set(prevCol * cellW, prevRow * cellH, (prevCol + 1) * cellW, (prevRow + 1) * cellH)
            dstRect.set(-halfW, -spriteSize, halfW, 0f)
            bmpPaint.alpha = ((1f - fadeProgress) * 255).toInt().coerceIn(0, 255)
            canvas.drawBitmap(bmp, prevSrcRect, dstRect, bmpPaint)
            canvas.restore()
        }

        // Active pose with smooth squash-and-stretch & tilt
        canvas.save()
        canvas.translate(cx, bottomY)
        canvas.rotate(tiltDeg, 0f, -spriteSize * 0.45f)
        canvas.scale((if (flipX) -1f else 1f) * scaleX, scaleY)
        srcRect.set(col * cellW, row * cellH, (col + 1) * cellW, (row + 1) * cellH)
        dstRect.set(-halfW, -spriteSize, halfW, 0f)
        bmpPaint.alpha = (fadeProgress * 255).toInt().coerceIn(0, 255)
        canvas.drawBitmap(bmp, srcRect, dstRect, bmpPaint)
        bmpPaint.alpha = 255
        canvas.restore()
    }

    private fun drawScreenLickSequence(canvas: Canvas, now: Long) {
        val lbmp = lickAtlas
        val elapsed = (now - lickStartMs).coerceAtLeast(0L)
        if (lbmp == null || lbmp.isRecycled || elapsed >= LICK_TOTAL_MS) {
            lickActive = false
            catX = width * 0.5f
            catY = groundY
            releaseLickAtlas()
            pickNextBehavior(now)
            return
        }

        // Phase timings:
        // 0..1800ms: frames 0..3 (standing up, moving to center, scale 1.0 -> 1.25)
        // 1800..4000ms: frames 4..7 (walking toward viewer, growing 1.25 -> 2.45)
        // 4000..10800ms: frames 8..19 (up-close screen licking, scale 2.45 -> 2.75)
        // 10800..11500ms: smooth fade-out / step back
        val frameIdx: Int
        val prevIdx: Int
        val frameBlend: Float
        val scale: Float
        val cx: Float
        val bottomY: Float
        val overallAlpha: Int
        val tilt: Float

        val centerX = width * 0.5f
        val closeBottomY = (height * 0.86f).coerceAtLeast(groundY - 12f * s)

        when {
            elapsed < 1800L -> {
                val p = elapsed / 1800f
                val f = p * 4f
                frameIdx = f.toInt().coerceIn(0, 3)
                prevIdx = (frameIdx - 1).coerceAtLeast(0)
                frameBlend = ((f - frameIdx) / 0.35f).coerceIn(0f, 1f)
                cx = lickStartX + (centerX - lickStartX) * p
                scale = 1.0f + 0.25f * p
                bottomY = groundY
                overallAlpha = 255
                tilt = sin(p * PI * 4.0).toFloat() * 2.5f
            }
            elapsed < 4000L -> {
                val p = (elapsed - 1800L) / 2200f
                val ease = p * p * (3f - 2f * p)
                val f = p * 4f
                frameIdx = 4 + f.toInt().coerceIn(0, 3)
                prevIdx = frameIdx - 1
                frameBlend = ((f - (frameIdx - 4)) / 0.35f).coerceIn(0f, 1f)
                cx = centerX
                scale = 1.25f + 1.20f * ease
                bottomY = groundY + (closeBottomY - groundY) * ease - abs(sin(p * PI * 4.0)).toFloat() * 10f * s
                overallAlpha = 255
                tilt = sin(p * PI * 4.0).toFloat() * 4f
            }
            elapsed < 10800L -> {
                val p = (elapsed - 4000L) / 6800f
                val f = p * 12f
                frameIdx = 8 + f.toInt().coerceIn(0, 11)
                prevIdx = frameIdx - 1
                frameBlend = ((f - (frameIdx - 8)) / 0.28f).coerceIn(0f, 1f)
                cx = centerX
                scale = 2.45f + 0.30f * sin(p * PI).toFloat()
                bottomY = closeBottomY + sin(p * PI * 8.0).toFloat() * 6f * s
                overallAlpha = 255
                tilt = sin(p * PI * 6.0).toFloat() * 3.5f
            }
            else -> {
                val p = ((elapsed - 10800L) / 700f).coerceIn(0f, 1f)
                frameIdx = 19
                prevIdx = 19
                frameBlend = 1f
                cx = centerX
                scale = 2.45f - 1.45f * p
                bottomY = closeBottomY + (groundY - closeBottomY) * p
                overallAlpha = ((1f - p) * 255f).toInt().coerceIn(0, 255)
                tilt = 0f
            }
        }

        val drawSize = (spriteSize * scale).coerceAtMost(width * 0.96f)
        val halfW = drawSize * 0.5f

        if (frameBlend < 1f && prevIdx != frameIdx) {
            val pc = prevIdx % LICK_ATLAS_COLS
            val pr = prevIdx / LICK_ATLAS_COLS
            canvas.save()
            canvas.translate(cx, bottomY)
            canvas.rotate(tilt, 0f, -drawSize * 0.45f)
            prevSrcRect.set(pc * lickCellW, pr * lickCellH, (pc + 1) * lickCellW, (pr + 1) * lickCellH)
            dstRect.set(-halfW, -drawSize, halfW, 0f)
            bmpPaint.alpha = (((1f - frameBlend) * overallAlpha)).toInt().coerceIn(0, 255)
            canvas.drawBitmap(lbmp, prevSrcRect, dstRect, bmpPaint)
            canvas.restore()
        }

        val c = frameIdx % LICK_ATLAS_COLS
        val r = frameIdx / LICK_ATLAS_COLS
        canvas.save()
        canvas.translate(cx, bottomY)
        canvas.rotate(tilt, 0f, -drawSize * 0.45f)
        srcRect.set(c * lickCellW, r * lickCellH, (c + 1) * lickCellW, (r + 1) * lickCellH)
        dstRect.set(-halfW, -drawSize, halfW, 0f)
        bmpPaint.alpha = (frameBlend * overallAlpha).toInt().coerceIn(0, 255)
        canvas.drawBitmap(lbmp, srcRect, dstRect, bmpPaint)
        bmpPaint.alpha = 255
        canvas.restore()
    }

    private fun pickNextBehavior(now: Long) {
        prevCol = behavior.col
        prevRow = behavior.row
        prevFlipX = (facingRight != behavior.defaultFacesRight)
        transitionStartMs = now

        if (!isChatActive(now)) {
            // No recent chat comments -> peaceful idle set (sleep / lick butt) without repeats in a row
            val nextIdle = pickIdleBehavior(behavior)
            behavior = nextIdle
            if (rnd.nextBoolean()) facingRight = !facingRight
            behaviorStartMs = now
            behaviorDurationMs = 5000L + rnd.nextLong(2600L)
            return
        }

        var next = refillActiveBagAndPop(behavior)
        if (next == CatBehavior.MEOW_HELLO && now - lastMeowMs < MIN_MEOW_INTERVAL_MS) {
            // Defer meow to the back of the active bag instead of repeating any behavior
            activeBag.addLast(next)
            next = refillActiveBagAndPop(behavior)
        }
        behavior = next
        if (rnd.nextBoolean()) facingRight = !facingRight
        behaviorStartMs = now
        behaviorDurationMs = when (next) {
            CatBehavior.RUN_ZOOMIES, CatBehavior.RIDE_SKATEBOARD, CatBehavior.RIDE_SLED -> 3900L
            CatBehavior.MEOW_HELLO -> 2800L
            CatBehavior.SLIDE_BRAKE -> 2200L
            else -> 3200L + rnd.nextLong(2200L)
        }
        if (next == CatBehavior.MEOW_HELLO && now - lastMeowMs >= MIN_MEOW_INTERVAL_MS) {
            lastMeowMs = now
            if (soundEnabled) playSoftMeowAsync()
        }
    }

    private fun drawSpeechBubble(canvas: Canvas, cx: Float, cy: Float, text: String) {
        val tw = bubblePaint.measureText(text)
        val bw = tw + 26f * s
        val bh = 30f * s
        val left = (cx - bw * 0.5f).coerceIn(8f * s, width - bw - 8f * s)
        val top = (cy - bh * 0.5f).coerceIn(8f * s, height - bh - 8f * s)
        fxPaint.style = Paint.Style.FILL
        fxPaint.color = Color.argb(242, 255, 255, 255)
        rectF.set(left, top, left + bw, top + bh)
        canvas.drawRoundRect(rectF, 15f * s, 15f * s, fxPaint)
        fxPaint.style = Paint.Style.STROKE
        fxPaint.strokeWidth = 2f * s
        fxPaint.color = Color.parseColor("#E88630")
        canvas.drawRoundRect(rectF, 15f * s, 15f * s, fxPaint)
        canvas.drawText(text, left + bw * 0.5f, top + 20.5f * s, bubblePaint)
    }

    private fun drawSpeedLines(canvas: Canvas, x: Float, y: Float, dir: Float) {
        fxPaint.style = Paint.Style.STROKE
        fxPaint.strokeWidth = 2.6f * s
        fxPaint.color = Color.argb(180, 255, 255, 255)
        for (i in -1..1) {
            canvas.drawLine(x, y + i * 11f * s, x + dir * 28f * s, y + i * 11f * s, fxPaint)
        }
    }

    private fun drawMiniSparkles(canvas: Canvas, cx: Float, cy: Float, phase: Float) {
        fxPaint.style = Paint.Style.FILL
        fxPaint.color = Color.parseColor("#FFD54F")
        for (i in 0 until 6) {
            val a = phase * 3.0 + i * (2.0 * PI / 6.0)
            val rx = cx + (cos(a) * 34f * s).toFloat()
            val ry = cy + (sin(a) * 24f * s).toFloat()
            canvas.drawCircle(rx, ry, 3.6f * s, fxPaint)
        }
    }

    private fun drawMiniHeart(canvas: Canvas, cx: Float, cy: Float, size: Float, alpha: Int) {
        fxPaint.style = Paint.Style.FILL
        fxPaint.color = Color.argb(alpha.coerceIn(0, 255), 255, 64, 129)
        path.reset()
        path.moveTo(cx, cy + size * 0.45f)
        path.cubicTo(cx - size, cy - size * 0.1f, cx - size * 0.55f, cy - size * 0.95f, cx, cy - size * 0.35f)
        path.cubicTo(cx + size * 0.55f, cy - size * 0.95f, cx + size, cy - size * 0.1f, cx, cy + size * 0.45f)
        path.close()
        canvas.drawPath(path, fxPaint)
    }

    private fun playSoftMeowAsync() {
        kotlin.concurrent.thread(name = "cat-meow", isDaemon = true) {
            runCatching {
                val sampleRate = 22050
                val count = (sampleRate * 0.34).toInt()
                val pcm = ShortArray(count)
                var phase = 0.0
                for (i in 0 until count) {
                    val u = i.toDouble() / count
                    val freq = if (u < 0.32) 520.0 + (u / 0.32) * 340.0 else 860.0 - ((u - 0.32) / 0.68) * 400.0
                    phase += 2.0 * PI * freq / sampleRate
                    val env = sin(u * PI) * (1.0 - 0.25 * u)
                    val sample = (sin(phase) * 0.68 + sin(phase * 2.0) * 0.24 + sin(phase * 3.0) * 0.08) * env
                    pcm[i] = (sample * 7500.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(380L)
                track.stop()
                track.release()
            }
        }
    }

    private fun drawFartSequence(canvas: Canvas, now: Long) {
        val fbmp = fartAtlas
        val elapsed = (now - fartStartMs).coerceAtLeast(0L)
        if (fbmp == null || fbmp.isRecycled || elapsed >= FART_TOTAL_MS) {
            fartActive = false
            catX = width * 0.5f
            catY = groundY
            releaseFartAtlas()
            pickNextBehavior(now)
            return
        }

        // 20 frames at slower, expressive pace (~950ms per frame = 19.0s + 600ms exit = 19.6s total), 2.5x scale!
        val centerX = width * 0.5f
        val bodyMs = FART_TOTAL_MS - 600L
        val scale: Float
        val cx: Float
        val overallAlpha: Int
        val frameIdx: Int
        val prevIdx: Int
        val frameBlend: Float

        if (elapsed < bodyMs) {
            val f = (elapsed.toFloat() / FART_FRAME_MS).coerceIn(0f, 19.999f)
            frameIdx = f.toInt().coerceIn(0, 19)
            prevIdx = (frameIdx - 1).coerceAtLeast(0)
            frameBlend = ((f - frameIdx) / 0.22f).coerceIn(0f, 1f)
            val enterP = (elapsed / 700f).coerceIn(0f, 1f)
            val enterEase = enterP * enterP * (3f - 2f * enterP)
            cx = fartStartX + (centerX - fartStartX) * enterEase
            scale = 1.0f + 1.5f * enterEase // reaches exact 2.5x scale!
            overallAlpha = 255
        } else {
            val exitP = ((elapsed - bodyMs) / 600f).coerceIn(0f, 1f)
            frameIdx = 19
            prevIdx = 19
            frameBlend = 1f
            cx = centerX
            scale = 2.5f - 1.5f * exitP
            overallAlpha = ((1f - exitP) * 255f).toInt().coerceIn(0, 255)
        }

        // Play soft comical puff sound right as frame 06 (idx 5) triggers
        if (frameIdx == 5 && !fartSoundPlayed) {
            fartSoundPlayed = true
            if (soundEnabled) playSoftPuffAsync()
        }

        // Subtle animated motion matching the story (tense shake on 04, jump on 06, shy sway on 13..20)
        val localP = ((elapsed % FART_FRAME_MS) / FART_FRAME_MS.toFloat()).coerceIn(0f, 1f)
        val offsetY = when (frameIdx) {
            5 -> -sin(localP * PI).toFloat() * 26f * s // surprised jump on big puff!
            else -> 0f
        }
        val tilt = when (frameIdx) {
            3 -> sin(elapsed * 0.045f) * 3.5f // straining tremble
            5 -> sin(localP * PI * 2.0).toFloat() * 4.5f
            in 12..19 -> sin(elapsed * 0.004f) * 2.5f // cute shy sway
            else -> 0f
        }

        val drawSize = (spriteSize * scale).coerceAtMost(width * 0.94f)
        val halfW = drawSize * 0.5f
        val bottomY = groundY + offsetY

        // Soft shadow under sitting cat
        fxPaint.style = Paint.Style.FILL
        fxPaint.color = Color.argb((55 * overallAlpha / 255).coerceIn(0, 55), 14, 18, 32)
        rectF.set(cx - drawSize * 0.34f, groundY - 8f * s, cx + drawSize * 0.34f, groundY + 9f * s)
        canvas.drawOval(rectF, fxPaint)

        if (frameBlend < 1f && prevIdx != frameIdx) {
            val pc = prevIdx % FART_ATLAS_COLS
            val pr = prevIdx / FART_ATLAS_COLS
            canvas.save()
            canvas.translate(cx, bottomY)
            canvas.rotate(tilt, 0f, -drawSize * 0.45f)
            prevSrcRect.set(pc * fartCellW, pr * fartCellH, (pc + 1) * fartCellW, (pr + 1) * fartCellH)
            dstRect.set(-halfW, -drawSize, halfW, 0f)
            bmpPaint.alpha = ((1f - frameBlend) * overallAlpha).toInt().coerceIn(0, 255)
            canvas.drawBitmap(fbmp, prevSrcRect, dstRect, bmpPaint)
            canvas.restore()
        }

        val c = frameIdx % FART_ATLAS_COLS
        val r = frameIdx / FART_ATLAS_COLS
        canvas.save()
        canvas.translate(cx, bottomY)
        canvas.rotate(tilt, 0f, -drawSize * 0.45f)
        srcRect.set(c * fartCellW, r * fartCellH, (c + 1) * fartCellW, (r + 1) * fartCellH)
        dstRect.set(-halfW, -drawSize, halfW, 0f)
        bmpPaint.alpha = (frameBlend * overallAlpha).toInt().coerceIn(0, 255)
        canvas.drawBitmap(fbmp, srcRect, dstRect, bmpPaint)
        bmpPaint.alpha = 255
        canvas.restore()
    }

    private fun playSoftPuffAsync() {
        kotlin.concurrent.thread(name = "cat-puff", isDaemon = true) {
            runCatching {
                val sampleRate = 22050
                val count = (sampleRate * 0.28).toInt()
                val pcm = ShortArray(count)
                var phase = 0.0
                val noiseRnd = Random(SystemClock.elapsedRealtime())
                for (i in 0 until count) {
                    val u = i.toDouble() / count
                    val freq = 135.0 - 55.0 * u + 18.0 * sin(u * PI * 6.0)
                    phase += 2.0 * PI * freq / sampleRate
                    val env = sin(u * PI) * (1.0 - 0.35 * u)
                    val tone = sin(phase) * 0.55 + sin(phase * 2.0) * 0.25 + (noiseRnd.nextDouble() * 2.0 - 1.0) * 0.20
                    pcm[i] = (tone * env * 6200.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(320L)
                track.stop()
                track.release()
            }
        }
    }

    fun release() {
        atlas?.let { if (!it.isRecycled) it.recycle() }
        releaseLickAtlas()
        releaseFartAtlas()
    }

    companion object {
        private const val ATLAS_COLS = 8
        private const val ATLAS_ROWS = 7
        private const val LICK_ATLAS_COLS = 5
        private const val LICK_ATLAS_ROWS = 4
        private const val LICK_TOTAL_MS = 11_500L
        private const val FART_ATLAS_COLS = 5
        private const val FART_ATLAS_ROWS = 4
        private const val FART_FRAME_MS = 950L
        private const val FART_TOTAL_MS = 19_600L
        private const val FART_INTERVAL_MS = 900_000L // 15 minutes
        private const val MIN_MEOW_INTERVAL_MS = 40_000L
        private const val CHAT_ACTIVE_WINDOW_MS = 45_000L
        private val IDLE_BEHAVIORS = listOf(
            CatBehavior.NAP_CURLED,
            CatBehavior.LICK_BUTT_1,
            CatBehavior.LICK_BUTT_2
        )
        private val ACTIVE_BEHAVIORS = CatBehavior.entries.filter { it !in IDLE_BEHAVIORS }
    }
}
