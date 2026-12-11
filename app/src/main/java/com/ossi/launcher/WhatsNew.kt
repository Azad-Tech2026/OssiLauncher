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
    private const val ID = "2026-12-12"
    private var dlg: Dialog? = null

    private class Note(val icon: Int, val ar: String, val de: String, val en: String)

    private val notes = listOf(
        Note(R.drawable.ic_flag,
            "الباقات: إذاعات كوردستان (وجوّاها الدول)، إذاعات ألمانية، إذاعات عربية",
            "Pakete: Kurdistan-Radios (mit den Ländern), deutsche und arabische Radios",
            "Packages: Kurdistan radios (with the countries), German and Arabic radios"),
        Note(R.drawable.ic_mic,
            "القرّاء صاروا بنافذة البطاقة كمان، وفيها OK مطوّل: نقل · مفضلة · حذف",
            "Rezitatoren jetzt auch im Karten-Fenster, OK lange: verschieben · Favorit · löschen",
            "Reciters in the card window too; hold OK: move · favourite · delete"),
        Note(R.drawable.ic_radio,
            "محطة ما اشتغلت؟ الراديو بيدوّر لحالو على رابط تاني وبيحفظو",
            "Ein Sender läuft nicht? Das Radio sucht selbst einen anderen Link und merkt ihn sich",
            "A station doesn't play? The radio looks for another link by itself and keeps it"),
        Note(R.drawable.ic_heart,
            "الإذاعة المفضلة من الإعدادات بتنضاف للمفضلة",
            "Der Lieblingssender aus den Einstellungen kommt zu den Favoriten",
            "The favourite radio from the settings joins the favourites"),
        Note(R.drawable.ic_timer,
            "نوم الفاير ستيك: نافذة أصغر بـ 4 خيارات، وبطاقة المباريات بتتبدّل كل 5 / 8 / 10 ثواني",
            "Fire TV Ruhezustand: kleines Fenster mit 4 Optionen; die Spiele wechseln wieder alle 5 / 8 / 10 s",
            "Fire TV sleep: small window with 4 choices; the matches turn every 5 / 8 / 10 s again"),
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
