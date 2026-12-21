package dev.glint

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.audiofx.Visualizer
import android.os.SystemClock
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * "Smart rhythm": listens to the device's audio output (Visualizer on session 0),
 * detects beats from the bass energy and drives the ring:
 *  - every beat flashes to full brightness and nudges the hue forward
 *  - between beats the light decays with the music's overall loudness
 *  - a strong drop jumps the hue to the opposite side of the wheel
 *
 * Needs the RECORD_AUDIO permission (Android requires it for any Visualizer).
 */
class MusicReactor(
    private val ctx: Context,
    private val brightness: Int,
    private val emit: (Int) -> Unit,
) {
    private var vis: Visualizer? = null
    private var avgBass = 0.0
    private var level = 0.0
    private var hue = (System.currentTimeMillis() / 50 % 360).toFloat()
    private var lastBeat = 0L
    private var lastEmit = 0L
    private var lastColor = -1

    fun start(): Boolean {
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
        return try {
            val v = Visualizer(0)
            v.captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: Visualizer?, w: ByteArray?, r: Int) {}
                override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, r: Int) { fft?.let(::onFft) }
            }, Visualizer.getMaxCaptureRate(), false, true)
            v.enabled = true
            vis = v
            true
        } catch (t: Throwable) {
            false
        }
    }

    fun stop() {
        runCatching { vis?.enabled = false; vis?.release() }
        vis = null
    }

    private fun mag(fft: ByteArray, k: Int): Double {
        val re = fft.getOrElse(2 * k) { 0 }.toDouble(); val im = fft.getOrElse(2 * k + 1) { 0 }.toDouble()
        return hypot(re, im)
    }

    private fun onFft(fft: ByteArray) {
        val n = fft.size / 2
        var bass = 0.0; for (k in 1..6) bass += mag(fft, k)
        var all = 0.0; for (k in 1 until min(n, 96)) all += mag(fft, k)
        bass /= 6; all /= 95

        val now = SystemClock.uptimeMillis()
        avgBass = if (avgBass == 0.0) bass else avgBass * 0.92 + bass * 0.08
        val loud = (all / 18.0).coerceIn(0.0, 1.0)

        val isBeat = bass > avgBass * 1.45 && bass > 6 && now - lastBeat > 180
        if (isBeat) {
            val strength = (bass / max(avgBass, 1.0)).coerceIn(1.0, 4.0)
            hue = (hue + if (strength > 2.6) 180f else 24f + 10f * strength.toFloat()) % 360f
            level = 1.0
            lastBeat = now
        } else {
            level = max(level * 0.86, 0.12 + 0.55 * loud)
        }

        // the LED service can't take every FFT frame: ~12 fps is smooth and safe
        if (now - lastEmit < 80) return
        val c = Effect.scale(Color.HSVToColor(floatArrayOf(hue, 1f, 1f)), level * brightness / 100.0)
        if (c != lastColor || now - lastEmit > 3000) { emit(c); lastColor = c; lastEmit = now }
    }
}
