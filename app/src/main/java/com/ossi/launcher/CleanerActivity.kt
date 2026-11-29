package com.ossi.launcher

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import kotlin.concurrent.thread

/**
 * Clean device: RAM overview + "clean memory now" (stops background apps), and the apps used in the
 * last 24 hours with their size; each can be stopped in the background or force-stopped via app info.
 * The app list needs "usage access" once via ADB; cleaning memory works without it.
 */
class CleanerActivity : ToolActivity() {

    private val am by lazy { getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupPage(T.s("tool_clean"), R.drawable.ic_clean)
    }

    override fun onResume() { super.onResume(); build() }

    private fun memInfo() = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }

    private fun build(message: String? = null) {
        body.removeAllViews()
        val mi = memInfo()
        usageBar(T.f("c_ram", size(mi.availMem), size(mi.totalMem)), 1f - mi.availMem.toFloat() / mi.totalMem.coerceAtLeast(1))
        val btn = row("", T.s("c_clean_btn")) { cleanAll() }
        if (message != null) body.addView(Ui.text(this, message, 15f, bold = true, color = 0xFF3DDC84.toInt()).apply { setPadding(dp(6f), dp(4f), 0, dp(8f)) })
        btn.post { btn.requestFocus() }

        if (!usageAllowed()) {
            permissionNote("appops set $packageName GET_USAGE_STATS allow")
            return
        }
        section(T.s("c_recent"))
        thread {
            val list = recentApps()
            main.post {
                for (r in list) {
                    iconRow(r.icon, r.label, listOfNotNull(r.ago, r.size?.let { T.f("c_size", it) }).joinToString("  ·  ")) { appMenu(r.pkg, r.label) }
                }
            }
        }
    }

    // ---------------- clean memory ----------------

    private fun cleanAll() {
        val before = memInfo().availMem
        thread {
            var n = 0
            val own = packageName
            for (ai in packageManager.getInstalledApplications(0)) {
                if (ai.packageName == own || ai.uid == Process.myUid()) continue
                try { am.killBackgroundProcesses(ai.packageName); n++ } catch (_: Throwable) { }
            }
            Thread.sleep(800)
            val freed = (memInfo().availMem - before).coerceAtLeast(0)
            main.post { build(T.f("c_freed", n, size(freed))) }
        }
    }

    // ---------------- recent apps (usage access) ----------------

    private fun usageAllowed(): Boolean = try {
        val ops = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        mode == AppOpsManager.MODE_ALLOWED
    } catch (_: Throwable) { false }

    private class Recent(val pkg: String, val label: String, val icon: android.graphics.drawable.Drawable?, val ago: String?, val size: String?)

    private fun recentApps(): List<Recent> {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 24 * 3600_000L, now)
            .filter { it.lastTimeUsed > now - 24 * 3600_000L && it.packageName != packageName }
            .groupBy { it.packageName }.mapValues { e -> e.value.maxOf { it.lastTimeUsed } }
            .entries.sortedByDescending { it.value }
        val pm = packageManager
        val ssm = if (Build.VERSION.SDK_INT >= 26) getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager else null
        val out = ArrayList<Recent>()
        for ((pkg, last) in stats) {
            val ai = try { pm.getApplicationInfo(pkg, 0) } catch (_: Throwable) { continue }
            if (pm.getLaunchIntentForPackage(pkg) == null && pm.getLeanbackLaunchIntentForPackage(pkg) == null) continue
            val size = try {
                if (ssm != null && Build.VERSION.SDK_INT >= 26) {
                    val s = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, Process.myUserHandle())
                    size(s.appBytes + s.dataBytes + s.cacheBytes)
                } else null
            } catch (_: Throwable) { null }
            out += Recent(pkg, ai.loadLabel(pm).toString(), try { ai.loadIcon(pm) } catch (_: Throwable) { null }, ago(now - last), size)
            if (out.size >= 25) break
        }
        return out
    }

    private fun ago(ms: Long): String {
        val m = ms / 60_000
        val v = when { m < 1 -> return T.s("c_now"); m < 60 -> T.f("c_min", m.toInt()); else -> T.f("c_hour", (m / 60).toInt()) }
        return T.f("c_ago", v)
    }

    private fun appMenu(pkg: String, label: String) {
        Chooser.show(this, label, listOf(T.s("c_stop_bg"), T.s("c_force"), T.s("uninstall"), T.s("cancel"))) { which ->
            when (which) {
                0 -> { try { am.killBackgroundProcesses(pkg) } catch (_: Throwable) { }; Ui.toast(this, T.f("c_stopped", label)); build() }
                1 -> try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) { }
                2 -> try { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) { }
            }
        }
    }
}
