package com.ossi.launcher

import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.concurrent.thread

/**
 * File manager: storage overview, one-click "delete old APK files", and a simple folder browser
 * (OK on a folder opens it, OK on a file offers delete). Needs "All files access" once via ADB.
 */
class FilesActivity : ToolActivity() {

    private val root: File = Environment.getExternalStorageDirectory()
    private var dir: File = root

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupPage(T.s("tool_files"), R.drawable.ic_folder)
        savedInstanceState?.getString("dir")?.let { dir = File(it) }
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("dir", dir.absolutePath) }

    override fun onResume() { super.onResume(); show(dir) }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (dir != root && dir.parentFile != null) show(dir.parentFile!!) else super.onBackPressed()
    }

    private fun allowed(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else true

    private fun show(d: File) {
        dir = d
        body.removeAllViews()
        val st = StatFs(root.absolutePath)
        val total = st.totalBytes; val free = st.availableBytes
        usageBar(T.f("f_storage", size(free), size(total)), 1f - free.toFloat() / total.coerceAtLeast(1))

        if (!allowed()) {
            permissionNote("appops set $packageName MANAGE_EXTERNAL_STORAGE allow")
            return
        }

        val apkBtn = row("", T.s("f_apk_btn"), "") { cleanApks() }

        section(d.absolutePath.removePrefix(root.absolutePath).ifEmpty { "/" })
        if (d != root) row("⬆", T.s("f_up")) { show(d.parentFile ?: root) }

        val items = (d.listFiles() ?: emptyArray()).sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
        if (items.isEmpty()) row("", T.s("f_empty"))
        val fmt = SimpleDateFormat("dd.MM.yyyy", T.locale())
        for (f in items.take(400)) {
            if (f.isDirectory) {
                val n = f.list()?.size ?: 0
                row("📁", f.name, T.f("f_items", n)) { show(f) }
            } else {
                val e = emoji(f.name)
                row(e, f.name, size(f.length()) + "  ·  " + fmt.format(Date(f.lastModified()))) { fileMenu(f) }
            }
        }
        scroll.scrollTo(0, 0)
        apkBtn.post { apkBtn.requestFocus() }
    }

    private fun emoji(name: String): String {
        val n = name.lowercase()
        return when {
            n.endsWith(".apk") -> "📦"
            n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") -> "🖼"
            n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".ts") -> "🎬"
            n.endsWith(".mp3") || n.endsWith(".m4a") -> "🎵"
            n.endsWith(".zip") -> "🗜"
            else -> "📄"
        }
    }

    private fun fileMenu(f: File) {
        Chooser.show(this, T.f("f_del_q", f.name), listOf(T.s("f_delete"), T.s("cancel"))) { which ->
            if (which == 0) {
                if (f.delete()) Ui.toast(this, T.f("f_deleted", f.name))
                show(dir)
            }
        }
    }

    /** Finds every .apk on the storage (except Android/), then asks once and deletes them all. */
    private fun cleanApks() {
        Ui.toast(this, T.s("f_scanning"))
        thread {
            val found = ArrayList<File>()
            fun walk(d: File, depth: Int) {
                if (depth > 6) return
                for (f in d.listFiles() ?: return) {
                    if (f.isDirectory) { if (!(depth == 0 && f.name == "Android")) walk(f, depth + 1) }
                    else if (f.name.endsWith(".apk", true)) found += f
                }
            }
            walk(root, 0)
            val bytes = found.sumOf { it.length() }
            main.post {
                if (found.isEmpty()) { Ui.toast(this, T.s("f_apk_none")); return@post }
                Chooser.show(this, T.f("f_apk_found", found.size, size(bytes)), listOf(T.s("f_delete"), T.s("cancel"))) { which ->
                    if (which != 0) return@show
                    val n = found.count { it.delete() }
                    Ui.toast(this, T.f("f_deleted", "$n × APK  (${size(bytes)})"))
                    show(dir)
                }
            }
        }
    }
}
