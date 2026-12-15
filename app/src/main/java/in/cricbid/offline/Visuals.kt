package `in`.cricbid.offline

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.HapticFeedbackConstants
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
    const val BG_DEEP = 0xFF05070E.toInt()
    const val BG_SURFACE = 0xFF0B101E.toInt()
    const val BG_CARD = 0xFF10182C.toInt()
    const val BG_CARD_ALT = 0xFF18243E.toInt()
    const val BORDER_SUBTLE = 0xFF263656.toInt()
    const val GOLD = 0xFFFFB800.toInt()
    const val GOLD_LIGHT = 0xFFFFE57F.toInt()
    const val EMERALD = 0xFF10E88A.toInt()
    const val CRIMSON = 0xFFFF4060.toInt()
    const val CYAN = 0xFF29B6F6.toInt()
    const val PURPLE = 0xFFB366FF.toInt()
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

    fun glassCard(
        fillColor: Int = 0xE6131C31.toInt(),
        strokeColor: Int = BORDER_SUBTLE,
        strokeDp: Int = 1,
        radiusDp: Int = 18,
        ctx: Context
    ): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(fillColor, 0xEC0C1222.toInt())
    ).apply {
        cornerRadius = dp(ctx, radiusDp).toFloat()
        if (strokeDp > 0) setStroke(dp(ctx, strokeDp), strokeColor)
    }

    fun gradientButton(
        c1: Int,
        c2: Int,
        strokeColor: Int = Color.TRANSPARENT,
        radiusDp: Int = 14,
        ctx: Context
    ): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.LEFT_RIGHT,
        intArrayOf(c1, c2)
    ).apply {
        cornerRadius = dp(ctx, radiusDp).toFloat()
        if (strokeColor != Color.TRANSPARENT) setStroke(dp(ctx, 1), strokeColor)
    }

    fun attachHoverAndPress(view: View, normalScale: Float = 1f, hoverGlowColor: Int = GOLD, normalStrokeColor: Int = BORDER_SUBTLE) {
        view.setOnHoverListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_HOVER_ENTER -> {
                    v.animate().scaleX(1.03f).scaleY(1.03f).translationZ(14f)
                        .setDuration(140).setInterpolator(DecelerateInterpolator()).start()
                    (v.background as? GradientDrawable)?.setStroke(dp(v.context, 2), hoverGlowColor)
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    v.animate().scaleX(normalScale).scaleY(normalScale).translationZ(0f)
                        .setDuration(160).setInterpolator(DecelerateInterpolator()).start()
                    (v.background as? GradientDrawable)?.setStroke(dp(v.context, 1), normalStrokeColor)
                }
            }
            false
        }
        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    v.animate().scaleX(0.955f).scaleY(0.955f).setDuration(75).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(normalScale).scaleY(normalScale)
                        .setDuration(200).setInterpolator(OvershootInterpolator(1.8f)).start()
                }
            }
            false
        }
    }

    fun slideInLeft(view: View, delayMs: Long = 0L) {
        val off = dp(view.context, 22).toFloat()
        view.alpha = 0f
        view.translationX = -off
        view.animate()
            .alpha(1f)
            .translationX(0f)
            .setStartDelay(delayMs)
            .setDuration(260)
            .setInterpolator(DecelerateInterpolator(1.4f))
            .start()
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
        "Ireland" -> "IRE" to intArrayOf(0xFF169B62.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF883E.toInt())
        "Nepal" -> "NEP" to intArrayOf(0xFFDC143C.toInt(), 0xFF003893.toInt(), 0xFFFFFFFF.toInt())
        "Zimbabwe" -> "ZIM" to intArrayOf(0xFF006400.toInt(), 0xFFFFD200.toInt(), 0xFFD40000.toInt())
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
    private val animateShimmer: Boolean = false,
    private val jerseyNum: Int = 7,
    private val look: String = "CLASSIC_CAP",
    private val isLegend: Boolean = false,
    private val showRating: Boolean = true
) : View(context) {

    private var shimmerPhase = 0f
    private var shimmerAnimator: ValueAnimator? = null
    private var photoBitmap: Bitmap? = PhotoCache.getCachedBitmap(context, playerName)
    private val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val srcRect = Rect()
    private val dstRect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val silhouettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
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
        if (photoBitmap == null) {
            PhotoCache.loadAsync(context, playerName) { bmp ->
                photoBitmap = bmp
                invalidate()
            }
        }
        if (animateShimmer && (!showRating || rating >= 85 || isLegend)) {
            shimmerAnimator = ValueAnimator.ofFloat(-0.4f, 1.4f).apply {
                duration = 2300L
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

    private fun skinToneForCountry(): Int = when (country) {
        "Australia", "England", "New Zealand" -> 0xFFF2C8A8.toInt()
        "West Indies" -> 0xFF8D5524.toInt()
        "South Africa" -> if (playerName.contains("Rabada") || playerName.contains("Ngidi") || playerName.contains("Maphaka") || playerName.contains("Hope")) 0xFF8D5524.toInt() else 0xFFF0C4A0.toInt()
        "Sri Lanka", "Bangladesh" -> 0xFFC68B59.toInt()
        else -> 0xFFD99E73.toInt()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val radius = min(w, h) * 0.14f
        val (tierColor, tierLight) = UiTheme.tierColors(rating)
        val strokeW = min(w, h) * 0.036f
        cardRect.set(strokeW, strokeW, w - strokeW, h - strokeW)

        clipPath.reset()
        clipPath.addRoundRect(cardRect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)

        // Backdrop gradient tinted by team + legend gold hue
        val darkTeam = Color.rgb(
            (Color.red(teamPrimary) * 0.45f).toInt(),
            (Color.green(teamPrimary) * 0.45f).toInt(),
            (Color.blue(teamPrimary) * 0.45f).toInt()
        )
        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(darkTeam, if (isLegend) 0xFF1D1708.toInt() else 0xFF0A1020.toInt(), 0xFF070B14.toInt()),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(cardRect, bgPaint)

        // Stadium spotlight halo behind player
        glowPaint.shader = RadialGradient(
            w * 0.5f, h * 0.46f, min(w, h) * 0.68f,
            intArrayOf(
                Color.argb(130, Color.red(teamPrimary), Color.green(teamPrimary), Color.blue(teamPrimary)),
                Color.TRANSPARENT
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * 0.5f, h * 0.46f, min(w, h) * 0.68f, glowPaint)
        glowPaint.shader = null

        // Subtle role watermark in top-right (Bat / Ball / Stumps)
        strokePaint.color = Color.argb(42, 255, 255, 255)
        strokePaint.strokeWidth = min(w, h) * 0.025f
        when (role) {
            "BOWL" -> {
                canvas.drawCircle(w * 0.80f, h * 0.22f, min(w, h) * 0.09f, strokePaint)
                canvas.drawLine(w * 0.74f, h * 0.16f, w * 0.86f, h * 0.28f, strokePaint)
            }
            "WK" -> {
                for (s in -1..1) {
                    val sx = w * 0.80f + s * min(w, h) * 0.035f
                    canvas.drawLine(sx, h * 0.13f, sx, h * 0.30f, strokePaint)
                }
                canvas.drawLine(w * 0.75f, h * 0.13f, w * 0.85f, h * 0.13f, strokePaint)
            }
            else -> {
                canvas.drawLine(w * 0.74f, h * 0.30f, w * 0.85f, h * 0.14f, strokePaint)
                if (role == "AR") {
                    canvas.drawCircle(w * 0.84f, h * 0.27f, min(w, h) * 0.055f, strokePaint)
                }
            }
        }

        val cx = w * 0.5f
        val headR = min(w, h) * 0.165f
        val headCy = h * 0.42f

        val realPhoto = photoBitmap
        if (realPhoto != null && !realPhoto.isRecycled) {
            // Draw real cricketer portrait center-cropped (bias slightly toward top for faces)
            val bw = realPhoto.width.toFloat()
            val bh = realPhoto.height.toFloat()
            val scale = maxOf(w / bw, h / bh)
            val cropW = w / scale
            val cropH = h / scale
            val left = ((bw - cropW) / 2f).toInt().coerceAtLeast(0)
            val top = ((bh - cropH) * 0.18f).toInt().coerceAtLeast(0)
            srcRect.set(left, top, (left + cropW).toInt().coerceAtMost(realPhoto.width), (top + cropH).toInt().coerceAtMost(realPhoto.height))
            dstRect.set(cardRect)
            canvas.drawBitmap(realPhoto, srcRect, dstRect, photoPaint)

            // Bottom/top broadcast vignette so badges & jersey # stay sharp over any photo
            bgPaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(0x66070B14.toInt(), Color.TRANSPARENT, 0xCC070B14.toInt()),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(cardRect, bgPaint)
            bgPaint.shader = null
        } else {
            // Jersey Torso
            torsoPath.reset()
        torsoPath.moveTo(cx - w * 0.39f, h * 1.02f)
        torsoPath.lineTo(cx - w * 0.31f, h * 0.67f)
        torsoPath.quadTo(cx - w * 0.15f, h * 0.57f, cx, h * 0.59f)
        torsoPath.quadTo(cx + w * 0.15f, h * 0.57f, cx + w * 0.31f, h * 0.67f)
        torsoPath.lineTo(cx + w * 0.39f, h * 1.02f)
        torsoPath.close()

        silhouettePaint.shader = LinearGradient(
            cx, h * 0.58f, cx, h,
            teamPrimary,
            Color.rgb(
                (Color.red(teamPrimary) * 0.42f).toInt(),
                (Color.green(teamPrimary) * 0.42f).toInt(),
                (Color.blue(teamPrimary) * 0.42f).toInt()
            ),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(torsoPath, silhouettePaint)
        silhouettePaint.shader = null

        // Shoulder diagonal stripes in team accent
        strokePaint.color = teamAccent
        strokePaint.strokeWidth = min(w, h) * 0.03f
        val collar = Path().apply {
            moveTo(cx - w * 0.13f, h * 0.60f)
            lineTo(cx, h * 0.72f)
            lineTo(cx + w * 0.13f, h * 0.60f)
        }
        canvas.drawPath(collar, strokePaint)
        canvas.drawLine(cx - w * 0.29f, h * 0.68f, cx - w * 0.19f, h * 0.82f, strokePaint)
            canvas.drawLine(cx + w * 0.29f, h * 0.68f, cx + w * 0.19f, h * 0.82f, strokePaint)

            // Neck + Face
            val skin = skinToneForCountry()
            silhouettePaint.color = Color.rgb(
                (Color.red(skin) * 0.88f).toInt(),
                (Color.green(skin) * 0.88f).toInt(),
                (Color.blue(skin) * 0.88f).toInt()
            )
            canvas.drawRect(cx - headR * 0.32f, headCy + headR * 0.7f, cx + headR * 0.32f, headCy + headR * 1.28f, silhouettePaint)

            silhouettePaint.color = skin
            headRect.set(cx - headR * 0.92f, headCy - headR, cx + headR * 0.92f, headCy + headR)
            canvas.drawOval(headRect, silhouettePaint)

            val hairColor = 0xFF1A1A22.toInt()

            if (look.startsWith("BEARD")) {
                silhouettePaint.color = hairColor
                val beardRect = RectF(cx - headR * 0.88f, headCy - headR * 0.10f, cx + headR * 0.88f, headCy + headR * 1.03f)
                canvas.drawArc(beardRect, 15f, 150f, false, silhouettePaint)
                canvas.drawRoundRect(
                    RectF(cx - headR * 0.36f, headCy + headR * 0.24f, cx + headR * 0.36f, headCy + headR * 0.38f),
                    headR * 0.1f, headR * 0.1f, silhouettePaint
                )
            }

            if (look.startsWith("SHADES")) {
                silhouettePaint.color = 0xFF0B0F1A.toInt()
                canvas.drawRoundRect(
                    RectF(cx - headR * 0.72f, headCy - headR * 0.22f, cx - headR * 0.08f, headCy + headR * 0.10f),
                    headR * 0.12f, headR * 0.12f, silhouettePaint
                )
                canvas.drawRoundRect(
                    RectF(cx + headR * 0.08f, headCy - headR * 0.22f, cx + headR * 0.72f, headCy + headR * 0.10f),
                    headR * 0.12f, headR * 0.12f, silhouettePaint
                )
                strokePaint.color = teamAccent
                strokePaint.strokeWidth = min(w, h) * 0.015f
                canvas.drawLine(cx - headR * 0.08f, headCy - headR * 0.08f, cx + headR * 0.08f, headCy - headR * 0.08f, strokePaint)
            } else {
                silhouettePaint.color = 0xFF1E293B.toInt()
                canvas.drawCircle(cx - headR * 0.34f, headCy - headR * 0.08f, headR * 0.09f, silhouettePaint)
                canvas.drawCircle(cx + headR * 0.34f, headCy - headR * 0.08f, headR * 0.09f, silhouettePaint)
            }

            when {
                look == "TURBAN" -> {
                    silhouettePaint.color = teamPrimary
                    canvas.drawOval(RectF(cx - headR * 1.08f, headCy - headR * 1.24f, cx + headR * 1.08f, headCy - headR * 0.16f), silhouettePaint)
                    strokePaint.color = teamAccent
                    strokePaint.strokeWidth = min(w, h) * 0.022f
                    canvas.drawLine(cx - headR * 0.9f, headCy - headR * 0.55f, cx + headR * 0.9f, headCy - headR * 0.75f, strokePaint)
                }
                look == "CURLY_PACE" -> {
                    silhouettePaint.color = hairColor
                    for (dx in listOf(-0.85f, -0.55f, -0.2f, 0.2f, 0.55f, 0.85f)) {
                        canvas.drawCircle(cx + headR * dx, headCy - headR * 0.78f, headR * 0.34f, silhouettePaint)
                    }
                    silhouettePaint.color = 0xFFD4AF37.toInt()
                    canvas.drawCircle(cx - headR * 0.65f, headCy - headR * 0.88f, headR * 0.16f, silhouettePaint)
                    canvas.drawCircle(cx + headR * 0.65f, headCy - headR * 0.88f, headR * 0.16f, silhouettePaint)
                }
                look.startsWith("HELMET") -> {
                    silhouettePaint.color = teamPrimary
                    val hRect = RectF(cx - headR * 1.08f, headCy - headR * 1.15f, cx + headR * 1.08f, headCy + headR * 0.42f)
                    canvas.drawArc(hRect, 180f, 180f, true, silhouettePaint)
                    silhouettePaint.color = teamAccent
                    canvas.drawRoundRect(
                        RectF(cx - headR * 1.05f, headCy - headR * 0.32f, cx + headR * 1.12f, headCy - headR * 0.14f),
                        headR * 0.18f, headR * 0.18f, silhouettePaint
                    )
                    strokePaint.color = 0xFFCBD5E1.toInt()
                    strokePaint.strokeWidth = min(w, h) * 0.015f
                    canvas.drawArc(
                        RectF(cx - headR * 0.88f, headCy - headR * 0.05f, cx + headR * 0.88f, headCy + headR * 0.98f),
                        20f, 140f, false, strokePaint
                    )
                    canvas.drawLine(cx - headR * 0.65f, headCy + headR * 0.52f, cx + headR * 0.65f, headCy + headR * 0.52f, strokePaint)
                }
                look.endsWith("BAND") -> {
                    silhouettePaint.color = hairColor
                    canvas.drawArc(
                        RectF(cx - headR * 0.98f, headCy - headR * 1.15f, cx + headR * 0.98f, headCy + headR * 0.25f),
                        180f, 180f, true, silhouettePaint
                    )
                    silhouettePaint.color = teamAccent
                    canvas.drawRoundRect(
                        RectF(cx - headR * 0.98f, headCy - headR * 0.52f, cx + headR * 0.98f, headCy - headR * 0.28f),
                        headR * 0.1f, headR * 0.1f, silhouettePaint
                    )
                }
                else -> {
                    silhouettePaint.color = teamPrimary
                    val capRect = RectF(cx - headR * 1.04f, headCy - headR * 1.14f, cx + headR * 1.04f, headCy + headR * 0.34f)
                    canvas.drawArc(capRect, 185f, 170f, true, silhouettePaint)
                    silhouettePaint.color = teamAccent
                    canvas.drawRoundRect(
                        RectF(cx - headR * 0.95f, headCy - headR * 0.34f, cx + headR * 1.18f, headCy - headR * 0.14f),
                        headR * 0.2f, headR * 0.2f, silhouettePaint
                    )
                }
            }
        }

        // Jersey Number + Initials on Chest (or bottom-left badge over photo)
        val initials = playerName.split(" ").filter { it.isNotBlank() }.take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
        if (realPhoto == null || realPhoto.isRecycled) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = min(w, h) * 0.15f
            textPaint.color = Color.argb(245, 255, 255, 255)
            canvas.drawText("#$jerseyNum", cx, h * 0.85f, textPaint)

            subPaint.textAlign = Paint.Align.CENTER
            subPaint.textSize = min(w, h) * 0.085f
            subPaint.color = teamAccent
            canvas.drawText(initials, cx, h * 0.95f, subPaint)
        } else {
            val padJ = min(w, h) * 0.06f
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.textSize = min(w, h) * 0.12f
            textPaint.color = teamAccent
            canvas.drawText("#$jerseyNum", padJ, h - padJ * 1.15f, textPaint)
        }

        // Top-left Rating Shield Pill (hidden during live bidding/sets)
        val pillW = w * 0.31f
        val pillH = h * 0.23f
        val pad = min(w, h) * 0.06f
        silhouettePaint.color = 0xCC090E1A.toInt()
        canvas.drawRoundRect(RectF(pad, pad, pad + pillW, pad + pillH), pad * 0.8f, pad * 0.8f, silhouettePaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = pillH * 0.56f
        textPaint.color = if (showRating) tierColor else UiTheme.TEXT_SECONDARY
        canvas.drawText(if (showRating) rating.toString() else "?", pad + pillW * 0.5f, pad + pillH * 0.55f, textPaint)

        subPaint.textAlign = Paint.Align.CENTER
        subPaint.textSize = pillH * 0.30f
        subPaint.color = 0xFFE2E8F0.toInt()
        canvas.drawText(role, pad + pillW * 0.5f, pad + pillH * 0.88f, subPaint)

        // Legend Crown Star Badge (top-right, only when ratings shown)
        if (isLegend && showRating) {
            silhouettePaint.color = 0xCC1E1504.toInt()
            val lw = w * 0.28f
            val lh = h * 0.12f
            canvas.drawRoundRect(RectF(w - pad - lw, pad, w - pad, pad + lh), lh * 0.4f, lh * 0.4f, silhouettePaint)
            subPaint.textAlign = Paint.Align.CENTER
            subPaint.textSize = lh * 0.60f
            subPaint.color = UiTheme.GOLD_LIGHT
            canvas.drawText("ICON", w - pad - lw * 0.5f, pad + lh * 0.74f, subPaint)
        }

        // Bottom-right Country Flag Pill
        val (flagCode, flagCols) = UiTheme.countryBadge(country)
        val fW = w * 0.30f
        val fH = h * 0.14f
        val fLeft = w - pad - fW
        val fTop = h - pad - fH
        silhouettePaint.color = 0xCC090E1A.toInt()
        canvas.drawRoundRect(RectF(fLeft, fTop, fLeft + fW, fTop + fH), fH * 0.35f, fH * 0.35f, silhouettePaint)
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

        // Animated Shimmer Sweep
        if (animateShimmer && (!showRating || rating >= 85 || isLegend)) {
            val sx = w * shimmerPhase
            glowPaint.shader = LinearGradient(
                sx - w * 0.22f, 0f, sx + w * 0.22f, h,
                intArrayOf(Color.TRANSPARENT, Color.argb(64, 255, 255, 255), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(cardRect, glowPaint)
            glowPaint.shader = null
        }

        canvas.restore()

        // Outer border (team-colored during hidden-rating auction so tier isn't leaked)
        borderPaint.strokeWidth = strokeW
        val bCol1 = if (showRating) tierColor else teamPrimary
        val bCol2 = if (showRating) tierLight else teamAccent
        borderPaint.shader = LinearGradient(0f, 0f, w, h, bCol1, bCol2, Shader.TileMode.CLAMP)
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
        val prev = currentSeconds
        maxSeconds = maxOf(1, maxSec)
        currentSeconds = left.coerceIn(0, maxSeconds)
        paused = isPaused
        if (!paused && currentSeconds in 1..3 && currentSeconds != prev) {
            UiTheme.pulsePop(this)
        }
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
        val glowAlpha = if (!paused && currentSeconds <= 3) 95 else 50
        arcPaint.strokeCap = Paint.Cap.ROUND
        arcPaint.strokeWidth = stroke * 1.45f
        arcPaint.color = Color.argb(glowAlpha, Color.red(ringColor), Color.green(ringColor), Color.blue(ringColor))
        canvas.drawArc(arcRect, -90f, 360f * frac, false, arcPaint)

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

class LogoEmblemView(context: Context) : View(context) {
    private val bmp: Bitmap? by lazy {
        val resId = context.resources.getIdentifier("cricbid_logo", "drawable", context.packageName)
        if (resId != 0) BitmapFactory.decodeResource(context.resources, resId) else null
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clipPath = Path()
    private val rect = RectF()
    private var pulse = 0f
    private var anim: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                pulse = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = size * 0.44f

        glowPaint.shader = RadialGradient(
            cx, cy, size * 0.5f,
            intArrayOf(Color.argb((75 + pulse * 60).toInt(), 245, 183, 0), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, size * 0.5f, glowPaint)
        glowPaint.shader = null

        rect.set(cx - r, cy - r, cx + r, cy + r)
        clipPath.reset()
        clipPath.addRoundRect(rect, r * 0.36f, r * 0.36f, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)
        val b = bmp
        if (b != null && !b.isRecycled) {
            canvas.drawBitmap(b, null, rect, paint)
        } else {
            paint.color = 0xFF0A193A.toInt()
            canvas.drawRect(rect, paint)
        }
        canvas.restore()

        ringPaint.strokeWidth = size * 0.03f
        ringPaint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, UiTheme.GOLD, UiTheme.GOLD_LIGHT, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, r * 0.36f, r * 0.36f, ringPaint)
        ringPaint.shader = null
    }
}

class PurseBarView(context: Context, private val barColor: Int = UiTheme.EMERALD) : View(context) {
    private var fraction = 1f
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B1222.toInt() }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = barColor }
    private val rect = RectF()

    fun setProgress(value: Float) {
        fraction = value.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h * 0.5f
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, trackPaint)
        if (fraction > 0.01f) {
            val fw = w * fraction
            rect.set(0f, 0f, fw, h)
            canvas.drawRoundRect(rect, r, r, fillPaint)
            rect.set(0f, 0f, fw, h * 0.45f)
            trackPaint.color = 0x33FFFFFF
            canvas.drawRoundRect(rect, r, r, trackPaint)
            trackPaint.color = 0xFF0B1222.toInt()
        }
    }
}

class PremiumBackdropView(context: Context) : View(context) {
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var anim: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 6000L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        bgPaint.shader = LinearGradient(
            0f, 0f, w * 0.4f, h,
            intArrayOf(0xFF060B18.toInt(), 0xFF0A1226.toInt(), 0xFF050811.toInt()),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Top stadium gold/cyan ambient floodlights
        glowPaint.shader = RadialGradient(
            w * (0.15f + phase * 0.15f), h * 0.08f, w * 0.65f,
            intArrayOf(0x28F5B700, Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * (0.15f + phase * 0.15f), h * 0.08f, w * 0.65f, glowPaint)

        glowPaint.shader = RadialGradient(
            w * (0.88f - phase * 0.12f), h * 0.22f, w * 0.60f,
            intArrayOf(0x2438BDF8, Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * (0.88f - phase * 0.12f), h * 0.22f, w * 0.60f, glowPaint)

        glowPaint.shader = RadialGradient(
            w * 0.5f, h * 0.92f, w * 0.70f,
            intArrayOf(0x18A855F7, Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * 0.5f, h * 0.92f, w * 0.70f, glowPaint)
        glowPaint.shader = null
    }
}

class LiveDotView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pulse = 0f
    private var anim: ValueAnimator? = null
    var dotColor: Int = UiTheme.EMERALD
        set(value) {
            field = value
            invalidate()
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 950L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener {
                pulse = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = min(width, height) * 0.45f
        paint.color = Color.argb(((1f - pulse) * 140).toInt(), Color.red(dotColor), Color.green(dotColor), Color.blue(dotColor))
        canvas.drawCircle(cx, cy, r * (0.55f + pulse * 0.45f), paint)
        paint.color = dotColor
        canvas.drawCircle(cx, cy, r * 0.46f, paint)
    }
}
