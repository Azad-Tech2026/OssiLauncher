package com.ossi.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Opens Ossi Launcher after the Fire TV boots (needs "display over other apps", granted via ADB). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try { Adhan.schedule(context) } catch (_: Throwable) { }
        try { HomeRepair.ensureEnabled(context) } catch (_: Throwable) { }   // Home service on after a reset
        try {
            context.startActivity(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        } catch (_: Throwable) { }
    }
}
