package com.ossi.launcher

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Photos over the internet (works from anywhere, no local network needed).
 * The phone page (GitHub Pages) encrypts each photo with this TV's own key and posts it to a
 * private ntfy.sh topic; the TV polls the topic, downloads, decrypts and saves the photo.
 * The key never leaves the QR code / link (it is in the URL #fragment, not sent to any server).
 */
object PhotoCloud {
    const val PAGE = "https://azadiapk-tech.github.io/ossi-launcher/"
    private const val NTFY = "https://ntfy.sh/"

    private fun sp(ctx: Context) = ctx.getSharedPreferences("ossi", Context.MODE_PRIVATE)

    private fun rnd(n: Int): ByteArray = ByteArray(n).also { SecureRandom().nextBytes(it) }
    private fun b64u(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    /** Creates the private topic + key once. */
    private fun ensure(ctx: Context) {
        val p = sp(ctx)
        if (p.getString("cloudTopic", null) != null) return
        val topic = "ossi-" + b64u(rnd(15)).replace("-", "x").replace("_", "y")
        p.edit().putString("cloudTopic", topic).putString("cloudKey", b64u(rnd(32)))
            .putString("cloudSince", (System.currentTimeMillis() / 1000).toString()).apply()
    }

    /** New topic + key (old link stops working). */
    fun reset(ctx: Context) {
        sp(ctx).edit().remove("cloudTopic").remove("cloudKey").apply()
        ensure(ctx)
    }

    fun link(ctx: Context): String {
        ensure(ctx)
        val p = sp(ctx)
        return PAGE + "#t=" + p.getString("cloudTopic", "") + "&k=" + p.getString("cloudKey", "") + "&l=" + Prefs.lang
    }

    /** Fetches new photos (blocking; call from a background thread). Returns how many were saved. */
    fun pollOnce(ctx: Context): Int {
        ensure(ctx)
        val p = sp(ctx)
        val topic = p.getString("cloudTopic", null) ?: return 0
        val key = Base64.decode(p.getString("cloudKey", ""), Base64.URL_SAFE)
        val since = p.getString("cloudSince", "12h") ?: "12h"
        var saved = 0
        val c = open("$NTFY$topic/json?poll=1&since=$since")
        var lastId: String? = null
        try {
            if (c.responseCode != 200) return 0
            c.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.isBlank()) continue
                    val j = try { JSONObject(line) } catch (_: Throwable) { continue }
                    if (j.optString("event") != "message") continue
                    lastId = j.optString("id", lastId)
                    val att = j.optJSONObject("attachment") ?: continue
                    val url = att.optString("url"); if (url.isBlank()) continue
                    if (att.optLong("size", 0) > 25_000_000) continue
                    try {
                        val data = download(url)
                        val jpg = decrypt(data, key)
                        val f = File(Photos.dir(ctx), "p_" + System.currentTimeMillis() + "_" + (1000..9999).random() + ".jpg")
                        f.writeBytes(jpg)
                        saved++
                    } catch (_: Throwable) { /* wrong key / expired: skip */ }
                }
            }
        } finally { c.disconnect() }
        lastId?.let { p.edit().putString("cloudSince", it).apply() }
        return saved
    }

    private fun open(u: String) = (URL(u).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10000; readTimeout = 20000; useCaches = false
    }

    private fun download(u: String): ByteArray {
        var url = u
        for (hop in 0 until 5) {
            val c = open(url).apply { instanceFollowRedirects = false }
            val code = c.responseCode
            if (code in 300..399) { url = c.getHeaderField("Location"); c.disconnect(); continue }
            if (code != 200) { c.disconnect(); throw Exception("HTTP $code") }
            return c.inputStream.use { it.readBytes() }.also { c.disconnect() }
        }
        throw Exception("redirects")
    }

    /** Body = 12-byte IV + AES-GCM ciphertext (with 16-byte tag), as made by WebCrypto. */
    private fun decrypt(data: ByteArray, key: ByteArray): ByteArray {
        val iv = data.copyOfRange(0, 12)
        val ct = data.copyOfRange(12, data.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return cipher.doFinal(ct)
    }
}
