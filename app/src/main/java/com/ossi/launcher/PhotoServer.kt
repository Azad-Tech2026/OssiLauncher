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
*{box-sizing:border-box}body{margin:0;font-family:system-ui,sans-serif;background:#070b1a;color:#fff}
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
.item button{position:absolute;top:6px;inset-inline-end:6px;border:0;border-radius:50%;width:30px;height:30px;background:#000b;color:#fff;font-size:16px}
.item.ok::after{content:'✓';position:absolute;bottom:6px;inset-inline-start:8px;color:#3ddc84;font-weight:700;font-size:20px}
.item.bad::after{content:'✗';position:absolute;bottom:6px;inset-inline-start:8px;color:#ff5370;font-weight:700;font-size:20px}
.row{display:flex;gap:10px;align-items:center;margin:8px 2px}
.sel{display:flex;flex-direction:column;gap:14px}
.ed{background:#141a30;border-radius:16px;padding:8px;position:relative}
.ed canvas{width:100%;aspect-ratio:16/9;border-radius:12px;display:block;touch-action:none;background:#000}
.ed .x{position:absolute;top:14px;inset-inline-end:14px;border:0;border-radius:50%;width:32px;height:32px;background:#000b;color:#fff;font-size:16px}
.modes{display:flex;gap:8px;margin-top:8px}.modes button{flex:1;padding:10px;border-radius:12px;border:1px solid #ffffff33;background:#1c2340;color:#fff;font-size:15px;font-family:inherit}
.modes button.on{background:#00b8d4;border-color:#00e5ff;color:#071022;font-weight:700}
.hint{font-size:12px;opacity:.65;margin-top:6px}
.ed.ok::after{content:'✓';position:absolute;bottom:58px;inset-inline-start:18px;color:#3ddc84;font-weight:700;font-size:26px}
.ed.bad::after{content:'✗';position:absolute;bottom:58px;inset-inline-start:18px;color:#ff5370;font-weight:700;font-size:26px}
select{flex:1;padding:12px;border-radius:12px;background:#1a1d26;color:#fff;border:1px solid #333;font-size:16px}
.count{font-size:13px;opacity:.7;font-weight:400}
.err{color:#ff5370}.okc{color:#3ddc84}
</style></head><body>
<header><h1 id="t_title"></h1><p id="t_sub"></p></header>
<div class="box">
<label class="btn pick"><span id="t_pick"></span><input id="f" type="file" accept="image/*" multiple></label>
<h2 id="selH" style="display:none"><span id="t_sel"></span><span class="count" id="selN"></span></h2>
<div class="sel" id="sel"></div>
<button class="btn go" id="go" disabled></button>
<div id="status"></div><div class="bar"><i id="pb"></i></div>
<h2><span id="t_on"></span><span class="count" id="tvN"></span></h2>
<div class="grid" id="g"></div>
<h2><span id="t_every"></span></h2>
<div class="row"><select id="iv"></select></div>
</div>
<script>
const T=__T__;const fm=(s,a,b)=>String(s).replace('%1',a).replace('%2',b);
const $=id=>document.getElementById(id);
$('t_title').textContent=T.p_title;$('t_sub').textContent=T.p_sub;$('t_pick').textContent=T.p_pick;
$('t_sel').textContent=T.p_sel;$('t_on').textContent=T.p_on;$('t_every').textContent=T.p_every;
const st=$('status'),pb=$('pb'),g=$('g'),iv=$('iv'),sel=$('sel'),go=$('go');
[5,10,20,30,60,300].forEach(v=>{const o=document.createElement('option');o.value=v;o.textContent=v<60?T.sec.replace('%d',v):T.min.replace('%d',v/60);iv.appendChild(o);});
let chosen=[];
function render(c,cv,W,H){const x=cv.getContext('2d'),im=c.img;cv.width=W;cv.height=H;
 const cover=Math.max(W/im.width,H/im.height),fit=Math.min(W/im.width,H/im.height);
 if(c.mode==='whole'){const w=im.width*cover,h=im.height*cover;x.filter='blur('+Math.round(W/45)+'px) brightness(0.6)';
  x.drawImage(im,(W-w)/2,(H-h)/2,w,h);x.filter='none';const w2=im.width*fit,h2=im.height*fit;x.drawImage(im,(W-w2)/2,(H-h2)/2,w2,h2);}
 else{const w=im.width*cover,h=im.height*cover;x.drawImage(im,(W-w)*c.ox,(H-h)*c.oy,w,h);}}
function drawChosen(){sel.innerHTML='';$('selH').style.display=chosen.length?'flex':'none';$('selN').textContent=chosen.length;
 chosen.forEach((c,i)=>{const d=document.createElement('div');d.className='ed'+(c.state?' '+c.state:'');
  d.innerHTML='<canvas></canvas><button class="x">✕</button><div class="modes"><button data-m="whole">'+T.p_whole+'</button><button data-m="fill">'+T.p_fill+'</button></div>'+(c.mode==='fill'?'<div class="hint">'+T.p_drag+'</div>':'');
  const cv=d.querySelector('canvas');render(c,cv,640,360);
  d.querySelector('.x').onclick=()=>{chosen.splice(i,1);drawChosen();};
  d.querySelectorAll('.modes button').forEach(b=>{if(b.dataset.m===c.mode)b.classList.add('on');b.onclick=()=>{c.mode=b.dataset.m;drawChosen();};});
  let drag=null;
  cv.onpointerdown=e=>{if(c.mode!=='fill')return;drag={x:e.clientX,y:e.clientY,ox:c.ox,oy:c.oy};cv.setPointerCapture(e.pointerId);};
  cv.onpointermove=e=>{if(!drag)return;const r=cv.getBoundingClientRect(),im=c.img,cover=Math.max(r.width/im.width,r.height/im.height);
   const sx=im.width*cover-r.width,sy=im.height*cover-r.height;
   if(sx>1)c.ox=Math.min(1,Math.max(0,drag.ox-(e.clientX-drag.x)/sx));if(sy>1)c.oy=Math.min(1,Math.max(0,drag.oy-(e.clientY-drag.y)/sy));render(c,cv,640,360);};
  cv.onpointerup=cv.onpointercancel=()=>{drag=null;};
  sel.appendChild(d);});
 go.disabled=!chosen.length;go.textContent=fm(T.p_go,chosen.length,'');}
function loadImg(file){return new Promise((ok,bad)=>{const u=URL.createObjectURL(file);const im=new Image();im.onload=()=>ok(im);im.onerror=bad;im.src=u;});}
$('f').onchange=async e=>{const fs=[...e.target.files];e.target.value='';st.textContent='';pb.style.width='0';
 for(const f of fs){try{const im=await loadImg(f);chosen.push({img:im,mode:im.height>im.width*0.9?'whole':'fill',ox:.5,oy:.5});}catch(x){}}
 drawChosen();};
function finalBlob(c){return new Promise((ok,bad)=>{const cv=document.createElement('canvas');render(c,cv,1920,1080);cv.toBlob(b=>b?ok(b):bad('jpg'),'image/jpeg',0.88);});}
async function load(){try{const r=await fetch('/list',{cache:'no-store'});const j=await r.json();iv.value=String(j.interval);
 $('tvN').textContent=j.photos.length;g.innerHTML='';
 j.photos.slice().reverse().forEach(n=>{const d=document.createElement('div');d.className='item';
  d.innerHTML='<img loading="lazy" src="/img?n='+n+'"><button>✕</button>';
  d.querySelector('button').onclick=async()=>{if(!confirm(T.p_del))return;await fetch('/delete?n='+n,{method:'POST'});load();};g.appendChild(d);});
 if(!j.photos.length)g.innerHTML='<p>'+T.p_none+'</p>';}catch(x){st.innerHTML='<span class="err">'+T.p_conn+'</span>';}}
iv.onchange=()=>fetch('/interval?s='+iv.value,{method:'POST'});
go.onclick=async()=>{go.disabled=true;let ok=0,i=0;const n=chosen.length;
 for(const c of chosen){i++;st.textContent=fm(T.p_up,i,n);pb.style.width=((i-1)/n*100)+'%';
  try{const b=await finalBlob(c);const r=await fetch('/upload',{method:'POST',body:b});if(!r.ok)throw r.status;c.state='ok';ok++;}
  catch(x){c.state='bad';}
  drawChosen();go.disabled=true;}
 pb.style.width='100%';
 st.innerHTML=ok===n?'<span class="okc">'+fm(T.p_done,ok,'')+'</span>':'<span class="err">'+fm(T.p_part,ok,n)+'</span>';
 chosen=chosen.filter(c=>c.state!=='ok');drawChosen();load();};
drawChosen();load();
</script></body></html>
"""
    }
}
