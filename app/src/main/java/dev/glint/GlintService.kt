package dev.glint

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process

/**
 * Watches which app is in the foreground and switches the ring:
 *  - app with a profile      -> that profile's look (colour/effect, sequence or music)
 *  - music app (auto rhythm) -> smart music rhythm
 *  - anything else           -> back to what the user set on the main screen
 */
class GlintService : Service() {

    private val h = Handler(Looper.getMainLooper())
    private lateinit var store: Store
    private var current: String? = null
    private var active: String? = null       // what we last applied: package key or "main"

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("auto", "Automação do anel", NotificationManager.IMPORTANCE_MIN))
        val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
            (if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        // the microphone type can't be claimed from the background (e.g. at boot): fall back
        try { startForeground(1, note("Perfis por app ativos"), type) }
        catch (_: Throwable) { startForeground(1, note("Perfis por app ativos"), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) }
        h.post(poll)
    }

    private fun note(text: String): Notification = Notification.Builder(this, "auto")
        .setSmallIcon(R.drawable.ic_launcher_fg)
        .setContentTitle("Glint")
        .setContentText(text)
        .setOngoing(true)
        .build()

    private fun report(text: String) =
        getSystemService(NotificationManager::class.java).notify(1, note(text))

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        active = null; current = null      // re-evaluate immediately (profiles may have changed)
        return START_STICKY
    }

    override fun onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy() }

    private val poll = object : Runnable {
        override fun run() {
            foregroundApp()?.let { if (it != current) { current = it; onApp(it) } }
            h.postDelayed(this, 1000)
        }
    }

    private fun onApp(pkg: String) {
        if (pkg == packageName) return                // the app itself drives the ring
        val profile = store.profiles()[pkg]
        val key = when {
            profile != null -> pkg
            store.musicAuto && isMusicApp(pkg) -> "music"
            else -> "main"
        }
        if (key == active) return
        active = key
        Ring.hideSystemLight = store.hideSystemLight
        when (key) {
            "main" -> if (store.power) Ring.apply(this, store.main) else Ring.off()
            "music" -> Ring.playMusic(this, store.main.brightness)
            else -> Ring.apply(this, profile!!)
        }
        // check a moment later whether the LED service accepted the call from the background
        h.postDelayed({
            val name = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)) }.getOrDefault(pkg)
            val what = when (key) { "main" -> "padrão"; "music" -> "ritmo da música"; else -> "perfil" }
            report(if (Ring.lastOk) "$name → $what ✓" else "$name → $what ✗ o sistema recusou a luz")
        }, 700)
    }

    private fun isMusicApp(pkg: String): Boolean = runCatching {
        packageManager.getApplicationInfo(pkg, 0).category == ApplicationInfo.CATEGORY_AUDIO
    }.getOrDefault(false) || pkg in KNOWN_MUSIC

    private var lastPkg: String? = null

    private fun foregroundApp(): String? {
        val usm = getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        val ev = usm.queryEvents(now - 10_000, now)
        val e = UsageEvents.Event()
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) lastPkg = e.packageName
        }
        return lastPkg
    }

    companion object {
        val KNOWN_MUSIC = setOf(
            "com.spotify.music", "com.google.android.apps.youtube.music", "com.deezer.android.app",
            "com.amazon.mp3", "com.apple.android.music", "com.soundcloud.android", "com.miui.player",
            "com.aspiro.tidal", "com.palco.mp3", "com.sec.android.app.music",
        )

        fun hasUsageAccess(ctx: Context): Boolean {
            val ops = ctx.getSystemService(AppOpsManager::class.java)
            return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) ==
                AppOpsManager.MODE_ALLOWED
        }

        fun sync(ctx: Context) {
            val i = Intent(ctx, GlintService::class.java)
            val s = Store(ctx)
            if (s.automation && hasUsageAccess(ctx)) ctx.startForegroundService(i) else ctx.stopService(i)
        }
    }
}
