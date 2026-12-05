"""Plasma Wayland idle activation for Dinoscreener."""
import contextlib
import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import sys
import tempfile


APP_ID = "dinoscreener"
SERVICE = APP_ID + "-idle.service"
DELAYS = (0, 5, 10, 15, 30)
APP = Path(__file__).resolve().with_name("screensaver.py")


def xdg(variable: str, fallback: str) -> Path:
    value = Path(os.environ.get(variable) or fallback).expanduser()
    return value if value.is_absolute() else Path(fallback).expanduser()


def unit_path() -> Path:
    return xdg("XDG_CONFIG_HOME", "~/.config") / "systemd/user" / SERVICE


def backend_problem() -> str:
    desktops = os.environ.get("XDG_CURRENT_DESKTOP", "").upper().split(":")
    if "KDE" not in desktops or os.environ.get("XDG_SESSION_TYPE") != "wayland":
        return "Automatic start is available in KDE Plasma on Wayland."
    if not shutil.which("swayidle"):
        return "Install swayidle to enable the timer: sudo dnf install swayidle"
    if not all(shutil.which(name) for name in ("systemctl", "busctl", "loginctl")):
        return "The idle timer needs the systemd user session tools."
    return ""


def configured_minutes() -> int:
    unit = unit_path()
    if not (unit.parent / "graphical-session.target.wants" / SERVICE).is_file():
        return 0
    match = re.search(r"^# Idle minutes: (\d+)$", unit.read_text(), re.MULTILINE)
    value = int(match[1]) if match else 0
    return value if value in DELAYS else 0


def systemd_arg(value: str) -> str:
    if any(ord(char) < 32 for char in value):
        raise ValueError("Unsupported control character in the installation path.")
    return '"' + value.replace('\\', '\\\\').replace('"', '\\"').replace('%', '%%').replace('$', '$$') + '"'


def unit_text(minutes: int) -> str:
    if getattr(sys, "frozen", False):
        fire = shlex.join([sys.executable, "--idle-fire"])
    else:
        fire = shlex.join([sys.executable, str(APP.with_name("linux_idle.py")), "fire"])
    # An explicit empty config keeps the user's own swayidle actions independent.
    watcher = f"{systemd_arg(shutil.which('swayidle') or 'swayidle')} -C /dev/null"
    return (f"# Idle minutes: {minutes}\n[Unit]\nDescription=Dinoscreener idle timer\n"
            "PartOf=graphical-session.target\nConditionEnvironment=WAYLAND_DISPLAY\n\n[Service]\nType=exec\n"
            f"ExecStartPre={watcher}\nExecStart={watcher} timeout {minutes * 60} {systemd_arg(fire)}\n"
            "\n[Install]\nWantedBy=graphical-session.target\n")


def write_atomic(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as temp:
        name = Path(temp.name)
    try:
        name.write_text(content, encoding="utf-8")
        name.replace(path)
    finally:
        name.unlink(missing_ok=True)


def control(*args: str) -> None:
    result = subprocess.run(["systemctl", "--user", *args], capture_output=True, text=True, timeout=8)
    if result.returncode:
        raise RuntimeError(result.stderr.strip() or "Plasma’s user session could not update the timer.")


def configure(minutes: int) -> None:
    if minutes not in DELAYS:
        raise ValueError("Choose one of the listed idle times.")
    path = unit_path()
    previous = configured_minutes()
    if minutes == previous:
        return
    if minutes and (reason := backend_problem()):
        raise RuntimeError(reason)
    previous_text = path.read_text() if path.exists() else None
    try:
        if minutes:
            write_atomic(path, unit_text(minutes))
            control("daemon-reload")
            control("enable", SERVICE)
            control("restart", SERVICE)
            control("is-active", "--quiet", SERVICE)
        else:
            control("disable", "--now", SERVICE)
    except (OSError, RuntimeError, subprocess.TimeoutExpired):
        if previous_text is None:
            with contextlib.suppress(OSError, RuntimeError, subprocess.TimeoutExpired):
                control("disable", "--now", SERVICE)
            path.unlink(missing_ok=True)
        else:
            write_atomic(path, previous_text)
        control("daemon-reload")
        if previous:
            control("enable", "--now", SERVICE)
            control("restart", SERVICE)
        elif previous_text is not None:
            control("disable", "--now", SERVICE)
        raise


def session_allows_launch() -> bool:
    """Require affirmative replies before opening a window on the active seat."""
    def query(*args: str) -> str:
        return subprocess.check_output(args, text=True, stderr=subprocess.DEVNULL, timeout=2).strip()

    try:
        state = query("loginctl", "show-session", os.environ.get("XDG_SESSION_ID") or "auto",
                      "-p", "Active", "-p", "LockedHint").splitlines()
        if not {"Active=yes", "LockedHint=no"}.issubset(state):
            return False
        sleep = query("busctl", "--system", "get-property", "org.freedesktop.login1",
                      "/org/freedesktop/login1", "org.freedesktop.login1.Manager", "PreparingForSleep")
        locked = query("busctl", "--user", "call", "org.freedesktop.ScreenSaver",
                       "/ScreenSaver", "org.freedesktop.ScreenSaver", "GetActive")
        policy = "org.kde.Solid.PowerManagement.PolicyAgent"
        inhibited = query("busctl", "--user", "call", policy, "/org/kde/Solid/PowerManagement/PolicyAgent",
                          policy, "HasInhibition", "u", "4")
        return sleep == locked == inhibited == "b false"
    except (OSError, subprocess.SubprocessError):
        return False


def hold_display(auto: bool):
    """Keep automatic launches from overlapping Settings, Studio or another saver."""
    import fcntl
    runtime = Path(os.environ["XDG_RUNTIME_DIR"])
    handle = (runtime / (APP_ID + "-display.lock")).open("a")
    try:
        fcntl.flock(handle, (fcntl.LOCK_EX if auto else fcntl.LOCK_SH) | fcntl.LOCK_NB)
        if auto:
            fcntl.flock(handle, fcntl.LOCK_SH)
    except BlockingIOError:
        handle.close()
        return None
    return handle


def monitor_session(app) -> bool:
    """Dismiss an automatically opened clock when Plasma locks or prepares to sleep."""
    from PyQt6.QtCore import QObject, pyqtSlot
    from PyQt6.QtDBus import QDBusConnection

    class SessionGuard(QObject):
        @pyqtSlot(bool)
        def state_changed(self, active):
            if active:
                app.quit()

    guard = SessionGuard(app)
    app._idle_session_guard = guard
    locked = QDBusConnection.sessionBus().connect(
        "org.freedesktop.ScreenSaver", "/ScreenSaver", "org.freedesktop.ScreenSaver",
        "ActiveChanged", guard.state_changed)
    sleeping = QDBusConnection.systemBus().connect(
        "org.freedesktop.login1", "/org/freedesktop/login1", "org.freedesktop.login1.Manager",
        "PrepareForSleep", guard.state_changed)
    return locked and sleeping and session_allows_launch()


def main(args: list[str]) -> int:
    if args == ["fire"]:
        if os.environ.get("XDG_RUNTIME_DIR") and session_allows_launch():
            if getattr(sys, "frozen", False):
                os.execv(sys.executable, [sys.executable, "--fullscreen", "--from-idle"])
            else:
                os.execv(sys.executable, [sys.executable, str(APP), "--fullscreen", "--from-idle"])
        return 0
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
