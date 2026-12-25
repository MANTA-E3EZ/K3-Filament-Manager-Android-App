package com.example.cfstag

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Process
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.MifareClassic
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.nio.charset.StandardCharsets
import java.util.Arrays
import kotlin.math.pow

private val ink = Color(0xFF07121B)
private val panel = Color(0xFF102431)
private val mint = Color(0xFF58E0C0)
private val bodyText = Color(0xFFE4F2F3)

private data class MaterialInfo(val id: String, val brand: String, val name: String) {
    val label: String get() = "$brand · $name"
}

// Material IDs correspond to the five-digit suffix stored after the leading '1' in the CFS tag.
private val materials = listOf(
    MaterialInfo("01001", "Creality", "Hyper PLA"),
    MaterialInfo("02001", "Creality", "Hyper PLA-CF"),
    MaterialInfo("06002", "Creality", "Hyper PETG"),
    MaterialInfo("09002", "Creality", "ENDER FAST PLA"),
    MaterialInfo("04001", "Creality", "CR-PLA"),
    MaterialInfo("05001", "Creality", "CR-Silk"),
    MaterialInfo("06001", "Creality", "CR-PETG"),
    MaterialInfo("00001", "Generic", "Generic PLA"),
    MaterialInfo("00002", "Generic", "Generic PLA-Silk"),
    MaterialInfo("00003", "Generic", "Generic PETG"),
    MaterialInfo("00005", "Generic", "Generic TPU"),
    MaterialInfo("00006", "Generic", "Generic PLA-CF"),
    MaterialInfo("08001", "Creality", "Ender-PLA"),
    MaterialInfo("09001", "Creality", "EN-PLA+"),
    MaterialInfo("10001", "Creality", "HP-TPU"),
    MaterialInfo("13001", "Creality", "CR-PLA Carbon"),
    MaterialInfo("14001", "Creality", "CR-PLA Matte"),
    MaterialInfo("15001", "Creality", "CR-PLA Fluo"),
    MaterialInfo("16001", "Creality", "CR-TPU"),
    MaterialInfo("17001", "Creality", "CR-Wood"),
    MaterialInfo("00014", "Generic", "Generic PETG-CF"),
    MaterialInfo("00020", "Generic", "Generic PET"),
    MaterialInfo("00024", "Generic", "Generic Support for PLA"),
    MaterialInfo("00026", "Generic", "Generic TPU 64D"),
    MaterialInfo("01601", "Creality", "Soleyin Ultra PLA"),
    MaterialInfo("00035", "Generic", "Generic PLA-LW"),
    MaterialInfo("00032", "Generic", "Generic PCTG"),
    MaterialInfo("06003", "Creality", "Hyper PETG-CF"),
    MaterialInfo("01004", "Creality", "Hyper Stardust"),
    MaterialInfo("01002", "Creality", "Hyper L-W PLA"),
    MaterialInfo("06004", "Creality", "Hyper PETG-GF"),
    MaterialInfo("29001", "Creality", "Hyper Marble"),
    MaterialInfo("00036", "Generic", "Generic TPU 90A"),
    MaterialInfo("00037", "Generic", "Generic TPU 85A"),
    MaterialInfo("00038", "Generic", "Generic TPU 80A"),
    MaterialInfo("00039", "Generic", "Generic TPU 95A"),
    MaterialInfo("01007", "Creality", "Hyper PLA-Translucent")
)
private fun materialFor(id: String): MaterialInfo? = materials.firstOrNull { it.id == id }

private data class ColorName(val name: String, val rgb: Int)
private val colorNames = listOf(
    ColorName("Weiß", 0xFFFFFF), ColorName("Schwarz", 0x000000),
    ColorName("Rot", 0xFF0000), ColorName("Dunkelrot", 0x8B0000),
    ColorName("Orange", 0xFF8C00), ColorName("Gelb", 0xFFFF00),
    ColorName("Grün", 0x008000), ColorName("Hellgrün", 0x7CFC00),
    ColorName("Türkis", 0x00C5CD), ColorName("Blau", 0x0000FF),
    ColorName("Dunkelblau", 0x00008B), ColorName("Violett", 0x800080),
    ColorName("Rosa", 0xFF69B4), ColorName("Braun", 0x8B4513),
    ColorName("Grau", 0x808080)
)

/** CIE L*a*b* D65 conversion and Delta-E 1976 nearest named color. */
private fun lab(rgb: Int): DoubleArray {
    fun linear(v: Int): Double {
        val x = v / 255.0
        return if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
    }
    val r = linear((rgb shr 16) and 255)
    val g = linear((rgb shr 8) and 255)
    val b = linear(rgb and 255)
    val x = (r * 0.4124564 + g * 0.3575761 + b * 0.1804375) / 0.95047
    val y = (r * 0.2126729 + g * 0.7151522 + b * 0.0721750)
    val z = (r * 0.0193339 + g * 0.1191920 + b * 0.9503041) / 1.08883
    fun f(t: Double) = if (t > 0.008856) t.pow(1.0 / 3.0) else 7.787 * t + 16.0 / 116.0
    val fx = f(x); val fy = f(y); val fz = f(z)
    return doubleArrayOf(116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz))
}
private fun colorName(hex: String): String {
    val clean = hex.trim().removePrefix("#")
    val rgb = clean.toIntOrNull(16) ?: return "Unbekannt"
    val target = lab(rgb)
    return colorNames.minBy { named ->
        val candidate = lab(named.rgb)
        (target[0] - candidate[0]).pow(2) + (target[1] - candidate[1]).pow(2) + (target[2] - candidate[2]).pow(2)
    }.name
}
private fun parseColor(hex: String): Color = runCatching {
    Color(android.graphics.Color.parseColor("#${hex.trim().removePrefix("#")}"))
}.getOrDefault(Color.White)

data class Ui(
    val mode: Int = 0,
    val status: String = "Bereit · NFC-Tag an die Rückseite halten",
    val material: Int = 0,
    val color: String = "FFFFFF",
    val visualColor: String = "FFFFFF",
    val grams: String = "1000",
    val spool: Int = 0,
    val flash: Boolean = false,
    val resultMaterial: String? = null,
    val resultId: String? = null,
    val resultColor: String? = null,
    val resultLength: String? = null,
    val resultGrams: String? = null,
    val spoolPrefillNote: String? = null,
    val lengthOverride: String = ""
)

class TagVm(app: Application) : AndroidViewModel(app) {
    private val _s = MutableStateFlow(Ui())
    val s = _s.asStateFlow()
    fun edit(f: Ui.() -> Ui) = _s.update(f)
    fun request() = _s.value
    fun status(x: String) { _s.update { it.copy(status = x, flash = true) } }
    fun readResult(material: String, id: String, color: String, length: String, grams: Int) {
        _s.update {
            it.copy(status = "Tag gelesen · erfolgreich", flash = true, visualColor = color,
                resultMaterial = material, resultId = id, resultColor = color,
                resultLength = length, resultGrams = if (grams < 0) "nicht gesetzt" else "$grams g")
        }
    }
}

class MainActivity : ComponentActivity(), NfcAdapter.ReaderCallback {
    private var adapter: NfcAdapter? = null
    private lateinit var vm: TagVm

    override fun onCreate(savedInstanceState: Bundle?) {
        installCrashLogger()
        super.onCreate(savedInstanceState)
        adapter = NfcAdapter.getDefaultAdapter(this)
        val pendingCrash = runCatching { File(filesDir, CRASH_LOG_NAME).takeIf { it.isFile }?.readText() }.getOrNull()
        setContent { val model: TagVm = viewModel(); vm = model; CfsScreen(model, pendingCrash) }
    }
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { val sw = StringWriter(); error.printStackTrace(PrintWriter(sw)); val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.ROOT).format(Date()); File(filesDir, CRASH_LOG_NAME).writeText("$stamp\nThread: ${thread.name}\n\n$sw") }
            if (previous != null) previous.uncaughtException(thread, error) else Process.killProcess(Process.myPid())
        }
    }
    override fun onResume() {
        super.onResume()
        adapter?.takeIf { it.isEnabled }?.enableReaderMode(this, this,
            NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK, null)
    }
    override fun onPause() { adapter?.disableReaderMode(this); super.onPause() }

    override fun onTagDiscovered(tag: Tag) {
        val q = vm.request()
        val mifare = MifareClassic.get(tag) ?: run { vm.status("MIFARE Classic wird nicht unterstützt"); return }
        try {
            mifare.connect()
            val key = TagLogic.deriveKey(tag.id)
            if (q.mode == 0) {
                val payload = readPayload(mifare, key)
                check(payload.startsWith("AB124")) { "Unbekanntes oder leeres CFS-Tag" }
                val id = TagLogic.materialId(payload)
                val resolved = materialFor(id)
                val materialLabel = resolved?.label ?: "Unbekanntes Material"
                vm.readResult(materialLabel, id, TagLogic.color(payload), "${TagLogic.length(payload).toInt()} m", readRem(mifare))
            } else {
                val id = materials.getOrElse(q.material) { materials.first() }.id
                val color = q.color.trim().removePrefix("#").uppercase()
                require(color.matches(Regex("[0-9A-F]{6}"))) { "Farbe muss sechs Hex-Zeichen haben" }
                val grams = q.grams.toIntOrNull()?.also { require(it in 0..99999) }
                    ?: throw IllegalArgumentException("Ungültige Restmenge")
                val chosenLength = q.lengthOverride.toIntOrNull() ?: listOf(330, 247, 165, 82).getOrElse(q.spool) { 330 }
                require(chosenLength in 1..9999) { "Länge muss zwischen 1 und 9999 m liegen" }
                val length = "%04d".format(Locale.ROOT, chosenLength)
                val data = TagLogic.buildPayload(id, color, length, "K2")
                writePayload(mifare, key, data)
                writeRem(mifare, grams)
                vm.edit {
                    copy(status = "Tag beschrieben · erfolgreich", flash = true, visualColor = color,
                        resultMaterial = materials.first { it.id == id }.label, resultId = id,
                        resultColor = color, resultLength = "${length.toInt()} m", resultGrams = "$grams g")
                }
            }
        } catch (e: Exception) {
            vm.status("Aktion fehlgeschlagen · ${e.message ?: "NFC-Fehler"}")
        } finally {
            try { mifare.close() } catch (_: Exception) { }
        }
    }

    private fun auth(m: MifareClassic, sector: Int, key: ByteArray) = m.authenticateSectorWithKeyA(sector, key)
    private fun readPayload(m: MifareClassic, key: ByteArray): String {
        val useDefault = !auth(m, 1, key)
        val sectorKey = if (useDefault) MifareClassic.KEY_DEFAULT else key
        if (useDefault) check(auth(m, 1, sectorKey)) { "Authentifizierung Sektor 1 fehlgeschlagen" }
        val encrypted = readSector(m, 1, sectorKey)
        val first = if (useDefault) encrypted else TagLogic.decrypt(encrypted)
        val second = readSector(m, 2, MifareClassic.KEY_DEFAULT)
        return String(first + second, StandardCharsets.US_ASCII)
    }
    private fun readSector(m: MifareClassic, sector: Int, key: ByteArray): ByteArray {
        check(auth(m, sector, key)) { "Authentifizierung Sektor $sector fehlgeschlagen" }
        val out = ByteArray(48); val start = m.sectorToBlock(sector)
        for (i in 0..2) {
            check(auth(m, sector, key)) { "Authentifizierung Sektor $sector fehlgeschlagen" }
            val block = m.readBlock(start + i)
            check(block != null && block.size == 16) { "Block-Lesefehler" }
            System.arraycopy(block, 0, out, i * 16, 16)
        }
        return out
    }
    private fun writePayload(m: MifareClassic, key: ByteArray, payload: String) {
        val all = TagLogic.payloadBytes(payload)
        val sector1 = TagLogic.encrypt(all.copyOfRange(0, 48))
        val sector2 = all.copyOfRange(48, 96)
        val oldDefault = !auth(m, 1, key)
        val oldKey = if (oldDefault) MifareClassic.KEY_DEFAULT else key
        check(!oldDefault || auth(m, 1, oldKey)) { "Nur leere oder bereits beschreibbare CFS-Tags" }
        writeSector(m, 1, sector1, oldKey)
        if (oldDefault) {
            val trailerBlock = m.sectorToBlock(1) + m.getBlockCountInSector(1) - 1
            check(auth(m, 1, MifareClassic.KEY_DEFAULT)) { "Sektor 1 Trailer-Authentifizierung fehlgeschlagen" }
            val trailer = m.readBlock(trailerBlock)
            check(trailer != null && trailer.size == 16) { "Trailer-Lesefehler" }
            System.arraycopy(key, 0, trailer, 0, 6)
            System.arraycopy(key, 0, trailer, 10, 6)
            check(auth(m, 1, MifareClassic.KEY_DEFAULT)) { "Trailer-Schreibauthentifizierung fehlgeschlagen" }
            m.writeBlock(trailerBlock, trailer)
        }
        writeSector(m, 2, sector2, MifareClassic.KEY_DEFAULT)
        check(readSector(m, 1, key).contentEquals(sector1) &&
            readSector(m, 2, MifareClassic.KEY_DEFAULT).contentEquals(sector2)) { "Read-back-Verifikation fehlgeschlagen" }
    }
    private fun writeSector(m: MifareClassic, sector: Int, data: ByteArray, key: ByteArray) {
        val start = m.sectorToBlock(sector)
        check(auth(m, sector, key)) { "Authentifizierung Sektor $sector fehlgeschlagen" }
        for (i in 0..2) {
            check(auth(m, sector, key)) { "Authentifizierung Sektor $sector fehlgeschlagen" }
            m.writeBlock(start + i, data.copyOfRange(i * 16, (i + 1) * 16))
        }
    }
    private fun readRem(m: MifareClassic): Int {
        if (!auth(m, 15, MifareClassic.KEY_DEFAULT)) return -1
        return TagLogic.decodeRemaining(String(m.readBlock(60), StandardCharsets.US_ASCII))
    }
    private fun writeRem(m: MifareClassic, grams: Int) {
        check(auth(m, 15, MifareClassic.KEY_DEFAULT)) { "Authentifizierung Sektor 15 fehlgeschlagen" }
        val bytes = TagLogic.encodeRemaining(grams).padEnd(16, ' ').toByteArray(StandardCharsets.US_ASCII)
        check(auth(m, 15, MifareClassic.KEY_DEFAULT)) { "Schreibauthentifizierung Sektor 15 fehlgeschlagen" }
        m.writeBlock(60, bytes)
        check(readRem(m) == grams) { "Restmengen-Verifikation fehlgeschlagen" }
    }
}

private const val CRASH_LOG_NAME = "last_uncaught_exception.txt"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CfsScreen(vm: TagVm, startupCrash: String? = null) {
    val s by vm.s.collectAsState()
    val context = LocalContext.current
    var crashText by remember { mutableStateOf(startupCrash?.takeIf { it.isNotBlank() }) }
    var page by remember { mutableIntStateOf(0) }
    var showColor by remember { mutableStateOf(false) }
    var hue by remember { mutableFloatStateOf(0f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    var brightness by remember { mutableFloatStateOf(1f) }
    var expanded by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val resultMaterial = s.resultMaterial
    val pulse = rememberInfiniteTransition(label = "tag-pulse")
    val glow by pulse.animateFloat(0.22f, 0.8f, infiniteRepeatable(tween(1200), RepeatMode.Reverse), label = "glow")

    MaterialTheme(colorScheme = darkColorScheme(background = ink, surface = panel, primary = mint, onBackground = bodyText, onSurface = bodyText)) {
        Scaffold(containerColor = ink, bottomBar = {
            NavigationBar(containerColor = panel) {
                NavigationBarItem(selected = page == 0, onClick = { page = 0 }, icon = { Text("◉") }, label = { Text("Spule") })
                NavigationBarItem(selected = page == 1, onClick = { page = 1 }, icon = { Text("⌁") }, label = { Text("Drucker") })
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).then(if (page == 0) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = 20.dp).padding(top = 22.dp, bottom = 26.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("CREALITY  /  CFS", fontSize = 11.sp, color = mint, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                        Text(if (page == 0) "Tagwerk" else "Drucker", fontSize = 32.sp, fontWeight = FontWeight.SemiBold, color = bodyText)
                    }
                    Text("NFC · 1K", fontSize = 11.sp, color = mint, modifier = Modifier.clip(RoundedCornerShape(50)).background(mint.copy(alpha = .10f)).padding(horizontal = 12.dp, vertical = 8.dp))
                }
                Spacer(Modifier.height(20.dp))
                if (page == 0) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).padding(5.dp)) {
                        listOf("Tag lesen", "Tag beschreiben").forEachIndexed { i, label ->
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (s.mode == i) mint.copy(alpha = .18f) else Color.Transparent).clickable {
                                vm.edit { copy(mode = i, visualColor = if (i == 0) (resultColor ?: "FFFFFF") else color) }
                            }.padding(vertical = 13.dp), Alignment.Center) {
                                Text(label, color = if (s.mode == i) mint else bodyText, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    Spacer(Modifier.height(17.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0D202B)), shape = RoundedCornerShape(25.dp), modifier = Modifier.fillMaxWidth().border(1.dp, mint.copy(alpha = .14f), RoundedCornerShape(25.dp))) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            FilamentSpool(parseColor(s.visualColor), glow)
                            Spacer(Modifier.height(4.dp))
                            Text(if (s.flash) "TAG ERKANNT" else "TAG BEREIT", fontSize = 11.sp, color = mint, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Text(s.status, fontSize = 14.sp, color = bodyText)
                            if (resultMaterial != null) {
                                Spacer(Modifier.height(13.dp))
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(resultMaterial, fontSize = 16.sp, color = bodyText, fontWeight = FontWeight.SemiBold)
                                        Text("Material-ID · ${s.resultId}", fontSize = 12.sp, color = Color(0xFF9DB3BB))
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(parseColor(s.resultColor ?: "FFFFFF")).border(1.dp, bodyText.copy(alpha = .45f), RoundedCornerShape(7.dp)))
                                    Spacer(Modifier.width(10.dp))
                                    Text("${colorName(s.resultColor ?: "FFFFFF")} · ${s.resultLength}", fontSize = 14.sp, color = bodyText)
                                }
                                Spacer(Modifier.height(5.dp))
                                Text("Restmenge · ${s.resultGrams}", fontSize = 13.sp, color = Color(0xFFAEC6CB), modifier = Modifier.align(Alignment.Start))
                            }
                        }
                    }
                    if (s.mode == 1) {
                        Spacer(Modifier.height(18.dp)); Section("MATERIAL")
                        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                            OutlinedTextField(
                                value = materials[s.material].label,
                                onValueChange = {}, readOnly = true, label = { Text("Marke · Material") },
                                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) }
                            )
                            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                materials.forEachIndexed { i, material ->
                                    DropdownMenuItem(text = { Text("${material.label}  ·  ID ${material.id}") }, onClick = {
                                        vm.edit { copy(material = i) }; expanded = false
                                    })
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp)); Section("FILAMENTFARBE")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(parseColor(s.color)).border(1.dp, bodyText.copy(alpha = .35f), RoundedCornerShape(12.dp)))
                            Spacer(Modifier.width(10.dp))
                            OutlinedTextField(value = s.color, onValueChange = { v ->
                                val clean = v.removePrefix("#").filter { it.digitToIntOrNull(16) != null }.take(6).uppercase()
                                vm.edit { copy(color = clean, visualColor = clean.ifBlank { "FFFFFF" }) }
                            }, label = { Text("Hex-Farbwert · RRGGBB") }, modifier = Modifier.weight(1f), singleLine = true)
                            TextButton(onClick = {
                                val initial = FloatArray(3)
                                val startColor = runCatching { android.graphics.Color.parseColor("#${s.color}") }.getOrDefault(android.graphics.Color.WHITE)
                                android.graphics.Color.colorToHSV(startColor, initial)
                                hue = initial[0]; saturation = initial[1]; brightness = initial[2]; showColor = true
                            }) { Text("Wählen", color = mint) }
                        }
                        Text("Material-ID · ${materials[s.material].id}", fontSize = 12.sp, color = Color(0xFF9DB3BB), modifier = Modifier.padding(top = 4.dp))
                        Text("Vorschau: ${if (s.color.length == 6) colorName(s.color) else "Farbwert vervollständigen"}", fontSize = 12.sp, color = Color(0xFF9DB3BB), modifier = Modifier.padding(top = 5.dp))
                        Spacer(Modifier.height(14.dp)); Section("SPULENGRÖSSE")
                        s.spoolPrefillNote?.let { Text(it, fontSize = 12.sp, color = Color(0xFF9DB3BB)) }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            listOf("1 kg · 330 m", "750 g · 247 m", "500 g · 165 m", "250 g · 82 m").forEachIndexed { i, label ->
                                FilterChip(selected = s.spool == i, onClick = { vm.edit { copy(spool = i) } }, label = { Text(label, fontSize = 11.sp) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = mint.copy(alpha = .2f), selectedLabelColor = mint))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(value = if (s.spoolPrefillNote?.contains("unbekannt") == true && s.lengthOverride.isBlank()) "" else s.lengthOverride.ifBlank { listOf("330", "247", "165", "82").getOrElse(s.spool) { "330" } }, onValueChange = { v -> vm.edit { copy(lengthOverride = v.filter(Char::isDigit).take(4)) } }, label = { Text("Tag-Länge · Meter") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(value = s.grams, onValueChange = { v -> vm.edit { copy(grams = v.filter(Char::isDigit).take(5)) } }, label = { Text("Restmenge · Gramm") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    }
                    Spacer(Modifier.height(18.dp))
                    Button(onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (s.mode == 1 && (s.grams.toIntOrNull()?.let { it in 0..99999 } != true)) vm.status("Bitte Restmenge zwischen 0 und 99999 g eingeben")
                        else if (s.mode == 1 && s.color.length != 6) vm.status("Bitte einen gültigen 6-stelligen Farbwert eingeben")
                        else if (s.mode == 1 && (s.lengthOverride.toIntOrNull() ?: if (s.spoolPrefillNote != null) 0 else listOf(330, 247, 165, 82).getOrElse(s.spool) { 330 }) !in 1..9999) vm.status("Filamentlänge muss 1–9999 m betragen")
                        else vm.edit { copy(status = "Halte Tag an die Rückseite des Telefons", flash = false) }
                    }, modifier = Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = mint, contentColor = ink)) {
                        Text(if (s.mode == 0) "TAG LESEN" else "AUF TAG SCHREIBEN", fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    }
                    Spacer(Modifier.height(13.dp))
                    Text("MIFARE Classic · AES · verifizierter Schreibvorgang", fontSize = 11.sp, color = Color(0xFF748C96))
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth()) { ControlRoomScreen(onWriteFilament = { material, color, lengthMeters ->
                        val match = materials.indexOfFirst { it.name.equals(material.trim(), true) }.takeIf { it >= 0 }
                        val targetLengths = listOf(330, 247, 165, 82)
                        val selectedSpool = lengthMeters?.let { len -> targetLengths.indices.minByOrNull { index -> kotlin.math.abs(targetLengths[index] - len) } }
                        vm.edit { copy(mode = 1, material = match ?: this.material, color = color?.trim()?.removePrefix("#")?.takeIf { it.matches(Regex("(?i)[0-9a-f]{6}")) }?.uppercase() ?: "", visualColor = color?.trim()?.removePrefix("#")?.takeIf { it.matches(Regex("(?i)[0-9a-f]{6}")) }?.uppercase() ?: "FFFFFF", spool = selectedSpool ?: spool, grams = "", lengthOverride = "", spoolPrefillNote = if (match == null) "Material nicht exakt im Tag-Katalog erkannt · Auswahl prüfen" else if (lengthMeters != null) "Drucker meldet Restlänge; Tag-Nennlänge ist davon verschieden · bitte eingeben" else "Tag-Nennlänge unbekannt · bitte eingeben" ) }
                        page = 0
                    }) }
                }
            }
        }

        if (showColor) AlertDialog(
            onDismissRequest = { showColor = false }, containerColor = panel,
            title = { Text("Farbe frei wählen", color = bodyText) },
            text = {
                Column {
                    Text("Farbton", color = bodyText); Slider(hue, { hue = it }, valueRange = 0f..360f)
                    Text("Sättigung", color = bodyText); Slider(saturation, { saturation = it }, valueRange = 0f..1f)
                    Text("Helligkeit", color = bodyText); Slider(brightness, { brightness = it }, valueRange = 0f..1f)
                    val preview = Color.hsv(hue, saturation, brightness)
                    Box(Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(14.dp)).background(preview).border(1.dp, bodyText.copy(alpha = .4f), RoundedCornerShape(14.dp)), Alignment.Center) {
                        Text("#${"%02X%02X%02X".format((preview.red * 255).toInt(), (preview.green * 255).toInt(), (preview.blue * 255).toInt())}", color = if (brightness < .55f) Color.White else Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = { TextButton(onClick = {
                val c = Color.hsv(hue, saturation, brightness)
                val hex = "%02X%02X%02X".format((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt())
                vm.edit { copy(color = hex, visualColor = hex) }; showColor = false
            }) { Text("Übernehmen", color = mint) } },
            dismissButton = { TextButton(onClick = { showColor = false }) { Text("Abbrechen") } }
        )
        crashText?.let { log -> AlertDialog(onDismissRequest = { crashText = null; runCatching { File(context.filesDir, CRASH_LOG_NAME).delete() } }, containerColor = panel, title = { Text("Vorheriger App-Absturz", color = bodyText) }, text = { Column(Modifier.heightIn(max = 320.dp)) { Text("Stacktrace lokal gespeichert:", color = bodyText); Text(log.take(12000), color = Color(0xFFB9CDD2), fontSize = 11.sp, modifier = Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) } }, confirmButton = { TextButton(onClick = { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("CFS Tag crash log", log)); crashText = null; runCatching { File(context.filesDir, CRASH_LOG_NAME).delete() } }) { Text("Kopieren & schließen", color = mint) } }, dismissButton = { TextButton(onClick = { crashText = null; runCatching { File(context.filesDir, CRASH_LOG_NAME).delete() } }) { Text("Schließen") } }) }
    }
}

@Composable
private fun FilamentSpool(color: Color, glow: Float) {
    val transition = rememberInfiniteTransition(label = "spool-rotation")
    val angle by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(6500), RepeatMode.Restart), label = "spool-angle")
    Canvas(Modifier.fillMaxWidth().height(150.dp).padding(horizontal = 26.dp)) {
        val w = size.width; val h = size.height; val cy = h * .52f; val radius = h * .39f
        val left = w * .28f; val right = w * .72f
        val spoolBase = Color(0xFF203943)
        // Filament barrel remains visibly tinted even on white or black tags.
        drawRoundRect(color = color, topLeft = Offset(w * .24f, h * .31f), size = Size(w * .52f, h * .42f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(h * .05f))
        drawRoundRect(color = Color.White.copy(alpha = .42f), topLeft = Offset(w * .24f, h * .31f), size = Size(w * .52f, h * .42f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(h * .05f), style = Stroke(width = 1.2.dp.toPx()))
        for (i in 1..7) {
            val x = w * (.24f + .52f * i / 8f)
            drawLine(color = Color.Black.copy(alpha = .20f), start = Offset(x, h * .33f), end = Offset(x, h * .71f), strokeWidth = 1.4.dp.toPx())
        }
        listOf(left, right).forEach { cx ->
            drawCircle(color = spoolBase, radius = radius, center = Offset(cx, cy))
            drawCircle(color = mint.copy(alpha = .8f), radius = radius, center = Offset(cx, cy), style = Stroke(width = 2.dp.toPx()))
            rotate(angle, pivot = Offset(cx, cy)) {
                for (i in 0 until 8) {
                    val a = i * 45f
                    val radians = Math.toRadians(a.toDouble())
                    val r1 = radius * .28f; val r2 = radius * .82f
                    drawLine(color = color.copy(alpha = .92f), start = Offset(cx + (kotlin.math.cos(radians) * r1).toFloat(), cy + (kotlin.math.sin(radians) * r1).toFloat()), end = Offset(cx + (kotlin.math.cos(radians) * r2).toFloat(), cy + (kotlin.math.sin(radians) * r2).toFloat()), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                }
            }
            drawCircle(color = mint.copy(alpha = glow), radius = radius * .25f, center = Offset(cx, cy))
            drawCircle(color = panel, radius = radius * .13f, center = Offset(cx, cy))
            drawCircle(color = bodyText.copy(alpha = .75f), radius = radius * .13f, center = Offset(cx, cy), style = Stroke(width = 1.2.dp.toPx()))
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, fontSize = 11.sp, color = mint, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
}
