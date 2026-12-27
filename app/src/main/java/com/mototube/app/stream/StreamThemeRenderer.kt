package com.mototube.app.stream

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class StreamOverlayTheme(
    val id: String,
    val titleRu: String,
    val titleUk: String,
    val titleEn: String,
    val isAnimated: Boolean,
    val isWinter: Boolean = false
) {
    NONE("none", "Без оформления (Выкл)", "Без оформлення (Вимк)", "No theme (Off)", false, false),
    NEW_YEAR_SPRUCE_SNOW("ny_spruce_snow", "🎄 Еловые ветки, игрушки и мелкий снег", "🎄 Ялинкові гілки, іграшки та сніг", "🎄 Spruce branches, ornaments & snow", true, true),
    NEW_YEAR_SNOWFLAKES("ny_snowflakes", "❄️ Снежная метель (летящие снежинки)", "❄️ Снігова хуртовина (сніжинки)", "❄️ Snowflakes blizzard & frost", true, true),
    NEW_YEAR_GARLAND("ny_garland", "✨ Новогодняя гирлянда и золотые искры", "✨ Новорічна гірлянда та золоті іскри", "✨ Festive garland & gold sparkles", true, true),
    NEW_YEAR_INTERACTIVE_DRIFT("ny_interactive_drift", "⛄ Интерактивный сугроб (смахивай рукой!)", "⛄ Інтерактивний замет (змахуй рукою!)", "⛄ Interactive snowdrift (wave hand!)", true, true),
    NEW_YEAR_CAT("ny_cat", "🐱 Новогодний кот (30 поведений + ловит броски!)", "🐱 Новорічний кіт (30 поведінок + ловить кидки!)", "🐱 Christmas Cat (30 behaviors + catches throws!)", true, true),
    NEON_CYBER("neon_cyber", "🎮 Неон / Киберпанк (пульсация)", "🎮 Неон / Кіберпанк (пульсація)", "🎮 Neon / Cyberpunk (pulsing)", true, false),
    FIRE_LIVE("fire_live", "🔥 Огненный эфир (искры снизу)", "🔥 Вогняний ефір (іскри знизу)", "🔥 Fire Live (rising embers)", true, false),
    CINEMA_FRAME("cinema_frame", "🎬 Студийная рамка (видоискатель)", "🎬 Студійна рамка (видошукач)", "🎬 Studio cinema viewfinder", false, false);

    fun localizedTitle(): String = localized(titleRu, titleUk, titleEn)

    companion object {
        fun fromId(id: String?): StreamOverlayTheme =
            entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class InteractiveEffectType {
    SNOWBALL,
    HEART_SNOWBALL,
    TOMATO,
    ZUCCHINI,
    BANANA,
    FIRE_BURST,
    FIREWORKS,
    FREEZE_GLASS,
    KISS
}

class StreamThemeRenderer(
    private val width: Int,
    private val height: Int
) {
    private data class Projectile(
        val type: InteractiveEffectType,
        val sender: String,
        val startX: Float,
        val startY: Float,
        val targetX: Float,
        val targetY: Float,
        var progress: Float = 0f,
        val speed: Float = 0.09f
    )

    private data class ImpactSplat(
        val type: InteractiveEffectType,
        val sender: String,
        val x: Float,
        var y: Float,
        val radius: Float,
        var alpha: Int = 248,
        var age: Int = 0,
        val seed: Int = 0
    )

    private data class HeartParticle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var size: Float,
        var alpha: Int,
        val color: Int
    )

    private data class Particle(
        var x: Float,
        var y: Float,
        var speedY: Float,
        var speedX: Float,
        var size: Float,
        var phase: Float,
        var rotation: Float,
        var rotSpeed: Float,
        var alpha: Int,
        var color: Int
    )

    // Scale factor relative to 480px minor axis so all graphics stay razor-sharp in portrait & landscape
    private val s: Float = minOf(width, height) / 480f

    // Single persistent work bitmap (never passed directly to RootEncoder so it is never recycled)
    private val workBitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas: Canvas = Canvas(workBitmap)

    // Pre-rendered static layer cache per theme (zero per-frame cost for rich pine branches, ornaments, icicles, etc.)
    private var cachedStaticTheme: StreamOverlayTheme? = null
    private var cachedStaticBitmap: Bitmap? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rnd = Random(2026)

    private val snowParticles = ArrayList<Particle>(56)
    private val flakeParticles = ArrayList<Particle>(24)
    private val sparkParticles = ArrayList<Particle>(32)
    private val burstParticles = ArrayList<Particle>(60)
    private val projectiles = ArrayList<Projectile>(16)
    private val splats = ArrayList<ImpactSplat>(16)
    private val heartParticles = ArrayList<HeartParticle>(48)

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 20f * s
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        setShadowLayer(4f * s, 0f, 1.5f * s, Color.argb(210, 0, 0, 0))
    }

    private val badgeTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 18.5f * s
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.LEFT
        setShadowLayer(3f * s, 0f, 1f * s, Color.argb(180, 0, 20, 45))
    }

    private val badgeSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D8F3FF")
        textSize = 12.8f * s
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        textAlign = Paint.Align.LEFT
    }

    private val badgeCountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0D3B66")
        textSize = 15.5f * s
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val rectF = RectF()
    private val tmpPath = Path()
    private val snowWavePath = Path()
    private val spriteMatrix = android.graphics.Matrix()
    private val spritePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    // Pre-rendered HD sprites (64x64) so falling snowflakes & badge icon render in 1 blit instead of 20 drawLine calls
    private val snowflakeWhiteSprite: Bitmap = buildSnowflakeSprite(Color.WHITE)
    private val snowflakeIceSprite: Bitmap = buildSnowflakeSprite(Color.parseColor("#D4F1FF"))
    private val snowflakeBlueSprite: Bitmap = buildSnowflakeSprite(Color.parseColor("#0D47A1"))
    private var cachedBadgeBitmap: Bitmap? = null

    // Cached screen-space gradients (zero per-frame LinearGradient allocations)
    private val neonShader: LinearGradient = LinearGradient(
        0f, 0f, width.toFloat(), height.toFloat(),
        Color.rgb(255, 0, 128), Color.rgb(0, 229, 255),
        Shader.TileMode.CLAMP
    )
    private val fireGlowShader: LinearGradient = LinearGradient(
        0f, height.toFloat(), 0f, height * 0.84f,
        intArrayOf(Color.rgb(255, 61, 0), Color.rgb(255, 145, 0), Color.TRANSPARENT),
        null,
        Shader.TileMode.CLAMP
    )
    private var lastDriftShaderBand = Int.MIN_VALUE
    private val driftShaders = arrayOfNulls<LinearGradient>(3)

    private var tick = 0
    private var particleDivisor = 1
    @Volatile private var released = false

    @Volatile
    private var snowballCount = 0
    @Volatile
    private var badgePulseFrames = 0

    // 50-like milestone twerking snowman state
    @Volatile
    private var snowmanStartMs = 0L

    // Interactive Freeze-Glass state (8s frosty frame that melts away)
    @Volatile
    private var freezeStartMs = 0L
    @Volatile
    private var freezeUntilMs = 0L
    @Volatile
    private var freezeSender = ""

    // Live Likes Goal Progress Bar state
    @Volatile
    private var goalLikes = -1L
    @Volatile
    private var goalTarget = 0
    @Volatile
    private var goalLabel = ""
    @Volatile
    private var goalPulseFrames = 0

    // Tap-to-Pin Comment TV Lower-Third Banner (12s)
    @Volatile
    private var pinnedAuthor = ""
    @Volatile
    private var pinnedMessage = ""
    @Volatile
    private var pinnedStartMs = 0L
    @Volatile
    private var pinnedUntilMs = 0L

    // Snowball / Chat MVP Crown Banner (6s)
    @Volatile
    private var mvpAuthor = ""
    @Volatile
    private var mvpScore = 0
    @Volatile
    private var mvpStartMs = 0L
    @Volatile
    private var mvpUntilMs = 0L

    fun updateLikeGoal(currentLikes: Long, nextTarget: Int, nextLabel: String) {
        if (currentLikes > goalLikes && goalLikes >= 0L) {
            goalPulseFrames = 12
        }
        goalLikes = currentLikes
        goalTarget = nextTarget
        goalLabel = nextLabel
    }

    fun pinComment(author: String, message: String) {
        val cleanA = author.trim().trimStart('@').take(24)
        val cleanM = message.trim().take(120)
        if (cleanM.isBlank()) return
        val now = android.os.SystemClock.elapsedRealtime()
        pinnedAuthor = cleanA
        pinnedMessage = cleanM
        pinnedStartMs = now
        pinnedUntilMs = now + 12_000L
    }

    fun clearPinnedComment() {
        pinnedUntilMs = 0L
    }

    fun showMvpLeader(author: String, score: Int) {
        val cleanA = author.trim().trimStart('@').take(20)
        if (cleanA.isBlank() || score <= 0) return
        val now = android.os.SystemClock.elapsedRealtime()
        mvpAuthor = cleanA
        mvpScore = score
        mvpStartMs = now
        mvpUntilMs = now + 6_500L
    }

    private val show=WinterShow(canvas)
    private val catOverlay = NewYearCatOverlay(width, height)

    fun triggerCatScreenLick() {
        catOverlay.triggerScreenLick()
    }

    fun triggerCatFart() {
        catOverlay.triggerFartSequence()
    }

    fun onChatActivity() {
        catOverlay.onChatActivity()
    }
    @Volatile private var activeTheme: StreamOverlayTheme = StreamOverlayTheme.NONE
    private var level=50
    @Synchronized
    fun triggerMilestone(value:Int) {
        level=value
        show.title="$value "+localized("ЛАЙКОВ","ЛАЙКІВ","LIKES")
        snowmanStartMs = android.os.SystemClock.elapsedRealtime()
        // Celebratory heart + snow burst on entry
        spawnImpactBurst(InteractiveEffectType.HEART_SNOWBALL, width * 0.5f, height * 0.42f)
    }

    fun isSnowmanActive(): Boolean {
        val start = snowmanStartMs
        if (start == 0L) return false
        return (android.os.SystemClock.elapsedRealtime() - start) < SNOWMAN_TOTAL_MS
    }

    fun launchInteractiveEffect(type: InteractiveEffectType, sender: String) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (type == InteractiveEffectType.SNOWBALL || type == InteractiveEffectType.HEART_SNOWBALL) {
            snowballCount++
            badgePulseFrames = 14
        }
        if (type == InteractiveEffectType.FIREWORKS) {
            val fwColors = intArrayOf(
                Color.parseColor("#FFD600"),
                Color.parseColor("#FF4081"),
                Color.parseColor("#00E5FF"),
                Color.parseColor("#69F0AE"),
                Color.parseColor("#FF9100")
            )
            synchronized(burstParticles) {
                repeat(3) { burstIdx ->
                    val cx = w * (0.22f + burstIdx * 0.28f + (rnd.nextFloat() - 0.5f) * 0.08f)
                    val cy = h * (0.20f + rnd.nextFloat() * 0.22f)
                    val col = fwColors[(burstIdx + rnd.nextInt(fwColors.size)) % fwColors.size]
                    repeat(18) { pIdx ->
                        if (burstParticles.size < 110) {
                            val angle = pIdx * (2.0 * PI / 18.0) + rnd.nextDouble() * 0.15
                            val spd = (3.5f + rnd.nextFloat() * 6.5f) * s
                            burstParticles.add(
                                Particle(
                                    x = cx,
                                    y = cy,
                                    speedY = (sin(angle) * spd - 1.5 * s).toFloat(),
                                    speedX = (cos(angle) * spd).toFloat(),
                                    size = (3.0f + rnd.nextFloat() * 3.5f) * s,
                                    phase = 0f,
                                    rotation = 0f,
                                    rotSpeed = 0f,
                                    alpha = 255,
                                    color = if (pIdx % 3 == 0) Color.WHITE else col
                                )
                            )
                        }
                    }
                }
            }
            return
        }
        if (type == InteractiveEffectType.FREEZE_GLASS) {
            val now = android.os.SystemClock.elapsedRealtime()
            freezeStartMs = now
            freezeUntilMs = now + 8_000L
            freezeSender = sender.trim().trimStart('@').take(18)
            return
        }
        if (type == InteractiveEffectType.FIRE_BURST) {
            synchronized(burstParticles) {
                val fireColors = intArrayOf(
                    Color.parseColor("#FF3D00"),
                    Color.parseColor("#FFAB00"),
                    Color.parseColor("#FFD600"),
                    Color.parseColor("#FF1744")
                )
                repeat(28) { idx ->
                    if (burstParticles.size < 90) {
                        burstParticles.add(
                            Particle(
                                x = w * (0.15f + rnd.nextFloat() * 0.7f),
                                y = h * 0.92f,
                                speedY = -(7f + rnd.nextFloat() * 10f) * s,
                                speedX = (rnd.nextFloat() - 0.5f) * 8f * s,
                                size = (4f + rnd.nextFloat() * 6f) * s,
                                phase = rnd.nextFloat() * 6.28f,
                                rotation = 0f,
                                rotSpeed = 0f,
                                alpha = 250,
                                color = fireColors[idx % fireColors.size]
                            )
                        )
                    }
                }
            }
            return
        }

        // Launch from left, right, or bottom edge toward the center (viewer throwing at streamer!)
        val side = rnd.nextInt(3)
        val sx = when (side) {
            0 -> -28f * s
            1 -> w + 28f * s
            else -> w * (0.2f + rnd.nextFloat() * 0.6f)
        }
        val sy = when (side) {
            0, 1 -> h * (0.35f + rnd.nextFloat() * 0.45f)
            else -> h + 28f * s
        }
        val tx = w * (0.24f + rnd.nextFloat() * 0.52f)
        val ty = h * (0.26f + rnd.nextFloat() * 0.42f)

        synchronized(projectiles) {
            if (projectiles.size < 14) {
                projectiles.add(Projectile(type, sender.trim().trimStart('@').take(18), sx, sy, tx, ty))
            }
        }
        if (activeTheme == StreamOverlayTheme.NEW_YEAR_CAT) {
            catOverlay.onProjectileLaunched(type, sender, tx, ty, flightMs = 760L)
        }
    }

    fun hasActiveInteractiveEffects(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        return badgePulseFrames > 0 ||
            goalPulseFrames > 0 ||
            isSnowmanActive() ||
            now < freezeUntilMs ||
            now < pinnedUntilMs ||
            now < mvpUntilMs ||
            synchronized(projectiles) { projectiles.isNotEmpty() } ||
            synchronized(splats) { splats.isNotEmpty() } ||
            synchronized(heartParticles) { heartParticles.isNotEmpty() } ||
            synchronized(burstParticles) { burstParticles.isNotEmpty() }
    }

    // Interactive snow-drift state (0f = clear, 0.50f = half screen)
    @Volatile
    private var driftLevel = 0.02f
    @Volatile
    private var targetDriftLevel = 0.02f
    @Volatile
    private var driftPausedUntilMs = 0L
    @Volatile
    private var lastWaveMs = 0L

    fun onHandWave(directionSign: Float = 1f) {
        if (released) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastWaveMs < 280L) return
        lastWaveMs = now
        if (targetDriftLevel <= 0.01f && driftLevel <= 0.01f) {
            driftPausedUntilMs = now + 10_000L
            return
        }
        targetDriftLevel = (targetDriftLevel - 0.05f).coerceAtLeast(0f)
        if (targetDriftLevel <= 0.01f) {
            targetDriftLevel = 0f
            driftPausedUntilMs = now + 10_000L
        }
        val topY = height * (1f - driftLevel.coerceAtLeast(0.06f))
        synchronized(burstParticles) {
            repeat(16) { idx ->
                if (burstParticles.size < 60) {
                    burstParticles.add(
                        Particle(
                            x = rnd.nextFloat() * width,
                            y = topY + (rnd.nextFloat() - 0.35f) * 44f * s,
                            speedY = -(3.6f + rnd.nextFloat() * 6.5f) * s,
                            speedX = directionSign * (3.8f + rnd.nextFloat() * 8f) * s * (if (rnd.nextBoolean()) 1f else -0.7f),
                            size = if (idx % 2 == 0) (9f + rnd.nextFloat() * 9f) * s else (3.5f + rnd.nextFloat() * 5.5f) * s,
                            phase = rnd.nextFloat() * 6.28f,
                            rotation = rnd.nextFloat() * 360f,
                            rotSpeed = (rnd.nextFloat() - 0.5f) * 9f,
                            alpha = 238,
                            color = if (idx % 3 == 0) Color.parseColor("#D8F3FF") else Color.WHITE
                        )
                    )
                }
            }
        }
    }

    init {
        initParticles()
    }

    private fun initParticles() {
        snowParticles.clear()
        repeat(52) {
            snowParticles.add(
                Particle(
                    x = rnd.nextFloat() * width,
                    y = rnd.nextFloat() * height,
                    speedY = (1.8f + rnd.nextFloat() * 3.4f) * s,
                    speedX = (rnd.nextFloat() - 0.5f) * 1.1f * s,
                    size = (2.0f + rnd.nextFloat() * 3.8f) * s,
                    phase = rnd.nextFloat() * 6.28f,
                    rotation = 0f,
                    rotSpeed = 0f,
                    alpha = 150 + rnd.nextInt(105),
                    color = if (it % 4 == 0) Color.parseColor("#D9F2FF") else Color.WHITE
                )
            )
        }

        flakeParticles.clear()
        repeat(22) {
            flakeParticles.add(
                Particle(
                    x = rnd.nextFloat() * width,
                    y = rnd.nextFloat() * height,
                    speedY = (1.6f + rnd.nextFloat() * 2.8f) * s,
                    speedX = (rnd.nextFloat() - 0.5f) * 1.5f * s,
                    size = (8.5f + rnd.nextFloat() * 12.5f) * s,
                    phase = rnd.nextFloat() * 6.28f,
                    rotation = rnd.nextFloat() * 360f,
                    rotSpeed = (rnd.nextFloat() - 0.5f) * 4.0f,
                    alpha = 180 + rnd.nextInt(75),
                    color = if (it % 3 == 0) Color.parseColor("#D4F1FF") else Color.WHITE
                )
            )
        }

        sparkParticles.clear()
        val goldColors = intArrayOf(
            Color.parseColor("#FFE082"),
            Color.parseColor("#FFD54F"),
            Color.parseColor("#FFAB00"),
            Color.parseColor("#FFF8E1")
        )
        repeat(30) {
            sparkParticles.add(
                Particle(
                    x = rnd.nextFloat() * width,
                    y = rnd.nextFloat() * height,
                    speedY = (2.0f + rnd.nextFloat() * 3.6f) * s,
                    speedX = (rnd.nextFloat() - 0.5f) * 1.6f * s,
                    size = (2.8f + rnd.nextFloat() * 4.6f) * s,
                    phase = rnd.nextFloat() * 6.28f,
                    rotation = 0f,
                    rotSpeed = 0f,
                    alpha = 180 + rnd.nextInt(75),
                    color = goldColors[it % goldColors.size]
                )
            )
        }
    }

    @Synchronized
    fun renderFrame(theme: StreamOverlayTheme, showSnowballPrompt: Boolean, reduced: Boolean): Bitmap? {
        if (released) return null
        activeTheme = theme
        particleDivisor = if (reduced) 2 else 1
        if (!showSnowballPrompt) badgePulseFrames = 0
        tick++
        workBitmap.eraseColor(Color.TRANSPARENT)

        when (theme) {
            StreamOverlayTheme.NONE -> Unit
            StreamOverlayTheme.NEW_YEAR_SPRUCE_SNOW -> drawSpruceAndSnow()
            StreamOverlayTheme.NEW_YEAR_SNOWFLAKES -> drawSnowflakesBlizzard()
            StreamOverlayTheme.NEW_YEAR_GARLAND -> drawGarlandAndGold()
            StreamOverlayTheme.NEW_YEAR_INTERACTIVE_DRIFT -> drawInteractiveSnowDrift()
            StreamOverlayTheme.NEW_YEAR_CAT -> drawNewYearCatTheme()
            StreamOverlayTheme.NEON_CYBER -> drawNeonCyber()
            StreamOverlayTheme.FIRE_LIVE -> drawFireLive()
            StreamOverlayTheme.CINEMA_FRAME -> drawCinemaFrame()
        }

        if (showSnowballPrompt && theme.isWinter) {
            drawWinterSnowballButtonBadge()
        }
        drawLikeGoalBar(showSnowballPrompt && theme.isWinter)
        drawFreezeGlassEffect()
        drawSnowmanMilestoneIfActive()
        drawInteractiveEffects()
        drawMvpBanner()
        drawPinnedCommentBanner()
        // Only OverlayFilter may consume this borrowed bitmap.
        return workBitmap
    }

    private fun drawLikeGoalBar(hasWinterBadgeAbove: Boolean) {
        val target = goalTarget
        val current = goalLikes
        if (target <= 0 || current < 0L) return
        val w = width.toFloat()
        val h = height.toFloat()
        val barW = (232f * s).coerceAtMost(w * 0.58f)
        val barH = 26f * s
        val cx = w * 0.5f
        val topY = if (hasWinterBadgeAbove) {
            (if (width > height) h * 0.11f else h * 0.095f) + 60f * s
        } else {
            if (width > height) h * 0.11f else h * 0.095f
        }
        val pulse = if (goalPulseFrames > 0) {
            goalPulseFrames--
            1f + sin((goalPulseFrames / 12f) * PI).toFloat() * 0.06f
        } else 1f

        canvas.save()
        canvas.scale(pulse, pulse, cx, topY + barH * 0.5f)
        val left = cx - barW * 0.5f
        val right = cx + barW * 0.5f
        val bottom = topY + barH
        val r = barH * 0.5f

        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.argb(175, 12, 18, 32)
        rectF.set(left, topY, right, bottom)
        canvas.drawRoundRect(rectF, r, r, paint)

        val ratio = (current.toFloat() / target.toFloat()).coerceIn(0f, 1f)
        if (ratio > 0.02f) {
            paint.color = Color.argb(225, 255, 45, 95)
            rectF.set(left + 2f * s, topY + 2f * s, left + 2f * s + (barW - 4f * s) * ratio, bottom - 2f * s)
            canvas.drawRoundRect(rectF, r - 2f * s, r - 2f * s, paint)
        }

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * s
        paint.color = Color.argb(170, 255, 210, 225)
        rectF.set(left, topY, right, bottom)
        canvas.drawRoundRect(rectF, r, r, paint)

        val label = "❤️ $current / $target" + if (goalLabel.isNotBlank()) " → $goalLabel" else ""
        badgeSubPaint.textAlign = Paint.Align.CENTER
        badgeSubPaint.color = Color.WHITE
        canvas.drawText(label, cx, topY + 17.5f * s, badgeSubPaint)
        badgeSubPaint.textAlign = Paint.Align.LEFT
        badgeSubPaint.color = Color.parseColor("#D8F3FF")
        canvas.restore()
    }

    private fun drawFreezeGlassEffect() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now >= freezeUntilMs) return
        val w = width.toFloat()
        val h = height.toFloat()
        val elapsed = (now - freezeStartMs).coerceAtLeast(0L)
        val remaining = (freezeUntilMs - now).coerceAtLeast(0L)
        val alphaFactor = when {
            elapsed < 400L -> elapsed / 400f
            remaining < 1600L -> remaining / 1600f
            else -> 1f
        }.coerceIn(0f, 1f)

        val edge = minOf(w, h) * 0.10f
        paint.style = Paint.Style.STROKE
        paint.shader = null
        paint.strokeWidth = edge * 0.9f
        paint.color = Color.argb((125 * alphaFactor).toInt(), 180, 234, 255)
        canvas.drawRect(edge * 0.4f, edge * 0.4f, w - edge * 0.4f, h - edge * 0.4f, paint)

        paint.strokeWidth = 4f * s
        paint.color = Color.argb((210 * alphaFactor).toInt(), 235, 250, 255)
        canvas.drawRect(3f * s, 3f * s, w - 3f * s, h - 3f * s, paint)

        // Corner ice crystals using cached HD snowflake sprite
        val cr = 26f * s
        val a = (230 * alphaFactor).toInt()
        drawDetailedSnowflakeOn(canvas, cr * 1.1f, cr * 1.1f, cr, 15f, a, Color.WHITE)
        drawDetailedSnowflakeOn(canvas, w - cr * 1.1f, cr * 1.1f, cr, 45f, a, Color.WHITE)
        drawDetailedSnowflakeOn(canvas, cr * 1.1f, h - cr * 1.1f, cr, 75f, a, Color.WHITE)
        drawDetailedSnowflakeOn(canvas, w - cr * 1.1f, h - cr * 1.1f, cr, 105f, a, Color.WHITE)

        if (freezeSender.isNotBlank()) {
            val tag = "🧊 ${freezeSender}"
            textPaint.alpha = (245 * alphaFactor).toInt()
            canvas.drawText(tag, w * 0.5f, h * 0.24f, textPaint)
            textPaint.alpha = 255
        }
    }

    private fun drawMvpBanner() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now >= mvpUntilMs || mvpAuthor.isBlank()) return
        val w = width.toFloat()
        val h = height.toFloat()
        val elapsed = (now - mvpStartMs).coerceAtLeast(0L)
        val remaining = (mvpUntilMs - now).coerceAtLeast(0L)
        val fade = when {
            elapsed < 350L -> elapsed / 350f
            remaining < 600L -> remaining / 600f
            else -> 1f
        }.coerceIn(0f, 1f)

        val title = localized("👑 Снайпер эфира: ", "👑 Снайпер ефіру: ", "👑 Stream MVP: ") + "$mvpAuthor ($mvpScore ❄️)"
        val bw = (textPaint.measureText(title) + 34f * s).coerceAtMost(w * 0.88f)
        val bh = 38f * s
        val cx = w * 0.5f
        val cy = h * 0.21f + (1f - fade) * (-18f * s)

        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.argb((215 * fade).toInt(), 32, 22, 6)
        rectF.set(cx - bw * 0.5f, cy - bh * 0.5f, cx + bw * 0.5f, cy + bh * 0.5f)
        canvas.drawRoundRect(rectF, bh * 0.5f, bh * 0.5f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.2f * s
        paint.color = Color.argb((240 * fade).toInt(), 255, 213, 79)
        canvas.drawRoundRect(rectF, bh * 0.5f, bh * 0.5f, paint)

        textPaint.alpha = (255 * fade).toInt()
        canvas.drawText(title, cx, cy + 6.5f * s, textPaint)
        textPaint.alpha = 255
    }

    private fun drawPinnedCommentBanner() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now >= pinnedUntilMs || pinnedMessage.isBlank()) return
        val w = width.toFloat()
        val h = height.toFloat()
        val elapsed = (now - pinnedStartMs).coerceAtLeast(0L)
        val remaining = (pinnedUntilMs - now).coerceAtLeast(0L)
        val fade = when {
            elapsed < 350L -> elapsed / 350f
            remaining < 700L -> remaining / 700f
            else -> 1f
        }.coerceIn(0f, 1f)

        val cardW = w * 0.86f
        val left = (w - cardW) * 0.5f
        val maxChars = 40
        val line1 = pinnedMessage.take(maxChars)
        val line2 = if (pinnedMessage.length > maxChars) pinnedMessage.substring(maxChars).trim().take(maxChars) else ""
        val cardH = if (line2.isNotEmpty()) 76f * s else 58f * s
        val top = h * 0.78f - cardH * 0.5f + (1f - fade) * 24f * s

        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.argb((215 * fade).toInt(), 14, 18, 28)
        rectF.set(left, top, left + cardW, top + cardH)
        canvas.drawRoundRect(rectF, 14f * s, 14f * s, paint)

        // Accent left bar
        paint.color = Color.argb((245 * fade).toInt(), 0, 229, 255)
        rectF.set(left, top, left + 5f * s, top + cardH)
        canvas.drawRoundRect(rectF, 4f * s, 4f * s, paint)

        // Border
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f * s
        paint.color = Color.argb((170 * fade).toInt(), 130, 230, 255)
        rectF.set(left, top, left + cardW, top + cardH)
        canvas.drawRoundRect(rectF, 14f * s, 14f * s, paint)

        val tx = left + 16f * s
        badgeTitlePaint.alpha = (255 * fade).toInt()
        badgeSubPaint.alpha = (255 * fade).toInt()
        badgeSubPaint.color = Color.WHITE
        canvas.drawText("💬 $pinnedAuthor", tx, top + 23f * s, badgeTitlePaint)
        canvas.drawText(line1, tx, top + 44f * s, badgeSubPaint)
        if (line2.isNotEmpty()) {
            canvas.drawText(line2, tx, top + 63f * s, badgeSubPaint)
        }
        badgeTitlePaint.alpha = 255
        badgeSubPaint.alpha = 255
        badgeSubPaint.color = Color.parseColor("#D8F3FF")
    }

    // ⛄ 50-Likes Milestone: Big Snowman walks in, twerks for 7s, then skates away off-screen!
    private fun drawSnowmanMilestoneIfActive() {
        val start = snowmanStartMs
        if (start == 0L) return
        val now = android.os.SystemClock.elapsedRealtime()
        val elapsed = now - start
        if (elapsed >= SNOWMAN_TOTAL_MS) {
            snowmanStartMs = 0L
            return
        }

        if(level!=50) {
            show.draw(level,elapsed,width,height)
            return
        }
        val w = width.toFloat()
        val h = height.toFloat()
        val baseR = minOf(w, h) * 0.215f // Big bottom snowball radius (~100px at 432w)
        val groundY = h * 0.72f

        val phase: Int
        val cx: Float
        val cy: Float
        val tiltDeg: Float
        val twerkElapsed: Long
        val skateStride: Float

        when {
            elapsed < SNOWMAN_WALK_IN_MS -> {
                // Phase 1: Waddles/skates in from left to center
                phase = 0
                val t = (elapsed / SNOWMAN_WALK_IN_MS.toFloat()).coerceIn(0f, 1f)
                val easeOut = 1f - (1f - t) * (1f - t)
                cx = -baseR * 1.6f + (w * 0.5f + baseR * 1.6f) * easeOut
                val stepBounce = kotlin.math.abs(sin(elapsed * 0.015)).toFloat() * 12f * s
                cy = groundY - stepBounce
                tiltDeg = sin(elapsed * 0.015).toFloat() * 8f
                twerkElapsed = 0L
                skateStride = sin(elapsed * 0.015).toFloat()
            }
            elapsed < SNOWMAN_WALK_IN_MS + SNOWMAN_TWERK_MS -> {
                // Phase 2: Twerks vigorously at center for exactly 7.0 seconds!
                phase = 1
                twerkElapsed = elapsed - SNOWMAN_WALK_IN_MS
                cx = w * 0.5f
                cy = groundY
                tiltDeg = 0f
                skateStride = 0f

                // Spawn occasional festive hearts/sparkles while twerking
                if (tick % 6 == 0) {
                    synchronized(heartParticles) {
                        if (heartParticles.size < 40) {
                            heartParticles.add(
                                HeartParticle(
                                    x = cx + (rnd.nextFloat() - 0.5f) * baseR * 2.2f,
                                    y = cy - baseR * (0.6f + rnd.nextFloat() * 1.4f),
                                    vx = (rnd.nextFloat() - 0.5f) * 3.5f * s,
                                    vy = -(3.5f + rnd.nextFloat() * 4.5f) * s,
                                    size = (10f + rnd.nextFloat() * 8f) * s,
                                    alpha = 245,
                                    color = if (rnd.nextBoolean()) Color.parseColor("#FF1744") else Color.parseColor("#FF4081")
                                )
                            )
                        }
                    }
                }
            }
            else -> {
                // Phase 3: Speed-skates away to the right off-screen!
                phase = 2
                twerkElapsed = 0L
                val skateMs = elapsed - SNOWMAN_WALK_IN_MS - SNOWMAN_TWERK_MS
                val t = (skateMs / SNOWMAN_SKATE_OUT_MS.toFloat()).coerceIn(0f, 1f)
                val easeIn = t * t
                cx = w * 0.5f + (w * 0.5f + baseR * 2.0f) * easeIn
                val glideBounce = kotlin.math.abs(sin(skateMs * 0.018)).toFloat() * 8f * s
                cy = groundY - glideBounce
                tiltDeg = 16f // Forward speed-skater lean
                skateStride = sin(skateMs * 0.022).toFloat()

                // Ice shavings spray behind the skates
                synchronized(burstParticles) {
                    repeat(2) {
                        if (burstParticles.size < 80) {
                            burstParticles.add(
                                Particle(
                                    x = cx - baseR * 0.55f,
                                    y = groundY + 14f * s,
                                    speedY = -(2.5f + rnd.nextFloat() * 4.5f) * s,
                                    speedX = -(4.5f + rnd.nextFloat() * 6.5f) * s,
                                    size = (2.5f + rnd.nextFloat() * 4.0f) * s,
                                    phase = 0f,
                                    rotation = rnd.nextFloat() * 360f,
                                    rotSpeed = 6f,
                                    alpha = 235,
                                    color = Color.parseColor("#D8F3FF")
                                )
                            )
                        }
                    }
                }
            }
        }

        // Celebratory show.title milestone banner above snowman
        drawMilestoneBanner(w * 0.5f, (groundY - baseR * 3.15f).coerceAtLeast(h * 0.17f), phase == 1, twerkElapsed)

        // Draw the big HD snowman
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(tiltDeg, 0f, -baseR)

        // Soft ice shadow under skates
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.argb(95, 10, 40, 75)
        rectF.set(-baseR * 0.95f, 8f * s, baseR * 0.95f, 26f * s)
        canvas.drawOval(rectF, paint)

        // 1) Shiny silver ice skates!
        drawIceSkates(baseR, phase, skateStride)

        if (phase == 1) {
            // === TWERKING POSE (7 seconds!) ===
            val beatY = sin(twerkElapsed * 0.024).toFloat()
            val beatX = sin(twerkElapsed * 0.012).toFloat()
            val hipY = -baseR * 0.72f + beatY * 18f * s
            val hipX = beatX * 15f * s

            // Mid torso leaning slightly forward behind the hips
            val midR = baseR * 0.72f
            val midY = -baseR * 1.62f + beatY * 6f * s
            val midX = -beatX * 6f * s
            drawSnowSphere(midX, midY, midR)

            // Stick arms out for cheeky balance
            drawSnowmanArms(midX, midY, midR, beatY * 16f, isTwerking = true)

            // Festive red scarf around neck
            val headR = baseR * 0.54f
            val headY = midY - midR * 0.92f - headR * 0.35f + beatY * 4f * s
            val headX = midX + beatX * 4f * s
            drawScarf(headX, headY + headR * 0.72f, headR, flutter = sin(twerkElapsed * 0.02).toFloat() * 14f * s, streamBack = false)

            // Head looking back with cheeky winking smile
            drawSnowSphere(headX, headY, headR)
            drawSnowmanFace(headX, headY, headR, winking = true)
            drawTopHat(headX, headY - headR * 0.85f, headR, tilt = -10f + beatX * 8f)

            // BIG BOUNCING TWERKING SNOW-BOTTOM IN FOREGROUND!
            val cheekR = baseR * 0.64f
            val spread = baseR * 0.42f
            canvas.save()
            canvas.translate(hipX, hipY)
            canvas.scale(1f + beatY * 0.10f, 1f - beatY * 0.08f)
            // Left cheek
            drawSnowSphere(-spread, 0f, cheekR)
            // Right cheek
            drawSnowSphere(spread, 0f, cheekR)
            // Soft shaded cleft between the two bouncy snow cheeks
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 3.2f * s
            paint.color = Color.argb(145, 115, 168, 208)
            tmpPath.reset()
            tmpPath.moveTo(0f, -cheekR * 0.35f)
            tmpPath.quadTo(beatX * 5f * s, cheekR * 0.15f, 0f, cheekR * 0.58f)
            canvas.drawPath(tmpPath, paint)
            canvas.restore()

            // Comic shake lines (( )) on both sides of the twerking hips
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.0f * s
            val shakeAlpha = (140 + kotlin.math.abs(beatY) * 110).toInt().coerceIn(0, 255)
            paint.color = Color.argb(shakeAlpha, 255, 241, 118)
            val arcOffset = baseR * 1.16f + kotlin.math.abs(beatY) * 8f * s
            rectF.set(hipX - arcOffset - 16f * s, hipY - 26f * s, hipX - arcOffset + 16f * s, hipY + 26f * s)
            canvas.drawArc(rectF, 130f, 100f, false, paint)
            rectF.set(hipX + arcOffset - 16f * s, hipY - 26f * s, hipX + arcOffset + 16f * s, hipY + 26f * s)
            canvas.drawArc(rectF, -50f, 100f, false, paint)
        } else {
            // === WALK IN / SKATE OUT POSE ===
            val midR = baseR * 0.72f
            val headR = baseR * 0.54f
            val botY = -baseR * 0.78f
            val midY = botY - baseR * 0.85f - midR * 0.35f
            val headY = midY - midR * 0.88f - headR * 0.42f

            drawSnowSphere(0f, botY, baseR)
            drawSnowSphere(0f, midY, midR)

            // Coal buttons on belly
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#212121")
            canvas.drawCircle(0f, midY - midR * 0.25f, 5.5f * s, paint)
            canvas.drawCircle(0f, midY + midR * 0.18f, 5.5f * s, paint)
            canvas.drawCircle(0f, botY - baseR * 0.25f, 6.0f * s, paint)

            drawSnowmanArms(0f, midY, midR, skateStride * 20f, isTwerking = false)
            drawScarf(0f, headY + headR * 0.72f, headR, flutter = skateStride * 10f * s, streamBack = (phase == 2))
            drawSnowSphere(0f, headY, headR)
            drawSnowmanFace(0f, headY, headR, winking = false)
            drawTopHat(0f, headY - headR * 0.85f, headR, tilt = if (phase == 2) -8f else 4f)
        }

        canvas.restore()
    }

    private fun drawMilestoneBanner(cx: Float, cy: Float, pulsing: Boolean, twerkElapsed: Long) {
        val pulse = if (pulsing) 1f + sin(twerkElapsed * 0.018).toFloat() * 0.06f else 1f
        canvas.save()
        canvas.scale(pulse, pulse, cx, cy)
        val bw = 240f * s
        val bh = 42f * s
        rectF.set(cx - bw * 0.5f, cy - bh * 0.5f, cx + bw * 0.5f, cy + bh * 0.5f)
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            rectF.left, rectF.top, rectF.right, rectF.bottom,
            Color.parseColor("#E6FF1744"),
            Color.parseColor("#E6FF9100"),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rectF, bh * 0.5f, bh * 0.5f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.4f * s
        paint.color = Color.parseColor("#FFF59D")
        canvas.drawRoundRect(rectF, bh * 0.5f, bh * 0.5f, paint)
        textPaint.alpha = 255
        canvas.drawText(show.title, cx, cy + 7f * s, textPaint)
        canvas.restore()
    }

    private fun drawSnowSphere(cx: Float, cy: Float, r: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx - r * 0.3f, cy - r * 0.3f, r * 1.35f,
            intArrayOf(Color.WHITE, Color.parseColor("#EDF7FF"), Color.parseColor("#AED9F5")),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f * s
        paint.color = Color.argb(120, 150, 200, 235)
        canvas.drawCircle(cx, cy, r, paint)
    }

    private fun drawIceSkates(baseR: Float, phase: Int, stride: Float) {
        val leftX = -baseR * 0.42f + (if (phase == 2) -stride * 22f * s else 0f)
        val rightX = baseR * 0.42f + (if (phase == 2) stride * 22f * s else 0f)
        val leftLift = if (phase == 2 && stride < 0f) -stride * 14f * s else 0f
        val rightLift = if (phase == 2 && stride > 0f) stride * 14f * s else 0f
        drawSingleSkate(leftX, 4f * s - leftLift, facingRight = true)
        drawSingleSkate(rightX, 4f * s - rightLift, facingRight = true)
    }

    private fun drawSingleSkate(x: Float, y: Float, facingRight: Boolean) {
        val dir = if (facingRight) 1f else -1f
        // Boot
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.parseColor("#263238")
        rectF.set(x - 16f * s, y - 16f * s, x + 22f * s * dir.coerceAtLeast(0.8f), y + 2f * s)
        canvas.drawRoundRect(rectF, 7f * s, 7f * s, paint)
        // White fur cuff
        paint.color = Color.WHITE
        rectF.set(x - 15f * s, y - 19f * s, x + 8f * s, y - 11f * s)
        canvas.drawRoundRect(rectF, 4f * s, 4f * s, paint)
        // Shiny silver skate blade
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 3.5f * s
        paint.color = Color.parseColor("#E0F7FA")
        canvas.drawLine(x - 18f * s, y + 9f * s, x + 26f * s, y + 9f * s, paint)
        // Curved front blade tip
        canvas.drawLine(x + 26f * s, y + 9f * s, x + 31f * s, y + 3f * s, paint)
        // Blade struts
        paint.strokeWidth = 2.4f * s
        canvas.drawLine(x - 8f * s, y + 2f * s, x - 8f * s, y + 9f * s, paint)
        canvas.drawLine(x + 12f * s, y + 2f * s, x + 12f * s, y + 9f * s, paint)
    }

    private fun drawSnowmanArms(cx: Float, cy: Float, midR: Float, swingDeg: Float, isTwerking: Boolean) {
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 5.5f * s
        paint.color = Color.parseColor("#5D4037")

        val armLen = midR * 1.15f
        val leftAngle = Math.toRadians((if (isTwerking) 155.0 else 145.0) + swingDeg * 0.5)
        val rightAngle = Math.toRadians((if (isTwerking) 25.0 else 35.0) - swingDeg * 0.5)

        val lx1 = cx - midR * 0.85f
        val ly1 = cy - midR * 0.15f
        val lx2 = lx1 + (cos(leftAngle) * armLen).toFloat()
        val ly2 = ly1 + (sin(leftAngle) * armLen * -0.55).toFloat()
        canvas.drawLine(lx1, ly1, lx2, ly2, paint)
        // Twig fingers
        paint.strokeWidth = 3.5f * s
        canvas.drawLine(lx2, ly2, lx2 - 10f * s, ly2 - 12f * s, paint)
        canvas.drawLine(lx2, ly2, lx2 - 14f * s, ly2 + 3f * s, paint)

        paint.strokeWidth = 5.5f * s
        val rx1 = cx + midR * 0.85f
        val ry1 = cy - midR * 0.15f
        val rx2 = rx1 + (cos(rightAngle) * armLen).toFloat()
        val ry2 = ry1 + (sin(rightAngle) * armLen * -0.55).toFloat()
        canvas.drawLine(rx1, ry1, rx2, ry2, paint)
        paint.strokeWidth = 3.5f * s
        canvas.drawLine(rx2, ry2, rx2 + 10f * s, ry2 - 12f * s, paint)
        canvas.drawLine(rx2, ry2, rx2 + 14f * s, ry2 + 3f * s, paint)
    }

    private fun drawScarf(cx: Float, cy: Float, headR: Float, flutter: Float, streamBack: Boolean) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.parseColor("#D32F2F")
        // Neck wrap
        rectF.set(cx - headR * 0.92f, cy - 8f * s, cx + headR * 0.92f, cy + 12f * s)
        canvas.drawRoundRect(rectF, 8f * s, 8f * s, paint)
        // Fluttering tail
        tmpPath.reset()
        if (streamBack) {
            tmpPath.moveTo(cx - headR * 0.45f, cy)
            tmpPath.quadTo(cx - headR * 1.45f, cy - 6f * s + flutter * 0.5f, cx - headR * 2.1f, cy + 6f * s + flutter)
            tmpPath.lineTo(cx - headR * 1.95f, cy + 20f * s + flutter)
            tmpPath.quadTo(cx - headR * 1.3f, cy + 10f * s + flutter * 0.5f, cx - headR * 0.35f, cy + 12f * s)
        } else {
            tmpPath.moveTo(cx + headR * 0.35f, cy + 4f * s)
            tmpPath.quadTo(cx + headR * 0.72f + flutter * 0.4f, cy + 28f * s, cx + headR * 0.55f + flutter, cy + 52f * s)
            tmpPath.lineTo(cx + headR * 0.22f + flutter, cy + 50f * s)
            tmpPath.quadTo(cx + headR * 0.38f + flutter * 0.4f, cy + 26f * s, cx + headR * 0.12f, cy + 8f * s)
        }
        tmpPath.close()
        canvas.drawPath(tmpPath, paint)
        // Gold stripe on scarf
        paint.color = Color.parseColor("#FFD54F")
        rectF.set(cx - headR * 0.84f, cy - 1f * s, cx + headR * 0.84f, cy + 4f * s)
        canvas.drawRoundRect(rectF, 2f * s, 2f * s, paint)
    }

    private fun drawSnowmanFace(cx: Float, cy: Float, r: Float, winking: Boolean) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        // Rosy cheeks
        paint.color = Color.argb(135, 255, 110, 140)
        canvas.drawCircle(cx - r * 0.46f, cy + r * 0.14f, r * 0.18f, paint)
        canvas.drawCircle(cx + r * 0.46f, cy + r * 0.14f, r * 0.18f, paint)

        // Eyes
        paint.color = Color.parseColor("#1A1A1A")
        canvas.drawCircle(cx - r * 0.28f, cy - r * 0.18f, r * 0.11f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(cx - r * 0.31f, cy - r * 0.22f, r * 0.04f, paint)

        if (winking) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.2f * s
            paint.color = Color.parseColor("#1A1A1A")
            rectF.set(cx + r * 0.12f, cy - r * 0.26f, cx + r * 0.44f, cy - r * 0.06f)
            canvas.drawArc(rectF, 190f, 160f, false, paint)
        } else {
            paint.color = Color.parseColor("#1A1A1A")
            canvas.drawCircle(cx + r * 0.28f, cy - r * 0.18f, r * 0.11f, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(cx + r * 0.25f, cy - r * 0.22f, r * 0.04f, paint)
        }

        // Carrot nose
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#FF6D00")
        tmpPath.reset()
        tmpPath.moveTo(cx, cy - r * 0.05f)
        tmpPath.lineTo(cx + r * 0.62f, cy + r * 0.06f)
        tmpPath.lineTo(cx, cy + r * 0.15f)
        tmpPath.close()
        canvas.drawPath(tmpPath, paint)

        // Happy smile
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.8f * s
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = Color.parseColor("#212121")
        rectF.set(cx - r * 0.34f, cy + r * 0.05f, cx + r * 0.34f, cy + r * 0.46f)
        canvas.drawArc(rectF, 20f, 140f, false, paint)
    }

    private fun drawTopHat(cx: Float, cy: Float, headR: Float, tilt: Float) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(tilt)
        paint.style = Paint.Style.FILL
        paint.shader = null
        // Hat crown
        paint.color = Color.parseColor("#1C1C24")
        rectF.set(-headR * 0.68f, -headR * 0.95f, headR * 0.68f, 4f * s)
        canvas.drawRoundRect(rectF, 6f * s, 6f * s, paint)
        // Festive red ribbon
        paint.color = Color.parseColor("#E53935")
        canvas.drawRect(-headR * 0.68f, -headR * 0.24f, headR * 0.68f, -2f * s, paint)
        // Brim
        paint.color = Color.parseColor("#121218")
        rectF.set(-headR * 1.05f, -3f * s, headR * 1.05f, 9f * s)
        canvas.drawRoundRect(rectF, 6f * s, 6f * s, paint)
        canvas.restore()
    }

    private fun getOrBuildStaticLayer(theme: StreamOverlayTheme, builder: (Canvas) -> Unit): Bitmap {
        val existing = cachedStaticBitmap
        if (cachedStaticTheme == theme && existing != null && !existing.isRecycled) {
            return existing
        }
        existing?.let { if (!it.isRecycled) it.recycle() }
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        builder(c)
        cachedStaticTheme = theme
        cachedStaticBitmap = bmp
        return bmp
    }

    // Interactive on-stream call-to-action button badge for viewers when a winter theme is active
    private fun getOrBuildBadgeBitmap(pillW: Float, pillH: Float): Bitmap {
        val existing = cachedBadgeBitmap
        if (existing != null && !existing.isRecycled) return existing
        val pad = (4f * s).toInt().coerceAtLeast(2)
        val bw = (pillW + pad * 2).toInt().coerceAtLeast(16)
        val bh = (pillH + pad * 2 + 4f * s).toInt().coerceAtLeast(16)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val left = pad.toFloat()
        val top = pad.toFloat()
        val right = left + pillW
        val bottom = top + pillH
        val corner = pillH * 0.5f

        // Soft drop shadow
        p.style = Paint.Style.FILL
        p.color = Color.argb(95, 0, 12, 28)
        rectF.set(left, top + 3f * s, right, bottom + 3f * s)
        c.drawRoundRect(rectF, corner, corner, p)

        // Frosted icy-blue glass pill background
        rectF.set(left, top, right, bottom)
        p.shader = LinearGradient(
            left, top, right, bottom,
            intArrayOf(
                Color.argb(210, 14, 65, 118),
                Color.argb(215, 25, 118, 185),
                Color.argb(210, 13, 71, 130)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRoundRect(rectF, corner, corner, p)
        p.shader = null

        // Top glossy glass highlight strip
        p.color = Color.argb(55, 255, 255, 255)
        rectF.set(left + 4f * s, top + 2f * s, right - 4f * s, top + pillH * 0.46f)
        c.drawRoundRect(rectF, corner * 0.6f, corner * 0.6f, p)

        // Crisp luminous frost rim
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.0f * s
        p.color = Color.argb(215, 196, 238, 255)
        rectF.set(left + 1f * s, top + 1f * s, right - 1f * s, bottom - 1f * s)
        c.drawRoundRect(rectF, corner, corner, p)

        // Left glowing snowball circle
        val iconCx = left + 27f * s
        val iconCy = top + pillH * 0.5f
        val iconR = 16.5f * s
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(
            iconCx - iconR * 0.25f, iconCy - iconR * 0.25f, iconR * 1.2f,
            Color.WHITE,
            Color.parseColor("#90CAF9"),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(iconCx, iconCy, iconR, p)
        p.shader = null

        // Text lines (localized RU / UK / EN)
        val textX = left + 51f * s
        val badgeTitle = localized("КИНЬ СНЕЖОК!", "КИНЬ СНІЖОК!", "THROW SNOWBALL!")
        val badgeSub = localized("Жми ❤️ или пиши ❄️ / снег", "Тисни ❤️ або пиши ❄️ / сніг", "Tap ❤️ or type ❄️ / snow")
        c.drawText(badgeTitle, textX, top + 24f * s, badgeTitlePaint)
        c.drawText(badgeSub, textX, top + 42.5f * s, badgeSubPaint)

        cachedBadgeBitmap = bmp
        return bmp
    }

    private fun drawWinterSnowballButtonBadge() {
        val w = width.toFloat()
        val h = height.toFloat()
        val pulseBoost = if (badgePulseFrames > 0) {
            badgePulseFrames--
            1f + sin((badgePulseFrames / 14f) * PI).toFloat() * 0.08f
        } else {
            1f + sin(tick * 0.14).toFloat() * 0.015f
        }

        val pillW = (264f * s).coerceAtMost(w * 0.64f)
        val pillH = 54f * s
        val cx = w * 0.5f
        val topY = if (width > height) h * 0.11f else h * 0.095f
        val pad = (4f * s).toInt().coerceAtLeast(2).toFloat()

        canvas.save()
        canvas.scale(pulseBoost, pulseBoost, cx, topY + pillH * 0.5f)

        val left = cx - pillW * 0.5f
        val right = cx + pillW * 0.5f
        canvas.drawBitmap(getOrBuildBadgeBitmap(pillW, pillH), left - pad, topY - pad, bitmapPaint)

        // Spinning snowflake inside left snowball icon (1 fast sprite blit)
        val iconCx = left + 27f * s
        val iconCy = topY + pillH * 0.5f
        val iconR = 16.5f * s
        drawDetailedSnowflakeOn(canvas, iconCx, iconCy, iconR * 0.62f, tick * 1.8f, 230, Color.parseColor("#0D47A1"))

        // Live hit counter pill on right if >= 1 snowball thrown
        if (snowballCount > 0) {
            val cntR = 14.5f * s
            val cntCx = right - 22f * s
            val cntCy = topY + pillH * 0.5f
            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = Color.argb(235, 255, 255, 255)
            canvas.drawCircle(cntCx, cntCy, cntR, paint)
            canvas.drawText(snowballCount.coerceAtMost(999).toString(), cntCx, cntCy + 5.5f * s, badgeCountPaint)
        }

        canvas.restore()
    }

    private fun drawInteractiveEffects() {
        val w = width.toFloat()
        val h = height.toFloat()

        // 1) Active impact splats on camera glass (slowly slide down & melt)
        synchronized(splats) {
            val iter = splats.iterator()
            while (iter.hasNext()) {
                val sp = iter.next()
                sp.age++
                if (sp.age > 20) {
                    sp.y += 1.2f * s
                    sp.alpha -= 6
                }
                if (sp.alpha <= 8) {
                    iter.remove()
                    continue
                }
                drawSplat(sp)
            }
        }

        // 2) Flying projectiles (3D parabolic arc growing as they fly into the screen)
        synchronized(projectiles) {
            val iter = projectiles.iterator()
            while (iter.hasNext()) {
                val pr = iter.next()
                pr.progress += pr.speed
                val t = pr.progress.coerceAtMost(1f)
                val x = pr.startX + (pr.targetX - pr.startX) * t
                val arcLift = sin(t * PI).toFloat() * (h * 0.14f)
                val y = pr.startY + (pr.targetY - pr.startY) * t - arcLift
                val radius = (14f + t * 44f) * s

                drawProjectile(pr.type, x, y, radius)

                if (pr.progress >= 1f) {
                    iter.remove()
                    if (activeTheme != StreamOverlayTheme.NEW_YEAR_CAT) {
                        synchronized(splats) {
                            if (splats.size >= 8) splats.removeAt(0)
                            splats.add(
                                ImpactSplat(
                                    type = pr.type,
                                    sender = pr.sender,
                                    x = pr.targetX,
                                    y = pr.targetY,
                                    radius = (46f + rnd.nextFloat() * 14f) * s,
                                    seed = rnd.nextInt(1000)
                                )
                            )
                        }
                    }
                    spawnImpactBurst(pr.type, pr.targetX, pr.targetY)
                }
            }
        }

        // 3) Flying hearts
        synchronized(heartParticles) {
            val iter = heartParticles.iterator()
            while (iter.hasNext()) {
                val hp = iter.next()
                hp.x += hp.vx
                hp.y += hp.vy
                hp.vy += 0.22f * s
                hp.alpha -= 8
                if (hp.alpha <= 10 || hp.x < -40f * s || hp.x > w + 40f * s || hp.y > h + 40f * s) {
                    iter.remove()
                } else {
                    drawHeart(hp.x, hp.y, hp.size, hp.alpha, hp.color)
                }
            }
        }

        // 4) Splash burst particles
        if (burstParticles.isNotEmpty()) {
            synchronized(burstParticles) {
                val iter = burstParticles.iterator()
                while (iter.hasNext()) {
                    val bp = iter.next()
                    bp.x += bp.speedX
                    bp.y += bp.speedY
                    bp.speedY += 0.34f * s
                    bp.speedX *= 0.96f
                    bp.rotation += bp.rotSpeed
                    bp.alpha -= 9
                    if (bp.alpha <= 10 || bp.x < -36f * s || bp.x > w + 36f * s || bp.y > h + 36f * s) {
                        iter.remove()
                    } else if ((bp.color == Color.WHITE || bp.color == Color.parseColor("#D8F3FF")) && bp.size >= 8f * s) {
                        drawDetailedSnowflakeOn(canvas, bp.x, bp.y, bp.size, bp.rotation, bp.alpha, bp.color)
                    } else {
                        paint.style = Paint.Style.FILL
                        paint.color = Color.argb(bp.alpha, Color.red(bp.color), Color.green(bp.color), Color.blue(bp.color))
                        canvas.drawCircle(bp.x, bp.y, bp.size, paint)
                    }
                }
            }
        }
    }

    private fun drawProjectile(type: InteractiveEffectType, x: Float, y: Float, r: Float) {
        paint.style = Paint.Style.FILL
        when (type) {
            InteractiveEffectType.SNOWBALL, InteractiveEffectType.HEART_SNOWBALL -> {
                // Soft frosty aura
                paint.color = Color.argb(75, 179, 229, 252)
                canvas.drawCircle(x, y, r * 1.28f, paint)
                // 3D shaded snowball sphere
                paint.shader = RadialGradient(
                    x - r * 0.28f, y - r * 0.28f, r * 1.25f,
                    intArrayOf(Color.WHITE, Color.parseColor("#E3F5FF"), Color.parseColor("#8CCBF0")),
                    floatArrayOf(0f, 0.65f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(x, y, r, paint)
                paint.shader = null
                paint.color = Color.argb(215, 255, 255, 255)
                canvas.drawCircle(x - r * 0.32f, y - r * 0.32f, r * 0.26f, paint)
                if (type == InteractiveEffectType.HEART_SNOWBALL) {
                    drawHeart(x, y, r * 0.55f, 245, Color.parseColor("#FF1744"))
                }
            }
            InteractiveEffectType.TOMATO -> {
                paint.shader = RadialGradient(
                    x - r * 0.25f, y - r * 0.25f, r * 1.2f,
                    Color.parseColor("#FF5252"),
                    Color.parseColor("#B71C1C"),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(x, y, r, paint)
                paint.shader = null
                paint.color = Color.parseColor("#43A047")
                canvas.drawCircle(x, y - r * 0.72f, r * 0.28f, paint)
                paint.color = Color.argb(180, 255, 255, 255)
                canvas.drawCircle(x - r * 0.3f, y - r * 0.25f, r * 0.22f, paint)
            }
            InteractiveEffectType.ZUCCHINI -> {
                canvas.save()
                canvas.translate(x, y)
                canvas.rotate(tick * 24f)
                // Plump green zucchini body
                paint.shader = null
                paint.color = Color.parseColor("#2E7D32")
                rectF.set(-r * 1.45f, -r * 0.56f, r * 1.45f, r * 0.56f)
                canvas.drawRoundRect(rectF, r * 0.56f, r * 0.56f, paint)
                // Lighter green zucchini stripes
                paint.color = Color.parseColor("#66BB6A")
                rectF.set(-r * 1.15f, -r * 0.30f, r * 1.15f, -r * 0.12f)
                canvas.drawRoundRect(rectF, r * 0.1f, r * 0.1f, paint)
                rectF.set(-r * 1.10f, r * 0.10f, r * 1.10f, r * 0.28f)
                canvas.drawRoundRect(rectF, r * 0.1f, r * 0.1f, paint)
                // Woody stem
                paint.color = Color.parseColor("#558B2F")
                rectF.set(r * 1.32f, -r * 0.18f, r * 1.68f, r * 0.18f)
                canvas.drawRoundRect(rectF, r * 0.08f, r * 0.08f, paint)
                // Specular gloss
                paint.color = Color.argb(150, 255, 255, 255)
                rectF.set(-r * 0.9f, -r * 0.44f, r * 0.4f, -r * 0.32f)
                canvas.drawRoundRect(rectF, r * 0.06f, r * 0.06f, paint)
                canvas.restore()
            }
            InteractiveEffectType.BANANA -> {
                canvas.save()
                canvas.translate(x, y)
                canvas.rotate(tick * 28f)
                paint.shader = null
                // Curved bright yellow banana crescent
                paint.color = Color.parseColor("#FFD600")
                tmpPath.reset()
                tmpPath.moveTo(-r * 1.25f, -r * 0.45f)
                tmpPath.quadTo(0f, r * 0.95f, r * 1.25f, -r * 0.35f)
                tmpPath.quadTo(0f, r * 0.30f, -r * 1.25f, -r * 0.45f)
                tmpPath.close()
                canvas.drawPath(tmpPath, paint)
                // Subtle golden contour
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (r * 0.12f).coerceAtLeast(2f * s)
                paint.color = Color.parseColor("#F9A825")
                canvas.drawPath(tmpPath, paint)
                // Brown tips
                paint.style = Paint.Style.FILL
                paint.color = Color.parseColor("#5D4037")
                canvas.drawCircle(-r * 1.25f, -r * 0.45f, r * 0.15f, paint)
                canvas.drawCircle(r * 1.25f, -r * 0.35f, r * 0.17f, paint)
                canvas.restore()
            }
            InteractiveEffectType.KISS -> {
                drawKissLips(x, y, r, 245)
            }
            InteractiveEffectType.FIRE_BURST, InteractiveEffectType.FIREWORKS, InteractiveEffectType.FREEZE_GLASS -> Unit
        }
    }

    private fun drawKissLips(cx: Float, cy: Float, r: Float, alpha: Int) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.argb(alpha.coerceIn(0, 255), 233, 30, 99)
        // Upper lip bow
        tmpPath.reset()
        tmpPath.moveTo(cx - r * 0.95f, cy)
        tmpPath.quadTo(cx - r * 0.42f, cy - r * 0.65f, cx, cy - r * 0.22f)
        tmpPath.quadTo(cx + r * 0.42f, cy - r * 0.65f, cx + r * 0.95f, cy)
        tmpPath.quadTo(cx, cy + r * 0.14f, cx - r * 0.95f, cy)
        tmpPath.close()
        canvas.drawPath(tmpPath, paint)
        // Lower plump lip
        tmpPath.reset()
        tmpPath.moveTo(cx - r * 0.85f, cy + r * 0.06f)
        tmpPath.quadTo(cx, cy + r * 0.85f, cx + r * 0.85f, cy + r * 0.06f)
        tmpPath.quadTo(cx, cy + r * 0.25f, cx - r * 0.85f, cy + r * 0.06f)
        tmpPath.close()
        canvas.drawPath(tmpPath, paint)
        // Gloss highlight
        paint.color = Color.argb((alpha * 0.65f).toInt(), 255, 255, 255)
        canvas.drawCircle(cx - r * 0.28f, cy + r * 0.30f, r * 0.14f, paint)
    }

    private fun drawSplat(sp: ImpactSplat) {
        if (sp.type == InteractiveEffectType.KISS) {
            drawKissLips(sp.x, sp.y, sp.radius * 0.85f, sp.alpha)
            if (sp.sender.isNotBlank()) {
                val label = "💋 ${sp.sender}"
                val tw = textPaint.measureText(label)
                val py = sp.y - sp.radius * 0.72f
                paint.style = Paint.Style.FILL
                paint.color = Color.argb((sp.alpha * 0.65f).toInt(), 48, 10, 28)
                rectF.set(sp.x - tw * 0.5f - 12f * s, py - 20f * s, sp.x + tw * 0.5f + 12f * s, py + 7f * s)
                canvas.drawRoundRect(rectF, 14f * s, 14f * s, paint)
                textPaint.alpha = sp.alpha
                canvas.drawText(label, sp.x, py, textPaint)
            }
            return
        }
        paint.style = Paint.Style.FILL
        val baseColor = when (sp.type) {
            InteractiveEffectType.TOMATO -> Color.argb(sp.alpha, 229, 57, 53)
            InteractiveEffectType.ZUCCHINI -> Color.argb(sp.alpha, 197, 235, 165)
            InteractiveEffectType.BANANA -> Color.argb(sp.alpha, 255, 243, 176)
            else -> Color.argb(sp.alpha, 250, 253, 255)
        }
        val shadeColor = when (sp.type) {
            InteractiveEffectType.TOMATO -> Color.argb((sp.alpha * 0.78f).toInt(), 183, 28, 28)
            InteractiveEffectType.ZUCCHINI -> Color.argb((sp.alpha * 0.85f).toInt(), 46, 125, 50)
            InteractiveEffectType.BANANA -> Color.argb((sp.alpha * 0.90f).toInt(), 255, 214, 0)
            else -> Color.argb((sp.alpha * 0.74f).toInt(), 178, 222, 248)
        }
        // Soft outer splat lobes
        paint.color = shadeColor
        for (i in 0 until 9) {
            val a = i * (2.0 * PI / 9.0) + (sp.seed % 10) * 0.2
            val dist = sp.radius * (0.56f + ((sp.seed + i * 31) % 40) / 100f)
            val lr = sp.radius * (0.26f + ((sp.seed + i * 17) % 24) / 100f)
            canvas.drawCircle(
                sp.x + (cos(a) * dist).toFloat(),
                sp.y + (sin(a) * dist).toFloat(),
                lr,
                paint
            )
        }
        // Main fluffy snow center
        paint.color = baseColor
        canvas.drawCircle(sp.x, sp.y, sp.radius * 0.78f, paint)
        for (i in 0 until 6) {
            val a = i * (PI / 3.0) + 0.3
            canvas.drawCircle(
                sp.x + (cos(a) * sp.radius * 0.44f).toFloat(),
                sp.y + (sin(a) * sp.radius * 0.44f).toFloat(),
                sp.radius * 0.42f,
                paint
            )
        }

        if (sp.type == InteractiveEffectType.HEART_SNOWBALL) {
            drawHeart(sp.x, sp.y, sp.radius * 0.42f, sp.alpha, Color.parseColor("#FF1744"))
        } else if (sp.type == InteractiveEffectType.TOMATO) {
            // Little yellow tomato seeds on the splat
            paint.color = Color.argb((sp.alpha * 0.9f).toInt(), 255, 238, 88)
            for (i in 0 until 5) {
                val a = i * 1.25 + (sp.seed % 7) * 0.3
                canvas.drawCircle(
                    sp.x + (cos(a) * sp.radius * 0.35f).toFloat(),
                    sp.y + (sin(a) * sp.radius * 0.35f).toFloat(),
                    sp.radius * 0.08f,
                    paint
                )
            }
        } else if (sp.type == InteractiveEffectType.ZUCCHINI) {
            // Crisp dark-green zucchini rind rim + light seeds
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f * s
            paint.color = Color.argb(sp.alpha, 46, 125, 50)
            canvas.drawCircle(sp.x, sp.y, sp.radius * 0.78f, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb((sp.alpha * 0.85f).toInt(), 245, 255, 225)
            for (i in 0 until 6) {
                val a = i * (PI / 3.0)
                canvas.drawCircle(
                    sp.x + (cos(a) * sp.radius * 0.32f).toFloat(),
                    sp.y + (sin(a) * sp.radius * 0.32f).toFloat(),
                    sp.radius * 0.09f,
                    paint
                )
            }
        }

        // Sender pill label above splat
        if (sp.sender.isNotBlank()) {
            val icon = when (sp.type) {
                InteractiveEffectType.HEART_SNOWBALL -> "❤️"
                InteractiveEffectType.TOMATO -> "🍅"
                InteractiveEffectType.ZUCCHINI -> "🥒"
                InteractiveEffectType.BANANA -> "🍌"
                else -> "❄️"
            }
            val label = "$icon ${sp.sender}"
            val tw = textPaint.measureText(label)
            val py = sp.y - sp.radius * 0.98f
            paint.color = Color.argb((sp.alpha * 0.65f).toInt(), 10, 26, 48)
            rectF.set(sp.x - tw * 0.5f - 12f * s, py - 20f * s, sp.x + tw * 0.5f + 12f * s, py + 7f * s)
            canvas.drawRoundRect(rectF, 14f * s, 14f * s, paint)
            textPaint.alpha = sp.alpha
            canvas.drawText(label, sp.x, py, textPaint)
        }
    }

    private fun spawnImpactBurst(type: InteractiveEffectType, cx: Float, cy: Float) {
        synchronized(burstParticles) {
            val c = when (type) {
                InteractiveEffectType.TOMATO -> Color.parseColor("#FF5252")
                InteractiveEffectType.ZUCCHINI -> Color.parseColor("#66BB6A")
                InteractiveEffectType.BANANA -> Color.parseColor("#FFD600")
                else -> Color.WHITE
            }
            repeat(16) { idx ->
                if (burstParticles.size < 84) {
                    val angle = rnd.nextFloat() * 6.28f
                    val spd = (4.5f + rnd.nextFloat() * 9.5f) * s
                    burstParticles.add(
                        Particle(
                            x = cx,
                            y = cy,
                            speedY = (sin(angle.toDouble()) * spd - 3.0 * s).toFloat(),
                            speedX = (cos(angle.toDouble()) * spd).toFloat(),
                            size = if (c == Color.WHITE && idx % 2 == 0) (9f + rnd.nextFloat() * 7.5f) * s else (3.5f + rnd.nextFloat() * 5.5f) * s,
                            phase = 0f,
                            rotation = rnd.nextFloat() * 360f,
                            rotSpeed = (rnd.nextFloat() - 0.5f) * 10f,
                            alpha = 248,
                            color = c
                        )
                    )
                }
            }
        }
        if (type == InteractiveEffectType.HEART_SNOWBALL) {
            synchronized(heartParticles) {
                val colors = intArrayOf(
                    Color.parseColor("#FF1744"),
                    Color.parseColor("#FF4081"),
                    Color.parseColor("#FF80AB")
                )
                repeat(10) { idx ->
                    if (heartParticles.size < 48) {
                        val angle = rnd.nextFloat() * 6.28f
                        val spd = (3.5f + rnd.nextFloat() * 7.5f) * s
                        heartParticles.add(
                            HeartParticle(
                                x = cx,
                                y = cy,
                                vx = (cos(angle.toDouble()) * spd).toFloat(),
                                vy = (sin(angle.toDouble()) * spd - 5.0 * s).toFloat(),
                                size = (10f + rnd.nextFloat() * 10f) * s,
                                alpha = 250,
                                color = colors[idx % colors.size]
                            )
                        )
                    }
                }
            }
        }
    }

    private fun drawHeart(cx: Float, cy: Float, size: Float, alpha: Int, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
        tmpPath.reset()
        tmpPath.moveTo(cx, cy + size * 0.45f)
        tmpPath.cubicTo(cx - size, cy - size * 0.1f, cx - size * 0.55f, cy - size * 0.95f, cx, cy - size * 0.35f)
        tmpPath.cubicTo(cx + size * 0.55f, cy - size * 0.95f, cx + size, cy - size * 0.1f, cx, cy + size * 0.45f)
        tmpPath.close()
        canvas.drawPath(tmpPath, paint)
    }

    // 1. 🎄 Lush HD Spruce Branches, 3D Glass Ornaments & Soft Falling Snow
    private fun drawSpruceAndSnow() {
        val w = width.toFloat()
        val h = height.toFloat()

        // Falling 2-depth bokeh snow behind branches
        paint.style = Paint.Style.FILL
        for (index in 0 until snowParticles.size / particleDivisor) {
            val p = snowParticles[index]
            p.y += p.speedY
            p.x += p.speedX + sin(tick * 0.08 + p.phase).toFloat() * 1.1f * s
            if (p.y > h + 10f * s) {
                p.y = -10f * s
                p.x = rnd.nextFloat() * w
            }
            if (p.x < -10f * s) p.x = w + 10f * s
            if (p.x > w + 10f * s) p.x = -10f * s
            // Soft outer halo for larger flakes
            if (p.size > 3.6f * s) {
                paint.color = Color.argb((p.alpha * 0.30f).toInt(), 200, 238, 255)
                canvas.drawCircle(p.x, p.y, p.size * 1.75f, paint)
            }
            paint.color = Color.argb(p.alpha, Color.red(p.color), Color.green(p.color), Color.blue(p.color))
            canvas.drawCircle(p.x, p.y, p.size, paint)
        }

        // Pre-rendered HD spruce boughs + 3D metallic glass baubles + frosty frame
        val staticLayer = getOrBuildStaticLayer(StreamOverlayTheme.NEW_YEAR_SPRUCE_SNOW) { c ->
            buildSpruceStaticLayer(c)
        }
        canvas.drawBitmap(staticLayer, 0f, 0f, bitmapPaint)

        // Animated twinkling warm fairy lights tucked into all 4 corners
        val armLen = minOf(width, height) * 0.34f
        drawCornerLights(0f, 0f, 1f, 1f, armLen, 0)
        drawCornerLights(w, 0f, -1f, 1f, armLen, 1)
        drawCornerLights(0f, h, 1f, -1f, armLen, 2)
        drawCornerLights(w, h, -1f, -1f, armLen, 3)
    }

    private fun buildSpruceStaticLayer(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Soft frosty vignette border
        val border = minOf(w, h) * 0.045f
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, 0f, border, Color.argb(90, 200, 238, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, border, p)
        p.shader = LinearGradient(0f, h, 0f, h - border, Color.argb(90, 200, 238, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(0f, h - border, w, h, p)
        p.shader = null

        drawSpruceCornerStatic(c, p, 0f, 0f, 1f, 1f)
        drawSpruceCornerStatic(c, p, w, 0f, -1f, 1f)
        drawSpruceCornerStatic(c, p, 0f, h, 1f, -1f)
        drawSpruceCornerStatic(c, p, w, h, -1f, -1f)

        // Subtle crystalline frame line
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f * s
        p.color = Color.argb(115, 220, 248, 255)
        c.drawRect(2f * s, 2f * s, w - 2f * s, h - 2f * s, p)
    }

    private fun drawSpruceCornerStatic(c: Canvas, p: Paint, cx: Float, cy: Float, dirX: Float, dirY: Float) {
        val armLen = minOf(width, height) * 0.35f
        val angles = floatArrayOf(8f, 26f, 46f, 68f, 82f)
        val shadowGreen = Color.parseColor("#062A14")
        val darkGreens = intArrayOf(
            Color.parseColor("#0C4621"),
            Color.parseColor("#13612F"),
            Color.parseColor("#1B7D3E"),
            Color.parseColor("#24964B")
        )
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND

        // Pass 1: Soft dark shadow boughs for depth
        for (b in angles.indices) {
            val rad = Math.toRadians(angles[b].toDouble())
            val len = armLen * (if (b % 2 == 0) 1.02f else 0.84f)
            val ex = cx + dirX * (cos(rad) * len).toFloat()
            val ey = cy + dirY * (sin(rad) * len).toFloat()
            p.color = Color.argb(140, 4, 24, 10)
            p.strokeWidth = 10f * s
            c.drawLine(cx, cy, ex, ey, p)
        }

        // Pass 2: Layered crisp pine needles with frosted snow-dusted tips
        for (b in angles.indices) {
            val rad = Math.toRadians(angles[b].toDouble())
            val len = armLen * (if (b % 2 == 0) 1.0f else 0.82f)
            val ex = cx + dirX * (cos(rad) * len).toFloat()
            val ey = cy + dirY * (sin(rad) * len).toFloat()

            // Woody twig core
            p.color = Color.parseColor("#3E2723")
            p.strokeWidth = 4.2f * s
            c.drawLine(cx, cy, ex, ey, p)

            val steps = 22
            for (st in 1..steps) {
                val t = st / steps.toFloat()
                val bx = cx + (ex - cx) * t
                val by = cy + (ey - cy) * t
                val needleLen = (24f + (1f - t) * 20f) * s * (0.85f + (st % 3) * 0.1f)
                val perp1 = rad + 0.78
                val perp2 = rad - 0.78

                // Shadow needle
                p.color = shadowGreen
                p.strokeWidth = 3.2f * s
                c.drawLine(bx, by, bx + dirX * (cos(perp1) * needleLen).toFloat(), by + dirY * (sin(perp1) * needleLen).toFloat(), p)
                c.drawLine(bx, by, bx + dirX * (cos(perp2) * needleLen).toFloat(), by + dirY * (sin(perp2) * needleLen).toFloat(), p)

                // Lush emerald needle
                p.color = darkGreens[(b + st) % darkGreens.size]
                p.strokeWidth = 2.1f * s
                val n1x = bx + dirX * (cos(perp1) * needleLen * 0.95f).toFloat()
                val n1y = by + dirY * (sin(perp1) * needleLen * 0.95f).toFloat()
                val n2x = bx + dirX * (cos(perp2) * needleLen * 0.95f).toFloat()
                val n2y = by + dirY * (sin(perp2) * needleLen * 0.95f).toFloat()
                c.drawLine(bx, by, n1x, n1y, p)
                c.drawLine(bx, by, n2x, n2y, p)

                // Delicate white frost dusting on outer tips
                if (st % 3 == 0 && t > 0.35f) {
                    p.color = Color.argb(170, 232, 248, 255)
                    p.strokeWidth = 1.6f * s
                    c.drawLine(bx + (n1x - bx) * 0.72f, by + (n1y - by) * 0.72f, n1x, n1y, p)
                }
            }
        }

        // Pass 3: Glossy 3D metallic Christmas baubles with RadialGradient lighting & gold caps
        val baublePalettes = arrayOf(
            intArrayOf(Color.parseColor("#FF8A80"), Color.parseColor("#E53935"), Color.parseColor("#7F0000")),
            intArrayOf(Color.parseColor("#FFF59D"), Color.parseColor("#FFB300"), Color.parseColor("#8D5500")),
            intArrayOf(Color.parseColor("#80D8FF"), Color.parseColor("#0288D1"), Color.parseColor("#013A63"))
        )
        val offsets = arrayOf(
            Pair(0.58f, 0.22f),
            Pair(0.24f, 0.56f),
            Pair(0.46f, 0.45f)
        )
        p.style = Paint.Style.FILL
        for (i in offsets.indices) {
            val ox = cx + dirX * armLen * offsets[i].first
            val oy = cy + dirY * armLen * offsets[i].second
            val r = (16.5f - i * 2.0f) * s

            // Soft drop shadow behind ornament
            p.shader = null
            p.color = Color.argb(110, 0, 0, 0)
            c.drawCircle(ox + 2f * s, oy + 3f * s, r * 1.04f, p)

            // Gold ornament cap
            p.color = Color.parseColor("#FFD54F")
            c.drawRect(ox - r * 0.24f, oy - r * 1.15f, ox + r * 0.24f, oy - r * 0.82f, p)

            // 3D sphere shading
            p.shader = RadialGradient(
                ox - r * 0.32f, oy - r * 0.32f, r * 1.35f,
                baublePalettes[i],
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawCircle(ox, oy, r, p)
            p.shader = null

            // Specular glass highlight
            p.color = Color.argb(210, 255, 255, 255)
            c.drawCircle(ox - r * 0.34f, oy - r * 0.34f, r * 0.24f, p)
            p.color = Color.argb(110, 255, 255, 255)
            c.drawCircle(ox - r * 0.14f, oy - r * 0.52f, r * 0.10f, p)
        }
    }

    private fun drawCornerLights(cx: Float, cy: Float, dirX: Float, dirY: Float, armLen: Float, idx: Int) {
        val blink1 = (sin(tick * 0.24 + idx * 1.5) * 0.5 + 0.5).toFloat()
        val blink2 = (sin(tick * 0.24 + idx * 1.5 + 2.2) * 0.5 + 0.5).toFloat()

        val x1 = cx + dirX * armLen * 0.42f
        val y1 = cy + dirY * armLen * 0.24f
        drawWarmGlowDot(x1, y1, 6.5f * s, Color.parseColor("#FFE082"), blink1)

        val x2 = cx + dirX * armLen * 0.20f
        val y2 = cy + dirY * armLen * 0.48f
        drawWarmGlowDot(x2, y2, 6.0f * s, Color.parseColor("#FF8A80"), blink2)
    }

    private fun drawWarmGlowDot(x: Float, y: Float, r: Float, color: Int, pulse: Float) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((65 * pulse).toInt(), Color.red(color), Color.green(color), Color.blue(color))
        canvas.drawCircle(x, y, r * 2.5f, paint)
        paint.color = Color.argb((140 * pulse).toInt(), Color.red(color), Color.green(color), Color.blue(color))
        canvas.drawCircle(x, y, r * 1.4f, paint)
        paint.color = Color.argb((170 + 85 * pulse).toInt(), 255, 255, 245)
        canvas.drawCircle(x, y, r * 0.65f, paint)
    }

    // 2. ❄️ HD Snowflakes Blizzard + Frosted Icicles Border
    private fun drawSnowflakesBlizzard() {
        val w = width.toFloat()
        val h = height.toFloat()

        val staticLayer = getOrBuildStaticLayer(StreamOverlayTheme.NEW_YEAR_SNOWFLAKES) { c ->
            buildBlizzardStaticLayer(c)
        }
        canvas.drawBitmap(staticLayer, 0f, 0f, bitmapPaint)

        // Fine drifting background snow dust
        paint.style = Paint.Style.FILL
        for (i in 0 until snowParticles.size / (2 * particleDivisor)) {
            val p = snowParticles[i]
            p.y += p.speedY * 0.85f
            p.x += p.speedX + sin(tick * 0.06 + p.phase).toFloat() * 1.2f * s
            if (p.y > h + 8f * s) {
                p.y = -8f * s
                p.x = rnd.nextFloat() * w
            }
            if (p.x < -8f * s) p.x = w + 8f * s
            if (p.x > w + 8f * s) p.x = -8f * s
            paint.color = Color.argb((p.alpha * 0.72f).toInt(), 235, 248, 255)
            canvas.drawCircle(p.x, p.y, p.size * 0.85f, paint)
        }

        // Crisp ornate rotating 6-arm crystalline snowflakes
        for (index in 0 until flakeParticles.size / particleDivisor) {
            val p = flakeParticles[index]
            p.y += p.speedY
            p.x += p.speedX + sin(tick * 0.055 + p.phase).toFloat() * 1.8f * s
            p.rotation += p.rotSpeed
            if (p.y > h + p.size) {
                p.y = -p.size
                p.x = rnd.nextFloat() * w
            }
            if (p.x < -p.size) p.x = w + p.size
            if (p.x > w + p.size) p.x = -p.size
            drawDetailedSnowflakeOn(canvas, p.x, p.y, p.size, p.rotation, p.alpha, p.color)
        }
    }

    private fun buildBlizzardStaticLayer(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val borderThick = minOf(w, h) * 0.065f

        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, 0f, borderThick, Color.argb(145, 179, 229, 252), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, borderThick, p)
        p.shader = LinearGradient(0f, h, 0f, h - borderThick, Color.argb(140, 179, 229, 252), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(0f, h - borderThick, w, h, p)
        p.shader = LinearGradient(0f, 0f, borderThick, 0f, Color.argb(115, 179, 229, 252), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, borderThick, h, p)
        p.shader = LinearGradient(w, 0f, w - borderThick, 0f, Color.argb(115, 179, 229, 252), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(w - borderThick, 0f, w, h, p)
        p.shader = null

        // Delicate glossy translucent icicles hanging along top border
        val icicleCount = (w / (24f * s)).toInt().coerceIn(10, 28)
        val step = w / icicleCount
        val path = Path()
        for (i in 0 until icicleCount) {
            val ix = i * step + step * 0.5f
            val iLen = (18f + ((i * 37 + 11) % 28)) * s
            val halfW = (6f + ((i * 19) % 5)) * s
            path.reset()
            path.moveTo(ix - halfW, 0f)
            path.quadTo(ix - halfW * 0.35f, iLen * 0.55f, ix, iLen)
            path.quadTo(ix + halfW * 0.35f, iLen * 0.55f, ix + halfW, 0f)
            path.close()
            p.shader = LinearGradient(
                ix, 0f, ix, iLen,
                Color.argb(185, 240, 250, 255),
                Color.argb(120, 144, 212, 250),
                Shader.TileMode.CLAMP
            )
            c.drawPath(path, p)
            p.shader = null
            // Crisp specular streak on each icicle
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.4f * s
            p.color = Color.argb(190, 255, 255, 255)
            c.drawLine(ix - halfW * 0.2f, 2f * s, ix, iLen * 0.78f, p)
            p.style = Paint.Style.FILL
        }
    }

    // 3. ✨ Lush Draped Festive Garland + Glowing Glass Bulbs + Gold Star Sparkles
    private fun drawGarlandAndGold() {
        val w = width.toFloat()
        val h = height.toFloat()

        // Shimmering 4-point golden star sparkles drifting down
        paint.style = Paint.Style.FILL
        for (index in 0 until sparkParticles.size / particleDivisor) {
            val p = sparkParticles[index]
            p.y += p.speedY * 0.8f
            p.x += sin(tick * 0.08 + p.phase).toFloat() * 1.4f * s
            if (p.y > h + 10f * s) {
                p.y = -10f * s
                p.x = rnd.nextFloat() * w
            }
            val shimmer = (0.50f + 0.50f * sin(tick * 0.30 + p.phase).toFloat())
            val a = (p.alpha * shimmer).toInt().coerceIn(45, 255)
            drawFourPointStar(p.x, p.y, p.size * (0.9f + shimmer * 0.5f), a, p.color)
        }

        // Pre-rendered pine garland & draped wire
        val staticLayer = getOrBuildStaticLayer(StreamOverlayTheme.NEW_YEAR_GARLAND) { c ->
            buildGarlandStaticLayer(c)
        }
        canvas.drawBitmap(staticLayer, 0f, 0f, bitmapPaint)

        // Glowing colorful glass bulbs draped along the garland
        val sag = 34f * s
        val bulbColors = intArrayOf(
            Color.parseColor("#FF1744"),
            Color.parseColor("#FFD600"),
            Color.parseColor("#00E676"),
            Color.parseColor("#29B6F6"),
            Color.parseColor("#FF9100")
        )
        val count = 13
        paint.style = Paint.Style.FILL
        for (i in 0 until count) {
            val t = (i + 0.5f) / count.toFloat()
            val bx = w * t
            val wave = sin(t * PI * 2.0).toFloat()
            val by = 14f * s + kotlin.math.abs(wave) * sag
            val c = bulbColors[i % bulbColors.size]
            val pulse = (0.58f + 0.42f * sin(tick * 0.28 + i * 1.1).toFloat())

            // Smooth multi-ring bloom glow
            paint.color = Color.argb((55 * pulse).toInt(), Color.red(c), Color.green(c), Color.blue(c))
            canvas.drawCircle(bx, by, 24f * s * pulse, paint)
            paint.color = Color.argb((115 * pulse).toInt(), Color.red(c), Color.green(c), Color.blue(c))
            canvas.drawCircle(bx, by, 14f * s * pulse, paint)

            // Glass bulb core + specular dot
            paint.color = c
            canvas.drawCircle(bx, by, 7.2f * s, paint)
            paint.color = Color.argb(225, 255, 255, 255)
            canvas.drawCircle(bx - 2.0f * s, by - 2.0f * s, 2.3f * s, paint)
        }
    }

    private fun buildGarlandStaticLayer(c: Canvas) {
        val w = width.toFloat()
        val sag = 34f * s
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.strokeCap = Paint.Cap.ROUND

        // Lush pine needles along the draped swag
        val steps = 54
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val gx = w * t
            val gy = 10f * s + kotlin.math.abs(sin(t * PI * 2.0).toFloat()) * sag
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2.6f * s
            p.color = if (i % 2 == 0) Color.parseColor("#0D5226") else Color.parseColor("#1B7D3E")
            val nLen = (16f + (i % 4) * 3f) * s
            c.drawLine(gx, gy, gx - nLen * 0.45f, gy + nLen * 0.85f, p)
            c.drawLine(gx, gy, gx + nLen * 0.45f, gy + nLen * 0.78f, p)
        }

        // Draped dark cord
        val wirePath = Path()
        wirePath.moveTo(0f, 10f * s)
        wirePath.quadTo(w * 0.25f, sag + 22f * s, w * 0.5f, 12f * s)
        wirePath.quadTo(w * 0.75f, sag + 22f * s, w, 10f * s)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3.5f * s
        p.color = Color.argb(220, 32, 32, 32)
        c.drawPath(wirePath, p)
    }

    private fun drawFourPointStar(cx: Float, cy: Float, r: Float, alpha: Int, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((alpha * 0.35f).toInt(), Color.red(color), Color.green(color), Color.blue(color))
        canvas.drawCircle(cx, cy, r * 1.4f, paint)
        paint.color = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
        val inner = r * 0.26f
        tmpPath.reset()
        tmpPath.moveTo(cx, cy - r)
        tmpPath.lineTo(cx + inner, cy - inner)
        tmpPath.lineTo(cx + r, cy)
        tmpPath.lineTo(cx + inner, cy + inner)
        tmpPath.lineTo(cx, cy + r)
        tmpPath.lineTo(cx - inner, cy + inner)
        tmpPath.lineTo(cx - r, cy)
        tmpPath.lineTo(cx - inner, cy - inner)
        tmpPath.close()
        canvas.drawPath(tmpPath, paint)
    }

    // 4. ⛄ Interactive HD 3-Layer Snow Drift (wave hand to sweep away gradually, 10s clear cycle)
    private var lastDriftFrame = 0L
    private fun drawInteractiveSnowDrift() {
        val stamp = android.os.SystemClock.elapsedRealtime()
        val steps = if(lastDriftFrame==0L) 1f else (stamp-lastDriftFrame).coerceIn(1L,250L)/90f
        lastDriftFrame=stamp
        val w = width.toFloat()
        val h = height.toFloat()
        val now = android.os.SystemClock.elapsedRealtime()

        if (now >= driftPausedUntilMs && now - lastWaveMs > 900L) {
            targetDriftLevel = (targetDriftLevel + 0.00095f * steps).coerceAtMost(0.50f)
        }
        driftLevel += (targetDriftLevel - driftLevel) * (1f-Math.pow(0.84,steps.toDouble()).toFloat())
        if (driftLevel < 0.002f && targetDriftLevel == 0f) driftLevel = 0f

        val staticLayer = getOrBuildStaticLayer(StreamOverlayTheme.NEW_YEAR_INTERACTIVE_DRIFT) { c ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val topMist = h * 0.06f
            p.shader = LinearGradient(0f, 0f, 0f, topMist, Color.argb(105, 195, 234, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, topMist, p)
        }
        canvas.drawBitmap(staticLayer, 0f, 0f, bitmapPaint)

        val floorY = h * (1f - driftLevel) + 18f * s

        // 1) Fine background snow dust
        paint.style = Paint.Style.FILL
        for (i in 0 until snowParticles.size / (2 * particleDivisor)) {
            val p = snowParticles[i]
            p.y += p.speedY * 0.7f
            p.x += p.speedX * 0.6f + sin(tick * 0.05 + p.phase).toFloat() * 1.0f * s
            if (p.y > floorY) {
                p.y = -8f * s
                p.x = rnd.nextFloat() * w
            }
            if (p.x < -8f * s) p.x = w + 8f * s
            if (p.x > w + 8f * s) p.x = -8f * s
            paint.color = Color.argb((p.alpha * 0.75f).toInt(), 235, 248, 255)
            canvas.drawCircle(p.x, p.y, p.size * 0.85f, paint)
        }

        // 2) Ornate rotating 6-arm snowflakes
        for (index in 0 until flakeParticles.size / particleDivisor) {
            val p = flakeParticles[index]
            p.y += p.speedY * 0.8f
            p.x += p.speedX * 0.7f + sin(tick * 0.055 + p.phase).toFloat() * 1.6f * s
            p.rotation += p.rotSpeed * 0.85f
            if (p.y > floorY) {
                p.y = -p.size
                p.x = rnd.nextFloat() * w
            }
            if (p.x < -p.size) p.x = w + p.size
            if (p.x > w + p.size) p.x = -p.size
            drawDetailedSnowflakeOn(canvas, p.x, p.y, p.size, p.rotation, p.alpha, p.color)
        }

        // 3) Silky 3-layer sculpted snow drift at bottom (up to 50% screen height)
        if (driftLevel > 0.004f) {
            val baseTopY = h * (1f - driftLevel)
            paint.style = Paint.Style.FILL
            val band = (baseTopY / 4f).toInt()
            if (band != lastDriftShaderBand) {
                lastDriftShaderBand = band
                driftShaders[0] = LinearGradient(0f, baseTopY - 30f * s, 0f, h, Color.argb(205, 192, 226, 252), Color.argb(238, 150, 200, 238), Shader.TileMode.CLAMP)
                driftShaders[1] = LinearGradient(0f, baseTopY - 6f * s, 0f, h, Color.argb(238, 232, 246, 255), Color.argb(250, 198, 228, 248), Shader.TileMode.CLAMP)
                driftShaders[2] = LinearGradient(0f, baseTopY + 13f * s, 0f, h, Color.argb(252, 255, 255, 255), Color.argb(255, 232, 245, 255), Shader.TileMode.CLAMP)
            }

            drawSmoothSnowWave(
                baseY = baseTopY - 8f * s,
                amp1 = 22f * s, freq1 = 2.1f, phase1 = 0.4f,
                amp2 = 10f * s, freq2 = 4.3f, phase2 = tick * 0.012f,
                shader = driftShaders[0]!!
            )
            drawSmoothSnowWave(
                baseY = baseTopY + 12f * s,
                amp1 = 18f * s, freq1 = 2.6f, phase1 = 2.1f,
                amp2 = 8f * s, freq2 = 5.1f, phase2 = -tick * 0.015f,
                shader = driftShaders[1]!!
            )
            val frontPath = drawSmoothSnowWave(
                baseY = baseTopY + 28f * s,
                amp1 = 15f * s, freq1 = 1.9f, phase1 = 4.0f,
                amp2 = 7f * s, freq2 = 3.8f, phase2 = tick * 0.01f,
                shader = driftShaders[2]!!
            )

            // Crisp luminous snow crest rim
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.6f * s
            paint.color = Color.argb(240, 255, 255, 255)
            canvas.drawPath(frontPath, paint)

            // Twinkling 4-point ice crystal sparkles on snow bank
            val sparkleCount = (driftLevel * 44).toInt().coerceIn(4, 24)
            for (i in 0 until sparkleCount) {
                val sx = ((i * 97 + 23) % 100) / 100f * w
                val sy = baseTopY + 34f * s + (((i * 53 + 17) % 100) / 100f) * (h - baseTopY - 40f * s).coerceAtLeast(12f * s)
                val twinkle = (sin(tick * 0.28 + i * 1.7) * 0.5 + 0.5).toFloat()
                if (twinkle > 0.52f) {
                    val sa = ((twinkle - 0.52f) / 0.48f * 245f).toInt().coerceIn(0, 245)
                    val sr = (3.0f + twinkle * 4.2f) * s
                    drawFourPointStar(sx, sy, sr, sa, Color.WHITE)
                }
            }
        }
    }

    private fun drawSmoothSnowWave(
        baseY: Float,
        amp1: Float, freq1: Float, phase1: Float,
        amp2: Float, freq2: Float, phase2: Float,
        shader: LinearGradient
    ): Path {
        val w = width.toFloat()
        val h = height.toFloat()
        val path = snowWavePath
        path.reset()
        val segs = 24
        path.moveTo(0f, h)
        var prevX = 0f
        var prevY = baseY + sin(phase1.toDouble()).toFloat() * amp1 + cos(phase2.toDouble()).toFloat() * amp2
        path.lineTo(prevX, prevY)
        for (i in 1..segs) {
            val t = i / segs.toFloat()
            val x = w * t
            val y = baseY +
                sin((t * PI * freq1 + phase1)).toFloat() * amp1 +
                cos((t * PI * freq2 + phase2)).toFloat() * amp2
            val midX = (prevX + x) * 0.5f
            val midY = (prevY + y) * 0.5f
            path.quadTo(prevX, prevY, midX, midY)
            prevX = x
            prevY = y
        }
        path.lineTo(w, prevY)
        path.lineTo(w, h)
        path.close()
        paint.shader = shader
        canvas.drawPath(path, paint)
        paint.shader = null
        return path
    }

    private fun buildSnowflakeSprite(color: Int): Bitmap {
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = size * 0.5f
        val cy = size * 0.5f
        val radius = 24f
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)

        // Soft icy glow halo
        p.style = Paint.Style.FILL
        p.color = Color.argb(46, r, g, b)
        c.drawCircle(cx, cy, radius * 1.2f, p)

        // Ornate 6-arm crystal with dual chevron branches + hexagonal core
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.color = Color.argb(255, r, g, b)
        p.strokeWidth = 3.0f
        c.save()
        c.translate(cx, cy)
        for (i in 0 until 6) {
            val a = i * (PI / 3.0)
            val ex = (cos(a) * radius).toFloat()
            val ey = (sin(a) * radius).toFloat()
            c.drawLine(0f, 0f, ex, ey, p)

            val bx1 = ex * 0.68f
            val by1 = ey * 0.68f
            val len1 = radius * 0.30f
            c.drawLine(bx1, by1, bx1 + (cos(a + 0.72) * len1).toFloat(), by1 + (sin(a + 0.72) * len1).toFloat(), p)
            c.drawLine(bx1, by1, bx1 + (cos(a - 0.72) * len1).toFloat(), by1 + (sin(a - 0.72) * len1).toFloat(), p)

            val bx2 = ex * 0.38f
            val by2 = ey * 0.38f
            val len2 = radius * 0.22f
            c.drawLine(bx2, by2, bx2 + (cos(a + 0.78) * len2).toFloat(), by2 + (sin(a + 0.78) * len2).toFloat(), p)
            c.drawLine(bx2, by2, bx2 + (cos(a - 0.78) * len2).toFloat(), by2 + (sin(a - 0.78) * len2).toFloat(), p)
        }
        p.style = Paint.Style.FILL
        c.drawCircle(0f, 0f, radius * 0.15f, p)
        c.restore()
        return bmp
    }

    private fun drawDetailedSnowflakeOn(
        target: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        angleDeg: Float,
        alpha: Int,
        color: Int
    ) {
        val sprite = when (color) {
            Color.WHITE -> snowflakeWhiteSprite
            0xFF0D47A1.toInt() -> snowflakeBlueSprite
            else -> snowflakeIceSprite
        }
        if (sprite.isRecycled) return
        val scale = radius / 24f
        spriteMatrix.reset()
        spriteMatrix.postTranslate(-32f, -32f)
        spriteMatrix.postRotate(angleDeg)
        spriteMatrix.postScale(scale, scale)
        spriteMatrix.postTranslate(cx, cy)
        spritePaint.alpha = alpha.coerceIn(0, 255)
        target.drawBitmap(sprite, spriteMatrix, spritePaint)
    }

    // 4b. 🐱 Animated Christmas Cat in Santa Hat (30 behaviors + catches viewer projectiles!)
    private fun drawNewYearCatTheme() {
        val w = width.toFloat()
        val h = height.toFloat()
        // Gentle festive falling snow behind the cat
        paint.style = Paint.Style.FILL
        paint.shader = null
        for (i in 0 until snowParticles.size / (2 * particleDivisor)) {
            val p = snowParticles[i]
            p.y += p.speedY * 0.75f
            p.x += p.speedX + sin(tick * 0.06 + p.phase).toFloat() * 0.9f * s
            if (p.y > h + 8f * s) {
                p.y = -8f * s
                p.x = rnd.nextFloat() * w
            }
            if (p.x < -8f * s) p.x = w + 8f * s
            if (p.x > w + 8f * s) p.x = -8f * s
            paint.color = Color.argb((p.alpha * 0.72f).toInt(), 235, 248, 255)
            canvas.drawCircle(p.x, p.y, p.size * 0.85f, paint)
        }
        catOverlay.draw(canvas)
    }

    // 5. 🎮 Crisp Neon / Cyberpunk Pulsing Frame
    private fun drawNeonCyber() {
        val w = width.toFloat()
        val h = height.toFloat()
        val pulse = (0.68f + 0.32f * sin(tick * 0.20).toFloat())
        val pink = Color.argb((235 * pulse).toInt(), 255, 0, 128)
        val cyan = Color.argb((235 * pulse).toInt(), 0, 229, 255)

        val pad = 10f * s
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.shader = neonShader

        // Soft outer neon bloom
        paint.strokeWidth = 14f * s
        paint.alpha = (75 * pulse).toInt().coerceIn(0, 255)
        canvas.drawRect(pad, pad, w - pad, h - pad, paint)

        // Sharp inner neon core
        paint.strokeWidth = 4.2f * s
        paint.alpha = (235 * pulse).toInt().coerceIn(0, 255)
        canvas.drawRect(pad, pad, w - pad, h - pad, paint)
        paint.shader = null
        paint.alpha = 255

        // Glowing tech corners
        val cLen = minOf(w, h) * 0.13f
        val cPad = 14f * s
        paint.strokeWidth = 7.5f * s
        paint.color = cyan
        canvas.drawLine(cPad, cPad, cPad + cLen, cPad, paint)
        canvas.drawLine(cPad, cPad, cPad, cPad + cLen, paint)
        canvas.drawLine(w - cPad, h - cPad, w - cPad - cLen, h - cPad, paint)
        canvas.drawLine(w - cPad, h - cPad, w - cPad, h - cPad - cLen, paint)

        paint.color = pink
        canvas.drawLine(w - cPad, cPad, w - cPad - cLen, cPad, paint)
        canvas.drawLine(w - cPad, cPad, w - cPad, cPad + cLen, paint)
        canvas.drawLine(cPad, h - cPad, cPad + cLen, h - cPad, paint)
        canvas.drawLine(cPad, h - cPad, cPad, h - cPad - cLen, paint)
    }

    // 6. 🔥 Fiery Live Stream (warm ember glow + luminous rising sparks)
    private fun drawFireLive() {
        val w = width.toFloat()
        val h = height.toFloat()
        val pulse = (0.68f + 0.32f * sin(tick * 0.22).toFloat())

        val glowH = h * 0.16f
        paint.style = Paint.Style.FILL
        paint.shader = fireGlowShader
        paint.alpha = (155 * pulse).toInt().coerceIn(0, 255)
        canvas.drawRect(0f, h - glowH, w, h, paint)
        paint.shader = null
        paint.alpha = 255

        for (index in 0 until sparkParticles.size / particleDivisor) {
            val p = sparkParticles[index]
            p.y -= p.speedY * 1.15f
            p.x += sin(tick * 0.1 + p.phase).toFloat() * 1.8f * s
            if (p.y < h * 0.35f) {
                p.y = h + 8f * s
                p.x = rnd.nextFloat() * w
            }
            val fade = ((p.y - h * 0.35f) / (h * 0.65f)).coerceIn(0f, 1f)
            val a = (245 * fade).toInt()
            // Soft ember bloom
            paint.color = Color.argb((a * 0.35f).toInt(), 255, 87, 34)
            canvas.drawCircle(p.x, p.y, p.size * 2.0f, paint)
            paint.color = Color.argb(a, Color.red(p.color), Color.green(p.color), Color.blue(p.color))
            canvas.drawCircle(p.x, p.y, p.size, paint)
        }

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5.5f * s
        paint.color = Color.argb((210 * pulse).toInt(), 255, 23, 68)
        canvas.drawRect(6f * s, 6f * s, w - 6f * s, h - 6f * s, paint)
    }

    // 7. 🎬 Crisp HD Studio Viewfinder Frame
    private fun drawCinemaFrame() {
        val staticLayer = getOrBuildStaticLayer(StreamOverlayTheme.CINEMA_FRAME) { c ->
            val w = width.toFloat()
            val h = height.toFloat()
            val pad = 22f * s
            val cLen = minOf(w, h) * 0.11f
            val p = Paint(Paint.ANTI_ALIAS_FLAG)

            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.SQUARE
            p.strokeWidth = 4.2f * s
            p.color = Color.argb(225, 255, 255, 255)

            c.drawLine(pad, pad, pad + cLen, pad, p)
            c.drawLine(pad, pad, pad, pad + cLen, p)
            c.drawLine(w - pad, pad, w - pad - cLen, pad, p)
            c.drawLine(w - pad, pad, w - pad, pad + cLen, p)
            c.drawLine(pad, h - pad, pad + cLen, h - pad, p)
            c.drawLine(pad, h - pad, pad, h - pad - cLen, p)
            c.drawLine(w - pad, h - pad, w - pad - cLen, h - pad, p)
            c.drawLine(w - pad, h - pad, w - pad, h - pad - cLen, p)

            p.strokeWidth = 1.6f * s
            p.color = Color.argb(95, 255, 255, 255)
            c.drawRect(pad * 0.55f, pad * 0.55f, w - pad * 0.55f, h - pad * 0.55f, p)
        }
        canvas.drawBitmap(staticLayer, 0f, 0f, bitmapPaint)
    }

    @Synchronized
    fun release() {
        if (released) return
        released = true
        canvas.setBitmap(null)
        cachedStaticBitmap?.let { if (!it.isRecycled) it.recycle() }
        cachedStaticBitmap = null
        cachedStaticTheme = null
        cachedBadgeBitmap?.let { if (!it.isRecycled) it.recycle() }
        cachedBadgeBitmap = null
        if (!snowflakeWhiteSprite.isRecycled) snowflakeWhiteSprite.recycle()
        if (!snowflakeIceSprite.isRecycled) snowflakeIceSprite.recycle()
        if (!snowflakeBlueSprite.isRecycled) snowflakeBlueSprite.recycle()
        catOverlay.release()
        if (!workBitmap.isRecycled) workBitmap.recycle()
    }

    companion object {
        private const val SNOWMAN_WALK_IN_MS = 1400L
        private const val SNOWMAN_TWERK_MS = 7000L
        private const val SNOWMAN_SKATE_OUT_MS = 1700L
        private const val SNOWMAN_TOTAL_MS = SNOWMAN_WALK_IN_MS + SNOWMAN_TWERK_MS + SNOWMAN_SKATE_OUT_MS
    }
}
