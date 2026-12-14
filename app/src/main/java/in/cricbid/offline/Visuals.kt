package `in`.cricbid.offline

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

object UiTheme {
    const val BG_DEEP = 0xFF070B14.toInt()
    const val BG_SURFACE = 0xFF0F172A.toInt()
    const val BG_CARD = 0xFF151E32.toInt()
    const val BG_CARD_ALT = 0xFF1D2942.toInt()
    const val BORDER_SUBTLE = 0xFF2A3958.toInt()
    const val GOLD = 0xFFF5B700.toInt()
    const val GOLD_LIGHT = 0xFFFFE07D.toInt()
    const val EMERALD = 0xFF00E676.toInt()
    const val CRIMSON = 0xFFFF3B5C.toInt()
    const val CYAN = 0xFF38BDF8.toInt()
    const val PURPLE = 0xFFA855F7.toInt()
    const val TEXT_PRIMARY = 0xFFF8FAFC.toInt()
    const val TEXT_SECONDARY = 0xFFCBD5E1.toInt()
    const val TEXT_MUTED = 0xFF94A3B8.toInt()

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun roundedCard(
        fillColor: Int = BG_CARD,
        strokeColor: Int = BORDER_SUBTLE,
        strokeDp: Int = 1,
        radiusDp: Int = 16,
        ctx: Context
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(ctx, radiusDp).toFloat()
        setColor(fillColor)
        if (strokeDp > 0) setStroke(dp(ctx, strokeDp), strokeColor)
    }

    fun gradientCard(
        colors: IntArray,
        strokeColor: Int = BORDER_SUBTLE,
        strokeDp: Int = 1,
        radiusDp: Int = 18,
        ctx: Context
    ): GradientDrawable = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
        cornerRadius = dp(ctx, radiusDp).toFloat()
        if (strokeDp > 0) setStroke(dp(ctx, strokeDp), strokeColor)
    }

    fun attachHoverAndPress(view: View, normalScale: Float = 1f) {
        view.setOnHoverListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_HOVER_ENTER -> {
                    v.animate().scaleX(1.025f).scaleY(1.025f).translationZ(10f)
                        .setDuration(140).setInterpolator(DecelerateInterpolator()).start()
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    v.animate().scaleX(normalScale).scaleY(normalScale).translationZ(0f)
                        .setDuration(160).setInterpolator(DecelerateInterpolator()).start()
                }
            }
            false
        }
        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(normalScale).scaleY(normalScale)
                        .setDuration(180).setInterpolator(OvershootInterpolator(1.6f)).start()
                }
            }
            false
        }
    }

    fun animateEnter(view: View, delayMs: Long = 0L, slideDp: Int = 18) {
        val offset = dp(view.context, slideDp).toFloat()
        view.alpha = 0f
        view.translationY = offset
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(delayMs)
            .setDuration(320)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .start()
    }

    fun pulsePop(view: View) {
        val sx = ObjectAnimator.ofFloat(view, View.SCALE_X, 0.92f, 1.06f, 1f)
        val sy = ObjectAnimator.ofFloat(view, View.SCALE_Y, 0.92f, 1.06f, 1f)
        AnimatorSet().apply {
            playTogether(sx, sy)
            duration = 320
            interpolator = OvershootInterpolator(1.5f)
            start()
        }
    }

    fun countryBadge(country: String): Pair<String, IntArray> = when (country) {
        "India" -> "IND" to intArrayOf(0xFFFF9933.toInt(), 0xFFFFFFFF.toInt(), 0xFF138808.toInt())
        "Australia" -> "AUS" to intArrayOf(0xFF002B7F.toInt(), 0xFFFFCD00.toInt(), 0xFF002B7F.toInt())
        "England" -> "ENG" to intArrayOf(0xFFFFFFFF.toInt(), 0xFFCF142B.toInt(), 0xFFFFFFFF.toInt())
        "South Africa" -> "SA" to intArrayOf(0xFF007A4D.toInt(), 0xFFFFB612.toInt(), 0xFFDE3831.toInt())
        "New Zealand" -> "NZ" to intArrayOf(0xFF00247D.toInt(), 0xFF111111.toInt(), 0xFFCC142B.toInt())
        "West Indies" -> "WI" to intArrayOf(0xFF7B002C.toInt(), 0xFFFFD100.toInt(), 0xFF7B002C.toInt())
        "Afghanistan" -> "AFG" to intArrayOf(0xFF111111.toInt(), 0xFFBF0000.toInt(), 0xFF009900.toInt())
        "Sri Lanka" -> "SL" to intArrayOf(0xFF8D153A.toInt(), 0xFFFFBE29.toInt(), 0xFF00534E.toInt())
        "Bangladesh" -> "BAN" to intArrayOf(0xFF006A4E.toInt(), 0xFFF42A41.toInt(), 0xFF006A4E.toInt())
        else -> country.take(3).uppercase() to intArrayOf(0xFF38BDF8.toInt(), 0xFF1E293B.toInt(), 0xFF38BDF8.toInt())
    }

    fun tierColors(rating: Int): Pair<Int, Int> = when {
        rating >= 92 -> GOLD to 0xFFFFF1A8.toInt()
        rating >= 85 -> CYAN to 0xFFBAE6FD.toInt()
        rating >= 78 -> EMERALD to 0xFFA7F3D0.toInt()
        else -> 0xFF64748B.toInt() to 0xFFCBD5E1.toInt()
    }
}

class PlayerAvatarView(
    context: Context,
    private val playerName: String,
    private val role: String,
    private val country: String,
    private val rating: Int,
    private val teamPrimary: Int,
    private val teamAccent: Int,
    private val animateShimmer: Boolean = false
) : View(context) {

    private var shimmerPhase = 0f
    private var shimmerAnimator: ValueAnimator? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val silhouettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val collarPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE2E8F0.toInt()
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val clipPath = Path()
    private val cardRect = RectF()
    private val headRect = RectF()
    private val torsoPath = Path()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animateShimmer && rating >= 86) {
            shimmerAnimator = ValueAnimator.ofFloat(-0.4f, 1.4f).apply {
                duration = 2400L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    shimmerPhase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        shimmerAnimator?.cancel()
        shimmerAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val radius = min(w, h) * 0.14f
        val (tierColor, tierLight) = UiTheme.tierColors(rating)
        val strokeW = min(w, h) * 0.035f
        cardRect.set(strokeW, strokeW, w - strokeW, h - strokeW)

        clipPath.reset()
        clipPath.addRoundRect(cardRect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)

        // Deep stadium backdrop gradient tinted by player's IPL team color
        val darkTeam = Color.rgb(
            (Color.red(teamPrimary) * 0.42f).toInt(),
            (Color.green(teamPrimary) * 0.42f).toInt(),
            (Color.blue(teamPrimary) * 0.42f).toInt()
        )
        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(darkTeam, 0xFF0A1020.toInt(), 0xFF070B14.toInt()),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(cardRect, bgPaint)

        // Spotlight radial glow behind cricketer silhouette
        glowPaint.shader = RadialGradient(
            w * 0.5f, h * 0.48f, min(w, h) * 0.65f,
            intArrayOf(
                Color.argb(115, Color.red(teamPrimary), Color.green(teamPrimary), Color.blue(teamPrimary)),
                Color.TRANSPARENT
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * 0.5f, h * 0.48f, min(w, h) * 0.65f, glowPaint)

        // Subtle diagonal stadium light rays
        glowPaint.shader = null
        glowPaint.color = Color.argb(26, Color.red(tierLight), Color.green(tierLight), Color.blue(tierLight))
        canvas.drawCircle(w * 0.85f, h * 0.16f, min(w, h) * 0.25f, glowPaint)

        // Stylized Jersey & Player Silhouette
        val cx = w * 0.5f
        val headR = min(w, h) * 0.16f
        val headCy = h * 0.41f

        // Jersey torso
        torsoPath.reset()
        torsoPath.moveTo(cx - w * 0.38f, h * 1.02f)
        torsoPath.lineTo(cx - w * 0.30f, h * 0.67f)
        torsoPath.quadTo(cx - w * 0.15f, h * 0.58f, cx, h * 0.60f)
        torsoPath.quadTo(cx + w * 0.15f, h * 0.58f, cx + w * 0.30f, h * 0.67f)
        torsoPath.lineTo(cx + w * 0.38f, h * 1.02f)
        torsoPath.close()

        silhouettePaint.shader = LinearGradient(
            cx, h * 0.58f, cx, h,
            teamPrimary,
            Color.rgb(
                (Color.red(teamPrimary) * 0.45f).toInt(),
                (Color.green(teamPrimary) * 0.45f).toInt(),
                (Color.blue(teamPrimary) * 0.45f).toInt()
            ),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(torsoPath, silhouettePaint)
        silhouettePaint.shader = null

        // Jersey accent V-collar & shoulder stripe
        collarPaint.color = teamAccent
        collarPaint.style = Paint.Style.STROKE
        collarPaint.strokeWidth = min(w, h) * 0.032f
        val collar = Path().apply {
            moveTo(cx - w * 0.12f, h * 0.61f)
            lineTo(cx, h * 0.72f)
            lineTo(cx + w * 0.12f, h * 0.61f)
        }
        canvas.drawPath(collar, collarPaint)

        // Head / Helmet silhouette
        val skinTone = 0xFFE2B18D.toInt()
        silhouettePaint.color = skinTone
        headRect.set(cx - headR, headCy - headR, cx + headR, headCy + headR)
        canvas.drawOval(headRect, silhouettePaint)

        // Cricket Cap / Helmet visor in team color
        silhouettePaint.color = teamPrimary
        val capRect = RectF(cx - headR * 1.06f, headCy - headR * 1.12f, cx + headR * 1.06f, headCy + headR * 0.35f)
        canvas.drawArc(capRect, 185f, 170f, true, silhouettePaint)
        silhouettePaint.color = teamAccent
        canvas.drawRoundRect(
            RectF(cx - headR * 0.95f, headCy - headR * 0.34f, cx + headR * 1.15f, headCy - headR * 0.14f),
            headR * 0.2f, headR * 0.2f, silhouettePaint
        )

        // Player Initials on Jersey Chest
        val initials = playerName.split(" ").filter { it.isNotBlank() }.take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = min(w, h) * 0.16f
        textPaint.color = Color.argb(235, 255, 255, 255)
        canvas.drawText(initials, cx, h * 0.87f, textPaint)

        // Top-left Rating Shield Pill
        val pillW = w * 0.31f
        val pillH = h * 0.23f
        val pad = min(w, h) * 0.06f
        silhouettePaint.color = 0xCC090E1A.toInt()
        canvas.drawRoundRect(RectF(pad, pad, pad + pillW, pad + pillH), pad * 0.8f, pad * 0.8f, silhouettePaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = pillH * 0.56f
        textPaint.color = tierColor
        canvas.drawText(rating.toString(), pad + pillW * 0.5f, pad + pillH * 0.55f, textPaint)

        subPaint.textAlign = Paint.Align.CENTER
        subPaint.textSize = pillH * 0.30f
        subPaint.color = 0xFFE2E8F0.toInt()
        canvas.drawText(role, pad + pillW * 0.5f, pad + pillH * 0.88f, subPaint)

        // Bottom-right Country Flag Pill
        val (flagCode, flagCols) = UiTheme.countryBadge(country)
        val fW = w * 0.30f
        val fH = h * 0.14f
        val fLeft = w - pad - fW
        val fTop = h - pad - fH
        silhouettePaint.color = 0xCC090E1A.toInt()
        canvas.drawRoundRect(RectF(fLeft, fTop, fLeft + fW, fTop + fH), fH * 0.35f, fH * 0.35f, silhouettePaint)
        // Mini 3-stripe flag dot
        val dotW = fH * 0.6f
        val stripeH = dotW / 3f
        val dotLeft = fLeft + fH * 0.22f
        val dotTop = fTop + (fH - dotW) / 2f
        for (i in 0..2) {
            silhouettePaint.color = flagCols[i]
            canvas.drawRect(dotLeft, dotTop + i * stripeH, dotLeft + dotW, dotTop + (i + 1) * stripeH, silhouettePaint)
        }
        subPaint.textAlign = Paint.Align.LEFT
        subPaint.textSize = fH * 0.58f
        subPaint.color = Color.WHITE
        canvas.drawText(flagCode, dotLeft + dotW + fH * 0.18f, fTop + fH * 0.72f, subPaint)

        // Animated Shimmer Sweep for marquee stars
        if (animateShimmer && rating >= 86) {
            val sx = w * shimmerPhase
            glowPaint.shader = LinearGradient(
                sx - w * 0.22f, 0f, sx + w * 0.22f, h,
                intArrayOf(Color.TRANSPARENT, Color.argb(58, 255, 255, 255), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(cardRect, glowPaint)
            glowPaint.shader = null
        }

        canvas.restore()

        // Outer tier border
        borderPaint.strokeWidth = strokeW
        borderPaint.shader = LinearGradient(0f, 0f, w, h, tierColor, tierLight, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(cardRect, radius, radius, borderPaint)
        borderPaint.shader = null
    }
}

class CountdownRingView(context: Context) : View(context) {
    private var maxSeconds = 15
    private var currentSeconds = 15
    private var paused = false

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF1E293B.toInt()
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = UiTheme.TEXT_MUTED
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val arcRect = RectF()

    fun update(left: Int, maxSec: Int, isPaused: Boolean) {
        maxSeconds = maxOf(1, maxSec)
        currentSeconds = left.coerceIn(0, maxSeconds)
        paused = isPaused
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val stroke = size * 0.11f
        val pad = stroke * 0.7f
        arcRect.set(pad, pad, size - pad, size - pad)

        trackPaint.strokeWidth = stroke
        canvas.drawOval(arcRect, trackPaint)

        val frac = currentSeconds.toFloat() / maxSeconds.toFloat()
        val ringColor = when {
            paused -> UiTheme.GOLD
            currentSeconds <= 3 -> UiTheme.CRIMSON
            currentSeconds <= 6 -> UiTheme.GOLD
            else -> UiTheme.EMERALD
        }
        arcPaint.strokeWidth = stroke
        arcPaint.color = ringColor
        canvas.drawArc(arcRect, -90f, 360f * frac, false, arcPaint)

        numPaint.color = if (paused) UiTheme.GOLD else Color.WHITE
        numPaint.textSize = size * 0.34f
        canvas.drawText(if (paused) "II" else currentSeconds.toString(), size * 0.5f, size * 0.56f, numPaint)

        labelPaint.textSize = size * 0.13f
        canvas.drawText(if (paused) "PAUSED" else "SEC", size * 0.5f, size * 0.74f, labelPaint)
    }
}

class CelebrationView(context: Context) : View(context) {
    private data class Particle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var size: Float,
        var color: Int,
        var angle: Float,
        var spin: Float
    )

    private val particles = mutableListOf<Particle>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var animator: ValueAnimator? = null
    private var running = false

    fun burst(colors: IntArray = intArrayOf(UiTheme.GOLD, UiTheme.EMERALD, UiTheme.CYAN, UiTheme.CRIMSON, Color.WHITE)) {
        post {
            val w = width.toFloat().coerceAtLeast(600f)
            val h = height.toFloat().coerceAtLeast(400f)
            particles.clear()
            repeat(55) {
                val angle = Random.nextFloat() * Math.PI.toFloat() * 2f
                val speed = 3f + Random.nextFloat() * 9f
                particles.add(
                    Particle(
                        x = w * (0.2f + Random.nextFloat() * 0.6f),
                        y = h * 0.25f,
                        vx = cos(angle) * speed,
                        vy = sin(angle) * speed - 5f,
                        size = 8f + Random.nextFloat() * 10f,
                        color = colors[it % colors.size],
                        angle = Random.nextFloat() * 360f,
                        spin = -8f + Random.nextFloat() * 16f
                    )
                )
            }
            running = true
            animator?.cancel()
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2200L
                addUpdateListener {
                    for (p in particles) {
                        p.x += p.vx
                        p.y += p.vy
                        p.vy += 0.28f
                        p.angle += p.spin
                    }
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!running) return
        for (p in particles) {
            if (p.y > height + 40f) continue
            paint.color = p.color
            canvas.save()
            canvas.translate(p.x, p.y)
            canvas.rotate(p.angle)
            canvas.drawRect(-p.size / 2f, -p.size / 3f, p.size / 2f, p.size / 3f, paint)
            canvas.restore()
        }
    }
}
