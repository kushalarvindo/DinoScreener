#!/usr/bin/env bash
set -e

echo "=== Installing Dinoscreener for Linux ==="

INSTALL_DIR="$HOME/.local/bin"
DESKTOP_DIR="$HOME/.local/share/applications"
ICON_DIR="$HOME/.local/share/icons/hicolor/256x256/apps"

mkdir -p "$INSTALL_DIR"
mkdir -p "$DESKTOP_DIR"
mkdir -p "$ICON_DIR"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# Copy binary
if [ -f "$SCRIPT_DIR/dinoscreener" ]; then
    cp "$SCRIPT_DIR/dinoscreener" "$INSTALL_DIR/dinoscreener"
    chmod +x "$INSTALL_DIR/dinoscreener"
    echo "✓ Installed binary to $INSTALL_DIR/dinoscreener"
elif [ -f "$SCRIPT_DIR/dinoscreener-linux-x86_64" ]; then
    cp "$SCRIPT_DIR/dinoscreener-linux-x86_64" "$INSTALL_DIR/dinoscreener"
    chmod +x "$INSTALL_DIR/dinoscreener"
    echo "✓ Installed binary to $INSTALL_DIR/dinoscreener"
else
    echo "Error: Could not find 'dinoscreener' or 'dinoscreener-linux-x86_64' in $SCRIPT_DIR." >&2
    exit 1
fi

# Copy icon (prefer 256x256 taskbar icon if present)
if [ -f "$SCRIPT_DIR/app_icon_taskbar.png" ]; then
    cp "$SCRIPT_DIR/app_icon_taskbar.png" "$ICON_DIR/dinoscreener.png"
    echo "✓ Installed icon to $ICON_DIR/dinoscreener.png"
elif [ -f "$SCRIPT_DIR/app_icon.png" ]; then
    cp "$SCRIPT_DIR/app_icon.png" "$ICON_DIR/dinoscreener.png"
    echo "✓ Installed icon to $ICON_DIR/dinoscreener.png"
fi

# Copy desktop entry with absolute binary path so GUI launchers don't depend on PATH
if [ -f "$SCRIPT_DIR/dinoscreener.desktop" ]; then
    sed "s|^Exec=dinoscreener|Exec=$INSTALL_DIR/dinoscreener|g" "$SCRIPT_DIR/dinoscreener.desktop" > "$DESKTOP_DIR/dinoscreener.desktop"
    echo "✓ Installed desktop entry to $DESKTOP_DIR/dinoscreener.desktop"
fi

command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database "$DESKTOP_DIR" || true
command -v gtk-update-icon-cache >/dev/null 2>&1 && gtk-update-icon-cache -f -t "$HOME/.local/share/icons/hicolor" || true

echo "=== Installation Complete! ==="
echo "You can launch Dinoscreener from your Application Menu or run 'dinoscreener' in terminal."
echo "Ensure $HOME/.local/bin is in your PATH."
