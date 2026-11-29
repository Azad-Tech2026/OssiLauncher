package com.ossi.launcher

import java.util.Locale

/** Translations: Arabic (default), German, English. */
object T {
    fun s(key: String): String = (all[Prefs.lang] ?: ar)[key] ?: ar[key] ?: key
    fun f(key: String, vararg args: Any): String = String.format(locale(), s(key), *args)

    fun locale(): Locale = when (Prefs.lang) {
        "de" -> Locale.GERMANY
        "en" -> Locale.UK
        else -> Locale.forLanguageTag("ar-SY-u-nu-latn")
    }

    private val ar = mapOf(
        "ls_hint2" to "◀ ▶ لتغيير القيمة · رجوع للتبويبات", "move_hint" to "◀ ▶ لتحريك التطبيق · OK للتثبيت",
        "uninstall" to "إلغاء التثبيت", "remove_dock" to "إزالة من الشريط",
        "srv_ok" to "✓ جاهز لاستقبال الصور", "srv_err" to "✗ ما قدرت شغّل خدمة الصور: %s",
        "srv_tip" to "إذا الموبايل قال الموقع مو متاح: اكتب العنوان كامل مع http:// وتأكد إنو الموبايل على الواي فاي مو على بيانات الجوال.",
        "my_apps" to "تطبيقاتي", "photos" to "صوري", "wifi" to "واي فاي", "settings" to "الإعدادات",
        "update_new" to "تحديث جديد", "update_dl" to "عم ينزل %d%%", "update_dl0" to "عم ينزل…", "update_install" to "ثبّت التحديث",
        "tagline" to "صورك وتطبيقاتك المفضّلة بمكان واحد.", "open_app" to "▶  افتح %s",
        "morning" to "صباح الخير", "afternoon" to "مساء الخير", "evening" to "مساء الخير",
        "add_app" to "إضافة تطبيق", "move_fwd" to "تقديم", "move_back" to "تأخير", "remove_home" to "إزالة من الرئيسية",
        "not_installed" to "%s مو منزّل", "app_missing" to "التطبيق غير موجود", "app_cant_open" to "ما قدرت افتح التطبيق",
        "settings_cant" to "ما قدرت افتح الإعدادات",
        "update_title" to "تحديث Ossi Launcher",
        "update_msg" to "في نسخة جديدة: %1\$s\nالنسخة الحالية: %2\$s\n\nبدك تنزّلها وتثبّتها هلق؟",
        "update_yes" to "تحديث", "later" to "بعدين", "update_none" to "عندك آخر نسخة",
        "update_fail" to "ما قدرت نزّل التحديث، جرّب كمان مرة",
        "update_perm" to "اسمح لـ Ossi Launcher بتثبيت التطبيقات، وبعدين اضغط تحديث كمان مرة",
        "installer_fail" to "ما قدرت افتح المثبّت",
        "all_apps" to "كل التطبيقات", "pick_hint" to "OK لإضافة التطبيق للشريط تحت أو شيلو (✓ = موجود) · رجوع لما تخلص",
        "all_apps_hint" to "OK للفتح · ضغطة طويلة على OK أو زر ☰ للإضافة/الإزالة من الرئيسية",
        "pinned_added" to "انضاف للرئيسية: %s", "pinned_removed" to "انشال من الرئيسية: %s",
        "photos_title" to "صور الشاشة الرئيسية", "photos_open" to "افتح هالعنوان بمتصفح الموبايل (لازم يكون على نفس الواي فاي):",
        "no_wifi" to "ما في اتصال واي فاي", "photos_count" to "عدد الصور: %1\$d · التبديل كل %2\$d ثانية",
        "photos_hint" to "من الموبايل بتقدر تضيف صور، تحذفها، وتختار كل قديش تتبدّل.\nاضغط رجوع لما تخلص.",
        // settings
        "ls_title" to "إعدادات اللانشر", "ls_hint" to "OK أو ◀ ▶ لتغيير القيمة",
        "sec_general" to "عام", "sec_clock" to "الساعة", "sec_theme" to "الثيم والشكل", "sec_home" to "الشاشة الرئيسية",
        "sec_photos" to "الصور", "sec_system" to "النظام",
        "o_lang" to "اللغة", "o_font" to "الخط", "o_text" to "حجم الخط",
        "o_c24" to "صيغة الساعة", "o_csec" to "الثواني", "o_csize" to "حجم الساعة", "o_date" to "التاريخ", "o_cpos" to "مكان الساعة",
        "o_accent" to "لون التمييز", "o_bg" to "الخلفية (بدون صور)", "o_istyle" to "شكل الأيقونات", "o_isize" to "حجم الأيقونات", "o_labels" to "أسماء التطبيقات",
        "o_greet" to "التحية", "o_name" to "اسمك بالتحية", "o_hero" to "زر فتح Ossi TV",
        "o_interval" to "تبديل الصورة كل", "o_order" to "ترتيب الصور", "o_motion" to "حركة الصور", "o_dim" to "تعتيم الصورة",
        "o_home" to "زر Home", "o_boot" to "التشغيل مع الجهاز", "o_sys" to "إعدادات الفاير ستيك", "o_upd" to "التحقق من التحديثات", "o_ver" to "النسخة",
        "v_on" to "إظهار", "v_off" to "إخفاء", "v_yes" to "نعم", "v_no" to "لا",
        "v_24" to "24 ساعة", "v_12" to "12 ساعة", "v_small" to "صغير", "v_medium" to "متوسط", "v_large" to "كبير",
        "v_top" to "بالشريط فوق", "v_center" to "كبيرة بالنص",
        "v_system" to "افتراضي", "v_light" to "رفيع", "v_mediumf" to "عريض شوي", "v_condensed" to "مضغوط", "v_serif" to "Serif", "v_mono" to "Mono",
        "v_tajawal" to "تجوّل", "v_almarai" to "المراعي", "v_amiri" to "أميري",
        "v_cyan" to "سماوي نيون", "v_gold" to "ذهبي", "v_green" to "أخضر", "v_purple" to "بنفسجي", "v_red" to "أحمر", "v_white" to "أبيض",
        "v_night" to "ليل", "v_sunset" to "غروب", "v_ocean" to "بحر", "v_forest" to "غابة", "v_black" to "أسود",
        "v_glass" to "زجاجي", "v_colored" to "ملوّن", "v_plain" to "بدون خلفية",
        "v_seq" to "بالترتيب", "v_random" to "عشوائي", "v_fade" to "تلاشي", "v_zoom" to "تكبير بطيء",
        "v_weak" to "خفيف", "v_strong" to "قوي",
        "v_sec" to "%d ثانية", "v_min" to "%d دقيقة",
        "v_active" to "مفعّل ✓", "v_inactive" to "مو مفعّل", "v_open" to "فتح", "v_check" to "تحقق",
        "v_none" to "—", "name_hint" to "اكتب اسمك", "save" to "حفظ", "cancel" to "إلغاء",
        "inactive_help" to "بيتفعّل مرة وحدة بأوامر ADB (شوف README على GitHub)",
        "font_missing" to "هالخط مو موجود بهالنسخة",
        // phone page
        "p_title" to "صور الشاشة الرئيسية", "p_sub" to "الصور بتتصغّر على الموبايل قبل الرفع، لهيك الرفع سريع.",
        "p_pick" to "➕ اختار صور", "p_every" to "تبديل الصورة كل", "p_up" to "عم ارفع %1 من %2 …", "p_err" to "صار خطأ بالصورة %1",
        "p_done" to "✔ خلصت (%1)", "p_none" to "ما في صور لسا.", "p_del" to "حذف الصورة؟",
    )

    private val de = mapOf(
        "ls_hint2" to "◀ ▶ zum Ändern · Zurück zu den Tabs", "move_hint" to "◀ ▶ zum Verschieben · OK zum Bestätigen",
        "uninstall" to "Deinstallieren", "remove_dock" to "Aus der Leiste entfernen",
        "srv_ok" to "✓ Bereit für Fotos", "srv_err" to "✗ Fotodienst konnte nicht starten: %s",
        "srv_tip" to "Wenn das Handy die Seite nicht öffnet: Adresse komplett mit http:// eingeben und prüfen, dass das Handy im WLAN ist (nicht mobile Daten).",
        "my_apps" to "Meine Apps", "photos" to "Fotos", "wifi" to "WLAN", "settings" to "Einstellungen",
        "update_new" to "Update verfügbar", "update_dl" to "Lädt %d%%", "update_dl0" to "Lädt…", "update_install" to "Update installieren",
        "tagline" to "Deine Fotos und Lieblings-Apps an einem Ort.", "open_app" to "▶  %s öffnen",
        "morning" to "Guten Morgen", "afternoon" to "Guten Tag", "evening" to "Guten Abend",
        "add_app" to "App hinzufügen", "move_fwd" to "Nach vorne", "move_back" to "Nach hinten", "remove_home" to "Vom Startbildschirm entfernen",
        "not_installed" to "%s ist nicht installiert", "app_missing" to "App nicht gefunden", "app_cant_open" to "App konnte nicht geöffnet werden",
        "settings_cant" to "Einstellungen konnten nicht geöffnet werden",
        "update_title" to "Ossi Launcher aktualisieren",
        "update_msg" to "Neue Version: %1\$s\nInstalliert: %2\$s\n\nJetzt herunterladen und installieren?",
        "update_yes" to "Aktualisieren", "later" to "Später", "update_none" to "Du hast die neueste Version",
        "update_fail" to "Update konnte nicht geladen werden, bitte erneut versuchen",
        "update_perm" to "Erlaube Ossi Launcher, Apps zu installieren, und drücke dann erneut auf Update",
        "installer_fail" to "Installer konnte nicht geöffnet werden",
        "all_apps" to "Alle Apps", "pick_hint" to "OK fügt die App unten hinzu oder entfernt sie (✓ = vorhanden) · Zurück, wenn fertig",
        "all_apps_hint" to "OK zum Öffnen · OK lange drücken oder ☰ zum Hinzufügen/Entfernen",
        "pinned_added" to "Zum Startbildschirm hinzugefügt: %s", "pinned_removed" to "Vom Startbildschirm entfernt: %s",
        "photos_title" to "Fotos für den Startbildschirm", "photos_open" to "Öffne diese Adresse im Browser deines Handys (gleiches WLAN):",
        "no_wifi" to "Keine WLAN-Verbindung", "photos_count" to "Fotos: %1\$d · Wechsel alle %2\$d Sekunden",
        "photos_hint" to "Am Handy kannst du Fotos hinzufügen, löschen und die Wechselzeit wählen.\nZurück drücken, wenn du fertig bist.",
        "ls_title" to "Launcher-Einstellungen", "ls_hint" to "OK oder ◀ ▶ zum Ändern",
        "sec_general" to "Allgemein", "sec_clock" to "Uhr", "sec_theme" to "Design", "sec_home" to "Startbildschirm",
        "sec_photos" to "Fotos", "sec_system" to "System",
        "o_lang" to "Sprache", "o_font" to "Schriftart", "o_text" to "Schriftgröße",
        "o_c24" to "Uhrformat", "o_csec" to "Sekunden", "o_csize" to "Uhrgröße", "o_date" to "Datum", "o_cpos" to "Uhr-Position",
        "o_accent" to "Akzentfarbe", "o_bg" to "Hintergrund (ohne Fotos)", "o_istyle" to "Icon-Stil", "o_isize" to "Icon-Größe", "o_labels" to "App-Namen",
        "o_greet" to "Begrüßung", "o_name" to "Dein Name", "o_hero" to "Ossi-TV-Button",
        "o_interval" to "Foto wechseln alle", "o_order" to "Reihenfolge", "o_motion" to "Foto-Effekt", "o_dim" to "Abdunkeln",
        "o_home" to "Home-Taste", "o_boot" to "Start beim Einschalten", "o_sys" to "Fire-TV-Einstellungen", "o_upd" to "Nach Updates suchen", "o_ver" to "Version",
        "v_on" to "Anzeigen", "v_off" to "Ausblenden", "v_yes" to "Ja", "v_no" to "Nein",
        "v_24" to "24 Std.", "v_12" to "12 Std.", "v_small" to "Klein", "v_medium" to "Mittel", "v_large" to "Groß",
        "v_top" to "Oben in der Leiste", "v_center" to "Groß in der Mitte",
        "v_system" to "Standard", "v_light" to "Dünn", "v_mediumf" to "Halbfett", "v_condensed" to "Schmal", "v_serif" to "Serif", "v_mono" to "Mono",
        "v_tajawal" to "Tajawal", "v_almarai" to "Almarai", "v_amiri" to "Amiri",
        "v_cyan" to "Neon-Cyan", "v_gold" to "Gold", "v_green" to "Grün", "v_purple" to "Lila", "v_red" to "Rot", "v_white" to "Weiß",
        "v_night" to "Nacht", "v_sunset" to "Sonnenuntergang", "v_ocean" to "Meer", "v_forest" to "Wald", "v_black" to "Schwarz",
        "v_glass" to "Glas", "v_colored" to "Farbig", "v_plain" to "Ohne Hintergrund",
        "v_seq" to "Der Reihe nach", "v_random" to "Zufällig", "v_fade" to "Überblenden", "v_zoom" to "Langsamer Zoom",
        "v_weak" to "Leicht", "v_strong" to "Stark",
        "v_sec" to "%d Sek.", "v_min" to "%d Min.",
        "v_active" to "Aktiv ✓", "v_inactive" to "Nicht aktiv", "v_open" to "Öffnen", "v_check" to "Prüfen",
        "v_none" to "—", "name_hint" to "Dein Name", "save" to "Speichern", "cancel" to "Abbrechen",
        "inactive_help" to "Wird einmalig per ADB aktiviert (siehe README auf GitHub)",
        "font_missing" to "Diese Schrift ist in dieser Version nicht enthalten",
        "p_title" to "Fotos für den Startbildschirm", "p_sub" to "Fotos werden am Handy verkleinert, daher geht das Hochladen schnell.",
        "p_pick" to "➕ Fotos auswählen", "p_every" to "Foto wechseln alle", "p_up" to "Lade %1 von %2 hoch …", "p_err" to "Fehler bei Foto %1",
        "p_done" to "✔ Fertig (%1)", "p_none" to "Noch keine Fotos.", "p_del" to "Foto löschen?",
    )

    private val en = mapOf(
        "ls_hint2" to "◀ ▶ to change · Back to tabs", "move_hint" to "◀ ▶ to move · OK to confirm",
        "uninstall" to "Uninstall", "remove_dock" to "Remove from dock",
        "srv_ok" to "✓ Ready for photos", "srv_err" to "✗ Couldn't start photo service: %s",
        "srv_tip" to "If your phone can't open the page: type the full address with http:// and make sure the phone is on Wi-Fi, not mobile data.",
        "my_apps" to "My apps", "photos" to "Photos", "wifi" to "Wi-Fi", "settings" to "Settings",
        "update_new" to "Update available", "update_dl" to "Downloading %d%%", "update_dl0" to "Downloading…", "update_install" to "Install update",
        "tagline" to "Your photos and favourite apps in one place.", "open_app" to "▶  Open %s",
        "morning" to "Good morning", "afternoon" to "Good afternoon", "evening" to "Good evening",
        "add_app" to "Add app", "move_fwd" to "Move forward", "move_back" to "Move back", "remove_home" to "Remove from home",
        "not_installed" to "%s is not installed", "app_missing" to "App not found", "app_cant_open" to "Couldn't open the app",
        "settings_cant" to "Couldn't open settings",
        "update_title" to "Update Ossi Launcher",
        "update_msg" to "New version: %1\$s\nInstalled: %2\$s\n\nDownload and install now?",
        "update_yes" to "Update", "later" to "Later", "update_none" to "You have the latest version",
        "update_fail" to "Couldn't download the update, please try again",
        "update_perm" to "Allow Ossi Launcher to install apps, then press Update again",
        "installer_fail" to "Couldn't open the installer",
        "all_apps" to "All apps", "pick_hint" to "OK adds the app to the dock or removes it (✓ = in the dock) · Back when done",
        "all_apps_hint" to "OK to open · long-press OK or ☰ to add/remove from home",
        "pinned_added" to "Added to home: %s", "pinned_removed" to "Removed from home: %s",
        "photos_title" to "Home screen photos", "photos_open" to "Open this address in your phone's browser (same Wi-Fi):",
        "no_wifi" to "No Wi-Fi connection", "photos_count" to "Photos: %1\$d · changes every %2\$d seconds",
        "photos_hint" to "On your phone you can add and delete photos and choose how often they change.\nPress Back when you're done.",
        "ls_title" to "Launcher settings", "ls_hint" to "OK or ◀ ▶ to change",
        "sec_general" to "General", "sec_clock" to "Clock", "sec_theme" to "Theme", "sec_home" to "Home screen",
        "sec_photos" to "Photos", "sec_system" to "System",
        "o_lang" to "Language", "o_font" to "Font", "o_text" to "Text size",
        "o_c24" to "Clock format", "o_csec" to "Seconds", "o_csize" to "Clock size", "o_date" to "Date", "o_cpos" to "Clock position",
        "o_accent" to "Accent colour", "o_bg" to "Background (no photos)", "o_istyle" to "Icon style", "o_isize" to "Icon size", "o_labels" to "App names",
        "o_greet" to "Greeting", "o_name" to "Your name", "o_hero" to "Ossi TV button",
        "o_interval" to "Change photo every", "o_order" to "Photo order", "o_motion" to "Photo effect", "o_dim" to "Dimming",
        "o_home" to "Home button", "o_boot" to "Start on power-up", "o_sys" to "Fire TV settings", "o_upd" to "Check for updates", "o_ver" to "Version",
        "v_on" to "Show", "v_off" to "Hide", "v_yes" to "Yes", "v_no" to "No",
        "v_24" to "24-hour", "v_12" to "12-hour", "v_small" to "Small", "v_medium" to "Medium", "v_large" to "Large",
        "v_top" to "Top bar", "v_center" to "Big in the middle",
        "v_system" to "Default", "v_light" to "Light", "v_mediumf" to "Medium", "v_condensed" to "Condensed", "v_serif" to "Serif", "v_mono" to "Mono",
        "v_tajawal" to "Tajawal", "v_almarai" to "Almarai", "v_amiri" to "Amiri",
        "v_cyan" to "Neon cyan", "v_gold" to "Gold", "v_green" to "Green", "v_purple" to "Purple", "v_red" to "Red", "v_white" to "White",
        "v_night" to "Night", "v_sunset" to "Sunset", "v_ocean" to "Ocean", "v_forest" to "Forest", "v_black" to "Black",
        "v_glass" to "Glass", "v_colored" to "Coloured", "v_plain" to "No background",
        "v_seq" to "In order", "v_random" to "Random", "v_fade" to "Fade", "v_zoom" to "Slow zoom",
        "v_weak" to "Light", "v_strong" to "Strong",
        "v_sec" to "%d sec", "v_min" to "%d min",
        "v_active" to "Active ✓", "v_inactive" to "Not active", "v_open" to "Open", "v_check" to "Check",
        "v_none" to "—", "name_hint" to "Your name", "save" to "Save", "cancel" to "Cancel",
        "inactive_help" to "Enabled once with ADB commands (see README on GitHub)",
        "font_missing" to "This font isn't included in this version",
        "p_title" to "Home screen photos", "p_sub" to "Photos are shrunk on your phone first, so uploading is fast.",
        "p_pick" to "➕ Choose photos", "p_every" to "Change photo every", "p_up" to "Uploading %1 of %2 …", "p_err" to "Error with photo %1",
        "p_done" to "✔ Done (%1)", "p_none" to "No photos yet.", "p_del" to "Delete photo?",
    )

    private val all = mapOf("ar" to ar, "de" to de, "en" to en)

    /** Strings for the phone upload page as a small JSON object. */
    fun pageJson(): String {
        val keys = listOf("p_title", "p_sub", "p_pick", "p_every", "p_up", "p_err", "p_done", "p_none", "p_del")
        val o = org.json.JSONObject()
        for (k in keys) o.put(k, s(k))
        o.put("sec", s("v_sec")); o.put("min", s("v_min"))
        return o.toString()
    }
}
