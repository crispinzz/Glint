package dev.glint

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Brings the per-app automation (and the last ring state) back after a reboot. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val s = Store(ctx)
        if (s.power) Ring.apply(ctx, s.main)
        GlintService.sync(ctx)
    }
}
