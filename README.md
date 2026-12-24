# CFS Tag

**CFS Tag** ist eine Android-App (Kotlin und Jetpack Compose) zum Lesen und Beschreiben kompatibler MIFARE-Classic-Tags für Creality-CFS-Filamente. Zusätzlich enthält sie einen LAN-Control-Room für Creality-K3-Drucker mit Moonraker/Klipper- und Creality-WebSocket-Anbindung.

> Inoffizielles Community-Projekt. Keine offizielle Creality-App und nicht mit Creality verbunden. Druckerfunktionen sind nicht auf realer K3-Hardware bestätigt.

## Status und Version

- Quellstand: **v14** (`versionName=14`, `versionCode=13`)
- Android: `minSdk 21`, `targetSdk 34`, `compileSdk 34`
- Der Maintainer berichtet, dass v14 mit Gradle **9.6.0** erfolgreich gebaut wurde. Die Version ist nicht in Projektdateien festgeschrieben.
- Die enthaltene GitHub-Actions-Datei verwendet dagegen Gradle **8.7** und Java 17.
- Zwei Deprecation-Warnungen wurden für den v14-Build berichtet.
- Es gibt keine Unit-/Instrumentierungstests im Android-Projekt. Unter `test/` liegen zwei einfache Java/JVM-Testprogramme, die als eigenständige Tests gedacht sind; Gradle konfiguriert dieses Verzeichnis nicht als Test-Source-Set.
- Verhalten und Steuerbefehle an echter Creality-K3-Hardware sind nicht bestätigt; insbesondere die Temperaturwerte aus dem Creality-WebSocket auf Port 9999 sind unbestätigt.

## Inhalt

- [Funktionen](#funktionen)
- [Voraussetzungen](#voraussetzungen)
- [Build und Installation](#build-und-installation)
- [Erste Schritte](#erste-schritte)
- [Druckerverbindung und Netzwerk](#druckerverbindung-und-netzwerk)
- [Tag-Datenformat und Verschlüsselung](#tag-datenformat-und-verschlüsselung)
- [Projektstruktur](#projektstruktur)
- [Berechtigungen und Datenschutz](#berechtigungen-und-datenschutz)
- [Sicherheit und bekannte Einschränkungen](#sicherheit-und-bekannte-einschränkungen)
- [Fehlerbehebung](#fehlerbehebung)
- [Mitwirken](#mitwirken)
- [Lizenz](#lizenz)
- [Haftungsausschluss](#haftungsausschluss)

## Funktionen

### Spule / Tag

- NFC-Lesen und -Beschreiben von CFS-Tags, sofern das Android-Gerät `MifareClassic` unterstützt.
- Auswahl aus einem im Quellcode hinterlegten Materialkatalog mit Creality- und generischen Filamenttypen. Unbekannte Material-IDs werden beim Lesen als unbekannt angezeigt.
- Farbe als sechsstelliger RGB-Hexwert (`RRGGBB`), manuell oder über HSV-Regler. Die Anzeige ordnet den Wert einer der eingebauten Farbnamen als nächstgelegene Farbe zu; der Hexwert bleibt maßgeblich.
- Spulenvorgaben: 1 kg/330 m, 750 g/247 m, 500 g/165 m und 250 g/82 m. Die Tag-Länge kann separat in Metern angepasst werden; die Restmenge wird separat in Gramm eingegeben.
- Nach dem Schreiben liest die App Daten zur Verifikation zurück. Die Tag-Anzeige stellt Material, ID, Farbe, Länge und Restmenge dar.
- Im Tag-Lesemodus wird ein gesetzter Restmengenwert angezeigt; wenn er nicht gelesen bzw. nicht erkannt wird, erscheint „nicht gesetzt“.

### Drucker / Control Room

- Verbindungseingabe für Host und Moonraker-Port; die Verbindung sucht nacheinander am angegebenen Port sowie an 7125, 4408 und 80. Bei fehlgeschlagener Moonraker-Verbindung wird Port 9999 als lesender Creality-WebSocket-Fallback versucht.
- Druckstatus, Dateiname, Position X/Y/Z und Fortschritt; Heizbett- und erkannte Heater-/Düsentemperaturen.
- Bis zu vier Düsenkarten mit Temperaturdarstellung, farbiger Filamentdarstellung, Glow-Effekt und Extrusionsanimation. Eine tatsächliche Extrusionsbewegung wird aus aktiver Düse und positivem `live_extruder_velocity` abgeleitet.
- Temperaturziel pro erkannter Düse, Pressure Advance für erkannte `extruder`-Objekte, Heizbettziel und globaler Flow (`M221`). Steuerfelder sind im Demo deaktiviert.
- Bewegung in X/Y/Z mit 0,1 / 1 / 5 / 10 mm-Schritten, Homing und Motoren deaktivieren. Bewegungsbefehle werden gesperrt, wenn der gemeldete Druckstatus `printing` oder `paused` ist.
- 10-mm-Extrusion bzw. Rückzug; durch die App gesperrt, wenn die gemeldete Düsentemperatur unter 180 °C liegt oder gedruckt/pausiert wird.
- G-Code-Dateien auflisten, ausgewählte Datei nach Bestätigung starten, Druck pausieren, fortsetzen oder nach Bestätigung abbrechen.
- CFS-/Filament-Slots aus Moonraker-Objekten oder Creality-`boxsInfo` anzeigen. Beim Antippen werden erkannte Angaben zu Material, Farbe und Rest angezeigt; ein geladener Slot kann Material und Farbe in das Tag-Schreibformular übernehmen. Unbekannte Werte werden nicht geraten.
- Ein Vorschau-/Demo-Schalter simuliert Temperatur, Filamentfarbe und Animation. Die App kennzeichnet die Vorschau als Demo und sendet dabei keine Druckerbefehle.
- Verbindungsdiagnose mit Rohantworten (Moonraker `objects/list` und Status), Netzwerkfehlern und Heizobjekten; Diagnose kann in die Zwischenablage kopiert werden. Die CFS-Rohantwort und Düsendaten können ebenfalls kopiert werden.
- Zusatzbereich: Creality-WebSocket-Befehle für Pause/Fortsetzen, Stopp und Homing; Düsen-/Heizbettziel, Lüfter-PWM, Geschwindigkeit und Licht. Moonraker-Makros können geladen und nach Bestätigung ausgeführt werden.
- Kamera-URL im eingebetteten WebView; Schaltflächen füllen die Pfade `:8080/?action=stream` (MJPEG) bzw. `:8000/` (WebRTC-Ansichtsseite) vor.
- Bei einem unbehandelten App-Absturz wird ein Stacktrace lokal gespeichert und beim nächsten Start angezeigt; er kann kopiert oder gelöscht werden.

## Voraussetzungen

- Android-Telefon oder -Tablet mit **NFC** und einer NFC-Implementierung, die **MIFARE Classic** unterstützt. Die Android-Funktion `MifareClassic.get(tag)` wird verwendet; NFC allein garantiert nicht, dass das Gerät MIFARE Classic beherrscht.
- Für das Beschreiben: kompatible **MIFARE Classic 1K**-Tags. Die App greift auf Sektoren 1, 2 und 15 zu.
- **NTAG213 und NTAG215 funktionieren nicht**: Sie sind keine MIFARE-Classic-Tags und werden von dieser Implementierung nicht unterstützt.
- Für Druckerfunktionen: kompatibler Creality-K3-Drucker im selben lokalen Netzwerk; je nach Firmware muss Moonraker/Klipper und/oder Creality LAN-WebSocket erreichbar sein. Hardware-Kompatibilität ist nicht bestätigt.
- Android Studio mit Android SDK Platform 34 sowie JDK 17 für den Build. Das Gradle-Projekt verwendet Android Gradle Plugin 8.6.1 und Kotlin 2.0.20.

## Build und Installation

### Android Studio

1. Entpacke das Quellarchiv und öffne den Ordner `CFS-Tag-v14-source` in Android Studio.
2. Stelle JDK 17 und Android SDK Platform 34 bereit und synchronisiere das Gradle-Projekt.
3. Erzeuge den Debug-Build über **Build > Make Project** oder das Gradle-Panel (`app > Tasks > build > assembleDebug`).
4. Das erwartete APK liegt unter:

   `app/build/outputs/apk/debug/app-debug.apk`

### Kommandozeile

Im Projektstamm:

```bash
gradle assembleDebug
```

Dieses Archiv enthält **keinen Gradle-Wrapper** (`gradlew`, `gradlew.bat` oder `gradle/wrapper/`). Der Befehl setzt daher eine lokal installierte Gradle-Version voraus. JDK 17 und Android SDK Platform 34 müssen verfügbar sein. v14 wurde laut Maintainer mit Gradle 9.6.0 gebaut; die enthaltene CI-Workflowdatei verwendet Gradle 8.7. Im Projekt ist keine Wrapper-Version festgelegt.

### Installieren

Mit einem verbundenen Android-Gerät und aktiviertem USB-Debugging:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Alternativ kann die Debug-APK auf das Gerät kopiert und von dort installiert werden. Android kann dafür eine Bestätigung zur Installation aus unbekannter Quelle verlangen. Die NFC-Funktion benötigt ein NFC-fähiges Gerät und kann ohne MIFARE-Classic-Unterstützung nicht arbeiten.

## Erste Schritte

### Tag lesen

1. Öffne **Spule** und wähle **Tag lesen**.
2. Tippe **TAG LESEN** und halte den Tag an die NFC-Antenne des Telefons (deren Position variiert je nach Gerät).
3. Halte den Tag ruhig, bis die App den Erfolg oder einen Fehler anzeigt. Angezeigte Material-ID, Farbe, Länge und Restmenge stammen aus den gelesenen Tagdaten; nicht erkannte Werte können unbekannt sein.

### Tag beschreiben

1. Wähle **Tag beschreiben**.
2. Wähle Marke und Material, gib eine sechsstellige RGB-Farbe ein oder nutze **Wählen**.
3. Wähle eine Spulenvorgabe und prüfe die Tag-Länge in Metern. Falls nötig, passe sie an.
4. Gib die Restmenge in Gramm ein (0 bis 99.999 g). Diese Restmenge wird separat von der Nennlänge gespeichert.
5. Tippe **AUF TAG SCHREIBEN** und halte einen kompatiblen Tag an die Rückseite des Telefons. Während des Schreibens nicht entfernen.
6. Prüfe die Erfolgsmeldung und die Anzeige. Die App verifiziert die beschriebenen Nutzdaten durch erneutes Lesen.

Ein nichtleerer Tag mit nicht unterstützten Schlüsseln bzw. nicht beschreibbaren Sektoren kann abgewiesen werden. Die App ist kein Tag-Backup-/Wiederherstellungswerkzeug.

### Drucker verbinden und CFS anzeigen

1. Verbinde Telefon und Drucker mit demselben vertrauenswürdigen LAN/WLAN.
2. Öffne den Tab **Drucker** und gib lokale IP-Adresse oder Hostnamen ein. Der Moonraker-Port ist standardmäßig 7125.
3. Tippe **Verbinden**. Die App versucht Moonraker am eingegebenen Port sowie an 7125, 4408 und 80. Bei Fehlschlag versucht sie den Creality-WebSocket auf 9999 nur lesend.
4. Die CFS-Anzeige versucht zusätzlich Moonraker-Ports 4408 und 7125 sowie `boxsInfo` über den WebSocket auf 9999. Slotdaten werden angezeigt, wenn die Antwort ein bekanntes Schema enthält.
5. Tippe einen geladenen Slot an und wähle **Auf Tag schreiben**, um bekannte Material-/Farbangaben in das Schreibformular zu übernehmen. Restmenge und Tag-Nennlänge müssen weiterhin geprüft bzw. eingegeben werden.
6. Nutze **Vorschau/Demo**, wenn du die Darstellung ohne Druckerbefehle ansehen möchtest.

Druckbefehle, Bewegungen, Makros und Solltemperaturen wirken auf die echte Maschine. Kontrolliere Zielwerte und Bewegungsbereich vor jeder manuellen Aktion.

## Druckerverbindung und Netzwerk

Die Implementierung verwendet folgende Schnittstellen und Pfade:

| Schnittstelle | Verwendung im Code |
| --- | --- |
| Moonraker HTTP, Standardport 7125; außerdem 4408 und 80 | Druckerobjekte, Status, Heizungen, G-Code-Skripte, Dateien, Drucksteuerung und teilweise Filamentslots |
| Creality WebSocket `ws://<host>:9999/` | RFC 6455-Verbindung ohne TLS; im Control-Room-Fallback lesend, im Zusatzbereich auch Steuerbefehle |
| HTTP `:8080/?action=stream` | Vorausgefüllte MJPEG-Kamera-URL |
| HTTP `:8000/` | Vorausgefüllte URL für eine WebRTC-Ansichtsseite; die URL allein stellt keine WebRTC-Signalisierung oder Kameraansicht bereit |

Moonraker verwendet im Code unter anderem:

- `GET /printer/objects/list` und `GET /printer/objects/query?...` für Geräteobjekte, Status, Heizungen und CFS-Daten.
- `POST /printer/gcode/script` mit G-Code-Skript für Temperatur, Flow, Bewegung, Extrusion, Makros und andere Aktionen.
- `GET /server/files/list?root=gcodes` für die Dateiliste.
- `POST /printer/print/start?filename=...`, `/printer/print/pause`, `/printer/print/resume` und `/printer/print/cancel` für Drucksteuerung.

Der Creality-WebSocket sendet JSON-Nachrichten im Schema `method` und `params`; darunter Statusabfragen und, im Zusatzbereich, Steuerfelder wie `pause`, `stop`, `nozzleTempControl`, `bedTempControl`, `gcodeCmd`, `setFeedratePct` und `lightSw`. Diese protokollspezifischen K3-Funktionen wurden nicht an realer Hardware bestätigt.

Im Legacy-Zusatzbereich führt **Verbindung testen** einen TCP-Portcheck für 9999, 7125, 4408, 8080 und 8000 aus. Das ist eine Erkennungshilfe und kein vollständiger Kompatibilitätstest.

## Tag-Datenformat und Verschlüsselung

Die Anwendung bildet das in `TagLogic.java` implementierte Format ab:

- Tag-Nutzdaten werden als 96 ASCII-Bytes (mit Leerzeichen aufgefüllt) vorbereitet. Die ersten 48 Bytes liegen in Sektor 1, die nächsten 48 Bytes in Sektor 2. Pro Sektor werden die drei Datenblöcke gelesen/geschrieben; Trailer werden nicht als Nutzdaten behandelt.
- Die Nutzdaten enthalten einen festen Präfix, Material-ID, RGB-Hexfarbe, vierstellige Länge, Serien-/Reservierungsfelder und den Druckertyp `K2`.
- Die ersten 48 Bytes für Sektor 1 werden mit AES/ECB/NoPadding verschlüsselt. Sektor 2 wird gemäß Code unverändert geschrieben.
- Der Schlüssel für Sektor 1 wird aus der Tag-UID abgeleitet: Die ersten vier UID-Bytes werden wiederholt und mit AES verschlüsselt; daraus werden sechs Schlüsselbytes für MIFARE Classic abgeleitet. Auf Tags mit Default-Key kann der Schreibpfad den Schlüssel im Sektor-1-Trailer setzen. Bereits anderweitig geschützte Tags können nicht notwendigerweise beschrieben werden.
- Die Restmenge wird separat als ASCII-Text `REM` plus fünf Ziffern in Block 60 (Sektor 15) abgelegt und dort mit dem Default-Schlüssel angesprochen.
- Im Quellcode sind Schlüsselmaterial bzw. Schlüsselableitungsdaten **fest eingebettet**. Die Literalwerte werden hier absichtlich nicht wiedergegeben. AES hier macht die Schlüssel nicht geheim, wenn der Quellcode öffentlich ist; dies ist keine moderne, sichere Schlüsselverwaltung.

Das Format und die Schlüsselableitung stammen laut Kommentar in der Implementierung aus einer upstream-Referenz (`DnG-Crafts/K2-RFID`). Bitte vor Weiterveröffentlichung die Herkunft, Lizenz und Kompatibilität dieses Codes prüfen.

## Projektstruktur

```text
CFS-Tag-v14-source/
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       └── java/com/example/cfstag/
│           ├── MainActivity.kt       # NFC-Fluss, Hauptoberfläche, Tag-Lesen/-Schreiben
│           ├── CfsFilaments.kt       # CFS-Slot-Abfrage und Slotdarstellung
│           ├── ControlRoom.kt        # Druckerstatus, Temperaturen und Steueroberfläche
│           ├── PrinterControl.kt     # Legacy-Steuerbereich, WebSocket und HTTP-Helfer
│           ├── PrinterProtocol.java  # Creality-JSON-Nachrichten
│           ├── PrinterWs.java        # WebSocket-Client
│           └── TagLogic.java         # Nutzdaten, Schlüsselableitung und AES
├── .github/workflows/build-apk.yml   # Debug-APK-Build in GitHub Actions
├── test/                             # JVM-Testprogramme, nicht Gradle-Test-Source-Set
├── build.gradle.kts
├── gradle.properties
└── settings.gradle.kts
```

## Berechtigungen und Datenschutz

Das Manifest deklariert:

- `android.permission.NFC` für Tag-Zugriff.
- `android.permission.INTERNET` für Drucker- und Kamera-Netzwerkzugriff.
- NFC-Hardware als optional (`required="false"`); die App kann daher auch auf einem Gerät ohne NFC installiert werden, aber nicht NFC-Tags lesen/beschreiben.
- `android:usesCleartextTraffic="true"`, damit unverschlüsseltes HTTP im lokalen Netzwerk zugelassen wird.

Die IP-Adresse, der Moonraker-Port und die Kamera-URL werden in lokalen Android-SharedPreferences gespeichert. Ein Crash-Stacktrace wird in einer App-Datei gespeichert, bis er kopiert oder geschlossen/gelöscht wird. Der Code sendet diese Informationen nicht an einen App-eigenen Server; Druckeranfragen gehen an den eingegebenen Host. Diagnosedaten können Drucker-/Netzwerkinformationen enthalten: vor dem Teilen prüfen und private IPs, Hostnamen oder Statusinhalte entfernen.

Verwende ausschließlich ein vertrauenswürdiges lokales Netzwerk. Moonraker-HTTP und der Creality-WebSocket sind in der App nicht durch TLS abgesichert. Die Druckersteuerung sollte nicht direkt aus dem Internet erreichbar gemacht werden.

## Sicherheit und bekannte Einschränkungen

- **Schlüssel im Quelltext:** Die MIFARE-Schlüsselableitung und AES-Daten-Schlüssel sind eingebettet. Wer den Quellcode veröffentlicht, veröffentlicht damit auch die für diese Implementierung verwendeten Geheimnisse. Vor öffentlicher Verteilung Risiken und Nutzungsrechte prüfen; Schlüsselwerte nicht in Issues oder Dokumentation kopieren.
- **Tag-Überschreiben:** Beschreiben verändert Tagdaten und kann Schlüsselmaterial des Sektors 1 setzen. Nutze einen geeigneten Tag und überschreibe keine Tags, deren bestehende Daten du behalten musst. Es gibt in der App keinen Backup-/Rollback-Schritt.
- **Druckersicherheit:** Temperatur setzen, Homing, Motoren deaktivieren, Makros starten, Druck starten/abbrechen und Achsen bewegen können reale Folgen haben. Die App fragt bei einigen riskanten Aktionen nach, aber nicht bei jeder Änderung. Die Bewegungs-/Extrusionssperren ersetzen keine Maschinenprüfung.
- **Unbestätigte Hardware:** K3-Kompatibilität und Creality-spezifische Status-/Befehlsfelder sind nicht auf echter Hardware bestätigt. Besonders Temperaturwerte über WebSocket-Port 9999 sind unbestätigt. Fehlende Felder werden als „keine Daten“ angezeigt.
- **NFC-Unterstützung:** MIFARE Classic wird nicht von jedem Android-NFC-Chip unterstützt. Ein Telefon kann NFC haben und trotzdem ungeeignet sein. NTAG213/215 werden nicht unterstützt.
- **Katalog und Farben:** Materialauswahl und Farbnamen sind fest im Quellcode hinterlegt und nicht aus Creality-Cloud oder einer aktualisierbaren Datenbank synchronisiert. Das Farbnamen-Mapping ist nur eine Näherung.
- **Restmenge und Länge:** Gramm und Tag-Länge sind unabhängige Eingaben. Die App leitet beim Schreiben die Länge nicht automatisch aus Gramm oder CFS-Restlänge ab.
- **Netzwerk:** Verbindungen nutzen Klartext-HTTP/WebSocket ohne Authentifizierung in der App. Nur lokale Drucker verwenden. DNS-/Hostauflösung, Firewall oder Drucker-Firmware können Versuche verhindern.
- **Projektpflege/Veröffentlichung:** Im Quellarchiv fehlen `LICENSE`, `.gitignore`, `local.properties` und Gradle-Wrapper. Vor einem GitHub-Release sollte eine Lizenz bewusst gewählt, Build-Artefakte/IDE-Dateien ausgeschlossen und ein reproduzierbarer Wrapper ergänzt werden.
- **Tests:** Die beiden Java-Testprogramme liegen unter `test/` außerhalb der Android-Standard-Testpfade. Sie werden nicht automatisch mit `gradle test` als Android-Projekttests ausgeführt. Keine Unit-/Instrumentierungstest-Suite ist konfiguriert.
- Der Quellstand enthält eine CI-Datei mit Gradle 8.7, während der erfolgreiche v14-Build laut Maintainer Gradle 9.6.0 verwendet. Das ist eine Build-Konfigurationsabweichung, keine im Archiv festgeschriebene Wrapper-Vorgabe.

## Fehlerbehebung

| Symptom | Prüfen |
| --- | --- |
| „MIFARE Classic wird nicht unterstützt“ | NFC aktivieren und ein Android-Gerät mit MIFARE-Classic-Unterstützung verwenden. NFC-fähig bedeutet nicht automatisch MIFARE-Classic-fähig. |
| Tag wird nicht erkannt | App im Vordergrund lassen, Tag ruhig an die NFC-Antenne halten und Position am Telefon variieren. NTAG213/215 sind inkompatibel. |
| Authentifizierung oder Schreiben schlägt fehl | Tagtyp und bestehende Sektor-Schlüssel prüfen. Die App unterstützt keine beliebig geschützten Tags; Tag während des Vorgangs nicht entfernen. |
| Material „unbekannt“ | Die gelesene Material-ID ist nicht im eingebauten Materialkatalog enthalten. Vor dem Beschreiben Material im Formular kontrollieren. |
| Restmenge „nicht gesetzt“ | Sektor 15/Block 60 enthält keinen von der App erkannten `REM`-Wert oder ist mit Default-Key nicht lesbar. |
| Moonraker nicht erreichbar | Host/IP kontrollieren, Telefon und Drucker ins gleiche LAN bringen, eingestellten Port sowie 7125/4408/80 und Firewall prüfen. Die Verbindung akzeptiert in der Hauptverbindung nur lokal aufgelöste IP-Adressen. |
| Druckerstatus fehlt | Im Drucker-Tab **Verbindungsdiagnose anzeigen** öffnen. Rohantwort, gefundene Heater und HTTP-Fehler prüfen. Die K3-Felder können firmwareabhängig sein. |
| CFS-Slots fehlen | Es werden nur erkannte `boxsInfo`-/Moonraker-Objektstrukturen dargestellt. Rohantwort kopieren und auf nicht unterstützte Antwortschemata prüfen. |
| Temperaturen von Düsen fehlen | Moonraker-Heizobjekte überprüfen. Die :9999-Fallback-Antwort ist best-effort und nur lesend; unterstützte Felder sind nicht hardwarebestätigt. |
| Kamera bleibt leer | Kamera-URL und lokale Erreichbarkeit prüfen. `:8000/` muss eine abrufbare Ansichts-Webseite sein; ein WebRTC-Signalisierungsendpunkt allein genügt nicht. |
| Debug-APK lässt sich nicht bauen | JDK 17, Android SDK Platform 34 und lokal installiertes Gradle prüfen. Das Archiv enthält keinen `gradlew`-Wrapper. |

## Mitwirken

Beiträge sind willkommen. Vor einem Pull Request:

1. Beschreibe Android-Gerät, Android-Version, Druckermodell/Firmware und verwendeten Verbindungspfad, ohne private IP-Adressen oder Zugangsdaten zu veröffentlichen.
2. Beschreibe reproduzierbare Schritte und erwartetes/tatsächliches Verhalten.
3. Füge keine Schlüssel, private Netzwerkdaten, Crashlogs oder vollständige Druckerdiagnosen ungeprüft hinzu.
4. Prüfe NFC-Lesen/Schreiben nur mit entbehrlichen Test-Tags und Druckerbefehle nur unter sicheren Bedingungen.
5. Ergänze nach Möglichkeit reproduzierbare Tests und dokumentiere Firmware-spezifische Annahmen.

Repository-URL: **[Platzhalter – Repository-URL hier eintragen]**

## Lizenz

Für dieses Projekt wurde im Quellarchiv noch **keine Lizenz gewählt** (keine `LICENSE`-Datei vorhanden). Bis zur Klärung sollten Dritte nicht davon ausgehen, dass sie den Code beliebig nutzen, verändern oder weiterverbreiten dürfen. Die Herkunft und Lizenz der übernommenen bzw. referenzierten CFS-/Creality-Materialdaten und Protokollteile sind ebenfalls vor Veröffentlichung zu prüfen.

## Haftungsausschluss

CFS Tag ist ein inoffizielles Community-Projekt, wird ohne Gewähr bereitgestellt und ist **nicht von Creality hergestellt, unterstützt oder mit Creality verbunden**. Die Anwendung kann Tags dauerhaft verändern und Befehle an einen 3D-Drucker senden. Nutzung auf eigenes Risiko; vor jeder Heiz-, Druck- oder Bewegungsaktion Einstellungen und Maschinenzustand prüfen.
