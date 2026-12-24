package com.example.cfstag

import android.content.Context
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.*
import java.net.*
import java.security.MessageDigest
import android.util.Base64
import java.util.Locale

private val printerMint = Color(0xFF58E0C0)
private val printerBody = Color(0xFFE4F2F3)

private data class PrinterUi(val message: String = "IP-Adresse eingeben und Verbindung prüfen.", val connected: String = "", val status: String = "", val macros: List<String> = emptyList(), val macro: String = "", val camera: String = "")

@Composable
internal fun LegacyPrinterScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("printer", Context.MODE_PRIVATE) }
    var ip by remember { mutableStateOf(prefs.getString("ip", "") ?: "") }
    var camera by remember { mutableStateOf(prefs.getString("camera", "") ?: "") }
    var macro by remember { mutableStateOf("") }
    var state by remember { mutableStateOf(PrinterUi(camera = camera)) }
    var showConfirm by remember { mutableStateOf("") }
    var temp by remember { mutableStateOf("200") }
    var bed by remember { mutableStateOf("60") }
    var fan by remember { mutableStateOf("128") }
    var speed by remember { mutableStateOf("100") }
    var lightOn by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ws = remember { CrealitySocket() }
    var polling by remember { mutableStateOf(false) }
    DisposableEffect(ws) { onDispose { ws.close() } }
    fun report(action: suspend () -> String) {
        scope.launch { val result = withContext(Dispatchers.IO) { runCatching { action() }.getOrElse { "Fehler: ${it.message ?: "Verbindung fehlgeschlagen"}" } }; state = state.copy(message = result) }
    }
    fun startStatusPolling() {
        if (polling) return
        polling = true
        scope.launch(Dispatchers.IO) {
            while (ws.isConnected()) {
                val text = try { ws.receiveText() } catch (_: Exception) { ws.close(); null }
                if (!text.isNullOrBlank()) {
                    val status = runCatching {
                        val j = JSONObject(text)
                        listOf("state", "deviceState", "printFileName", "printProgress", "nozzleTemp", "bedTemp0", "printLeftTime")
                            .filter { j.has(it) }.joinToString(" · ") { key -> "$key=${j.opt(key)}" }
                    }.getOrNull()
                    if (!status.isNullOrBlank()) withContext(Dispatchers.Main) { state = state.copy(status = status) }
                }
            }
            withContext(Dispatchers.Main) { polling = false }
        }
    }
    fun saveIp(): String? {
        val normalized = ip.trim()
        if (!validHost(normalized)) { state = state.copy(message = "Ungültige IP-Adresse/Hostname. Nur lokale IPv4/IPv6 oder Hostnamen ohne URL-Pfad."); return null }
        prefs.edit().putString("ip", normalized).apply()
        return normalized
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text("LAN-Drucker · Creality K-Serie", color = printerMint)
        OutlinedTextField(ip, { ip = it.trim().take(253) }, Modifier.fillMaxWidth(), label = { Text("Drucker-IP / Hostname") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { val host = saveIp() ?: return@Button; report { discover(host, ws).also { } } }) { Text("Verbindung testen") }
            OutlinedButton(onClick = { val host = saveIp() ?: return@OutlinedButton; report { ws.connect(host); ws.send("get", "ReqPrinterPara", 1); ws.send("get", "reqPrintObjects", 1); ws.send("get", "boxsInfo", 1); withContext(Dispatchers.Main) { startStatusPolling() }; "Creality-WebSocket :9999 verbunden. Status wird empfangen." } }) { Text("Verbinden / erneut") }
        }
        Text(state.message, color = printerBody)
        if (state.connected.isNotBlank()) Text("Erkannt: ${state.connected}", color = printerMint)
        if (state.status.isNotBlank()) Text(state.status, color = printerBody)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { report { ws.send("set", "pause", 1); "Pause angefordert (Creality LAN)." } }) { Text("Pause") }
            OutlinedButton(onClick = { report { ws.send("set", "pause", 0); "Fortsetzen angefordert (Creality LAN)." } }) { Text("Fortsetzen") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { showConfirm = "Druck wirklich abbrechen?" }) { Text("Stopp …") }
            OutlinedButton(onClick = { showConfirm = "Achsen wirklich homen? Bewegung möglich." }) { Text("Home …") }
        }
        Text("Temperaturen · Lüfter · Geschwindigkeit", color = printerMint)
        OutlinedTextField(temp, { temp = it.take(5) }, Modifier.fillMaxWidth(), label = { Text("Düse °C (0–300)") }, singleLine = true)
        OutlinedButton(onClick = { val n = bounded(temp, 0, 300) ?: run { state = state.copy(message="Ungültige Düsentemperatur (0–300). "); return@OutlinedButton }; report { ws.send("set", "nozzleTempControl", n); "Düsensollwert gesendet." } }) { Text("Düsensollwert setzen") }
        OutlinedTextField(bed, { bed = it.take(5) }, Modifier.fillMaxWidth(), label = { Text("Heizbett °C (0–120)") }, singleLine = true)
        OutlinedButton(onClick = { val n = bounded(bed, 0, 120) ?: run { state = state.copy(message="Ungültige Betttemperatur (0–120). "); return@OutlinedButton }; report { ws.send("set", "bedTempControl", JSONObject().put("num",0).put("val",n)); "Bettsollwert gesendet." } }) { Text("Bettsollwert setzen") }
        OutlinedTextField(fan, { fan = it.take(3) }, Modifier.fillMaxWidth(), label = { Text("Lüfter PWM (0–255)") }, singleLine = true)
        OutlinedButton(onClick = { val n = bounded(fan, 0, 255) ?: run { state = state.copy(message="Ungültige Lüfterstufe (0–255)."); return@OutlinedButton }; report { ws.send("set", "gcodeCmd", "M106 P0 S$n"); "Lüfterbefehl gesendet." } }) { Text("Lüfter setzen") }
        OutlinedTextField(speed, { speed = it.take(3) }, Modifier.fillMaxWidth(), label = { Text("Geschwindigkeit % (10–300)") }, singleLine = true)
        OutlinedButton(onClick = { val n = bounded(speed, 10, 300) ?: run { state = state.copy(message="Ungültige Geschwindigkeit (10–300 %)."); return@OutlinedButton }; report { ws.send("set", "setFeedratePct", n); "Geschwindigkeit gesendet." } }) { Text("Geschwindigkeit setzen") }
        OutlinedButton(onClick = { val next = !lightOn; report { ws.send("set", "lightSw", if (next) 1 else 0); withContext(Dispatchers.Main) { lightOn = next }; "Druckerlicht ${if(next) "eingeschaltet" else "ausgeschaltet"}." } }) { Text(if (lightOn) "Licht ausschalten" else "Licht einschalten") }
        Text("Makros (Moonraker)", color = printerMint)
        OutlinedButton(onClick = { val host = saveIp() ?: return@OutlinedButton; report { val names = moonrakerMacros(host); withContext(Dispatchers.Main) { state = state.copy(macros = names) }; if (names.isEmpty()) "Moonraker erreichbar, keine gcode_macro-Objekte gefunden." else "${names.size} Makros geladen." } }) { Text("Makros laden") }
        if (state.macros.isNotEmpty()) {
            state.macros.forEach { name -> Row { RadioButton(selected = macro == name, onClick = { macro = name }); Text(name, Modifier.padding(top=12.dp), color=printerBody) } }
            OutlinedButton(onClick = { if (macro.isBlank()) state = state.copy(message="Bitte erst ein Makro auswählen.") else showConfirm="Makro '$macro' ausführen? Makros können Bewegungen/Heizung auslösen." }) { Text("Ausgewähltes Makro ausführen …") }
        }
        Text("Kamera", color=printerMint)
        OutlinedTextField(camera, { camera=it.take(512) }, Modifier.fillMaxWidth(), label={ Text("Kamera-URL (MJPEG oder WebRTC-Webseite)") }, singleLine=true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick={ val host=saveIp() ?: return@OutlinedButton; camera="http://${urlHost(host)}:8080/?action=stream"; prefs.edit().putString("camera",camera).apply() }) { Text("MJPEG") }
            OutlinedButton(onClick={ val host=saveIp() ?: return@OutlinedButton; camera="http://${urlHost(host)}:8000/"; prefs.edit().putString("camera",camera).apply() }) { Text("WebRTC (URL)") }
            OutlinedButton(onClick={ val uri=validCamera(camera); if(uri==null) state=state.copy(message="Ungültige Kamera-URL. Erlaubt: http(s):// im lokalen Netz.") else { prefs.edit().putString("camera",uri).apply(); state=state.copy(camera=uri) } }) { Text("Anzeigen") }
        }
        if (state.camera.isNotBlank()) AndroidView(modifier=Modifier.fillMaxWidth().height(260.dp), factory={ ctx -> WebView(ctx).apply { settings.javaScriptEnabled=true; settings.domStorageEnabled=true; webViewClient=WebViewClient(); layoutParams=ViewGroup.LayoutParams(-1,-1); loadUrl(state.camera) } }, update={ if(it.url != state.camera) it.loadUrl(state.camera) })
        Text("LAN-Steuerung ist unverschlüsselt. WebRTC benötigt eine erreichbare WebRTC-Ansichtsseite; die Signalisierungs-URL allein ist keine Webseite. IP und Kamera-URL werden lokal gespeichert.", color=Color(0xFF9DB3BB), style=MaterialTheme.typography.bodySmall)
    }
    if (showConfirm.isNotBlank()) AlertDialog(onDismissRequest={showConfirm=""}, title={Text("Bestätigung")}, text={Text(showConfirm)}, confirmButton={ TextButton(onClick={ val action=showConfirm; showConfirm=""; val host=saveIp(); if(host!=null) report { when { action.startsWith("Druck") -> { ws.send("set","stop",1); "Stopp angefordert." }; action.startsWith("Achsen") -> { ws.send("set","autohome","X Y"); ws.send("set","autohome","Z"); "Home angefordert." }; else -> { val n=macro; require(n.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) { "Ungültiger Makroname." }; moonrakerRun(host,n) } } } }) { Text("Ausführen") } }, dismissButton={TextButton(onClick={showConfirm=""}) { Text("Abbrechen") } })
}

private fun validHost(s: String): Boolean = hostOkay(s)
private fun hostOkay(host: String): Boolean = host.isNotBlank() && host.length <= 253 && !host.contains('/') && !host.contains(' ') && (host.matches(Regex("[A-Za-z0-9.-]+")) || host.matches(Regex("[0-9A-Fa-f:]+")))
internal fun urlHost(host:String):String = if(host.contains(':') && !host.startsWith("[")) "[$host]" else host
private fun validCamera(s: String): String? = runCatching { val u=URI(s.trim()); val h=u.host?.removePrefix("[")?.removeSuffix("]"); if ((u.scheme=="http"||u.scheme=="https") && h!=null && hostOkay(h)) u.toString() else null }.getOrNull()
private fun bounded(s:String,min:Int,max:Int):Int?=s.toIntOrNull()?.takeIf{it in min..max}

private fun discover(host:String, socket:CrealitySocket):String {
    val results= mutableListOf<String>()
    for(port in listOf(9999,7125,4408,8080,8000)) { val open=runCatching { Socket().use { it.connect(InetSocketAddress(host,port),700); true } }.getOrDefault(false); if(open) results.add(port.toString()) }
    if(results.isEmpty()) return "Keine bekannte Schnittstelle erreichbar (9999 WebSocket, 7125 Moonraker, 4408 UI, 8080/8000 Kamera). IP, WLAN und Firewall prüfen."
    val msg=buildString { append("Erreichbare TCP-Ports: ${results.joinToString()}. "); append(if("9999" in results) "Creality-LAN-WebSocket möglich." else "Kein Creality-WebSocket auf 9999."); append(if("7125" in results) " Moonraker-HTTP möglich." else " Moonraker auf 7125 nicht erreichbar (bei Stock-Firmware üblich).") }
    if("9999" in results) { val handshake=runCatching { socket.connect(host) }; if(handshake.isFailure) return "$msg TCP erreichbar, aber WebSocket-Handshake fehlgeschlagen: ${handshake.exceptionOrNull()?.message}"; socket.close(); return "$msg WebSocket-Handshake auf :9999 erfolgreich. Für Status und Steuerung anschließend ‚Verbinden‘ wählen." }
    return msg
}

private fun moonrakerMacros(host:String):List<String> {
    val json=try { httpGet("http://${urlHost(host)}:7125/printer/objects/list") } catch(e:Exception) { throw IOException("Moonraker auf :7125 nicht erreichbar/verfügbar: ${e.message}", e) }
    val result=json.getJSONObject("result").getJSONArray("objects")
    return (0 until result.length()).map{result.getString(it)}.filter{it.startsWith("gcode_macro ")}.map{it.removePrefix("gcode_macro ")}.filter{it.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))}.sorted()
}
private fun moonrakerRun(host:String,name:String):String {
    require(name.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) { "Ungültiger Makroname" }
    val body=JSONObject().put("script",name)
    val conn=URL("http://${urlHost(host)}:7125/printer/gcode/script").openConnection() as HttpURLConnection
    conn.requestMethod="POST"; conn.connectTimeout=2500; conn.readTimeout=4000; conn.doOutput=true; conn.setRequestProperty("Content-Type","application/json")
    conn.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}
    val code=conn.responseCode; val stream=if(code in 200..299) conn.inputStream else conn.errorStream
    val text=stream?.bufferedReader()?.use{it.readText()} ?: ""
    check(code in 200..299) { "Moonraker HTTP $code: ${text.take(180)}" }; return "Makro '$name' wurde an Moonraker übergeben."
}
private fun httpGet(address:String):JSONObject {
    val conn=URL(address).openConnection() as HttpURLConnection; conn.connectTimeout=2500; conn.readTimeout=4000
    val code=conn.responseCode; val stream=if(code in 200..299) conn.inputStream else conn.errorStream
    val text=stream?.bufferedReader()?.use{it.readText()} ?: ""; check(code in 200..299) { "Moonraker HTTP $code. Nicht erreichbar/aktiv? ${text.take(180)}" }; return JSONObject(text)
}

/** Stock Creality OS uses an unauthenticated RFC6455 socket on :9999; no subprotocol. */
internal class CrealitySocket {
    private var socket:Socket?=null; private var input:InputStream?=null; private var output:OutputStream?=null
    fun isConnected():Boolean = socket?.isConnected == true && socket?.isClosed == false
    @Synchronized fun connect(host:String) {
        close(); val s=Socket(); s.connect(InetSocketAddress(host,9999),2500); s.soTimeout=1500
        val out=s.getOutputStream(); val input=s.getInputStream(); val key=Base64.encodeToString(ByteArray(16).also{java.security.SecureRandom().nextBytes(it)}, Base64.NO_WRAP)
        out.write(("GET / HTTP/1.1\r\nHost: ${urlHost(host)}:9999\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray(Charsets.US_ASCII)); out.flush()
        val header=ByteArrayOutputStream(); var matched=0; while(header.size()<8192 && matched<4){ val b=input.read(); if(b<0) error("Verbindung beim Handshake beendet"); header.write(b); matched=when{matched==0&&b==13->1;matched==1&&b==10->2;matched==2&&b==13->3;matched==3&&b==10->4;else->0} }
        val text=header.toString("US-ASCII"); check(text.startsWith("HTTP/1.1 101")) { "WebSocket-Handshake abgelehnt: ${text.lineSequence().firstOrNull()}" }
        val accept=Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest((key+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII)), Base64.NO_WRAP)
        check(text.lowercase(Locale.ROOT).contains("sec-websocket-accept: $accept".lowercase(Locale.ROOT))) { "Ungültige WebSocket-Antwort" }
        socket=s; this.input=input; output=out
    }
    @Synchronized fun send(method:String,key:String,value:Any) { if(socket==null) error("Nicht mit Creality-WebSocket verbunden"); sendText(JSONObject().put("method",method).put("params",JSONObject().put(key,value)).toString()) }
    private fun sendText(text:String) { val data=text.toByteArray(Charsets.UTF_8); require(data.size<=65535); val mask=ByteArray(4).also{java.security.SecureRandom().nextBytes(it)}; val out=output ?: error("Nicht verbunden"); out.write(0x81); if(data.size<126) out.write(0x80 or data.size) else { out.write(0x80 or 126); out.write(data.size shr 8); out.write(data.size) }; out.write(mask); data.indices.forEach{out.write(data[it].toInt() xor mask[it%4].toInt())}; out.flush() }
    @Synchronized fun receiveText():String? {
        val i=input ?: return null
        val a=try { i.read() } catch (_: SocketTimeoutException) { return null }
        if(a<0) { close(); return null }
        val b=i.read(); if(b<0) { close(); return null }
        val opcode=a and 15; var length=b and 127
        if(length==126) length=(i.read() shl 8) or i.read()
        else if(length==127) error("WebSocket-Frame zu groß")
        require(length<=65535) { "WebSocket-Frame zu groß" }
        val mask=if((b and 128)!=0) ByteArray(4).also{readFully(i,it)} else null
        val payload=ByteArray(length); readFully(i,payload)
        if(mask!=null) payload.indices.forEach{payload[it]=(payload[it].toInt() xor mask[it%4].toInt()).toByte()}
        return when(opcode) { 1 -> String(payload,Charsets.UTF_8); 8 -> { close(); null }; 9 -> { sendControl(10,payload); null }; else -> null }
    }
    private fun readFully(i:InputStream, bytes:ByteArray) { var offset=0; while(offset<bytes.size) { val n=i.read(bytes,offset,bytes.size-offset); if(n<0) throw EOFException("WebSocket-Verbindung geschlossen"); offset+=n } }
    @Synchronized private fun sendControl(op:Int,payload:ByteArray) { val mask=ByteArray(4).also{java.security.SecureRandom().nextBytes(it)}; val out=output ?: return; out.write(0x80 or op); out.write(0x80 or payload.size); out.write(mask); payload.indices.forEach{out.write(payload[it].toInt() xor mask[it%4].toInt())}; out.flush() }
    @Synchronized fun close(){runCatching{socket?.close()};socket=null;input=null;output=null}
}
