package com.example.cfstag

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.InetAddress
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

private data class FilamentSlot(val box:Int,val slot:Int,val loaded:Boolean,val material:String,val color:String,val brand:String,val remaining:String?,val raw:JSONObject)
private fun parseSlots(root:JSONObject):List<FilamentSlot>{
    val info=root.optJSONObject("boxsInfo") ?: root.optJSONObject("result")?.optJSONObject("boxsInfo") ?: root
    val boxes=info.optJSONArray("materialBoxs") ?: return emptyList()
    val result=mutableListOf<FilamentSlot>()
    for(b in 0 until boxes.length()){
        val box=boxes.optJSONObject(b)?:continue
        val boxId=box.optInt("id",b)
        val materials=box.optJSONArray("materials")?:continue
        for(i in 0 until materials.length()){
            val m=materials.optJSONObject(i)?:continue
            val state=m.optInt("state",0)
            val material=listOf("name","type").firstNotNullOfOrNull { k->m.optString(k).takeIf{it.isNotBlank()&&it!="null"} } ?: "unbekannt"
            val brand=m.optString("vendor").takeIf{it.isNotBlank()&&it!="null"} ?: "unbekannt"
            val rawColor=m.optString("color").trim().removePrefix("#").uppercase(Locale.ROOT)
            val color=(if(rawColor.length==7&&rawColor.startsWith("0")) rawColor.drop(1) else rawColor).takeIf{it.matches(Regex("[0-9A-F]{6}"))} ?: ""
            val percent=m.optDouble("percent",Double.NaN).takeIf{it.isFinite()&&it>=0}
            val len=m.optDouble("remaining_length",Double.NaN).takeIf{it.isFinite()&&it>=0}
            val remaining=when{len!=null->"${"%.0f".format(Locale.ROOT,len)} m";percent!=null->"${percent.toInt()} %";else->null}
            result.add(FilamentSlot(boxId,m.optInt("id",i),state==1,material,color,brand,remaining,m))
        }
    }
    return result
}

@Composable
internal fun CfsFilamentsPanel(host:String,onWrite:(String,String?,Int?)->Unit,nozzleData:String="keine Daten",onColors:(List<String>)->Unit={}) {
    val context= LocalContext.current
    val prefs= remember { context.getSharedPreferences("printer",Context.MODE_PRIVATE) }
    var slots by remember { mutableStateOf<List<FilamentSlot>>(emptyList()) }
    var raw by remember { mutableStateOf("") }
    var printerName by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("CFS-Daten noch nicht empfangen") }
    var selected by remember { mutableStateOf<FilamentSlot?>(null) }
    LaunchedEffect(slots){ onColors(slots.sortedWith(compareBy<FilamentSlot>{it.box}.thenBy{it.slot}).map{it.color}) }
    LaunchedEffect(host){
        if(host.isBlank()) { status="Drucker-IP eingeben, dann CFS abrufen"; return@LaunchedEffect }
        withContext(Dispatchers.IO){ runCatching {
            val addresses=InetAddress.getAllByName(host); require(addresses.all{it.isSiteLocalAddress||it.isLinkLocalAddress||it.isLoopbackAddress}){"Nur LAN-Drucker"}
            val moonrakerSlots = loadMoonrakerSlots(host)
            if(moonrakerSlots.isNotEmpty()) withContext(Dispatchers.Main){slots=moonrakerSlots;status="Moonraker box · ${moonrakerSlots.size} Slot(s)"}
            CrealitySocket().useCfs(host) { socket ->
                socket.send("get","ReqPrinterPara",1); socket.send("get","boxsInfo",1)
                val deadline=System.currentTimeMillis()+6000
                while(System.currentTimeMillis()<deadline){
                    val msg=socket.receiveText() ?: continue
                    withContext(Dispatchers.Main){ raw=msg }
                    val json=runCatching{JSONObject(msg)}.getOrNull()?:continue
                    val parsed=parseSlots(json)
                    val info=json.optJSONObject("boxsInfo") ?: json
                    val model=listOf("model","modelName","printerModel","machineType","hostname","hostName").firstNotNullOfOrNull{info.optString(it).takeIf{x->x.isNotBlank()&&x!="null"}} ?: "Creality K3-Klasse · $host"
                    withContext(Dispatchers.Main){
                        printerName=model
                        if(json.has("boxsInfo")||parsed.isNotEmpty()){slots=parsed;status=if(parsed.isEmpty())"CFS-Antwort erhalten · keine Slots erkannt" else "CFS :9999 · ${parsed.size} Slot(s) gemeldet"}
                    }
                }
            }
        }.onFailure { withContext(Dispatchers.Main){if(slots.isEmpty())status="CFS :9999 / Moonraker nicht verfügbar · ${it.message ?: "keine Antwort"}"} } }
    }
    Panel("DRUCKER & CFS-FILAMENTE") {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            PrinterIllustration(Modifier.width(112.dp).height(92.dp))
            Column(Modifier.weight(1f)){
                Text(printerName.ifBlank{prefs.getString("printer_model","Creality K3-Klasse")?:"Creality K3-Klasse"},color=Color(0xFFE5EDF0),fontWeight=FontWeight.Bold)
                Text(if(host.isBlank())"Verbinde einen Drucker, um Name/Hostname zu erkennen" else "Hostname · $host",color=Color(0xFF9AAAB3),fontSize=12.sp)
                Text(status,color=Color(0xFF38C5A5),fontSize=12.sp)
            }
        }
        if(slots.isEmpty()) Text("Material, Farbe und Restmenge werden nicht geraten. Bei fehlenden Daten: unbekannt/leer.",color=Color(0xFF9AAAB3),fontSize=12.sp)
        else LazyRow(horizontalArrangement=Arrangement.spacedBy(9.dp),contentPadding=PaddingValues(vertical=3.dp)){
            items(slots){ slot-> FilamentSpoolCard(slot){ selected=slot } }
        }
        if(raw.isNotBlank()) {
            val clip=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            if(slots.isEmpty()) Text("Antwort empfangen, Slots konnten nicht ausgewertet werden.",color=Color(0xFFFFA660),fontSize=12.sp)
            OutlinedButton(onClick={clip.setPrimaryClip(ClipData.newPlainText("Creality boxsInfo + Düsen", "$raw\n\nMoonraker-Düsendaten (letzter Status):\n$nozzleData"));status="Rohe Antwort und Düsendaten kopiert"}){Text("Raw-Antwort kopieren (Diagnose)")}
        }
    }
    selected?.let { slot -> AlertDialog(onDismissRequest={selected=null},title={Text("Slot ${slot.box}:${slot.slot}")},text={Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
        Text("${slot.brand} · ${slot.material}");Text("Farbe · ${slot.color.ifBlank{"unbekannt"}}");Text("Rest · ${slot.remaining?:"unbekannt"}");if(!slot.loaded)Text("Status · leer / nicht geladen")
    }},confirmButton={TextButton(onClick={
        if(slot.loaded){val m=slot.material.takeIf{it!="unbekannt"};val c=slot.color.takeIf{it.isNotBlank()};onWrite(m?:"",c,null)}
        selected=null
    },enabled=slot.loaded){Text("Auf Tag schreiben")}},dismissButton={TextButton(onClick={selected=null}){Text("Schließen")}})
    }
}

private fun loadMoonrakerSlots(host:String):List<FilamentSlot>{
    for(port in listOf(4408,7125)) try {
        val addr=if(host.contains(":"))"[$host]" else host
        fun get(path:String)= (URL("http://$addr:$port$path").openConnection() as HttpURLConnection).run { connectTimeout=1000;readTimeout=1300;inputStream.bufferedReader().use{JSONObject(it.readText())} }
        val names=get("/printer/objects/list").getJSONObject("result").getJSONArray("objects")
        if((0 until names.length()).none{names.optString(it)=="box"})continue
        val query=JSONObject().put("box",org.json.JSONArray(listOf("same_material","T1","T2","T3","T4")))
        val box=get("/printer/objects/query?${URLEncoder.encode(query.toString(),"UTF-8")}").optJSONObject("result")?.optJSONObject("status")?.optJSONObject("box")?:continue
        val result=mutableListOf<FilamentSlot>()
        for(t in 1..4){val tray=box.optJSONObject("T$t")?:continue
            val types=tray.optJSONArray("material_type")?:continue;val colors=tray.optJSONArray("color_value");val remaining=tray.optJSONArray("remain_len")
            for(i in 0 until types.length()){
                val name=types.optString(i).takeIf{it.isNotBlank()&&it!="null"}?:continue
                val rawColor=(colors?.optString(i)?:"").removePrefix("#").let{if(it.length==7&&it.startsWith("0"))it.drop(1) else it}.uppercase(Locale.ROOT).takeIf{it.matches(Regex("[0-9A-F]{6}"))}?:""
                val rem=remaining?.optString(i)?.toDoubleOrNull()?.takeIf{it>=0}?.let{"${"%.0f".format(Locale.ROOT,it)} m"}
                result.add(FilamentSlot(t,i,true,name,rawColor,"unbekannt",rem,JSONObject().put("source","Moonraker box")))
            }
        }
        if(result.isNotEmpty())return result
    }catch(_:Exception){}
    return emptyList()
}

private suspend fun CrealitySocket.useCfs(host:String,block:suspend (CrealitySocket)->Unit){try{connect(host);block(this)}finally{close()}}

@Composable private fun FilamentSpoolCard(slot:FilamentSlot,onClick:()->Unit){
    val transition= rememberInfiniteTransition(label="spool-${slot.box}-${slot.slot}")
    val rotation by transition.animateFloat(0f,360f,infiniteRepeatable(tween(5500, easing=LinearEasing),RepeatMode.Restart),label="spool-turn")
    val color=if(slot.color.isNotBlank()) Color(android.graphics.Color.parseColor("#${slot.color}")) else Color(0xFF707A80)
    Surface(color=Color(0xFF111821),shape=RoundedCornerShape(12.dp),modifier=Modifier.width(150.dp).clickable(onClick=onClick).border(1.dp,Color(0xFF31434D),RoundedCornerShape(12.dp))){
        Column(Modifier.padding(9.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
            Canvas(Modifier.width(78.dp).height(60.dp)){val cx=size.width/2;val cy=size.height/2;val r=size.height*.39f
                drawCircle(Color(0xFF59666D),r,Offset(cx,cy));drawCircle(color.copy(alpha=if(slot.loaded).88f else .22f),r*.78f,Offset(cx,cy));drawCircle(Color(0xFF1B2630),r*.43f,Offset(cx,cy));drawCircle(Color(0xFF87949A),r*.2f,Offset(cx,cy));drawLine(Color.White.copy(alpha=.32f),Offset(cx,cy-r*.7f),Offset(cx+kotlin.math.cos(Math.toRadians(rotation.toDouble())).toFloat()*r*.75f,cy+kotlin.math.sin(Math.toRadians(rotation.toDouble())).toFloat()*r*.75f),strokeWidth=2f)
            }
            Text("Box ${slot.box} · Slot ${slot.slot}",color=Color(0xFF38C5A5),fontWeight=FontWeight.Bold,fontSize=11.sp)
            Text(if(slot.loaded)slot.material else "leer",color=Color(0xFFE5EDF0),fontSize=12.sp,maxLines=1)
            Text(if(slot.loaded)slot.brand else "unbekannt",color=Color(0xFF9AAAB3),fontSize=11.sp,maxLines=1)
            Text(slot.remaining?:"Rest unbekannt",color=Color(0xFF9AAAB3),fontSize=10.sp)
        }
    }
}

@Composable private fun PrinterIllustration(modifier:Modifier=Modifier){
    Canvas(modifier){val w=size.width;val h=size.height
        drawRoundRect(Color(0xFF273943),Offset(w*.13f,h*.05f),Size(w*.75f,h*.88f),cornerRadius=androidx.compose.ui.geometry.CornerRadius(w*.04f))
        drawRoundRect(Color(0xFF101A20),Offset(w*.24f,h*.16f),Size(w*.53f,h*.55f),cornerRadius=androidx.compose.ui.geometry.CornerRadius(w*.025f))
        drawLine(Color(0xFF92A5AC),Offset(w*.31f,h*.19f),Offset(w*.7f,h*.19f),strokeWidth=w*.025f)
        drawLine(Color(0xFF92A5AC),Offset(w*.34f,h*.19f),Offset(w*.34f,h*.63f),strokeWidth=w*.02f)
        drawLine(Color(0xFF92A5AC),Offset(w*.67f,h*.19f),Offset(w*.67f,h*.63f),strokeWidth=w*.02f)
        drawLine(Color(0xFF38C5A5),Offset(w*.38f,h*.52f),Offset(w*.63f,h*.52f),strokeWidth=w*.025f)
        val p=Path().apply{moveTo(w*.49f,h*.36f);lineTo(w*.55f,h*.36f);lineTo(w*.52f,h*.45f);close()};drawPath(p,Color(0xFFFF9D55))
        drawRoundRect(Color(0xFF43565E),Offset(w*.18f,h*.74f),Size(w*.66f,h*.12f),cornerRadius=androidx.compose.ui.geometry.CornerRadius(w*.03f))
        drawCircle(Color(0xFF38C5A5),w*.025f,Offset(w*.76f,h*.11f))
    }
}
