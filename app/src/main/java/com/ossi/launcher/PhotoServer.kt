package com.ossi.launcher

import android.content.Context
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

/**
 * Tiny LAN web server that only runs while the Photos screen is open.
 * The phone opens http://<fire-stick-ip>:8765, the page shrinks photos in the
 * phone's browser and uploads them one by one (raw JPEG body, no multipart).
 */
class PhotoServer(private val ctx: Context, private val onChange: () -> Unit, private val onVisit: (String) -> Unit = {}) {
    private var server: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(3)
    @Volatile private var running = false

    /**
     * Starts listening (tries a few ports if one is busy) and reports the port that works,
     * or null + the error, on a background thread.
     */
    fun start(onStatus: (Int?, String?) -> Unit) {
        if (running) return
        running = true
        Thread {
            var sock: ServerSocket? = null
            var err: String? = null
            for (p in PORT..PORT + 5) {
                try {
                    sock = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(p)) }
                    break
                } catch (e: Throwable) { err = e.message ?: e.toString() }
            }
            val s = sock
            if (s == null) { running = false; onStatus(null, err); return@Thread }
            server = s
            if (!running) { try { s.close() } catch (_: Throwable) {}; return@Thread }
            onStatus(s.localPort, null)
            while (running) {
                try {
                    val c = s.accept()
                    pool.execute { handle(c) }
                } catch (_: Throwable) {
                    if (!running || s.isClosed) break
                }
            }
        }.apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        try { server?.close() } catch (_: Throwable) {}
        pool.shutdownNow()
    }

    private fun readLine(inp: InputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = inp.read()
            if (c < 0) return if (b.size() == 0) null else b.toString("UTF-8")
            if (c == '\n'.code) break
            if (c != '\r'.code) b.write(c)
            if (b.size() > 8192) return null
        }
        return b.toString("UTF-8")
    }

    private fun handle(sock: Socket) {
        sock.use { s ->
            try {
                s.soTimeout = 30000
                onVisit(s.inetAddress?.hostAddress ?: "?")
                val inp = BufferedInputStream(s.getInputStream())
                val out = s.getOutputStream()
                val reqLine = readLine(inp) ?: return
                val parts = reqLine.split(' ')
                if (parts.size < 2) return
                val method = parts[0]
                val target = parts[1]
                var len = 0
                while (true) {
                    val h = readLine(inp) ?: break
                    if (h.isEmpty()) break
                    val i = h.indexOf(':')
                    if (i > 0 && h.substring(0, i).trim().equals("content-length", true))
                        len = h.substring(i + 1).trim().toIntOrNull() ?: 0
                }
                val path = target.substringBefore('?')
                val query = parseQuery(target.substringAfter('?', ""))

                when {
                    method == "GET" && path == "/" -> send(out, 200, "text/html; charset=utf-8", page().toByteArray())
                    method == "GET" && path == "/list" -> send(out, 200, "application/json", listJson().toByteArray())
                    method == "GET" && path == "/img" -> {
                        val n = Photos.safeName(query["n"])
                        val f = if (n == null) null else File(Photos.dir(ctx), n)
                        if (f != null && f.isFile) sendFile(out, f) else send(out, 404, "text/plain", "no".toByteArray())
                    }
                    method == "POST" && path == "/upload" -> {
                        if (len <= 0 || len > MAX_UPLOAD) { send(out, 413, "text/plain", "too big".toByteArray()); return }
                        val name = "p_" + System.currentTimeMillis() + "_" + (1000..9999).random() + ".jpg"
                        val tmp = File(Photos.dir(ctx), "$name.part")
                        tmp.outputStream().use { fo ->
                            val buf = ByteArray(64 * 1024)
                            var left = len
                            while (left > 0) {
                                val r = inp.read(buf, 0, minOf(buf.size, left))
                                if (r < 0) break
                                fo.write(buf, 0, r); left -= r
                            }
                            if (left != 0) { tmp.delete(); send(out, 400, "text/plain", "short".toByteArray()); return }
                        }
                        tmp.renameTo(File(Photos.dir(ctx), name))
                        onChange()
                        send(out, 200, "application/json", "{\"ok\":true}".toByteArray())
                    }
                    method == "POST" && path == "/delete" -> {
                        val n = Photos.safeName(query["n"])
                        if (n != null) File(Photos.dir(ctx), n).delete()
                        onChange()
                        send(out, 200, "application/json", "{\"ok\":true}".toByteArray())
                    }
                    method == "POST" && path == "/interval" -> {
                        query["s"]?.toIntOrNull()?.let { Photos.setIntervalSec(ctx, it) }
                        onChange()
                        send(out, 200, "application/json", "{\"ok\":true}".toByteArray())
                    }
                    else -> send(out, 404, "text/plain", "not found".toByteArray())
                }
            } catch (_: Throwable) { }
        }
    }

    private fun parseQuery(q: String): Map<String, String> =
        q.split('&').filter { it.contains('=') }.associate {
            val k = it.substringBefore('='); val v = it.substringAfter('=')
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }

    private fun listJson(): String {
        val names = Photos.list(ctx).joinToString(",") { "\"" + it.name + "\"" }
        return "{\"photos\":[$names],\"interval\":${Photos.intervalSec(ctx)}}"
    }

    private fun send(out: OutputStream, code: Int, type: String, body: ByteArray) {
        val status = when (code) { 200 -> "OK"; 404 -> "Not Found"; 413 -> "Too Large"; else -> "Bad Request" }
        out.write(("HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
        out.write(body)
        out.flush()
    }

    private fun sendFile(out: OutputStream, f: File) {
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nContent-Length: ${f.length()}\r\n" +
                "Cache-Control: max-age=86400\r\nConnection: close\r\n\r\n").toByteArray())
        f.inputStream().use { it.copyTo(out, 64 * 1024) }
        out.flush()
    }

    private fun page(): String = PAGE
        .replace("__LANG__", Prefs.lang)
        .replace("__DIR__", if (Prefs.rtl) "rtl" else "ltr")
        .replace("__T__", T.pageJson())

    companion object {
        const val PORT = 8765
        private const val MAX_UPLOAD = 20 * 1024 * 1024

        private val PAGE = """
<!doctype html><html lang="__LANG__" dir="__DIR__"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Ossi Launcher</title>
<style>
body{margin:0;font-family:system-ui,sans-serif;background:#0b1020;color:#fff}
header{padding:20px 16px;background:linear-gradient(135deg,#00e5ff33,#ff2bd633)}
h1{margin:0;font-size:22px}p{margin:6px 0 0;opacity:.8}
.box{padding:16px}
label.btn{display:block;text-align:center;padding:18px;border-radius:14px;background:linear-gradient(135deg,#00b8d4,#d500c8);font-size:18px;font-weight:700}
input[type=file]{display:none}
#status{margin:12px 0;min-height:22px}
.row{display:flex;gap:10px;align-items:center;margin:14px 0}
select{flex:1;padding:12px;border-radius:10px;background:#1a1d26;color:#fff;border:1px solid #333;font-size:16px}
.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:8px}
.item{position:relative;border-radius:10px;overflow:hidden;aspect-ratio:16/9;background:#1a1d26}
.item img{width:100%;height:100%;object-fit:cover}
.item button{position:absolute;top:6px;inset-inline-end:6px;border:0;border-radius:50%;width:32px;height:32px;background:#000a;color:#fff;font-size:18px}
</style></head><body>
<header><h1 id="t1"></h1><p id="t2"></p></header>
<div class="box">
<label class="btn"><span id="t3"></span><input id="f" type="file" accept="image/*" multiple></label>
<div id="status"></div>
<div class="row"><span id="t4"></span><select id="iv"></select></div>
<div class="grid" id="g"></div>
</div>
<script>
const T=__T__;const fm=(s,a,b)=>s.replace('%1',a).replace('%2',b);
document.getElementById('t1').textContent=T.p_title;document.getElementById('t2').textContent=T.p_sub;
document.getElementById('t3').textContent=T.p_pick;document.getElementById('t4').textContent=T.p_every;
const st=document.getElementById('status'),g=document.getElementById('g'),iv=document.getElementById('iv');
[10,20,30,60,300].forEach(v=>{const o=document.createElement('option');o.value=v;o.textContent=v<60?T.sec.replace('%d',v):T.min.replace('%d',v/60);iv.appendChild(o);});
async function load(){const r=await fetch('/list');const j=await r.json();iv.value=String(j.interval);
g.innerHTML='';j.photos.slice().reverse().forEach(n=>{const d=document.createElement('div');d.className='item';
d.innerHTML='<img loading="lazy" src="/img?n='+n+'"><button>✕</button>';
d.querySelector('button').onclick=async()=>{if(!confirm(T.p_del))return;await fetch('/delete?n='+n,{method:'POST'});load();};g.appendChild(d);});
if(!j.photos.length)g.innerHTML='<p>'+T.p_none+'</p>';}
iv.onchange=()=>fetch('/interval?s='+iv.value,{method:'POST'});
function shrink(file){return new Promise((ok,bad)=>{const u=URL.createObjectURL(file);const im=new Image();
im.onload=()=>{const W=1920,H=1080;let s=Math.min(1,Math.max(W/im.width,H/im.height));if(s*im.width>3000)s=3000/im.width;
const c=document.createElement('canvas');c.width=Math.round(im.width*s);c.height=Math.round(im.height*s);
c.getContext('2d').drawImage(im,0,0,c.width,c.height);URL.revokeObjectURL(u);c.toBlob(b=>b?ok(b):bad(),'image/jpeg',0.86);};
im.onerror=bad;im.src=u;});}
document.getElementById('f').onchange=async e=>{const fs=[...e.target.files];let i=0;
for(const f of fs){i++;st.textContent=fm(T.p_up,i,fs.length);
try{const b=await shrink(f);const r=await fetch('/upload',{method:'POST',body:b});if(!r.ok)throw 0;}catch(x){st.textContent=fm(T.p_err,i,'');}}
st.textContent=fm(T.p_done,fs.length,'');e.target.value='';load();};
load();
</script></body></html>
"""
    }
}
