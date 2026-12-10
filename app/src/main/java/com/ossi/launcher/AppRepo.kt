package com.ossi.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.widget.Toast

data class AppEntry(val pkg: String, val label: String, val banner: Drawable?, val icon: Drawable?)

/** Installed apps, cached in memory so returning to the home screen is instant. */
object AppRepo {
    private var cache: List<AppEntry>? = null
    private const val PREFS = "ossi"
    private const val KEY_PINNED = "pinned"

    @Synchronized
    fun invalidate() { cache = null }

    private var seq = -1

    /**
     * Cheap check whether any app was installed, updated or removed since we last looked
     * (works even if the launcher missed the broadcast). Returns true if the list was reset.
     */
    fun refreshIfChanged(ctx: Context): Boolean {
        val pm = ctx.packageManager
        if (android.os.Build.VERSION.SDK_INT < 26) { invalidate(); version++; return true }
        return try {
            val changed = pm.getChangedPackages(maxOf(seq, 0))
            if (seq < 0) { seq = changed?.sequenceNumber ?: 0; false }
            else if (changed != null) { seq = changed.sequenceNumber; invalidate(); version++; true }
            else false
        } catch (_: Throwable) { false }
    }

    @Synchronized
    fun all(ctx: Context): List<AppEntry> {
        cache?.let { return it }
        val pm = ctx.packageManager
        val own = ctx.packageName
        val map = LinkedHashMap<String, AppEntry>()
        // Leanback (TV) entries first: they carry proper TV banners.
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val q = Intent(Intent.ACTION_MAIN).addCategory(cat)
            for (ri in pm.queryIntentActivities(q, 0)) {
                val ai = ri.activityInfo ?: continue
                if (ai.packageName == own || map.containsKey(ai.packageName)) continue
                val banner = try { ai.loadBanner(pm) ?: ai.applicationInfo.loadBanner(pm) } catch (_: Throwable) { null }
                val icon = try { ai.loadIcon(pm) } catch (_: Throwable) { null }
                val label = ri.loadLabel(pm)?.toString() ?: ai.packageName
                map[ai.packageName] = AppEntry(ai.packageName, label, banner, icon)
            }
        }
        val list = map.values.sortedBy { it.label.lowercase() } + tools(ctx)
        cache = list
        return list
    }

    fun find(ctx: Context, pkg: String): AppEntry? = all(ctx).firstOrNull { it.pkg == pkg }

    // ---------- built-in tools (shown like apps, can be pinned to the dock) ----------
    const val TOOL_FILES = "tool.files"
    const val TOOL_CLEAN = "tool.clean"
    const val TOOL_PRAYER = "tool.prayer"
    const val TOOL_AMAZON = "tool.amazon"
    const val TOOL_RADIO = "tool.radio"

    private fun tools(ctx: Context): List<AppEntry> {
        fun icon(res: Int) = ctx.getDrawable(res)?.mutate()?.apply { setTint(Prefs.accent) }
        return listOf(
            AppEntry(TOOL_FILES, T.s("tool_files"), null, icon(R.drawable.ic_folder)),
            AppEntry(TOOL_CLEAN, T.s("tool_clean"), null, icon(R.drawable.ic_clean)),
            AppEntry(TOOL_PRAYER, T.s("tool_prayer"), null, ctx.getDrawable(R.drawable.ic_prayer)),
            AppEntry(TOOL_RADIO, T.s("tool_radio"), null, ctx.getDrawable(R.drawable.radio_logo)),
            AppEntry(TOOL_AMAZON, T.s("tool_amazon"), null, icon(R.drawable.ic_home)),
        )
    }

    private fun launchTool(ctx: Context, pkg: String): Boolean {
        val cls = when (pkg) {
            TOOL_FILES -> FilesActivity::class.java; TOOL_CLEAN -> CleanerActivity::class.java
            TOOL_PRAYER -> PrayerActivity::class.java; TOOL_RADIO -> RadioActivity::class.java; else -> return false
        }
        ctx.startActivity(Intent(ctx, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    /** Opens Amazon's own screen and lets it stay (Appstore, updates) until Ossi is opened again or 30 min pass. */
    fun openAmazon(ctx: Context) {
        HomeWatchService.amazonMode(30 * 60_000L)
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .setClassName(HomeWatchService.AMAZON_HOME, "com.amazon.tv.launcher.ui.HomeActivity_vNext")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(i) } catch (_: Throwable) {
            try { ctx.packageManager.getLaunchIntentForPackage(HomeWatchService.AMAZON_HOME)?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } catch (_: Throwable) {}
        }
        Ui.toast(ctx, T.s("amazon_mode_hint"))
    }

    fun launch(ctx: Context, pkg: String) {
        if (pkg == TOOL_AMAZON) { openAmazon(ctx); return }
        if (pkg.startsWith("tool.") && launchTool(ctx, pkg)) return
        val pm = ctx.packageManager
        val i = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
        if (i == null) {
            Toast.makeText(ctx, T.s("app_missing"), Toast.LENGTH_SHORT).show()
            return
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        // The Appstore and Fire TV settings open inside Amazon's launcher: let the user stay there.
        if (pkg == "com.amazon.venezia" || pkg.startsWith("com.amazon.tv.")) HomeWatchService.allowAmazon()
        try { ctx.startActivity(i) } catch (_: Throwable) {
            Toast.makeText(ctx, T.s("app_cant_open"), Toast.LENGTH_SHORT).show()
        }
    }

    /** The device's own settings: Fire TV, Xiaomi / Android TV, Google TV or any Android. */
    fun openSystemSettings(ctx: Context) {
        HomeWatchService.allowAmazon()
        val pm = ctx.packageManager
        val tries = mutableListOf(Intent(Settings.ACTION_SETTINGS))
        for (p in listOf("com.amazon.tv.settings.v2", "com.android.tv.settings", "com.xiaomi.mitv.settings",
                "com.google.android.tv.settings", "com.android.settings")) {
            try { (pm.getLeanbackLaunchIntentForPackage(p) ?: pm.getLaunchIntentForPackage(p))?.let { tries += it } } catch (_: Throwable) { }
        }
        for (i in tries) {
            try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Throwable) { }
        }
        Toast.makeText(ctx, T.s("settings_cant"), Toast.LENGTH_SHORT).show()
    }

    // ---------- pinned apps on the home row ----------

    fun pinned(ctx: Context): MutableList<String> {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = p.getString(KEY_PINNED, null)
        if (raw != null) {
            val list = raw.split('|').filter { it.isNotBlank() }.toMutableList()
            // Once, after the update that brought prayer times: put "Prayer times" in the dock.
            if (!p.getBoolean("prayerPinned", false)) {
                if (TOOL_PRAYER !in list) list.add(minOf(2, list.size), TOOL_PRAYER)
                p.edit().putBoolean("prayerPinned", true).apply()
                savePinned(ctx, list)
            }
            // Once, after the update that brought the radio: the radio right after the prayer times.
            if (!p.getBoolean("radioPinned", false)) {
                if (TOOL_RADIO !in list) {
                    val at = list.indexOf(TOOL_PRAYER)
                    list.add(if (at >= 0) at + 1 else minOf(3, list.size), TOOL_RADIO)
                }
                p.edit().putBoolean("radioPinned", true).apply()
                savePinned(ctx, list)
            }
            return list
        }
        // First start: the default dock.
        val apps = all(ctx)
        val defaults = mutableListOf<String>()
        // Ossi TV (if already installed; otherwise the dock offers to install it), YouTube,
        // prayer times, files, cleaner and the Amazon screen. Everyone can change them later.
        apps.firstOrNull { it.pkg == Matches.OSSI_TV }?.let { defaults += it.pkg }
        apps.firstOrNull { it.pkg.contains("youtube", true) || it.label.contains("youtube", true) }?.let { defaults += it.pkg }
        defaults += listOf(TOOL_PRAYER, TOOL_RADIO, TOOL_FILES, TOOL_CLEAN, TOOL_AMAZON)
        p.edit().putBoolean("prayerPinned", true).putBoolean("radioPinned", true).apply()
        savePinned(ctx, defaults)
        return defaults
    }

    fun savePinned(ctx: Context, list: List<String>) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PINNED, list.joinToString("|")).apply()
        version++
    }

    fun isPinned(ctx: Context, pkg: String) = pinned(ctx).contains(pkg)

    fun togglePin(ctx: Context, pkg: String): Boolean {
        val l = pinned(ctx)
        val nowPinned = if (l.remove(pkg)) false else { l.add(pkg); true }
        savePinned(ctx, l)
        return nowPinned
    }

    /** Bumped whenever the pinned list changes so the home screen knows to rebuild. */
    @Volatile var version = 0
}
