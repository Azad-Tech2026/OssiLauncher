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
    // Unbounded: browsers open extra "pre-connect" sockets that sit idle; a small fixed pool
    // got blocked by them so the next visit from the same phone never got an answer.
    private val pool = Executors.newCachedThreadPool()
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
                s.soTimeout = 8000   // idle pre-connects are dropped quickly
                s.tcpNoDelay = true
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
                s.soTimeout = 60000
                val path = target.substringBefore('?')
                val query = parseQuery(target.substringAfter('?', ""))

                when {
                    method == "GET" && path == "/" -> send(out, 200, "text/html; charset=utf-8", page().toByteArray())
                    method == "GET" && path == "/list" -> send(out, 200, "application/json", listJson().toByteArray())
                    // ---- launcher logo (Settings → Theme → Launcher logo) ----
                    method == "GET" && path == "/logo" -> send(out, 200, "text/html; charset=utf-8", logoPage().toByteArray())
                    method == "GET" && path == "/logo.png" -> {
                        val f = LogoStore.file(ctx)
                        if (f.isFile) sendFile(out, f, "image/png")
                        else send(out, 200, "image/png", ctx.resources.openRawResource(R.drawable.logo).use { it.readBytes() })
                    }
                    method == "POST" && path == "/logo" -> {
                        // PNG made by the phone page (512×512, transparent corners kept)
                        if (len <= 0 || len > MAX_LOGO) { send(out, 413, "text/plain", "too big".toByteArray()); return }
                        val tmp = File(ctx.filesDir, "logo_custom.part")
                        if (!receive(inp, tmp, len)) { send(out, 400, "text/plain", "short".toByteArray()); return }
                        val ok = try { android.graphics.BitmapFactory.decodeFile(tmp.absolutePath) != null } catch (_: Throwable) { false }
                        if (!ok || !tmp.renameTo(LogoStore.file(ctx))) { tmp.delete(); send(out, 400, "text/plain", "bad".toByteArray()); return }
                        onChange()
                        send(out, 200, "application/json", "{\"ok\":true}".toByteArray())
                    }
                    method == "POST" && path == "/logo_reset" -> {
                        LogoStore.reset(ctx)
                        onChange()
                        send(out, 200, "application/json", "{\"ok\":true}".toByteArray())
                    }
                    method == "GET" && path == "/img" -> {
                        val n = Photos.safeName(query["n"])
                        val f = if (n == null) null else File(Photos.dir(ctx), n)
                        if (f != null && f.isFile) sendFile(out, f) else send(out, 404, "text/plain", "no".toByteArray())
                    }
                    method == "GET" && path == "/orig" -> {
                        // The untouched photo for editing again (older photos: the photo itself).
                        val n = Photos.safeName(query["n"])
                        val o = if (n == null) null else File(Photos.origDir(ctx), n)
                        val f = if (o != null && o.isFile) o else if (n == null) null else File(Photos.dir(ctx), n)
                        if (f != null && f.isFile) sendFile(out, f) else send(out, 404, "text/plain", "no".toByteArray())
                    }
                    method == "GET" && path == "/meta" -> {
                        val n = Photos.safeName(query["n"])
                        val m = if (n == null) null else File(Photos.origDir(ctx), n.removeSuffix(".jpg") + ".json")
                        val hasOrig = n != null && File(Photos.origDir(ctx), n).isFile
                        val body = if (m != null && m.isFile && hasOrig) m.readText() else "{}"
                        send(out, 200, "application/json", body.toByteArray())
                    }
                    method == "POST" && path == "/upload" -> {
                        // Finished 1920×1080 photo. ?old=<name> replaces an edited photo (keeps its place in the order).
                        if (len <= 0 || len > MAX_UPLOAD) { send(out, 413, "text/plain", "too big".toByteArray()); return }
                        val old = Photos.safeName(query["old"])?.takeIf { File(Photos.dir(ctx), it).isFile }
                        val stamp = System.currentTimeMillis()
                        val name = if (old != null) old.removeSuffix(".jpg").replace(Regex("_e\\d+$"), "") + "_e$stamp.jpg"
                                   else "p_" + stamp + "_" + (1000..9999).random() + ".jpg"
                        val tmp = File(Photos.dir(ctx), "$name.part")
                        if (!receive(inp, tmp, len)) { send(out, 400, "text/plain", "short".toByteArray()); return }
                        val od = Photos.origDir(ctx)
                        if (old != null) {
                            // Keep the original: move it to the new name; older photos without one keep the old photo as original.
                            val oldOrig = File(od, old)
                            if (oldOrig.isFile) oldOrig.renameTo(File(od, name)) else File(Photos.dir(ctx), old).renameTo(File(od, name))
                            Photos.delete(ctx, old)
                        }
                        writeMeta(File(od, name.removeSuffix(".jpg") + ".json"), query)
                        tmp.renameTo(File(Photos.dir(ctx), name))
                        onChange()
                        send(out, 200, "application/json", "{\"ok\":true,\"n\":\"$name\"}".toByteArray())
                    }
                    method == "POST" && path == "/orig" -> {
                        // Original (shrunk) photo for a new upload, so it can be edited again later.
                        val n = Photos.safeName(query["n"])
                        if (n == null || !File(Photos.dir(ctx), n).isFile || len <= 0 || len > MAX_UPLOAD) {
                            send(out, 400, "text/plain", "bad".toByteArray()); return
                        }
                        val tmp = File(Photos.origDir(ctx), "$n.part")
                        if (!receive(inp, tmp, len)) { send(out, 400, "text/plain", "short".toByteArray()); return }
                        tmp.renameTo(File(Photos.origDir(ctx), n))
                        send(out, 200, "application/json", "{\"ok\":true}".toByteArray())
                    }
                    method == "POST" && path == "/delete" -> {
                        val n = Photos.safeName(query["n"])
                        if (n != null) Photos.delete(ctx, n)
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

    private fun receive(inp: InputStream, tmp: File, len: Int): Boolean {
        tmp.outputStream().use { fo ->
            val buf = ByteArray(64 * 1024)
            var left = len
            while (left > 0) {
                val r = inp.read(buf, 0, minOf(buf.size, left))
                if (r < 0) break
                fo.write(buf, 0, r); left -= r
            }
            if (left != 0) { tmp.delete(); return false }
        }
        return true
    }

    /** Crop settings from the phone editor: zoom and centre position. Numbers only. */
    private fun writeMeta(f: File, q: Map<String, String>) {
        val z = q["z"]?.toDoubleOrNull() ?: return
        val x = q["x"]?.toDoubleOrNull() ?: return
        val y = q["y"]?.toDoubleOrNull() ?: return
        try { f.writeText("{\"z\":$z,\"x\":$x,\"y\":$y}") } catch (_: Throwable) {}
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

    private fun sendFile(out: OutputStream, f: File, type: String = "image/jpeg") {
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${f.length()}\r\n" +
                "Cache-Control: max-age=86400\r\nConnection: close\r\n\r\n").toByteArray())
        f.inputStream().use { it.copyTo(out, 64 * 1024) }
        out.flush()
    }

    private fun logoPage(): String {
        val t = org.json.JSONObject()
        for (k in listOf("lg_title", "lg_pick", "lg_save", "lg_saved", "lg_reset", "lg_err", "lg_tip", "lg_round", "lg_square", "lg_whole"))
            t.put(k, T.s(k))
        return LOGO_PAGE.replace("__LANG__", Prefs.lang).replace("__DIR__", if (Prefs.rtl) "rtl" else "ltr").replace("__T__", t.toString())
    }

    private fun page(): String = PAGE
        .replace("__LANG__", Prefs.lang)
        .replace("__DIR__", if (Prefs.rtl) "rtl" else "ltr")
        .replace("__T__", T.pageJson())

    companion object {
        const val PORT = 8765
        private const val MAX_UPLOAD = 20 * 1024 * 1024
        private const val MAX_LOGO = 5 * 1024 * 1024

        /** Phone page for the launcher logo: pick a picture, choose whole / round / square, send it as PNG. */
        private val LOGO_PAGE = """
<!doctype html><html lang="__LANG__" dir="__DIR__"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<title>Ossi Launcher</title>
<style>
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
body{margin:0;font-family:system-ui,-apple-system,sans-serif;background:#070b1a;color:#fff;min-height:100vh}
header{padding:20px 16px;background:linear-gradient(135deg,#00e5ff33,#ff2bd633)}
h1{margin:0;font-size:21px}header p{margin:6px 0 0;opacity:.8;font-size:14px}
.box{padding:16px;max-width:520px;margin:0 auto}
.stage{display:flex;gap:14px;align-items:center;justify-content:center;margin:8px 0 18px}
.plate{width:136px;height:136px;border-radius:50%;background:#ffffff12;border:1px solid #ffffff26;display:flex;align-items:center;justify-content:center}
.plate img,.plate canvas{width:112px;height:112px;object-fit:contain}
.arrow{font-size:26px;opacity:.6}
.seg{display:flex;background:#ffffff10;border-radius:16px;padding:4px;margin:0 0 14px}
.seg button{flex:1;border:0;background:transparent;color:#fff;padding:11px;border-radius:12px;font-weight:700;font-size:15px;font-family:inherit}
.seg button.on{background:#b388ff33;box-shadow:inset 0 0 0 2px #b388ff}
.btn{display:block;width:100%;text-align:center;padding:16px;border:0;border-radius:999px;font-size:17px;font-weight:800;font-family:inherit;margin:10px 0;color:#0b1020;background:linear-gradient(135deg,#e0ccff,#b388ff);box-shadow:0 10px 26px #b388ff55}
.btn.ghost{background:#ffffff10;color:#fff;box-shadow:none;border:1px solid #ffffff33}
.btn:disabled{opacity:.45}
.msg{text-align:center;font-weight:700;min-height:24px;margin-top:8px}
input[type=file]{display:none}
</style></head><body>
<header><h1 id="t"></h1><p id="tip"></p></header>
<div class="box">
<div class="stage"><div class="plate"><img id="cur" alt=""></div><div class="arrow" id="ar">&rarr;</div><div class="plate"><canvas id="cv" width="512" height="512"></canvas></div></div>
<div class="seg"><button data-m="whole"></button><button data-m="round"></button><button data-m="square"></button></div>
<label class="btn ghost" for="f" id="pick"></label><input id="f" type="file" accept="image/*">
<button class="btn" id="save" disabled></button>
<button class="btn ghost" id="reset"></button>
<div class="msg" id="msg"></div>
</div>
<script>
var T=__T__;
function g(id){return document.getElementById(id);}
g('t').textContent=T.lg_title;g('tip').textContent=T.lg_tip;g('pick').textContent=T.lg_pick;
g('save').textContent=T.lg_save;g('reset').textContent=T.lg_reset;
if(document.documentElement.dir==='rtl')g('ar').innerHTML='&larr;';
var names={whole:T.lg_whole,round:T.lg_round,square:T.lg_square},mode='whole',img=null;
var segs=document.querySelectorAll('.seg button');
function mark(){for(var i=0;i<segs.length;i++)segs[i].className=segs[i].getAttribute('data-m')===mode?'on':'';}
for(var i=0;i<segs.length;i++){segs[i].textContent=names[segs[i].getAttribute('data-m')];segs[i].onclick=function(){mode=this.getAttribute('data-m');mark();draw();};}
mark();
function loadCur(){g('cur').src='/logo.png?t='+Date.now();}
loadCur();
var cv=g('cv'),cx=cv.getContext('2d');
function draw(){
 cx.clearRect(0,0,512,512);if(!img)return;
 var w=img.naturalWidth,h=img.naturalHeight,s,dw,dh;cx.save();
 if(mode==='whole'){s=Math.min(512/w,512/h);}
 else{cx.beginPath();
  if(mode==='round')cx.arc(256,256,256,0,Math.PI*2);
  else{var r=92;cx.moveTo(r,0);cx.arcTo(512,0,512,512,r);cx.arcTo(512,512,0,512,r);cx.arcTo(0,512,0,0,r);cx.arcTo(0,0,512,0,r);cx.closePath();}
  cx.clip();s=Math.max(512/w,512/h);}
 dw=w*s;dh=h*s;cx.drawImage(img,(512-dw)/2,(512-dh)/2,dw,dh);cx.restore();
}
function say(ok,t){var m=g('msg');m.style.color=ok?'#3ddc84':'#ff5370';m.textContent=t;}
g('f').onchange=function(e){var file=e.target.files[0];if(!file)return;var im=new Image();
 im.onload=function(){img=im;draw();g('save').disabled=false;g('msg').textContent='';};
 im.onerror=function(){say(false,T.lg_err);};im.src=URL.createObjectURL(file);};
g('save').onclick=function(){if(!img)return;g('save').disabled=true;
 cv.toBlob(function(b){fetch('/logo',{method:'POST',body:b}).then(function(r){if(!r.ok)throw 0;say(true,T.lg_saved);loadCur();})
 .catch(function(){say(false,T.lg_err);}).then(function(){g('save').disabled=false;});},'image/png');};
g('reset').onclick=function(){fetch('/logo_reset',{method:'POST'}).then(function(r){if(!r.ok)throw 0;say(true,T.lg_saved);loadCur();})
 .catch(function(){say(false,T.lg_err);});};
</script></body></html>
"""

        private val PAGE = """
<!doctype html><html lang="__LANG__" dir="__DIR__"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<title>Ossi Launcher</title>
<style>
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}body{margin:0;font-family:system-ui,sans-serif;background:#070b1a;color:#fff}
header{padding:20px 16px;background:linear-gradient(135deg,#00e5ff33,#ff2bd633)}
h1{margin:0;font-size:21px}h2{font-size:17px;margin:22px 2px 10px;display:flex;justify-content:space-between;align-items:center}
p{margin:6px 0 0;opacity:.8;font-size:14px}
.box{padding:14px}
.btn{display:block;width:100%;text-align:center;padding:16px;border:0;border-radius:16px;color:#fff;font-size:18px;font-weight:700;font-family:inherit}
.pick{background:#1c2340;border:2px dashed #00e5ff88}
.go{background:linear-gradient(135deg,#00b8d4,#7c4dff,#d500c8);margin-top:12px}
.go:disabled{opacity:.35}
input[type=file]{display:none}
#status{margin:12px 2px;min-height:20px;font-size:15px}
.bar{height:8px;border-radius:4px;background:#ffffff1f;overflow:hidden}.bar i{display:block;height:100%;width:0;background:#00e5ff;transition:width .2s}
.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:8px}
.item{position:relative;border-radius:12px;overflow:hidden;aspect-ratio:16/9;background:#1a1d26}
.item img{width:100%;height:100%;object-fit:cover;display:block}
.item span{position:absolute;bottom:5px;inset-inline-end:6px;background:#000a;border-radius:10px;padding:2px 7px;font-size:12px}
.sel{display:flex;flex-direction:column;gap:14px}
.ed{background:#141a30;border-radius:16px;padding:8px;position:relative}
.frame{position:relative;border-radius:10px;overflow:hidden;outline:2px solid #00e5ff;outline-offset:-2px}
.frame canvas{width:100%;aspect-ratio:16/9;display:block;touch-action:none;background:#000}
.frame b{position:absolute;top:6px;inset-inline-start:8px;font-size:11px;background:#000a;padding:2px 7px;border-radius:8px;font-weight:400;pointer-events:none}
.tools{display:flex;gap:6px;margin-top:8px}
.tools button{flex:1;padding:11px 4px;border-radius:12px;border:1px solid #ffffff33;background:#1c2340;color:#fff;font-size:15px;font-family:inherit}
.tools button.z{flex:0 0 48px;font-size:22px;padding:6px 0}
.tools button.x{flex:0 0 48px;background:#3a1622;border-color:#ff537066}
.hint{font-size:12px;opacity:.65;margin-top:6px}
.ed.ok{outline:2px solid #3ddc84}.ed.bad{outline:2px solid #ff5370}
select{flex:1;width:100%;padding:12px;border-radius:12px;background:#1a1d26;color:#fff;border:1px solid #333;font-size:16px}
.count{font-size:13px;opacity:.7;font-weight:400}
.err{color:#ff5370}.okc{color:#3ddc84}
#modal{position:fixed;inset:0;background:#05081acc;backdrop-filter:blur(6px);display:none;align-items:center;justify-content:center;padding:12px;z-index:5}
#modal .card{width:100%;max-width:560px;background:#0e1328;border-radius:18px;padding:12px;border:1px solid #ffffff22}
#modal h3{margin:4px 4px 10px;font-size:17px}
.acts{display:flex;gap:8px;margin-top:10px}.acts button{flex:1;padding:14px;border-radius:14px;border:0;font-size:16px;font-weight:700;font-family:inherit;color:#fff;background:#252c4a}
.acts .save{background:linear-gradient(135deg,#00b8d4,#7c4dff)}.acts .del{background:#3a1622;flex:0 0 64px}
</style></head><body>
<header><h1 id="t_title"></h1><p id="t_sub"></p></header>
<div class="box">
<label class="btn pick"><span id="t_pick"></span><input id="f" type="file" accept="image/*" multiple></label>
<h2 id="selH" style="display:none"><span id="t_sel"></span><span class="count" id="selN"></span></h2>
<div class="sel" id="sel"></div>
<button class="btn go" id="go" disabled></button>
<div id="status"></div><div class="bar"><i id="pb"></i></div>
<h2><span id="t_on"></span><span class="count" id="tvN"></span></h2>
<p id="t_tap" style="margin:-4px 2px 10px"></p>
<div class="grid" id="g"></div>
<h2><span id="t_every"></span></h2>
<select id="iv"></select>
</div>
<div id="modal"><div class="card"><h3 id="t_edit"></h3><div id="mEd"></div>
<div class="acts"><button class="del" id="mDel">🗑</button><button id="mNo"></button><button class="save" id="mOk"></button></div></div></div>
<script>
const T=__T__;const fm=(s,a,b)=>String(s).replace('%1',a).replace('%2',b);
const ${'$'}=id=>document.getElementById(id);
${'$'}('t_title').textContent=T.p_title;${'$'}('t_sub').textContent=T.p_sub;${'$'}('t_pick').textContent=T.p_pick;
${'$'}('t_sel').textContent=T.p_sel;${'$'}('t_on').textContent=T.p_on;${'$'}('t_every').textContent=T.p_every;
${'$'}('t_tap').textContent=T.p_tap;${'$'}('t_edit').textContent=T.p_edit;${'$'}('mNo').textContent=T.p_cancel;${'$'}('mOk').textContent=T.p_save;
const st=${'$'}('status'),pb=${'$'}('pb'),g=${'$'}('g'),iv=${'$'}('iv'),sel=${'$'}('sel'),go=${'$'}('go');
[1,3,5,10,0].forEach(v=>{const o=document.createElement('option');o.value=v;o.textContent=v?T.sec.replace('%d',v):T.fixed;iv.appendChild(o);});
const W0=1920,H0=1080;
/* Photo state: z = zoom (1 = fills the frame), x/y = photo centre inside the frame (0..1). */
function cover(im){return Math.max(W0/im.width,H0/im.height);}
function minZ(im){return Math.min(W0/im.width,H0/im.height)/cover(im);}
function clamp(c){const im=c.img,k=cover(im)*c.z,w=im.width*k/W0,h=im.height*k/H0;
 c.z=Math.min(5,Math.max(minZ(im),c.z));
 c.x=w>=1?Math.min(w/2,Math.max(1-w/2,c.x)):Math.min(1-w/2,Math.max(w/2,c.x));
 c.y=h>=1?Math.min(h/2,Math.max(1-h/2,c.y)):Math.min(1-h/2,Math.max(h/2,c.y));}
function render(c,cv,W,H){const x=cv.getContext('2d'),im=c.img;cv.width=W;cv.height=H;
 const cv0=Math.max(W/im.width,H/im.height),k=cv0*c.z,w=im.width*k,h=im.height*k;
 if(w<W-1||h<H-1){x.filter='blur('+Math.round(W/45)+'px) brightness(0.55)';x.drawImage(im,(W-im.width*cv0)/2,(H-im.height*cv0)/2,im.width*cv0,im.height*cv0);x.filter='none';}
 x.drawImage(im,c.x*W-w/2,c.y*H-h/2,w,h);}
function defaults(c){c.z=c.img.height>c.img.width*0.9?minZ(c.img):1;c.x=.5;c.y=.5;}
/* Editor: fixed TV frame, drag with one finger, pinch with two, buttons for zoom / whole / fill. */
function editor(c,host,onRemove){const d=document.createElement('div');d.className='ed'+(c.state?' '+c.state:'');
 d.innerHTML='<div class="frame"><canvas></canvas><b>📺 '+T.p_frame+'</b></div><div class="tools"><button class="z" data-a="out">−</button><button class="z" data-a="in">+</button><button data-a="whole">'+T.p_whole+'</button><button data-a="fill">'+T.p_fill+'</button>'+(onRemove?'<button class="x" data-a="x">✕</button>':'')+'</div><div class="hint">'+T.p_drag+'</div>';
 const cv=d.querySelector('canvas');const draw=()=>{clamp(c);render(c,cv,800,450);};draw();
 d.querySelectorAll('.tools button').forEach(b=>b.onclick=()=>{const a=b.dataset.a;
  if(a==='x'){onRemove();return;}if(a==='in')c.z*=1.15;if(a==='out')c.z/=1.15;
  if(a==='whole'){c.z=minZ(c.img);c.x=.5;c.y=.5;}if(a==='fill'){c.z=1;c.x=.5;c.y=.5;}draw();});
 const pts=new Map();let g0=null;
 const snap=()=>{const r=cv.getBoundingClientRect(),p=[...pts.values()];
  if(p.length===1)g0={r,x:p[0].x,y:p[0].y,cx:c.x,cy:c.y,z:c.z,dist:0};
  else if(p.length>=2){const mx=(p[0].x+p[1].x)/2,my=(p[0].y+p[1].y)/2;g0={r,x:mx,y:my,cx:c.x,cy:c.y,z:c.z,dist:Math.hypot(p[0].x-p[1].x,p[0].y-p[1].y)};}};
 cv.onpointerdown=e=>{cv.setPointerCapture(e.pointerId);pts.set(e.pointerId,{x:e.clientX,y:e.clientY});snap();};
 cv.onpointermove=e=>{if(!pts.has(e.pointerId)||!g0)return;pts.set(e.pointerId,{x:e.clientX,y:e.clientY});const p=[...pts.values()],r=g0.r;
  if(p.length===1){c.x=g0.cx+(p[0].x-g0.x)/r.width;c.y=g0.cy+(p[0].y-g0.y)/r.height;}
  else{const mx=(p[0].x+p[1].x)/2,my=(p[0].y+p[1].y)/2,dist=Math.hypot(p[0].x-p[1].x,p[0].y-p[1].y);
   const f=g0.dist>0?dist/g0.dist:1;c.z=g0.z*f;
   const ax=(g0.x-r.left)/r.width,ay=(g0.y-r.top)/r.height;
   c.x=ax+(g0.cx-ax)*f+(mx-g0.x)/r.width;c.y=ay+(g0.cy-ay)*f+(my-g0.y)/r.height;}
  draw();};
 cv.onpointerup=cv.onpointercancel=e=>{pts.delete(e.pointerId);snap();};
 cv.onwheel=e=>{e.preventDefault();c.z*=e.deltaY<0?1.08:1/1.08;draw();};
 host.appendChild(d);return d;}
let chosen=[];
function drawChosen(){sel.innerHTML='';${'$'}('selH').style.display=chosen.length?'flex':'none';${'$'}('selN').textContent=chosen.length;
 chosen.forEach((c,i)=>editor(c,sel,()=>{chosen.splice(i,1);drawChosen();}));
 go.disabled=!chosen.length;go.textContent=fm(T.p_go,chosen.length,'');}
function loadImg(src){return new Promise((ok,bad)=>{const im=new Image();im.onload=()=>ok(im);im.onerror=bad;im.src=src;});}
${'$'}('f').onchange=async e=>{const fs=[...e.target.files];e.target.value='';st.textContent='';pb.style.width='0';
 for(const f of fs){try{const im=await loadImg(URL.createObjectURL(f));const c={img:im};defaults(c);chosen.push(c);}catch(x){}}
 drawChosen();};
function blobOf(cv,q){return new Promise((ok,bad)=>cv.toBlob(b=>b?ok(b):bad('jpg'),'image/jpeg',q));}
function finalBlob(c){const cv=document.createElement('canvas');render(c,cv,W0,H0);return blobOf(cv,0.88);}
function origBlob(im){const k=Math.min(1,2560/Math.max(im.width,im.height)),cv=document.createElement('canvas');
 cv.width=Math.round(im.width*k);cv.height=Math.round(im.height*k);cv.getContext('2d').drawImage(im,0,0,cv.width,cv.height);return blobOf(cv,0.9);}
const qs=c=>'z='+c.z.toFixed(4)+'&x='+c.x.toFixed(4)+'&y='+c.y.toFixed(4);
async function load(){try{const r=await fetch('/list',{cache:'no-store'});const j=await r.json();iv.value=String(j.interval);
 ${'$'}('tvN').textContent=j.photos.length;g.innerHTML='';
 j.photos.forEach((n,i)=>{const d=document.createElement('div');d.className='item';
  d.innerHTML='<img loading="lazy" src="/img?n='+n+'"><span>'+(i+1)+'</span>';d.onclick=()=>openEdit(n);g.appendChild(d);});
 if(!j.photos.length)g.innerHTML='<p>'+T.p_none+'</p>';}catch(x){st.innerHTML='<span class="err">'+T.p_conn+'</span>';}}
iv.onchange=()=>fetch('/interval?s='+iv.value,{method:'POST'});
go.onclick=async()=>{go.disabled=true;let ok=0,i=0;const n=chosen.length;
 for(const c of chosen){i++;st.textContent=fm(T.p_up,i,n);pb.style.width=((i-1)/n*100)+'%';
  try{const r=await fetch('/upload?'+qs(c),{method:'POST',body:await finalBlob(c)});if(!r.ok)throw r.status;const j=await r.json();
   try{await fetch('/orig?n='+j.n,{method:'POST',body:await origBlob(c.img)});}catch(x){}
   c.state='ok';ok++;}
  catch(x){c.state='bad';}}
 pb.style.width='100%';
 st.innerHTML=ok===n?'<span class="okc">'+fm(T.p_done,ok,'')+'</span>':'<span class="err">'+fm(T.p_part,ok,n)+'</span>';
 chosen=chosen.filter(c=>c.state!=='ok');drawChosen();load();};
/* Edit a photo that is already on the TV: opens its original with the saved frame. */
let cur=null;const modal=${'$'}('modal');
async function openEdit(n){try{const m=await (await fetch('/meta?n='+n,{cache:'no-store'})).json();
 const im=await loadImg('/orig?n='+n+'&t='+Date.now());cur={n,img:im};
 if(m.z){cur.z=m.z;cur.x=m.x;cur.y=m.y;}else{cur.z=1;cur.x=.5;cur.y=.5;}
 ${'$'}('mEd').innerHTML='';editor(cur,${'$'}('mEd'),null);modal.style.display='flex';}catch(x){st.innerHTML='<span class="err">'+T.p_conn+'</span>';}}
${'$'}('mNo').onclick=()=>{modal.style.display='none';cur=null;};
${'$'}('mDel').onclick=async()=>{if(!cur||!confirm(T.p_del))return;await fetch('/delete?n='+cur.n,{method:'POST'});modal.style.display='none';cur=null;load();};
${'$'}('mOk').onclick=async()=>{if(!cur)return;const b=${'$'}('mOk');b.disabled=true;
 try{const r=await fetch('/upload?old='+cur.n+'&'+qs(cur),{method:'POST',body:await finalBlob(cur)});if(!r.ok)throw r.status;
  modal.style.display='none';cur=null;st.innerHTML='<span class="okc">'+T.p_saved+'</span>';load();}
 catch(x){st.innerHTML='<span class="err">'+T.p_conn+'</span>';}b.disabled=false;};
drawChosen();load();
</script></body></html>
"""
    }
}
