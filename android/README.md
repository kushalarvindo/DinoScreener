# Dinoscreener for Android

Local preview targeting Android 13 with support for Android 6.0 and newer. Open this folder in Android Studio, or use JDK 17, Android SDK Platform 35 and the included Gradle wrapper.

```powershell
.\gradlew.bat :app:assemblePreview
```

The local preview is generated at `app/build/outputs/apk/preview/app-preview.apk`. It uses the same local signing key as the debug build so you can install it over your earlier preview.

## Galaxy C7 Pro on a stand

Auto-rotate while active starts on. For a fixed landscape stand, open **Behavior**, turn off **Auto-rotate while active**, turn on **Keep clock in landscape**, then tap **Desk mode**. Either landscape orientation works, so the cable can face either side. For a stand that turns, choose **Auto-rotate while active** to follow the phone. Tap the clock to show its controls or swipe horizontally to switch faces. **Settings** and the system Back gesture return to the settings screen. With a keyboard, use the arrows to change faces and Space for ambient lighting.

## Galaxy S23 on a charger

Tap **Set screensaver**, choose Dinoscreener in Samsung Settings, then let the display time out while charging. Samsung controls availability and activation. The charging screensaver uses the same clock preferences as Desk mode and leaves wake gestures to Android. **Appearance → Use device colors** follows your phone’s palette. Turn it off to use Dinoscreener’s slate theme.

## Device checks

Rotary weather starts enabled. Tap **Use my location**, or enter a city. The location button requests an approximate fix while Settings is open. Forecasts use that saved area until you choose another location.

- On the C7 Pro, try both landscape orientations, re-open Desk mode and verify brightness, imported artwork, and the remembered clock.
- On the S23, check the system screensaver preview, a real charging timeout, waking and unplugging.
- On both phones, watch a minute change, switch from Flip to Rotary and back, and verify the independent Flip ambient preference. Try Weather with and without a connection. Check the chime at the next hour with the device's normal sound settings.

The Android preview adapts the desktop controls for touch. Desktop window decorations, Windows key handling and the Windows binary updater belong to the desktop build. The Android package has its own app identity and settings.
