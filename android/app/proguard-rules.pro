# Dinoscreener ProGuard / R8 rules

# Keep services, application, & broadcast receivers registered in AndroidManifest
-keep class com.kushalarvindo.dinoscreener.DinoScreenerApp { *; }
-keep class com.kushalarvindo.dinoscreener.ChargingClock { *; }
-keep class com.kushalarvindo.dinoscreener.MediaListener { *; }
-keep class com.kushalarvindo.dinoscreener.QuickTileService { *; }
-keep class com.kushalarvindo.dinoscreener.DeskTileService { *; }
-keep class com.kushalarvindo.dinoscreener.DeskWidgetProvider { *; }
-keep class com.kushalarvindo.dinoscreener.UpdateCheckJobService { *; }
-keep class com.kushalarvindo.dinoscreener.UpdateActionReceiver { *; }
-keep class com.kushalarvindo.dinoscreener.UpdateDownloadReceiver { *; }

# Keep ClockFace (instantiated reflectively via setContentView / AndroidView) & light helper
-keep class com.kushalarvindo.dinoscreener.ClockFace { *; }
-keep class com.kushalarvindo.dinoscreener.RoomLightCurve { *; }

# Keep Home and Desk activities
-keep class com.kushalarvindo.dinoscreener.Home { *; }
-keep class com.kushalarvindo.dinoscreener.Desk { *; }

# org.json is part of the platform; Weather & UpdateChecker use HttpsURLConnection.
-dontwarn org.jetbrains.annotations.**
