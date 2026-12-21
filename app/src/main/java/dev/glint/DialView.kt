package dev.glint

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import kotlin.math.*

/**
 * Horseshoe hue dial with a live preview orb in the middle and a power button in the gap.
 *
 *  - drag the arc            -> hue
 *  - drag up/down in the orb -> brightness
 *  - tap the power button    -> on / off
 *
 * The orb and the halo behind the dial play the selected [effect] using the very same
 * [Effect.colorAt] the LED ring uses.
 */
class DialView(context: Context) : View(context) {

    var hue = 190f; private set
    var brightness = 100; private set
    var power = false; private set
    var effect = Effect.SOLID
        set(v) { field = v; effectStart = SystemClock.uptimeMillis(); invalidate() }
    var speed = 5

    var onHue: (Float, Boolean) -> Unit = { _, _ -> }     // (hue, released)
    var onBrightness: (Int, Boolean) -> Unit = { _, _ -> }
    var onPower: (Boolean) -> Unit = {}

    val color get() = Color.HSVToColor(floatArrayOf(hue, 1f, 1f))

    private val d = resources.displayMetrics.density
    private val arcStart = 125f
    private val arcSweep = 290f
    private var cx = 0f; private var cy = 0f; private var r = 0f; private var stroke = 0f
    private var orbR = 0f; private var powerR = 0f; private var powerCy = 0f

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val oval = RectF()

    private var effectStart = SystemClock.uptimeMillis()
    private var thumbScale = 1f
    private var ripple = 0f            // 0..1 expanding ring after power toggle
    private var powerAnim = 0f         // 0 off .. 1 on
    private var drag = 0               // 0 none, 1 arc, 2 orb
    private var dragStartY = 0f; private var dragStartB = 0

    init { setLayerType(LAYER_TYPE_HARDWARE, null) }

    fun setHue(h: Float) { hue = h; invalidate() }
    fun setBrightness(b: Int) { brightness = b.coerceIn(5, 100); invalidate() }
    fun setPower(on: Boolean, animate: Boolean = true) {
        if (on == power) return
        power = on
        if (!animate) { powerAnim = if (on) 1f else 0f; invalidate(); return }
        ValueAnimator.ofFloat(powerAnim, if (on) 1f else 0f).apply {
            duration = 450; addUpdateListener { powerAnim = it.animatedValue as Float; invalidate() }; start()
        }
        if (on) ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900; addUpdateListener { ripple = it.animatedValue as Float; invalidate() }; start()
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        val size = MeasureSpec.getSize(w)
        setMeasuredDimension(size, (size * 1.08f).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        cx = w / 2f
        r = w * 0.34f
        cy = r + w * 0.12f
        stroke = w * 0.15f
        orbR = r - stroke * 0.5f - w * 0.035f
        powerR = w * 0.085f
        powerCy = cy + r * 0.92f
        arcPaint.strokeWidth = stroke
        sheenPaint.strokeWidth = stroke
        // 13 hue stops spread over the 290° arc (then red again to close the gap)
        val hues = IntArray(14) { Color.HSVToColor(floatArrayOf(if (it == 13) 0f else (it * 30f) % 360f, 1f, 1f)) }
        val pos = FloatArray(14) { if (it == 13) 1f else it / 12f * arcSweep / 360f }
        // hue 0 starts at the arc start; rotate the sweep gradient there
        arcPaint.shader = SweepGradient(cx, cy, hues, pos).apply {
            setLocalMatrix(Matrix().apply { setRotate(arcStart, cx, cy) })
        }
        // white sheen on the inner edge, like light falling off a lens
        val inner = (r - stroke / 2) / (r + stroke / 2)
        sheenPaint.shader = RadialGradient(cx, cy, r + stroke / 2,
            intArrayOf(0xEEFFFFFF.toInt(), 0x55FFFFFF, 0x00FFFFFF), floatArrayOf(inner, inner + (1 - inner) * 0.45f, 1f),
            Shader.TileMode.CLAMP)
        oval.set(cx - r, cy - r, cx + r, cy + r)
    }

    private fun angleOfHue(h: Float) = arcStart + arcSweep * (h / 360f)

    override fun onDraw(c: Canvas) {
        val t = SystemClock.uptimeMillis() - effectStart
        val live = if (power) Effect.scale(effect.colorAt(color, t, speed), brightness / 100.0) else 0
        val glowStrength = powerAnim * (0.35f + 0.65f * luminance(live))

        // ---- halo behind everything
        if (glowStrength > 0.01f) {
            val base = if (live == 0) color else live
            fill.shader = RadialGradient(cx, cy, r * 1.9f,
                intArrayOf(withAlpha(base, (150 * glowStrength).toInt()), withAlpha(base, (40 * glowStrength).toInt()), 0),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r * 1.9f, fill)
            fill.shader = null
        }

        // ---- hue arc
        arcPaint.alpha = (140 + 115 * max(powerAnim, 0.35f)).toInt().coerceAtMost(255)
        c.drawArc(oval, arcStart, arcSweep, false, arcPaint)
        c.drawArc(oval, arcStart, arcSweep, false, sheenPaint)

        // ---- tick from thumb to orb + thumb
        val a = Math.toRadians(angleOfHue(hue).toDouble())
        val tx = cx + r * cos(a).toFloat(); val ty = cy + r * sin(a).toFloat()
        val ix = cx + (orbR + 2 * d) * cos(a).toFloat(); val iy = cy + (orbR + 2 * d) * sin(a).toFloat()
        line.color = 0xFF07080C.toInt(); line.strokeWidth = 4 * d
        c.drawLine(ix, iy, tx, ty, line)
        val tr = stroke * 0.36f * thumbScale
        fill.color = color; c.drawCircle(tx, ty, tr, fill)
        line.color = Color.WHITE; line.strokeWidth = 3.5f * d
        c.drawCircle(tx, ty, tr, line)

        // ---- orb
        fill.shader = RadialGradient(cx, cy - orbR * 0.4f, orbR * 1.4f,
            intArrayOf(0xFF2A2F3A.toInt(), 0xFF151820.toInt(), 0xFF0B0D12.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, orbR, fill); fill.shader = null
        if (live != 0) {
            fill.shader = RadialGradient(cx, cy, orbR,
                intArrayOf(withAlpha(live, (230 * powerAnim).toInt()), withAlpha(live, (90 * powerAnim).toInt()), 0),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, orbR, fill); fill.shader = null
        }
        // brightness ladder: 9 dashes, lit up to the current level
        val steps = 9
        for (i in 0 until steps) {
            val y = cy + orbR * 0.42f - i * (orbR * 0.84f / (steps - 1))
            val lit = (i + 1) <= ceil(brightness / 100f * steps)
            val w = orbR * (if (i == steps / 2) 0.16f else 0.10f)
            line.color = if (lit) Color.WHITE else 0x33FFFFFF; line.strokeWidth = 2.5f * d
            line.alpha = if (lit) (150 + 105 * powerAnim).toInt() else 60
            c.drawLine(cx - w, y, cx + w, y, line)
        }

        // ---- ripple
        if (ripple in 0.001f..0.999f) {
            line.color = color; line.alpha = ((1 - ripple) * 200).toInt(); line.strokeWidth = (1 - ripple) * 10 * d
            c.drawCircle(cx, cy, orbR + (r * 1.6f - orbR) * ripple, line)
        }

        // ---- power button
        fill.color = blend(0xFF20242E.toInt(), color, powerAnim * 0.55f)
        c.drawCircle(cx, powerCy, powerR, fill)
        line.color = if (power) Color.WHITE else 0xFF8A90A0.toInt(); line.alpha = 255; line.strokeWidth = 3 * d
        val ir = powerR * 0.36f
        c.drawArc(cx - ir, powerCy - ir, cx + ir, powerCy + ir, -60f, 300f, false, line)
        c.drawLine(cx, powerCy - ir * 1.25f, cx, powerCy - ir * 0.2f, line)

        if (power || ripple in 0.001f..0.999f) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val dx = e.x - cx; val dy = e.y - cy
        val dist = hypot(dx, dy)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                drag = when {
                    hypot(e.x - cx, e.y - powerCy) < powerR * 1.2f -> 3
                    dist < orbR -> 2
                    abs(dist - r) < stroke * 0.9f -> 1
                    else -> 0
                }
                if (drag == 0) return false
                parent.requestDisallowInterceptTouchEvent(true)
                if (drag == 1) { bounceThumb(1.25f); updateHue(dx, dy, false) }
                if (drag == 2) { dragStartY = e.y; dragStartB = brightness }
                return true
            }
            MotionEvent.ACTION_MOVE -> when (drag) {
                1 -> updateHue(dx, dy, false)
                2 -> {
                    val nb = (dragStartB + ((dragStartY - e.y) / (orbR * 1.6f) * 100)).toInt().coerceIn(5, 100)
                    if (nb / 11 != brightness / 11) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    if (nb != brightness) { brightness = nb; onBrightness(nb, false); invalidate() }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                when (drag) {
                    1 -> { bounceThumb(1f); onHue(hue, true) }
                    2 -> onBrightness(brightness, true)
                    3 -> if (hypot(e.x - cx, e.y - powerCy) < powerR * 1.4f) {
                        performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                        setPower(!power); onPower(power)
                    }
                }
                drag = 0
            }
        }
        return true
    }

    private fun updateHue(dx: Float, dy: Float, released: Boolean) {
        var ang = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
        if (ang < 0) ang += 360f
        var rel = ang - arcStart; if (rel < 0) rel += 360f
        if (rel > arcSweep) rel = if (rel - arcSweep < (360 - arcSweep) / 2) arcSweep else 0f
        val nh = (rel / arcSweep * 360f).coerceIn(0f, 359.9f)
        if ((nh / 30).toInt() != (hue / 30).toInt()) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        hue = nh; onHue(hue, released); invalidate()
    }

    private fun bounceThumb(to: Float) = ValueAnimator.ofFloat(thumbScale, to).apply {
        duration = 260; interpolator = OvershootInterpolator(3f)
        addUpdateListener { thumbScale = it.animatedValue as Float; invalidate() }; start()
    }

    companion object {
        fun withAlpha(c: Int, a: Int) = (a.coerceIn(0, 255) shl 24) or (c and 0xFFFFFF)
        fun luminance(c: Int) = (0.3f * Color.red(c) + 0.59f * Color.green(c) + 0.11f * Color.blue(c)) / 255f
        fun blend(a: Int, b: Int, f: Float) = Effect.mix(a, b, f.toDouble())
    }
}
