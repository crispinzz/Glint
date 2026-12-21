package dev.glint

import android.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Every effect is a pure function of time -> colour. The same function drives the
 * physical LED ring (sampled every [Ring.FRAME_MS]) and the on-screen preview orb
 * (sampled every display frame), so what you see in the app is what the ring does.
 */
enum class Effect(val label: String, val hint: String) {
    SOLID("Fixo", "Cor parada"),
    BREATH("Respirar", "Sobe e desce suave"),
    HEARTBEAT("Batimento", "Duas batidas e pausa"),
    CANDLE("Vela", "Chama tremulando"),
    TIDE("Maré", "A cor oscila em ondas"),
    AURORA("Aurora", "Verdes e violetas boreais"),
    EMBER("Brasa", "Vermelho que reacende"),
    RAINBOW("Arco-íris", "Todas as cores em ciclo"),
    STROBE("Piscar", "Liga e desliga"),
    POLICE("Sirene", "Vermelho e azul");

    /**
     * @param base chosen colour
     * @param t    milliseconds since the effect started
     * @param speed 1..10
     * @return colour at full brightness (0 = off)
     */
    fun colorAt(base: Int, t: Long, speed: Int): Int {
        val k = 0.4 + speed * 0.16            // 0.56 .. 2.0 time multiplier
        val tt = t * k
        return when (this) {
            SOLID -> base
            BREATH -> scale(base, 0.06 + 0.94 * wave(tt, 3000.0))
            HEARTBEAT -> {
                val p = tt % 1400.0
                val beat = pulse(p, 120.0, 90.0) + 0.7 * pulse(p, 380.0, 110.0)
                scale(base, (0.04 + beat).coerceAtMost(1.0))
            }
            CANDLE -> {
                // layered pseudo-noise, warm-biased towards the chosen colour
                val n = 0.55 + 0.25 * sin(tt / 97.0) + 0.12 * sin(tt / 41.0 + 1.7) + 0.08 * sin(tt / 13.0 + 4.1)
                val warm = mix(base, 0xFFFF7A1A.toInt(), 0.35)
                scale(warm, n.coerceIn(0.15, 1.0))
            }
            TIDE -> {
                val hsv = FloatArray(3); Color.colorToHSV(base, hsv)
                hsv[0] = ((hsv[0] + 28f * sin(tt / 900.0).toFloat()) + 360f) % 360f
                scale(Color.HSVToColor(hsv), 0.65 + 0.35 * wave(tt, 2600.0))
            }
            AURORA -> {
                val h = 140f + 140f * wave(tt, 9000.0).toFloat()        // green -> teal -> violet
                val v = 0.55 + 0.45 * wave(tt + 1700, 3700.0)
                Color.HSVToColor(floatArrayOf(h, 0.85f, v.toFloat()))
            }
            EMBER -> {
                val p = (tt % 2600.0) / 2600.0
                val flare = exp(-p * 5.0)                                  // quick flare, slow decay
                scale(mix(0xFFFF2A00.toInt(), base, 0.25), 0.12 + 0.88 * flare)
            }
            RAINBOW -> Color.HSVToColor(floatArrayOf(((tt / 14.0) % 360.0).toFloat(), 1f, 1f))
            STROBE -> if ((tt % 700.0) < 350.0) base else 0
            POLICE -> {
                val p = (tt % 1000.0).toInt()
                when {
                    p < 110 || p in 220..329 -> Color.RED
                    p in 500..609 || p in 720..829 -> Color.BLUE
                    else -> 0
                }
            }
        }
    }

    companion object {
        private fun wave(t: Double, period: Double) = (1 - cos(2 * PI * (t % period) / period)) / 2
        private fun pulse(t: Double, center: Double, width: Double) =
            (1 - abs(t - center) / width).coerceAtLeast(0.0)

        fun scale(c: Int, f: Double): Int {
            val x = f.coerceIn(0.0, 1.0)
            return Color.rgb((Color.red(c) * x).toInt(), (Color.green(c) * x).toInt(), (Color.blue(c) * x).toInt())
        }

        fun mix(a: Int, b: Int, f: Double): Int = Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt(),
        )
    }
}
