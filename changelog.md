# Changelog

## [v6.3] - 2026-12-05

### 📱 Dinoscreener for Android (New!)
Dinoscreener now runs natively on Android (Android 6 through 15), both as a charging screensaver and as an instant **Desk mode** whenever you just want a cozy desk clock.

- **All 4 clock modes**: Flip Clock, Rotary Clock (with landscape layout, live weather conditions, and battery status), Dino Runner, and Ambient Mode.
- **Quick access & widgets**: Pin **Desk mode** to your launcher, add Quick Settings tiles (**Desk mode** opens straight over the lock screen without unlocking), or add resizable Material You home screen widgets with live previews. Tap anywhere on a widget to switch modes, or hit **Desk mode** to launch.
- **Material You & customization**: Dynamic wallpaper colors (plus custom color history), 7 built-in fonts, custom font/sprite/chime import, Pixel-style **Now Playing** track info, a hide-from-launcher toggle, smoother launch animations even on 60Hz screens, and confetti & kaomoji easter eggs.
- **Made for OLED phones**: Adaptive room-light brightness with extra dimming, battery-friendly weather updates, burn-in pixel shifting, automatic overheat pause protection, and silent update checks while charging.

---

### ✨ Ambient Mode & Glowing Orbs (Desktop)
- **Ambient Mode**: A clock-free 4th mode with slow, drifting aurora orbs on pure black for late-night desk vibes. Tap `Space` anytime to jump into Ambient Mode and back to your last clock.
- **Orbs Palette & Color Shift**: Pick from `Deep Blue`, `Match Theme`, `Aurora Mint`, `Warm Ember`, a shifting `Rainbow` cycle (`Gradual`, `Smooth`, `Vivid`), or your own `Custom` color—plus `Slow`, `Gentle`, and `Lively` drift speeds.
- **Shared clock glow**: Whatever orb colors you pick also power the soft glow behind Flip Clock, Rotary Clock, and Dino Runner.

---

### 🕒 Clock Upgrades (Desktop)
- **Dino Runner**: Now the default clock mode, with digits that roll vertically every minute and proper checks when you drop in custom fonts or sprites.
- **Rotary Clock**: Smooth rolling hour/minute digits, live current weather icon and temperature, battery status (with Battery Saver and low-battery colors), a quick `[ °C | °F ]` pill toggle, and an accent swatch that automatically matches your Windows accent color.
- **Flip Clock**: Gets its own independent `Space` glow toggle (`Ambient Mode Lock`), plus fixed OLED burn-in shifting and clock resyncs even while sitting idle.

---

### 🎛️ Settings, Studio & Updates (Desktop)
- **Settings & Studio polish**: Added a one-click **Set Screensaver** button on Windows, smoother closing animation on the 4-mode bar, direct percentage typing in scale fields, shortcut keycaps, frosted Studio drawers with drag-and-drop for fonts, sprites, and chimes, and a refreshed About window with release notes and clickable confetti.
- **Better updates & reliability**: Weekly update checks while on AC power (with Windows and Linux toast notifications), multi-monitor screensaver handling with single-monitor chimes, fixed `Allow Windows key`, and cleaner saving/exiting.
- **Fedora KDE Wayland**: Added `Behavior -> Start after inactivity` (`5` to `30 min`) using `swayidle` and a per-user systemd service (`install-linux.py`) that automatically pauses when locked, sleeping, or watching video.
