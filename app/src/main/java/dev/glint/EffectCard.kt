package dev.glint

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import android.view.animation.OvershootInterpolator

/** Small card that loops a live preview of one [Effect]. */
class EffectCard(context: Context, val effect: Effect) : View(context) {
    var baseColor = Color.CYAN
        set(v) { field = v; invalidate() }
    var speed = 5
    var selectedCard = false
        set(v) {
            if (field == v) return
            field = v
            ValueAnimator.ofFloat(sel, if (v) 1f else 0f).apply {
                duration = 380; interpolator = OvershootInterpolator(2f)
                addUpdateListener { sel = it.animatedValue as Float; invalidate() }; start()
            }
        }

    private val d = resources.displayMetrics.density
    private var sel = 0f
    private val start = SystemClock.uptimeMillis()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 13.5f * d; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFFFFF.toInt(); textSize = 10.5f * d }
    private val rect = RectF()

    init { setLayerType(LAYER_TYPE_HARDWARE, null) }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((112 * d).toInt(), (138 * d).toInt())

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val live = effect.colorAt(baseColor, SystemClock.uptimeMillis() - start, speed)
        val s = 1f - 0.04f * (1 - sel)
        c.save(); c.scale(s, s, w / 2, h / 2)

        rect.set(2 * d, 2 * d, w - 2 * d, h - 2 * d)
        p.style = Paint.Style.FILL
        p.color = DialView.blend(0xFF12151C.toInt(), 0xFF1E2330.toInt(), sel)
        c.drawRoundRect(rect, 22 * d, 22 * d, p)

        // orb
        val ox = w / 2; val oy = 50 * d; val orr = 30 * d
        if (live != 0) {
            p.shader = RadialGradient(ox, oy, orr * 1.7f,
                intArrayOf(DialView.withAlpha(live, 255), DialView.withAlpha(live, 90), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(ox, oy, orr * 1.7f, p); p.shader = null
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = 0x22FFFFFF
        c.drawCircle(ox, oy, orr, p)

        c.drawText(effect.label, 14 * d, h - 34 * d, text)
        val hint = if (effect.hint.length > 18) effect.hint.take(17) + "…" else effect.hint
        c.drawText(hint, 14 * d, h - 17 * d, sub)

        if (sel > 0.01f) {
            p.color = DialView.withAlpha(Color.WHITE, (sel.coerceIn(0f, 1f) * 200).toInt()); p.strokeWidth = 2 * d
            c.drawRoundRect(rect, 22 * d, 22 * d, p)
        }
        c.restore()
        postInvalidateOnAnimation()
    }
}
