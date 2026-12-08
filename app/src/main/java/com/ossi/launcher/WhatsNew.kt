package com.ossi.launcher

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

/**
 * "What's new" once after an update: a card with this version's new features.
 * OK or Back closes it for good (until the next version with new notes).
 * A fresh install doesn't show it.
 */
object WhatsNew {
    /** Change this (and [notes]) for every release that should show "what's new". */
    private const val ID = "2026-12-08"
    private var dlg: Dialog? = null

    private class Note(val icon: Int, val ar: String, val de: String, val en: String)

    private val notes = listOf(
        Note(R.drawable.ic_moon,
            "شاشة التوقف: بعد شوي بدون أزرار، بتبين صورك مع الساعة والتاريخ والطقس بس (⏪⏩ بيقلّبوا الصور)",
            "Bildschirmschoner: nach kurzer Zeit ohne Tasten nur deine Fotos mit Uhr, Datum und Wetter (⏪⏩ blättern die Fotos)",
            "Screensaver: after a while without buttons, only your photos with clock, date and weather (⏪⏩ flip the photos)"),
        Note(R.drawable.ic_tv,
            "قسم تلفزيونات شاومي و Android TV: تفعيل اللانشر وزر Home بكبسة",
            "Bereich für Xiaomi & Android TV: Launcher und Home-Taste mit einem Knopf aktivieren",
            "Xiaomi & Android TV section: activate the launcher and the Home button with one button"),
        Note(R.drawable.ic_photo,
            "تغيير شعار اللانشر من الموبايل عبر الباركود",
            "Launcher-Logo vom Handy per QR-Code ändern",
            "Change the launcher logo from your phone via QR code"),
        Note(R.drawable.ic_apps,
            "حجم الأيقونات والدرج صار يشتغل، ومعو حجم «كبير جداً»",
            "Größe von Icons & Leiste funktioniert jetzt, auch „Sehr groß“",
            "Icon & dock size now works, including “Extra large”"),
        Note(R.drawable.ic_tune,
            "التنقل بالإعدادات صار ثابت جوّا القسم",
            "In den Einstellungen bleibt die Auswahl jetzt im Bereich",
            "In the settings the focus now stays inside the section"),
        Note(R.drawable.ic_settings,
            "«إعدادات التلفزيون الأصلية» بتفتح على الفاير ستيك وكل أجهزة أندرويد",
            "„Original-TV-Einstellungen“ öffnen sich auf Fire TV und jedem Android-Gerät",
            "“Original TV settings” open on Fire TV and every Android device"),
    )

    /** Called when the home screen shows; shows the card once per new version (not after a fresh install). */
    fun maybeShow(act: Activity) {
        if (dlg != null || act.isFinishing) return
        val p = act.getSharedPreferences("ossi", Context.MODE_PRIVATE)
        if (p.getString("seenNotes", null) == ID) return
        val fresh = try {
            val i = act.packageManager.getPackageInfo(act.packageName, 0)
            i.firstInstallTime == i.lastUpdateTime
        } catch (_: Throwable) { false }
        if (fresh) { p.edit().putString("seenNotes", ID).apply(); return }
        show(act) { p.edit().putString("seenNotes", ID).apply() }
    }

    private fun show(act: Activity, onClosed: () -> Unit) {
        fun dp(v: Float) = Ui.dp(act, v)
        val lang = Prefs.lang
        val d = Dialog(act)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF1A2140.toInt(), 0xFF0E1328.toInt())).apply {
                cornerRadius = dp(26f).toFloat(); setStroke(dp(2f), Ui.accent)
            }
            setPadding(dp(30f), dp(22f), dp(30f), dp(20f))
            clipChildren = false; clipToPadding = false
        }
        Ui.direction(card)
        card.addView(Ui.text(act, T.f("wn_title", Updater.installedName(act)), 23f, bold = true).apply {
            setPadding(dp(4f), 0, dp(4f), dp(12f))
        })
        for (n in notes) {
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f), dp(7f), dp(12f), dp(7f))
                background = GradientDrawable().apply { cornerRadius = dp(14f).toFloat(); setColor(0x12FFFFFF) }
            }
            val plate = FrameLayout(act).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor((Ui.accent and 0x00FFFFFF) or 0x33000000) }
            }
            plate.addView(ImageView(act).apply { setImageResource(n.icon); imageTintList = android.content.res.ColorStateList.valueOf(Ui.accent) },
                FrameLayout.LayoutParams(dp(18f), dp(18f), Gravity.CENTER))
            row.addView(plate, LinearLayout.LayoutParams(dp(32f), dp(32f)).apply { marginEnd = dp(14f) })
            val text = when (lang) { "de" -> n.de; "en" -> n.en; else -> n.ar }
            row.addView(Ui.text(act, text, 15f), LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5f) })
        }
        val ok = Ui.heroButton(act, T.s("wn_ok")) { d.dismiss() }
        card.addView(ok, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14f); gravity = Gravity.CENTER_HORIZONTAL })
        d.setContentView(card)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(dp(640f), ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.7f)
        }
        d.setOnShowListener { ok.requestFocus() }
        d.setOnDismissListener { dlg = null; onClosed() }   // OK and Back both close it for good
        dlg = d
        d.show()
    }

    /** The home screen is rebuilt / closed while the card shows: take it away, it comes back (not seen yet). */
    fun close() {
        val d = dlg ?: return
        dlg = null
        d.setOnDismissListener(null)
        try { d.dismiss() } catch (_: Throwable) { }
    }
}
