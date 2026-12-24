package com.example.cfstag

import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

private val navy = Color(0xFF111821)
private val panelColor = Color(0xFF1B2630)
private val teal = Color(0xFF177F6E)
private val tealBright = Color(0xFF38C5A5)
private val inkText = Color(0xFFE5EDF0)
private val muted = Color(0xFF9AAAB3)
private val danger = Color(0xFFFF786F)
private data class PrinterSnapshot(
    val objects: Set<String> = emptySet(), val values: JSONObject = JSONObject(),
    val files: List<String> = emptyList(), val connected: Boolean = false, val message: String = "Moonraker · LAN",
    val extruderNames: List<String> = emptyList(), val connectedUrl:String = "", val rawObjects:String = "", val rawStatus:String = "", val httpError:String = ""
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ControlRoomScreen(onWriteFilament: (String, String?, Int?) -> Unit = { _, _, _ -> }) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("printer", Context.MODE_PRIVATE) }
    var host by remember { mutableStateOf(prefs.getString("ip", "") ?: "") }
    var port by remember { mutableStateOf(prefs.getString("moonraker_port", "7125") ?: "7125") }
    var preview by remember { mutableStateOf(false) }
    var demoClock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(preview){while(preview){delay(120);demoClock=System.currentTimeMillis()}}
    var slotColors by remember { mutableStateOf<List<String>>(emptyList()) }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    var snap by remember { mutableStateOf(PrinterSnapshot()) }
    var busy by remember { mutableStateOf(false) }
    var showLegacy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf("") }
    var moveStep by remember { mutableStateOf("1") }
    var targetBed by remember { mutableStateOf("60") }
    var flow by remember { mutableStateOf("100") }
    var selectedFile by remember { mutableStateOf("") }
    var tempTargets by remember { mutableStateOf(mapOf<Int, String>()) }
    var paValues by remember { mutableStateOf(mapOf<Int, String>()) }
    var showSteps by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val rootScroll = rememberScrollState()
    fun portNum(): Int? = port.toIntOrNull()?.takeIf { it in 1..65535 }
    fun hostValid(h: String): Boolean = h.isNotBlank() && h.length <= 253 && !h.contains('/') && !h.contains(' ') && (h.matches(Regex("[A-Za-z0-9.-]+")) || h.matches(Regex("[0-9A-Fa-f:]+")))
    fun currentPrint(): Boolean {
        val st = snap.values.optJSONObject("print_stats")?.optString("state", "")?.lowercase(Locale.ROOT) ?: ""
        return st in setOf("printing", "paused")
    }
    fun runTask(block: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { block() }.getOrElse { "Fehler: ${it.message ?: "Moonraker-Anfrage fehlgeschlagen"}" } }
            snap = snap.copy(message = result)
            busy = false
        }
    }
    suspend fun connectAndRead(): String {
        val h=host.trim(); require(hostValid(h)){"Ungültiger Hostname / IP"}
        val addresses=InetAddress.getAllByName(h); require(addresses.isNotEmpty() && addresses.all{it.isSiteLocalAddress||it.isLinkLocalAddress||it.isLoopbackAddress}){"Nur lokale/LAN-Drucker sind erlaubt"}
        val configured=portNum() ?: error("Port muss zwischen 1 und 65535 liegen")
        val candidates=listOf(configured,7125,4408,80).distinct()
        var last:Throwable?=null
        for(p in candidates) try {
            val listJson=mrGet(h,p,"/printer/objects/list")
            val list=listJson.getJSONObject("result").getJSONArray("objects")
            val names=(0 until list.length()).map{list.getString(it)}.toSet()
            val q=JSONObject()
            fun req(o:String,f:String){if(o in names)q.put(o,org.json.JSONArray(f.split(',')))}
            req("heaters","available_heaters")
            names.filter{heaterCandidate(it)}.forEach{req(it,"temperature,target,power")}
            names.filter{it.startsWith("temperature_sensor ")||it.startsWith("temperature_fan ")||it.startsWith("heater_generic ")}.forEach{req(it,"temperature,target")}
            req("heater_bed","temperature,target");req("toolhead","position,homed_axes,extruder")
            req("print_stats","state,filename,print_duration,total_duration,info");req("virtual_sdcard","progress,is_active")
            req("motion_report","live_extruder_velocity,live_position");req("gcode_move","gcode_position,extrude_factor,homing_origin")
            val statusJson=mrGet(h,p,"/printer/objects/query?${URLEncoder.encode(q.toString(),"UTF-8")}")
            val status=statusJson.optJSONObject("result")?.optJSONObject("status")?:JSONObject()
            val namesFromHeaters=status.optJSONObject("heaters")?.optJSONArray("available_heaters")
            val heaterList=(0 until (namesFromHeaters?.length()?:0)).mapNotNull{namesFromHeaters?.optString(it)}.filter{it in names && !it.startsWith("heater_bed") && !it.startsWith("extruder_stepper") && !it.startsWith("heater_fan ") && !it.startsWith("verify_heater ")}
            val heaters=heaterList.filter{heaterCandidate(it)||namesFromHeaters!=null}.ifEmpty{names.filter{heaterCandidate(it)}}.distinct().sortedWith(heaterComparator())
            if(heaters.isNotEmpty()){
                heaters.forEach{q.put(it,org.json.JSONArray("[\"temperature\",\"target\",\"power\"]"))}
                val full=mrGet(h,p,"/printer/objects/query?${URLEncoder.encode(q.toString(),"UTF-8")}")
                val extra=full.optJSONObject("result")?.optJSONObject("status")
                if(extra!=null){val it=extra.keys();while(it.hasNext()){val k=it.next();status.put(k,extra.opt(k))}}
            }
            prefs.edit().putString("ip",h).putString("moonraker_port",p.toString()).apply()
            withContext(Dispatchers.Main){snap=PrinterSnapshot(names,status,snap.files,true,"Moonraker · http://${urlHost(h)}:$p",heaters,"http://${urlHost(h)}:$p",listJson.toString(2),statusJson.toString(2),"")}
            return "Verbunden über Moonraker :$p · ${heaters.size} Heizobjekt(e) erkannt."
        } catch(e:Exception){last=e}
        val why=last?.message?:"Keine Antwort"
        try {
            val ws=CrealitySocket(); ws.connect(h)
            try {
                ws.send("get","ReqPrinterPara",1); ws.send("get","reqPrintObjects",1)
                val raw=StringBuilder(); val until=System.currentTimeMillis()+3500
                while(System.currentTimeMillis()<until){
                    val frame=try{ws.receiveText()}catch(_:java.net.SocketTimeoutException){null} ?: continue
                    if(raw.length<24000)raw.append(frame).append('\n')
                }
                val parsed=parseCrealityWsTemps(raw.toString())
                withContext(Dispatchers.Main){snap=PrinterSnapshot(objects=emptySet(),values=parsed.first,connected=false,message="Creality WebSocket :9999 Fallback · nur lesend; ${parsed.second}",extruderNames=(0..3).map{"extruder$it"},connectedUrl="ws://${urlHost(h)}:9999",rawObjects="Moonraker object list nicht verfügbar: $why",rawStatus=raw.toString().take(22000),httpError=why)}
                return "Moonraker :${candidates.joinToString()} fehlgeschlagen; Creality-WebSocket :9999 wurde ausgelesen. Keine Steuerbefehle gesendet."
            } finally { ws.close() }
        } catch(wsError:Exception) {
            withContext(Dispatchers.Main){snap=snap.copy(connected=false,connectedUrl="",rawObjects="",rawStatus="",httpError="HTTP: $why · WebSocket :9999: ${wsError.message}",message="Moonraker/Creality-LAN nicht lesbar: HTTP $why · WS ${wsError.message}")}
        }
        error("Moonraker auf Ports ${candidates.joinToString()} fehlgeschlagen: $why; WebSocket :9999 ebenfalls fehlgeschlagen")
    }
    suspend fun refresh(): String {
        val h=host.trim();val p=portNum()?:error("Ungültiger Port")
        val listJson=mrGet(h,p,"/printer/objects/list");val list=listJson.getJSONObject("result").getJSONArray("objects")
        val names=(0 until list.length()).map{list.getString(it)}.toSet();val q=JSONObject()
        fun req(o:String,f:String){if(o in names)q.put(o,org.json.JSONArray(f.split(',')))}
        req("heaters","available_heaters"); names.filter{heaterCandidate(it)}.forEach{req(it,"temperature,target,power")}
        names.filter{it.startsWith("temperature_sensor ")||it.startsWith("temperature_fan ")||it.startsWith("heater_generic ")}.forEach{req(it,"temperature,target")}
        req("heater_bed","temperature,target");req("toolhead","position,homed_axes,extruder");req("print_stats","state,filename,print_duration,total_duration,info");req("virtual_sdcard","progress,is_active");req("motion_report","live_extruder_velocity,live_position");req("gcode_move","gcode_position,extrude_factor,homing_origin")
        val statusJson=mrGet(h,p,"/printer/objects/query?${URLEncoder.encode(q.toString(),"UTF-8")}");val status=statusJson.optJSONObject("result")?.optJSONObject("status")?:JSONObject()
        val hArr=status.optJSONObject("heaters")?.optJSONArray("available_heaters")
        val heaters=(0 until (hArr?.length()?:0)).mapNotNull{hArr?.optString(it)}.filter{it in names&&!it.startsWith("heater_bed")&&!it.startsWith("extruder_stepper")&&!it.startsWith("heater_fan ")&&!it.startsWith("verify_heater ")}.ifEmpty{names.filter{heaterCandidate(it)}}.distinct().sortedWith(heaterComparator())
        if(heaters.isNotEmpty()){
            heaters.forEach{q.put(it,org.json.JSONArray("[\"temperature\",\"target\",\"power\"]"))}
            val full=mrGet(h,p,"/printer/objects/query?${URLEncoder.encode(q.toString(),"UTF-8")}").optJSONObject("result")?.optJSONObject("status")
            if(full!=null){val it=full.keys();while(it.hasNext()){val k=it.next();status.put(k,full.opt(k))}}
        }
        withContext(Dispatchers.Main){snap=snap.copy(values=status,objects=names,extruderNames=heaters,connected=true,connectedUrl="http://${urlHost(h)}:$p",rawObjects=listJson.toString(2),rawStatus=status.toString(2),httpError="")}
        return ""
    }
    LaunchedEffect(snap.connected,host,port) {
        while(snap.connected) { delay(1800); runCatching { withContext(Dispatchers.IO) { refresh() } }.onFailure { snap=snap.copy(connected=false,message="Verbindung unterbrochen: ${it.message}") } }
    }
    val pageBg=Modifier.fillMaxSize().background(navy).verticalScroll(rootScroll).padding(12.dp)
    Column(pageBg, verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Column { Text("K3 / CONTROL ROOM",color=inkText,fontSize=22.sp,fontWeight=FontWeight.Black,letterSpacing=1.3.sp); Text("KLIPPER · MOONRAKER · CREALITY",color=tealBright,fontSize=11.sp,fontWeight=FontWeight.Bold) }
            Text(if(snap.connected) "● LAN" else "○ OFFLINE",color=if(snap.connected)tealBright else muted,fontSize=12.sp,fontWeight=FontWeight.Bold)
        }
        val nozzleDiagnostics = remember(snap.values, snap.extruderNames) {
            buildString {
                (0..3).forEach { i ->
                    val obj = snap.extruderNames.getOrNull(i) ?: if (i == 0) "extruder" else "extruder$i"
                    val data = snap.values.optJSONObject(obj)
                    val actual = data?.numberOrNull("temperature")?.fmt() ?: "keine Daten"
                    val target = data?.numberOrNull("target")?.fmt() ?: "keine Daten"
                    append("Düse ${i + 1} ($obj): Ist $actual °C · Ziel $target °C")
                    if (i < 3) append('\n')
                }
            }
        }
        CfsFilamentsPanel(host = host, onWrite = onWriteFilament, nozzleData = nozzleDiagnostics, onColors = { slotColors = it })
        AdaptiveRows(
            first = { Panel("VERBINDUNG") {
                Row(horizontalArrangement=Arrangement.spacedBy(7.dp), verticalAlignment=Alignment.CenterVertically) {
                    OutlinedTextField(host,{host=it.trim().take(253)},Modifier.weight(1.6f),label={Text("Host")},singleLine=true)
                    OutlinedTextField(port,{port=it.filter(Char::isDigit).take(5)},Modifier.weight(.8f),label={Text("Moonraker-Port")},singleLine=true)
                }
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button(onClick={runTask { connectAndRead() }},enabled=!busy,colors=ButtonDefaults.buttonColors(containerColor=teal)){Text("Verbinden")}
                    OutlinedButton(onClick={snap=PrinterSnapshot(message="Getrennt")}){Text("Trennen")}
                    OutlinedButton(onClick={runTask { refresh() }},enabled=snap.connected&&!busy){Text("Aktualisieren")}
                }
                Text(snap.message,color=muted,style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=Alignment.CenterVertically){Switch(preview,{preview=it});Text("Vorschau/Demo (keine Druckerbefehle)",color=tealBright,fontSize=12.sp)}
            } },
            second = { Panel("DRUCKSTATUS") {
                val ps=snap.values.optJSONObject("print_stats") ?: JSONObject()
                val sd=snap.values.optJSONObject("virtual_sdcard") ?: JSONObject()
                val progress=sd.optDouble("progress",0.0).toFloat().coerceIn(0f,1f)
                val pos=snap.values.optJSONObject("toolhead")?.optJSONArray("position")
                InfoLine("Status",ps.optString("state","—").ifBlank{"—"}.uppercase(Locale.ROOT))
                InfoLine("Datei",ps.optString("filename","—").ifBlank{"—"})
                InfoLine("X / Y / Z", if(pos!=null&&pos.length()>=3) "%.1f / %.1f / %.1f mm".format(Locale.ROOT,pos.optDouble(0),pos.optDouble(1),pos.optDouble(2)) else "—")
                LinearProgressIndicator(progress=progress,modifier=Modifier.fillMaxWidth(),color=tealBright,trackColor=navy)
                Text("Fortschritt ${(progress*100).toInt()} %",color=inkText) } }
        )
        Panel("TEMPERATUREN / °C") {
            val pagerState = rememberPagerState(pageCount = { 4 })
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { i ->
                val obj = snap.extruderNames.getOrNull(i) ?: if (i == 0) "extruder" else "extruder$i"
                val data = snap.values.optJSONObject(obj)
                NozzleCard(
                    index = i,
                    obj = obj,
                    available = obj in snap.extruderNames,
                    actual = if(preview) demoTemp(i,demoClock) else data?.numberOrNull("temperature"),
                    target = if(preview) 220.0 else data?.numberOrNull("target"),
                    active = if(preview) i==0 else snap.values.optJSONObject("toolhead")?.optString("extruder", "") == obj,
                    velocity = if(preview&&i==0) .8 else snap.values.optJSONObject("motion_report")?.numberOrNull("live_extruder_velocity") ?: 0.0,
                    filamentColor = if(preview) listOf(Color(0xFFFF4C40),Color(0xFF25C7A1),Color(0xFF66A7FF),Color(0xFFFFD64A))[i] else slotColors.getOrNull(i)?.let{runCatching{Color(android.graphics.Color.parseColor("#$it"))}.getOrNull()} ?: filamentColorFor(i),
                    demo = preview,
                    targetInput = tempTargets[i] ?: "200",
                    onTargetChange = { v -> tempTargets = tempTargets + (i to v) },
                    paInput = paValues[i] ?: "",
                    onPaChange = { v -> paValues = paValues + (i to v) },
                    onPaSet = { raw ->
                        val pa = raw.toDoubleOrNull()?.takeIf { it in 0.0..2.0 }
                        if (pa == null) snap = snap.copy(message = "Pressure Advance 0–2 eingeben")
                        else runTask { mrScript(host, portNum() ?: 4408, "SET_PRESSURE_ADVANCE EXTRUDER=$obj ADVANCE=$pa"); "Pressure Advance für $obj auf $pa gesetzt." }
                    },
                    enabled = snap.connected && !preview && obj in snap.extruderNames,
                    onSet = {
                        val t = (tempTargets[i] ?: "200").toIntOrNull()?.takeIf { it in 0..300 }
                        if (t == null) snap = snap.copy(message = "Düsenziel 0–300 °C eingeben")
                        else runTask { mrScript(host, portNum() ?: 4408, "SET_HEATER_TEMPERATURE HEATER=$obj TARGET=$t"); "${obj} Ziel ${t} °C gesetzt." }
                    }
                )
            }
            Text("Düse ${pagerState.currentPage + 1}/4", color = tealBright, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
            if(snap.extruderNames.isEmpty()) Text("Keine Düsen-Heizobjekte von Moonraker gemeldet · für Werte: keine Daten.",color=muted,style=MaterialTheme.typography.bodySmall)
            else Text("Datenquelle: Moonraker/Klipper · extruder, extruder1, extruder2, extruder3. Nicht gemeldete Felder: keine Daten.",color=muted,style=MaterialTheme.typography.bodySmall)
            var showDiag by remember { mutableStateOf(false) }
            OutlinedButton(onClick={showDiag=!showDiag}){Text(if(showDiag)"Diagnose schließen" else "Verbindungsdiagnose anzeigen")}
            if(showDiag){
                Text("URL: ${snap.connectedUrl.ifBlank{"nicht verbunden"}} · Status: ${snap.message}",color=if(snap.httpError.isBlank())muted else danger,fontSize=11.sp)
                if(snap.httpError.isNotBlank()) Text("HTTP/Netzwerkfehler: ${snap.httpError}",color=danger,fontSize=11.sp)
                Text("Gefundene Heizobjekte: ${snap.extruderNames.joinToString().ifBlank{"keine"}}",color=muted,fontSize=11.sp)
                Text("objects/list:",color=tealBright,fontSize=11.sp);Text(snap.rawObjects.ifBlank{"Noch keine Antwort"},color=muted,fontSize=10.sp)
                Text("Letzte Statusantwort:",color=tealBright,fontSize=11.sp);Text(snap.rawStatus.ifBlank{"Noch keine Antwort"},color=muted,fontSize=10.sp)
                OutlinedButton(onClick={clipboard.setPrimaryClip(ClipData.newPlainText("CFS-Tag Moonraker Diagnose","URL=${snap.connectedUrl}\nFehler=${snap.httpError}\nobjects/list=${snap.rawObjects}\nstatus=${snap.rawStatus}"));snap=snap.copy(message="Diagnose in Zwischenablage kopiert")}){Text("Diagnose kopieren")}
            }
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                HeaterDrawing("BETT",snap.values.optJSONObject("heater_bed")?.optDouble("temperature",0.0)?:0.0)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    val b=snap.values.optJSONObject("heater_bed")?:JSONObject()
                    Text("${b.optDouble("temperature",0.0).fmt()} / ${b.optDouble("target",0.0).fmt()} °C",color=inkText,fontWeight=FontWeight.Bold)
                    OutlinedTextField(targetBed,{targetBed=it.filter(Char::isDigit).take(3)},Modifier.fillMaxWidth(),label={Text("Ziel °C · 0–120")},singleLine=true)
                    Button(onClick={val t=targetBed.toIntOrNull()?.takeIf{it in 0..120};if(t==null)snap=snap.copy(message="Betttemperatur 0–120 °C eingeben") else runTask{mrScript(host,portNum()?:4408,"SET_HEATER_TEMPERATURE HEATER=heater_bed TARGET=$t");"Heizbett Ziel ${t} °C gesetzt."}},enabled=snap.connected,colors=ButtonDefaults.buttonColors(containerColor=teal)){Text("Setzen")}
                }
            }
            val sensors=snap.objects.filter { it.startsWith("temperature_sensor ") || it.startsWith("temperature_fan ") }
            sensors.forEach { name -> val reading=snap.values.optJSONObject(name); if(reading!=null) InfoLine(name.removePrefix("temperature_sensor ").removePrefix("temperature_fan "), "${reading.optDouble("temperature",0.0).fmt()} / ${reading.optDouble("target",0.0).fmt()} °C") }
        }
        AdaptiveRows(
            first = { Panel("FLOW % · GLOBAL M221") {
                OutlinedTextField(flow,{flow=it.filter(Char::isDigit).take(3)},Modifier.fillMaxWidth(),label={Text("Flow % · 1–200")},singleLine=true)
                Button(onClick={val n=flow.toIntOrNull()?.takeIf{it in 1..200};if(n==null)snap=snap.copy(message="Flow 1–200 % eingeben") else runTask{mrScript(host,portNum()?:4408,"M221 S$n");"Flow auf $n % gesetzt."}},enabled=snap.connected,colors=ButtonDefaults.buttonColors(containerColor=teal)){Text("Setzen")} } },
            second = { Panel("BEWEGEN") {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) { Text("Schritt mm",color=muted); Box { OutlinedButton(onClick={showSteps=true}){Text(moveStep)}; DropdownMenu(expanded=showSteps,onDismissRequest={showSteps=false}) { listOf("0.1","1","5","10").forEach{DropdownMenuItem(text={Text(it)},onClick={moveStep=it;showSteps=false})} } } }
                val blocked=currentPrint()
                listOf(listOf("X−" to "X-", "X+" to "X+"),listOf("Y−" to "Y-", "Y+" to "Y+"),listOf("Z−" to "Z-", "Z+" to "Z+")).forEach { pair ->
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) { pair.forEach{(label,axis)-> OutlinedButton(modifier=Modifier.weight(1f),onClick={val dist=moveStep.toDoubleOrNull()?:1.0;runTask{mrScript(host,portNum()?:4408,"SAVE_GCODE_STATE NAME=_CFSTAG_MOVE\nG91\nG1 ${axis.dropLast(1)}${if(axis.endsWith("+")) dist else -dist} F3000\nRESTORE_GCODE_STATE NAME=_CFSTAG_MOVE");"$label ${dist} mm angefordert."}},enabled=snap.connected&&!blocked){Text(label)} } }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("Home alle" to "G28","Home XY" to "G28 X Y","Home Z" to "G28 Z").forEach{(label,cmd)->OutlinedButton(onClick={confirm="$label ausführen?"},enabled=snap.connected&&!blocked){Text(label,fontSize=11.sp)} }}
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) { OutlinedButton(onClick={confirm="Motoren deaktivieren?"},enabled=snap.connected&&!blocked){Text("Motoren aus")} }
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    OutlinedButton(onClick={extrude(host,portNum(),snap,10.0){runTask(it)}},enabled=snap.connected&&!blocked,modifier=Modifier.weight(1f)){Text("Extrudieren 10 mm")}
                    OutlinedButton(onClick={extrude(host,portNum(),snap,-10.0){runTask(it)}},enabled=snap.connected&&!blocked,modifier=Modifier.weight(1f)){Text("Zurückziehen 10 mm")}
                }
                if(blocked) Text("Bewegung während Druck/Pause gesperrt.",color=muted,style=MaterialTheme.typography.bodySmall) } },
        )
        Panel("DATEIEN / DRUCK") {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Button(onClick={runTask{val arr=mrGet(host,portNum()?:4408,"/server/files/list?root=gcodes").optJSONArray("result")?:org.json.JSONArray();val list=(0 until arr.length()).mapNotNull{arr.optJSONObject(it)?.optString("path")}.filter{it.isNotBlank()}.sorted();withContext(Dispatchers.Main){snap=snap.copy(files=list,message="${list.size} Datei(en) geladen.")};"Dateiliste aktualisiert."}},enabled=snap.connected&&!busy,colors=ButtonDefaults.buttonColors(containerColor=teal)){Text("Dateien laden")};if(selectedFile.isNotBlank())Text(selectedFile,color=tealBright,modifier=Modifier.align(Alignment.CenterVertically))}
            if(snap.files.isEmpty()) Text("Noch keine Dateiliste geladen.",color=muted) else Column { snap.files.forEach{f->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=selectedFile==f,onClick={selectedFile=f});Text(f,color=inkText,modifier=Modifier.weight(1f))}} }
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){Button(onClick={confirm="Druckdatei '$selectedFile' starten?"},enabled=snap.connected&&selectedFile.isNotBlank(),colors=ButtonDefaults.buttonColors(containerColor=teal)){Text("Druck starten")};OutlinedButton(onClick={runTask{mrPost(host,portNum()?:4408,"/printer/print/pause",JSONObject());"Pause angefordert."}},enabled=snap.connected){Text("Pause")};OutlinedButton(onClick={runTask{mrPost(host,portNum()?:4408,"/printer/print/resume",JSONObject());"Fortsetzen angefordert."}},enabled=snap.connected){Text("Fortsetzen")};OutlinedButton(onClick={confirm="Druck wirklich abbrechen?"},enabled=snap.connected){Text("Abbrechen",color=danger)} }
        }
        Panel("CREALITY · MAKROS · KAMERA") {
            Text("Zusätzliche Creality-WebSocket-Steuerung, Makros, Lüfter, Licht, Geschwindigkeit und Kamera",color=muted)
            OutlinedButton(onClick={showLegacy=!showLegacy}){Text(if(showLegacy)"Zusatzsteuerung schließen" else "Zusatzsteuerung öffnen")}
            if(showLegacy) LegacyPrinterScreen()
        }
        Text("LAN only · HTTP-Steuerung unverschlüsselt. Befehle werden nur nach manueller Aktion gesendet.",color=muted,style=MaterialTheme.typography.bodySmall)
    }
    if(confirm.isNotBlank()) AlertDialog(onDismissRequest={confirm=""},title={Text("Bestätigung")},text={Text(confirm)},confirmButton={TextButton(onClick={val action=confirm;confirm="";when{action.startsWith("Druckdatei") -> runTask{mrRequest(host,portNum()?:4408,"POST","/printer/print/start?filename=${URLEncoder.encode(selectedFile,"UTF-8")}",null);"Druckstart über Moonraker übergeben."};action.contains("abbrechen",true)->runTask{mrPost(host,portNum()?:4408,"/printer/print/cancel",JSONObject());"Druckabbruch angefordert."};action.startsWith("Motoren") -> runTask{mrScript(host,portNum()?:4408,"M18");"Motoren deaktiviert."};else->runTask{mrScript(host,portNum()?:4408,action.substringBefore(" ausführen?").let{when(it){"Home alle"->"G28";"Home XY"->"G28 X Y";else->"G28 Z"}});"Home angefordert."}}}){Text("Bestätigen")}},dismissButton={TextButton(onClick={confirm=""}){Text("Zurück")}})
}

@Composable private fun AdaptiveRows(first:@Composable ()->Unit,second:@Composable ()->Unit){ BoxWithConstraints(Modifier.fillMaxWidth()){if(maxWidth>=700.dp) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){Box(Modifier.weight(1f)){first()};Box(Modifier.weight(1f)){second()}} else Column(verticalArrangement=Arrangement.spacedBy(10.dp)){first();second()}} }

@Composable internal fun Panel(title:String, content:@Composable ColumnScope.()->Unit){ Surface(color=panelColor,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Text(title,color=tealBright,fontSize=13.sp,fontWeight=FontWeight.Bold,letterSpacing=1.sp);content()}} }
@Composable private fun InfoLine(label:String,value:String){ Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(label,color=muted);Text(value,color=inkText,fontWeight=FontWeight.Medium,modifier=Modifier.widthIn(max=210.dp))} }
private fun Double.fmt():String=String.format(Locale.ROOT,"%.1f",this)

@Composable private fun NozzleCard(index:Int,obj:String,available:Boolean,actual:Double?,target:Double?,active:Boolean,velocity:Double,filamentColor:Color,demo:Boolean,targetInput:String,onTargetChange:(String)->Unit,paInput:String,onPaChange:(String)->Unit,onPaSet:(String)->Unit,enabled:Boolean,onSet:()->Unit){
    val temp=actual ?: 0.0
    val heat=((temp-25.0)/260.0).toFloat().coerceIn(0f,1f); val activeUse=active||(target ?: 0.0)>0
    val animatedHeat by animateFloatAsState(heat,animationSpec=tween(1100),label="heat-$index")
    val transition= rememberInfiniteTransition(label="nozzle-$index")
    val phase by transition.animateFloat(0f,1f,infiniteRepeatable(tween(850+index*130),RepeatMode.Restart),label="phase-$index")
    val moving=active && velocity>.03
    var expanded by remember(obj){mutableStateOf(false)}
    Surface(color=navy,shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().border(1.dp,if(activeUse)teal.copy(alpha=.55f) else muted.copy(alpha=.18f),RoundedCornerShape(10.dp)).clickable{expanded=!expanded}) {
        Column(Modifier.fillMaxWidth().padding(horizontal=12.dp, vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Text("DÜSE ${index+1}",color=inkText,fontWeight=FontWeight.Bold,fontSize=14.sp)
            BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
                val graphicWidth=(maxWidth*.58f).coerceIn(64.dp,120.dp)
                HotendGraphic(animatedHeat,activeUse,moving,phase,velocity<0,filamentColor,Modifier.width(graphicWidth).height(136.dp))
            }
            Text("${actual?.fmt() ?: "keine Daten"} / ${target?.fmt() ?: "keine Daten"} °C",color=if((actual ?: 0.0)/300.0>.55)Color(0xFFFFA660) else inkText,fontSize=16.sp,fontWeight=FontWeight.Bold)
            Text(if(expanded)"Details schließen" else "Tippen für Details",color=tealBright,fontSize=11.sp)
            if(expanded){
                Text("Datenquelle: Moonraker/Klipper · $obj${if(available) "" else " · nicht gemeldet"}",color=muted,fontSize=11.sp)
                Text(if(demo)"Demo: Vorschau läuft · keine Befehle gesendet" else "Material: CFS-Slotfarbe, falls erkannt · ${filamentColor.toHexString()}",color=muted,fontSize=11.sp)
                if(available){
                    OutlinedTextField(targetInput,onTargetChange,Modifier.fillMaxWidth(),label={Text("Ziel °C · 0–300")},singleLine=true,enabled=enabled)
                    OutlinedButton(onClick=onSet,enabled=enabled,modifier=Modifier.fillMaxWidth()){Text("Temperatur setzen")}
                    if(obj.startsWith("extruder") && !obj.startsWith("extruder_stepper")) {
                        OutlinedTextField(paInput,onPaChange,Modifier.fillMaxWidth(),label={Text("Pressure Advance · 0–2")},singleLine=true,enabled=enabled)
                        OutlinedButton(onClick={onPaSet(paInput)},enabled=enabled,modifier=Modifier.fillMaxWidth()){Text("Pressure Advance setzen")}
                    }
                } else Text("Für diese Düse sind keine Steuerbefehle freigeschaltet, da Moonraker keinen Heater gemeldet hat.",color=muted,fontSize=11.sp)
            }
        }
    }
}
private fun JSONObject.numberOrNull(key:String):Double? {
    val value=opt(key)
    val number=when(value){ is Number -> value.toDouble(); is String -> value.toDoubleOrNull(); else -> null }
    return number?.takeIf { it.isFinite() }
}
@Composable private fun HotendGraphic(heat:Float,active:Boolean,moving:Boolean,phase:Float,retract:Boolean,filamentColor:Color,modifier:Modifier=Modifier){
    var pile by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(moving,retract){while(moving&&!retract){delay(90);pile+=.025f;if(pile>1f)pile=0f}}
    Canvas(modifier){val w=size.width;val h=size.height;val cx=w*.50f
        val t=heat.coerceIn(0f,1f);val glowAlpha=(t*.96f).coerceIn(0f,1f)
        val hot=Color(0xFFFF2515);val orange=Color(0xFFFF7A20);val metal=Color(0xFFB5C1C5)
        val hotColor=lerpColor(Color(0xFF46545B),lerpColor(orange,hot,((t-.45f)/.55f).coerceIn(0f,1f)),t)
        if(t>.03f){drawCircle(Color(0xFFFF3218).copy(alpha=.08f+t*.20f),w*(.23f+t*.13f),Offset(cx,h*.57f));drawCircle(Color(0xFFFF5A20).copy(alpha=.08f+t*.23f),w*(.16f+t*.10f),Offset(cx,h*.56f))}
        for(k in 0..4){val y=h*(.06f+k*.055f);drawLine(Color(0xFF86949B),Offset(w*.28f,y),Offset(w*.72f,y),strokeWidth=3f)}
        drawLine(metal,Offset(cx,h*.06f),Offset(cx,h*.37f),strokeWidth=w*.15f)
        drawRect(Color(0xFF596873),Offset(w*.25f,h*.38f),Size(w*.5f,h*.19f))
        drawRect(lerpColor(Color(0xFF64747C),hotColor,glowAlpha),Offset(w*.19f,h*.40f),Size(w*.62f,h*.16f))
        val path=androidx.compose.ui.graphics.Path().apply{moveTo(w*.31f,h*.59f);lineTo(w*.69f,h*.59f);lineTo(cx,h*.79f);close()};drawPath(path,lerpColor(metal,hotColor,glowAlpha))
        drawLine(lerpColor(Color(0xFF46545B),hot,glowAlpha),Offset(cx,h*.79f),Offset(cx,h*.87f),strokeWidth=3f)
        drawLine(filamentColor,Offset(cx,h*.06f),Offset(cx,h*.78f),strokeWidth=2.1f)
        if(moving&&!retract){val pos=(phase*.86f);val py=h*(.64f+pos*.22f);drawCircle(filamentColor,w*.065f,Offset(cx,py));drawLine(filamentColor,Offset(cx,h*.79f),Offset(cx,h*.91f),strokeWidth=2.6f);val turns=1+(pile*5).toInt();for(j in 0 until turns){val r=w*(.05f+j*.018f);val yy=h*(.91f+j*.008f);drawArc(filamentColor.copy(alpha=.95f),180f,180f,false,Offset(cx-r,yy-r*.32f),Size(r*2,r*.64f),style=androidx.compose.ui.graphics.drawscope.Stroke(width=2f))}}
        drawLine(muted,Offset(w*.91f,h*.06f),Offset(w*.91f,h*.78f),strokeWidth=2f)
        for(i in 0..6){val y=h*(.06f+i*.12f);drawLine(muted,Offset(w*.87f,y),Offset(w*.95f,y),strokeWidth=1f)}
        val marker=h*(.78f-heat*.7f);drawCircle(tealBright,w*.055f,Offset(w*.91f,marker))
    }
}
private fun lerpColor(a:Color,b:Color,t:Float)=androidx.compose.ui.graphics.lerp(a,b,t.coerceIn(0f,1f))

private fun parseCrealityWsTemps(raw:String):Pair<JSONObject,String>{
    val out=JSONObject();var found=0;var active=0
    for(line in raw.lineSequence().filter{it.isNotBlank()}) try {
        val root=JSONObject(line)
        val selected=root.optJSONObject("nozzleState")?.optInt("selected",0)?:root.optInt("selected",0)
        if(selected in 1..4)active=selected-1
        val temps=root.opt("nozzleTemp")
        when(temps){
            is Number -> { val i=if(active in 0..3)active else 0;out.put("extruder$i",JSONObject().put("temperature",temps.toDouble()));found++ }
            is org.json.JSONArray -> for(i in 0 until minOf(4,temps.length())) if(temps.opt(i) is Number){out.put("extruder$i",JSONObject().put("temperature",temps.optDouble(i)));found++}
            is JSONObject -> for(i in 0..3){val v=temps.opt("nozzle$i")?:temps.opt("extruder$i");if(v is Number){out.put("extruder$i",JSONObject().put("temperature",v.toDouble()));found++}}
        }
        for(i in 0..3){val v=root.opt("nozzleTemp$i")?:root.opt("nozzle_temp_$i");if(v is Number){val d=out.optJSONObject("extruder$i")?:JSONObject();d.put("temperature",v.toDouble());out.put("extruder$i",d);found++}}
        val ns=root.optJSONObject("nozzleState")?.optJSONArray("nozzles")
        if(ns!=null) for(i in 0 until minOf(4,ns.length())) {val n=ns.optJSONObject(i)?:continue; val d=out.optJSONObject("extruder$i")?:JSONObject();if(n.has("targetTemp"))d.put("target",n.optDouble("targetTemp"));for(k in listOf("temperature","nozzleTemp","temp","actualTemp"))if(n.opt(k) is Number){d.put("temperature",n.optDouble(k));found++};out.put("extruder$i",d)}
    }catch(_:Exception){}
    return out to if(found>0)"Temperaturfelder erkannt: $found (Feldschema siehe Rohantwort)" else "keine bekannten per-Düse-Temperaturfelder in den empfangenen Frames"
}
private fun heaterCandidate(n:String):Boolean { val x=n.lowercase(Locale.ROOT);return (x=="extruder"||x.matches(Regex("extruder[0-9]+"))) || x.startsWith("heater_generic ") || ((x.contains("nozzle")||x.contains("hotend")) && !x.contains("fan") && !x.contains("stepper")) }
private fun heaterComparator()=compareBy<String>{ it.filter(Char::isDigit).toIntOrNull()?:if(it=="extruder")0 else 99 }.thenBy{it}
private fun demoTemp(i:Int,now:Long):Double=if(i==0) (140.0 + ((now%9000L)/9000.0)*80.0) else 45.0 + 15.0*kotlin.math.sin(now/2200.0+i)
private fun Color.toHexString():String="#%02X%02X%02X".format((red*255).toInt(),(green*255).toInt(),(blue*255).toInt())
private fun filamentColorFor(i:Int):Color= listOf(Color(0xFFFF6B5E),Color(0xFF55C9A5),Color(0xFF78A8FF),Color(0xFFFFD166)).getOrElse(i){muted}
@Composable private fun HeaterDrawing(label:String,temp:Double){Canvas(Modifier.width(82.dp).height(60.dp)){val x=size.width;val y=size.height;drawRoundRect(Color(0xFF57666D),Offset(x*.08f,y*.15f),Size(x*.84f,y*.7f),cornerRadius=androidx.compose.ui.geometry.CornerRadius(7f));val c=Color(0xFFFF7840).copy(alpha=(temp/100).toFloat().coerceIn(.15f,.9f));for(i in 0..3)drawLine(c,Offset(x*(.22f+i*.18f),y*.28f),Offset(x*(.22f+i*.18f),y*.72f),strokeWidth=3f)} }
private fun mrGet(host:String,port:Int,path:String):JSONObject=mrRequest(host,port,"GET",path,null)
private fun mrPost(host:String,port:Int,path:String,body:JSONObject):JSONObject=mrRequest(host,port,"POST",path,body)
private fun mrScript(host:String,port:Int,script:String):JSONObject=mrPost(host,port,"/printer/gcode/script",JSONObject().put("script",script))
private fun mrRequest(host:String,port:Int,method:String,path:String,body:JSONObject?):JSONObject { require(host.matches(Regex("[A-Za-z0-9.:-]+"))) { "Ungültiger Host" }; require(port in 1..65535) { "Ungültiger Port" }; val addresses=InetAddress.getAllByName(host); require(addresses.isNotEmpty() && addresses.all { it.isSiteLocalAddress || it.isLinkLocalAddress || it.isLoopbackAddress }) { "Moonraker nur über LAN erreichbar" }; val h=if(host.contains(':')&&!host.startsWith("["))"[$host]" else host;val c=URL("http://$h:$port$path").openConnection() as HttpURLConnection;c.requestMethod=method;c.connectTimeout=3500;c.readTimeout=5000;if(body!=null){c.doOutput=true;c.setRequestProperty("Content-Type","application/json");c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}};val code=c.responseCode;val stream=if(code in 200..299)c.inputStream else c.errorStream;val text=stream?.bufferedReader()?.use{it.readText()}?:"";check(code in 200..299){"Moonraker HTTP $code: ${text.take(200)}"};return JSONObject(text) }
private fun extrude(host:String,port:Int?,snap:PrinterSnapshot,delta:Double,launch:(suspend ()->String)->Unit){ if(!snap.connected)return;val obj=snap.values.optJSONObject("toolhead")?.optString("extruder","extruder")?:"extruder";val temp=snap.values.optJSONObject(obj)?.optDouble("temperature",0.0)?:0.0;if(temp<180){launch { error("Extrudieren gesperrt: Düse unter sicherer Temperatur (180 °C).") };return};if(snap.values.optJSONObject("print_stats")?.optString("state","")?.lowercase(Locale.ROOT) in setOf("printing","paused")){launch { error("Extrudieren während des Drucks gesperrt.") };return};launch {val p=port?:4408;mrScript(host,p,"SAVE_GCODE_STATE NAME=_CFSTAG_EXTRUDE\nM83\nG1 E$delta F300\nRESTORE_GCODE_STATE NAME=_CFSTAG_EXTRUDE");"${if(delta>0)"Extrudieren" else "Zurückziehen"} ${kotlin.math.abs(delta).toInt()} mm angefordert."} }
