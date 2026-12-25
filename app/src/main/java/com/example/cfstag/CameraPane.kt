package com.example.cfstag

import android.content.Context
import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.*
import java.util.concurrent.Executors

@Composable
internal fun CameraPane(printerHost: String, savedOverride: String, saveOverride: (String)->Unit) {
    val context= LocalContext.current
    var web by remember { mutableStateOf<WebView?>(null) }
    var override by remember(savedOverride) { mutableStateOf(savedOverride) }
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(override, { override=it.take(512) }, Modifier.fillMaxWidth(), label={Text("Kamera-URL (optional)")}, singleLine=true)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick={ saveOverride(override.trim()); web?.evaluateJavascript("window.camApplyOverride && window.camApplyOverride(${JSONObject.quote(override.trim())})", null) }) { Text("URL speichern") }
            Button(onClick={ web?.evaluateJavascript("window.camRetry && window.camRetry()", null) }) { Text("Kamera erneut versuchen") }
        }
        AndroidView(modifier=Modifier.fillMaxWidth().height(300.dp), factory={ ctx ->
            WebView(ctx).apply {
                setBackgroundColor(AndroidColor.BLACK)
                settings.javaScriptEnabled=true; settings.domStorageEnabled=true
                settings.mediaPlaybackRequiresUserGesture=false
                settings.allowFileAccess=false; settings.allowContentAccess=false
                settings.mixedContentMode=android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                webChromeClient=WebChromeClient(); webViewClient=WebViewClient()
                layoutParams=ViewGroup.LayoutParams(-1,-1)
                addJavascriptInterface(CameraBridge(ctx, printerHost) { js -> post { evaluateJavascript(js,null) } }, "NativeCam")
                web=this
                loadDataWithBaseURL("https://appassets.androidplatform.net/", CAMERA_HTML.replace("customUrl=''", "customUrl="+JSONObject.quote(override.trim())), "text/html", "UTF-8", null)
            }
        }, update={ view -> web=view })
        DisposableEffect(Unit) {
            onDispose { web?.evaluateJavascript("window.camStop && window.camStop()", null); web?.removeJavascriptInterface("NativeCam"); web?.stopLoading(); web?.destroy(); web=null }
        }
    }
}

private class CameraBridge(context: Context, host: String, val reply:(String)->Unit) {
    private val app=context.applicationContext
    private val executor=Executors.newSingleThreadExecutor()
    private val host=host.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
    @JavascriptInterface fun signal(offerB64:String, callback:String, token:Int) {
        executor.execute {
            var code=-1; var answer=""; var err=""
            try {
                val url="http://${urlHost(host)}:8000/call/webrtc_local"
                val c=URL(url).openConnection() as HttpURLConnection
                c.requestMethod="POST"; c.connectTimeout=3500; c.readTimeout=5000; c.doOutput=true
                c.setRequestProperty("Content-Type","plain/text")
                c.outputStream.use { it.write(offerB64.toByteArray(Charsets.US_ASCII)) }
                code=c.responseCode
                val stream=if(code in 200..299)c.inputStream else c.errorStream
                val body=stream?.bufferedReader()?.use{it.readText()}?:""
                check(code in 200..299) { "HTTP $code ${body.take(150)}" }
                val json=JSONObject(String(android.util.Base64.decode(body.trim(), android.util.Base64.DEFAULT),Charsets.UTF_8))
                check(json.optString("type")=="answer") { "Antworttyp ${json.optString("type")}" }
                answer=json.optString("sdp")
                if(answer.isBlank()) error("Leere SDP-Antwort")
            } catch(t:Throwable) { err=t.message?:t.javaClass.simpleName }
            val payload=JSONObject().put("code",code).put("answer",answer).put("error",err)
            reply("window.${callback}(${JSONObject.quote(payload.toString())},$token)")
        }
    }
    @JavascriptInterface fun candidates(callback:String, customUrl:String, token:Int) {
        executor.execute {
            val a=JSONArray()
            val custom=customUrl.trim().takeIf { raw -> runCatching { val u=URL(raw); (u.protocol=="http"||u.protocol=="https") && u.host.isNotBlank() && !(u.port==8000 && (u.path.isNullOrBlank() || u.path=="/")) && !(u.port==8080 && u.path=="/" && u.query=="action=stream") }.getOrDefault(false) } ?: ""
            if(custom.isNotBlank()) a.put(JSONObject().put("url",custom).put("kind","override"))
            a.put(JSONObject().put("url","http://${urlHost(host)}:8080/?action=stream").put("kind","printer-mjpeg"))
            for(port in listOf(7125,4408)) {
                val url="http://${urlHost(host)}:$port/server/webcams/list"
                try {
                    val c=URL(url).openConnection() as HttpURLConnection
                    c.connectTimeout=1200;c.readTimeout=1800
                    val code=c.responseCode
                    a.put(JSONObject().put("kind","moonraker:$port").put("diagnostic","GET $url HTTP $code"))
                    if(code in 200..299) {
                        val json=JSONObject(c.inputStream.bufferedReader().use{it.readText()})
                        val webcams=json.optJSONArray("webcams")?:JSONArray()
                        for(i in 0 until webcams.length()) {
                            val w=webcams.optJSONObject(i)?:continue
                            val raw=w.optString("stream_url"); if(raw.isBlank()||raw=="null") continue
                            val resolved=try { URL(URL("http://${urlHost(host)}:$port/"),raw).toString() } catch(_:Exception) { continue }
                            a.put(JSONObject().put("url",resolved).put("kind","moonraker:$port"))
                        }
                    }
                } catch(t:Throwable) { a.put(JSONObject().put("kind","moonraker:$port").put("diagnostic","GET $url failed: ${t.message?:t.javaClass.simpleName}")) }
            }
            a.put(JSONObject().put("url","http://${urlHost(host)}:8000/").put("kind","printer-page"))
            reply("window.${callback}(${JSONObject.quote(a.toString())},$token)")
        }
    }
    @JavascriptInterface fun phoneLanIp():String = runCatching {
        val interfaces=NetworkInterface.getNetworkInterfaces().toList().sortedBy { if(it.name.startsWith("wlan")||it.name.startsWith("eth")) 0 else 1 }
        interfaces.asSequence().filter { it.isUp && !it.isLoopback }.flatMap { it.inetAddresses.toList().asSequence() }
            .filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress && !it.isLoopbackAddress }?.hostAddress ?: ""
    }.getOrDefault("")
    @JavascriptInterface fun probe(url:String, callback:String) {
        executor.execute {
            var result=""
            try {
                val c=URL(url).openConnection() as HttpURLConnection
                c.requestMethod="GET"; c.connectTimeout=2500; c.readTimeout=2500
                c.setRequestProperty("Range","bytes=0-0")
                val code=c.responseCode
                result="GET $url HTTP $code"
                runCatching { (if(code in 200..299)c.inputStream else c.errorStream)?.close() }
                c.disconnect()
            } catch(t:Throwable) { result="GET $url failed: ${t.message?:t.javaClass.simpleName}" }
            reply("window.${callback}(${JSONObject.quote(result)})")
        }
    }
    @JavascriptInterface fun copyDiagnostic(text:String) {
        val cm=app.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Camera diagnosis",text.take(12000)))
    }
    @JavascriptInterface fun printerHost():String=host
}

private const val CAMERA_HTML = """
<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1"><style>
*{box-sizing:border-box}body{margin:0;background:#090f12;color:#e4f2f3;font:14px system-ui}#bar{padding:8px;display:flex;gap:8px;align-items:center}button{background:#173b3a;color:#58e0c0;border:1px solid #58e0c0;border-radius:7px;padding:7px 10px}#status{flex:1}#stage{width:100%;aspect-ratio:16/9;background:#000;display:grid;place-items:center;overflow:hidden}video,img,iframe{width:100%;height:100%;object-fit:contain;border:0}#diag{padding:8px;max-height:85px;overflow:auto;white-space:pre-wrap;font-size:11px;color:#b7c9cf}#diag.copy{user-select:text}#copy{margin:0 8px 8px}
</style></head><body><div id="bar"><span id="status">Kamera wird verbunden …</span><button onclick="camRetry()">Erneut versuchen</button><button onclick="toggleDiag()">Kamera-Diagnose</button><button onclick="full()">Vollbild</button></div><div id="stage"><video id="v" autoplay muted playsinline></video></div><pre id="diag" hidden></pre><button id="copy" hidden onclick="copyDiag()">Diagnose kopieren</button><script>
let v=document.getElementById('v');const stage=document.getElementById('stage'), statusEl=document.getElementById('status'), diagEl=document.getElementById('diag');let pc=null, stopped=false, run=0, timer=null, retryDelay=1500, webcamUrls=[], customUrl='';
function log(s){diagEl.textContent+=s+'\n';diagEl.scrollTop=diagEl.scrollHeight}
function toggleDiag(){diagEl.hidden=!diagEl.hidden;document.getElementById('copy').hidden=diagEl.hidden;if(!diagEl.hidden)diagEl.classList.add('copy')}
function copyDiag(){window.NativeCam.copyDiagnostic(diagEl.textContent);state('Diagnose in Zwischenablage kopiert')}
function camApplyOverride(url){customUrl=url||'';camRetry()}
function full(){if(stage.requestFullscreen)stage.requestFullscreen();else if(v.webkitEnterFullscreen)v.webkitEnterFullscreen()}
function state(s){statusEl.textContent=s}
function closePc(){if(pc){try{pc.oniceconnectionstatechange=null;pc.close()}catch(e){}pc=null}}
function camStop(){stopped=true;run++;clearTimeout(timer);closePc();v.pause();v.srcObject=null}
function camRetry(){stopped=false;run++;clearTimeout(timer);retryDelay=1500;start(run)}
function again(token){if(stopped||token!==run)return;closePc();v.onerror=null;v.srcObject=null;state('Kamera nicht erreichbar – neuer Versuch …');timer=setTimeout(()=>start(token),retryDelay);retryDelay=Math.min(15000,retryDelay*1.7)}
function replaceMdns(sdp){let ip=window.NativeCam.phoneLanIp();let count=(sdp.match(/\b[a-z0-9-]+\.local\b/gi)||[]).length;if(!count)return sdp;if(ip){log('ICE: '+count+' mDNS-Kandidat(en) durch Telefon-LAN-IP '+ip+' ersetzt');return sdp.replace(/\b[a-z0-9-]+\.local\b/gi,ip)}log('ICE: Telefon-LAN-IP nicht ermittelbar; mDNS-Kandidaten entfernt');return sdp.split(/\r?\n/).filter(line=>!line.includes('.local')).join('\r\n')}
function isFrames(){return v.videoWidth>0&&v.currentTime>0}
async function start(token){if(token!==run||stopped)return;clearTimeout(timer);closePc();if(!document.getElementById('v')){stage.innerHTML='<video id="v" autoplay muted playsinline></video>';v=document.getElementById('v')}window.NativeCam.candidates('gotCandidates',customUrl,token)}
function gotCandidates(text,token){if(stopped||token!==run)return;try{webcamUrls=JSON.parse(text)}catch(e){webcamUrls=[];log('Kandidatenantwort: JSON ungültig')}for(const x of webcamUrls){if(x.diagnostic)log(x.diagnostic)}tryWebrtc(run)}
async function tryWebrtc(token){if(token!==run||stopped)return;state('Creality WebRTC wird verbunden …');try{
pc=new RTCPeerConnection({iceServers:[]});pc.addTransceiver('video',{direction:'recvonly'});
try{let caps=RTCRtpReceiver.getCapabilities('video');let h=caps.codecs.filter(c=>c.mimeType.toLowerCase()==='video/h264');let other=caps.codecs.filter(c=>c.mimeType.toLowerCase()!=='video/h264');if(h.length)pc.getTransceivers()[0].setCodecPreferences([...h,...other])}catch(e){}
pc.ontrack=e=>{v.srcObject=e.streams[0]||new MediaStream([e.track]);v.play().catch(()=>{})};pc.oniceconnectionstatechange=()=>{log('WebRTC ICE: '+pc.iceConnectionState);if(pc.iceConnectionState==='failed'||pc.iceConnectionState==='closed'){fallback(token)}};
let offer=await pc.createOffer();await pc.setLocalDescription(offer);await new Promise(resolve=>{if(pc.iceGatheringState==='complete')return resolve();let t=setTimeout(()=>{log('ICE gathering timeout: '+pc.iceGatheringState+'; offer enviado con candidatos disponibles');resolve()},8000);pc.onicegatheringstatechange=()=>{if(pc&&pc.iceGatheringState==='complete'){clearTimeout(t);resolve()}}});
let sdp=replaceMdns(pc.localDescription.sdp);let offerJson=JSON.stringify({type:'offer',sdp:sdp});let blob=btoa(unescape(encodeURIComponent(offerJson)));window._signalResult=(payload,replyToken)=>{let r=JSON.parse(payload);log('POST /call/webrtc_local · Base64 JSON offer · HTTP '+r.code+(r.error?' · Antwort/Transport: '+r.error:''));if(replyToken!==token||token!==run)return;if(r.error){fallback(token);return}try{let fixed=fixCrealityAnswer(r.answer);pc.setRemoteDescription({type:'answer',sdp:fixed}).then(()=>watchFrames(token)).catch(e=>{log('setRemoteDescription: '+e);fallback(token)})}catch(e){log('SDP-Antwortkorrektur: '+e);fallback(token)}};window.NativeCam.signal(blob,'_signalResult',token);
}catch(e){log('WebRTC setup: '+e);fallback(token)}}
function fixCrealityAnswer(sdp){let lines=sdp.split(/\r?\n/), m=lines.findIndex(x=>x.startsWith('m=video '));if(m<0)throw new Error('Antwort-SDP enthält kein m=video');let fields=lines[m].trim().split(/\s+/);if(fields.length>3){let skipped=fields[3];fields.splice(3,1);lines[m]=fields.join(' ');lines=lines.filter(line=>!((line.startsWith('a=rtpmap:'+skipped+' ')||line.startsWith('a=fmtp:'+skipped+' '))||line.includes('x-google')));log('Creality-SDP: ersten Video-Payload-Type '+skipped+' entfernt (go2rtc format=creality-Fix)')}return lines.join('\r\n')}
function watchFrames(token){let t0=Date.now(),last=0,same=0;function tick(){if(token!==run||stopped)return;if(isFrames()&&v.currentTime>last){same=0;last=v.currentTime;state('Kamera verbunden · Livebild');retryDelay=1500;return}same++;if(Date.now()-t0>12000||same>80){log('WebRTC: keine dekodierten Videoframes');fallback(token);return}requestAnimationFrame(tick)}requestAnimationFrame(tick)}
function fallback(token){if(token!==run||stopped)return;closePc();if(!document.getElementById('v')){stage.innerHTML='<video id="v" autoplay muted playsinline></video>';v=document.getElementById('v')}let urls=webcamUrls.filter(x=>x.kind!=='printer-page'&&x.url);let idx=0;function next(){if(token!==run||stopped)return;if(idx>=urls.length){let page=webcamUrls.find(x=>x.kind==='printer-page');if(page){log('Fallback-Webseite '+page.url);loadPage(page.url,token)}else again(token);return}let item=urls[idx++];log('Fallback '+item.kind+' '+item.url);if(item.kind==='override'&&/webrtc_local/.test(item.url)){next();return}if(/\.m?3u8([?#]|$)|\.webrtc/i.test(item.url)){window._probeResult=(text)=>{if(token===run)log(text)};window.NativeCam.probe(item.url,'_probeResult');loadPage(item.url,token);return}window._probeResult=(text)=>{if(token===run)log(text)};window.NativeCam.probe(item.url,'_probeResult');stage.innerHTML='<img id="m">';let im=document.getElementById('m');im.onload=()=>{if(token!==run)return;state('Kamera verbunden · MJPEG');retryDelay=1500};im.onerror=()=>{log('Image-Element meldet Ladefehler für '+item.url);next()};im.src=item.url+(item.url.includes('?')?'&':'?')+'_cam='+Date.now();setTimeout(()=>{if(token===run&&(!im.naturalWidth)){log('GET '+item.url+' · Lade-Timeout (>5 s)');next()}},5000)}next()}
function loadPage(url,token){log('Fallback iframe '+url+' (cross-origin status no expuesto por WebView)');stage.innerHTML='<iframe allow="autoplay; fullscreen" src="'+url.replace(/&/g,'&amp;').replace(/"/g,'&quot;')+'"></iframe>';state('Drucker-Kameraseite geöffnet');setTimeout(()=>{if(token===run)again(token)},15000)}
document.addEventListener('visibilitychange',()=>{if(document.hidden)camStop();else camRetry()});window.addEventListener('pagehide',camStop);camRetry();
</script></body></html>
"""
