CFS-Tag v14 (versionCode 13, versionName 14)

This source revision includes the v13 multi-nozzle Control Room, Moonraker discovery/status diagnostics, and CFS slot display. It fixes a Kotlin visibility error by making the shared urlHost(host) helper internal so ControlRoom.kt can call the single implementation in PrinterControl.kt. Version metadata is bumped from v13 (versionCode 12) to v14 (versionCode 13).

No Kotlin/Android build was run in this sandbox: Java/Gradle/Kotlin compiler and Android SDK are not available here. Source-level review found no additional cross-file uses of private top-level declarations requiring visibility changes, and found no obvious v13-change missing imports or duplicate declarations.
