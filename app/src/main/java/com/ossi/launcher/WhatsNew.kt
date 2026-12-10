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
    private const val ID = "2026-12-11"
    private var dlg: Dialog? = null

    private class Note(val icon: Int, val ar: String, val de: String, val en: String)

    private val notes = listOf(
        Note(R.drawable.ic_radio,
            "قسم الراديو: إذاعات كردية بباقات، مع المفضلة والبحث ونقل وحذف المحطات",
            "Radio: kurdische Sender in Paketen, mit Favoriten, Suche, Verschieben und Löschen",
            "Radio: Kurdish stations in packages, with favourites, search, moving and deleting"),
        Note(R.drawable.ic_quran,
            "القرآن الكريم جوّا الراديو: إذاعات القرآن، وقرّاء مشهورين مع كل السور",
            "Der Quran im Radio: Quran-Radios und bekannte Rezitatoren mit allen Suren",
            "The Quran in the radio: Quran radios and well-known reciters with every surah"),
        Note(R.drawable.ic_home,
            "بطاقة الراديو بالواجهة: ⏯ بالنص، ◀ ▶ بيقلّبوا المحطة، وOK مطوّل لاختيار الباقة",
            "Radio-Karte auf der Startseite: ⏯ in der Mitte, ◀ ▶ wechseln den Sender, OK lange für die Pakete",
            "Radio card on the home screen: ⏯ in the middle, ◀ ▶ change the station, hold OK for the packages"),
        Note(R.drawable.ic_moon,
            "الراديو بيضل شغّال مع شاشة التوقف، وبيوقف لحالو لما تفتح تطبيق تاني أو وقت الأذان",
            "Das Radio läuft mit dem Bildschirmschoner weiter und stoppt bei einer anderen App oder zum Adhan",
            "The radio keeps playing with the screensaver and stops for another app or the adhan"),
        Note(R.drawable.ic_timer,
            "نوم الفاير ستيك صار إلك تختارو (بالنظام)، وما بينام وقت الراديو شغّال",
            "Ruhezustand des Fire TV selbst wählen (System) – er schläft nicht, solange das Radio läuft",
            "Choose when the Fire TV sleeps (System) – it doesn't sleep while the radio plays"),
        Note(R.drawable.ic_apps,
            "الدرج: ◀ ▶ بيضلّوا جوّا الدرج، وما بتطلع لفوق إلا بـ ⬆",
            "Leiste: ◀ ▶ bleiben in der Leiste, nach oben nur mit ⬆",
            "Dock: ◀ ▶ stay in the dock, up only with ⬆"),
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
