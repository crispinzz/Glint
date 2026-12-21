package dev.glint

import android.graphics.Color
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Drives HyperOS' `miui.lights.ILightsManager` through the bundled privileged helper ([Server]).
 *
 * Findings (tested on POCO X8 Pro, HyperOS 4):
 *  - code 4 = setCustomLight(color, flashMode, onMs, offMs, brightnessMode, pkg, styleType, userId)
 *  - code 2 = setColorCommon(color, pkg, styleType, userId)
 *  - A call whose styleType matches the active one is ignored, so every frame gets a new style.
 *  - "Off" with onMs = 0 is ignored: send colour 0 with a real duration.
 *  - Breathing: flashMode 0 with packed timings  onMs = rise<<16 | hold,  offMs = fall<<16 | pause.
 */
object Ring {
    private const val TAG = "Glint"
    private const val TX_COLOR_COMMON = 2
    private const val TX_CUSTOM_LIGHT = 4
    private const val MAX_MS = 25_000
    const val FRAME_MS = 100L


    private val thread = HandlerThread("ring").apply { start() }
    private val handler = Handler(thread.looper)
    private var style = 100 + (System.currentTimeMillis() / 1000 % 50_000).toInt()

    // ---- connection to the privileged helper (see Server.kt) ----
    private var socket: Socket? = null
    private var reader: BufferedReader? = null
    private var writer: BufferedWriter? = null
    private var token: String? = null

    // ---- direct path: the app calls miui.lights itself (no helper needed if allowed) ----
    private const val DESCRIPTOR = "miui.lights.ILightsManager"
    private const val PKG = "com.android.camera"
    private var direct: android.os.IBinder? = null
    @Volatile var mode = "?"; private set
    @Volatile var lastError = ""; private set

    private fun directBinder(): android.os.IBinder? {
        direct?.let { if (it.isBinderAlive) return it }
        direct = try {
            Class.forName("android.os.ServiceManager")
                .getMethod("getService", String::class.java).invoke(null, DESCRIPTOR) as android.os.IBinder?
        } catch (t: Throwable) { lastError = "lookup: $t"; null }
        return direct
    }

    private fun directSend(cmd: String): Boolean {
        val b = directBinder() ?: return false
        val p = cmd.split(' ')
        if (p[0] == "ping") return true
        val data = android.os.Parcel.obtain(); val reply = android.os.Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            if (p[0] == "4") {
                data.writeInt(p[1].toInt()); data.writeInt(p[2].toInt()); data.writeInt(p[3].toInt())
                data.writeInt(p[4].toInt()); data.writeInt(0); data.writeString(PKG); data.writeInt(p[5].toInt()); data.writeInt(0)
            } else {
                data.writeInt(p[1].toInt()); data.writeString(PKG); data.writeInt(p[2].toInt()); data.writeInt(0)
            }
            b.transact(p[0].toInt(), data, reply, 0); reply.readException(); true
        } catch (t: Throwable) { lastError = "transact: $t"; false }
        finally { data.recycle(); reply.recycle() }
    }

    private val lock = Any()

    /** Direct call first (no helper needed on HyperOS 4); the ADB helper is only a fallback. */
    private fun send(cmd: String): Boolean = synchronized(lock) {
        if (directSend(cmd)) { mode = "direct"; return true }
        if (helperSend(cmd)) { mode = "helper"; return true }
        mode = "none"; false
    }

    /** Resolve the service once in the background so the first tap is instant. */
    fun prewarm() { Thread { synchronized(lock) { directBinder() } }.start() }

    private fun helperSend(cmd: String): Boolean {
        repeat(2) {
            try {
                if (socket == null) {
                    val tf = File(Server.TOKEN_FILE)
                    if (!tf.exists()) return false
                    token = tf.readText().trim()
                    val s = Socket()
                    s.connect(InetSocketAddress("127.0.0.1", Server.PORT), 300)
                    s.soTimeout = 2000
                    socket = s
                    reader = s.getInputStream().bufferedReader()
                    writer = s.getOutputStream().bufferedWriter()
                }
                writer!!.apply { write("$token $cmd"); newLine(); flush() }
                return reader!!.readLine() == "ok"
            } catch (t: Throwable) {
                Log.w(TAG, "send failed: ${t.message}")
                try { socket?.close() } catch (_: Throwable) {}
                socket = null
            }
        }
        return false
    }

    private fun custom(color: Int, mode: Int, onMs: Int, offMs: Int) =
        send("$TX_CUSTOM_LIGHT $color $mode $onMs $offMs ${++style}")

    private fun common(color: Int) = send("$TX_COLOR_COMMON $color 3")

    /** True if the helper is running and accepts our token. Call off the main thread. */
    fun isAvailable(): Boolean = send("ping")

    private fun packed(a: Int, b: Int) = ((a and 0xFFFF) shl 16) or (b and 0xFFFF)

    /** Stops any effect and turns the ring off. */
    /** When true, "off" keeps a black light on top so the system charging light stays hidden. */
    @Volatile var hideSystemLight = true

    /** Turns the ring off. Returns through [lastOk] whether the LED service accepted it. */
    fun off() {
        stopSequence(); music?.stop(); music = null
        handler.removeCallbacksAndMessages(null)
        val dark = object : Runnable {
            override fun run() {
                lastOk = custom(0, 0, MAX_MS, 0)
                if (hideSystemLight) handler.postDelayed(this, MAX_MS - 3000L)
            }
        }
        handler.post { common(0); handler.post(dark) }
    }

    @Volatile var lastOk = true; private set

    /**
     * Starts an effect on the ring.
     * @param brightness 0..100
     * @param speed 1..10
     * @param durationSec 0 = until stopped
     */
    fun play(effect: Effect, color: Int, brightness: Int, speed: Int, durationSec: Int = 0) {
        stopSequence(); music?.stop(); music = null
        playStep(effect, color, brightness, speed, durationSec)
    }

    private fun playStep(effect: Effect, color: Int, brightness: Int, speed: Int, durationSec: Int = 0) {
        handler.removeCallbacksAndMessages(null)
        val level = brightness.coerceIn(1, 100) / 100.0
        val start = System.currentTimeMillis()
        val endAt = if (durationSec > 0) start + durationSec * 1000L else Long.MAX_VALUE
        fun left() = (endAt - System.currentTimeMillis()).coerceIn(1000, MAX_MS.toLong()).toInt()

        val tick = object : Runnable {
            var last = Int.MIN_VALUE
            var lastSent = 0L
            override fun run() {
                val now = System.currentTimeMillis()
                if (now >= endAt) { off(); return }
                when (effect) {
                    Effect.SOLID -> {
                        lastOk = custom(Effect.scale(color, level), 0, left(), 0)
                        handler.postDelayed(this, (left() - 1500L).coerceAtLeast(1000))
                    }
                    Effect.BREATH -> {
                        // the LED driver fades by itself: rise<<16|hold, fall<<16|pause
                        val ramp = 2300 - speed.coerceIn(1, 10) * 180
                        lastOk = custom(Effect.scale(color, level), 0, packed(ramp, 250), packed(ramp, 350))
                        handler.postDelayed(this, 20_000)
                    }
                    else -> {
                        val c = Effect.scale(effect.colorAt(color, now - start, speed), level)
                        // skip duplicate frames but refresh before the auto-off timer fires
                        if (c != last || now - lastSent > 15_000) {
                            lastOk = custom(c, 0, left(), 0); last = c; lastSent = now
                        }
                        handler.postDelayed(this, FRAME_MS)
                    }
                }
            }
        }
        handler.post(tick)
    }

    // ---------------------------------------------------------------- sequences

    private val seqHandler = Handler(android.os.Looper.getMainLooper())
    @Volatile var playingSequence: Long = 0; private set

    /** Plays the steps one after another, looping forever. */
    fun playSequence(seq: Sequence, brightness: Int, speed: Int) {
        stopSequence(); music?.stop(); music = null
        if (seq.steps.isEmpty()) return
        playingSequence = seq.id
        var i = 0
        val next = object : Runnable {
            override fun run() {
                val st = seq.steps[i % seq.steps.size]; i++
                playStep(st.effect, st.color, brightness, speed)
                seqHandler.postDelayed(this, st.seconds * 1000L)
            }
        }
        seqHandler.post(next)
    }

    private fun stopSequence() { seqHandler.removeCallbacksAndMessages(null); playingSequence = 0 }

    // ---------------------------------------------------------------- music

    private var music: MusicReactor? = null

    fun playMusic(ctx: android.content.Context, brightness: Int) {
        stopSequence(); handler.removeCallbacksAndMessages(null)
        if (music != null) return
        music = MusicReactor(ctx.applicationContext, brightness) { c -> handler.post { custom(c, 0, 4000, 0) } }
            .also { if (!it.start()) { music = null; playStep(Effect.RAINBOW, 0, brightness, 6) } }
    }

    // ---------------------------------------------------------------- looks

    fun apply(ctx: android.content.Context, look: Look) {
        when (look.kind) {
            "sequence" -> Store(ctx).sequence(look.sequenceId)?.let { playSequence(it, look.brightness, look.speed) }
                ?: play(look.effect, look.color, look.brightness, look.speed)
            "music" -> playMusic(ctx, look.brightness)
            else -> play(look.effect, look.color, look.brightness, look.speed)
        }
    }
}
