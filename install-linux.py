"""Install Dinoscreener into this user's application menu."""
from pathlib import Path
import shutil
import subprocess
import sys

from linux_idle import APP_ID, write_atomic, xdg


def exec_arg(path: Path) -> str:
    value = str(path)
    if any(ord(char) < 32 for char in value):
        raise ValueError("The installation path contains a control character.")
    for char in ('\\', '"', '$', chr(96)):
        value = value.replace(char, '\\' + char)
    return '"' + value.replace('%', '%%') + '"'


def install(source: Path, data: Path) -> Path:
    from PyQt6.QtGui import QImage
    from PyQt6 import QtDBus, QtSvg, QtWidgets

    target = data / APP_ID
    files = ["screensaver.py", "linux_idle.py", "Bungee-Regular.ttf", "hourly_chime.wav",
             "app_icon.png", "app_icon_taskbar.png", "LICENSE"]
    for name in [*files, "ui-assets/GoogleSansFlex.ttf", "ui-assets/wave.svg", "ui-assets/smile.svg"]:
        if not (source / name).is_file():
            raise FileNotFoundError(f"Missing {name}. Extract the entire preview archive before installing.")
    icon_dir = data / "icons/hicolor/256x256/apps"
    icon = icon_dir / (APP_ID + ".png")
    image = QImage(str(source / "app_icon_taskbar.png"))
    if image.width() != 256 or image.height() != 256:
        raise ValueError("The 256-pixel launcher icon is missing or unreadable.")
    target.mkdir(parents=True, exist_ok=True)
    for name in files:
        shutil.copyfile(source / name, target / name)
    shutil.copytree(source / "ui-assets", target / "ui-assets", dirs_exist_ok=True)
    icon_dir.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(target / "app_icon_taskbar.png", icon)
    if QImage(str(icon)) != image:
        raise OSError("The installed launcher icon could not be verified.")
    command = f"{exec_arg(Path(sys.executable))} {exec_arg(target / 'screensaver.py')}"
    icon_path = str(icon).replace("\\", "\\\\")
    desktop = data / "applications" / (APP_ID + ".desktop")
    write_atomic(desktop, f"""[Desktop Entry]
Type=Application
Name=Dinoscreener
Comment=A customizable screensaver for modern displays.
Icon={icon_path}
Exec={command} --settings
Terminal=false
Categories=Utility;
Actions=Fullscreen;

[Desktop Action Fullscreen]
Name=Start Screensaver
Exec={command} --fullscreen
""")
    return desktop


if __name__ == "__main__":
    if not sys.platform.startswith("linux"):
        sys.exit("Run this installer on Fedora.")
    try:
        desktop = install(Path(__file__).resolve().parent, xdg("XDG_DATA_HOME", "~/.local/share"))
    except ImportError:
        sys.exit("Install the Fedora Qt bindings first: sudo dnf install python3-pyqt6")
    except (OSError, ValueError) as error:
        sys.exit(str(error))
    refresh = shutil.which("kbuildsycoca6")
    if refresh:
        subprocess.run([refresh], check=False)
    print(f"Installed {desktop}. Open Dinoscreener from Applications.")
