"""Start at sign-in: Pythia in the tray when the person signs in, so paired handhelds find it (docs/SPEC.md,
decision 12). Windows: the per-user Run key. Linux: an autostart desktop entry. macOS: a per-user launch
agent. Each starts `pythia --tray` (pythia.util.selfcmd.app_command)."""

from configparser import ConfigParser, Error as ConfigError
import os
import plistlib
import subprocess
import sys
import tempfile
from pathlib import Path
from xml.parsers.expat import ExpatError

from pythia.util import selfcmd

NAME = "Pythia"
_RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"
_DESKTOP = (
    Path(os.environ.get("XDG_CONFIG_HOME") or Path.home() / ".config") / "autostart" / "net.pythia.Pythia.desktop"
)
_AGENT = Path.home() / "Library" / "LaunchAgents" / "net.pythia.Pythia.plist"


def _command() -> list[str]:
    return selfcmd.app_command("--tray")


def _windows_line() -> str:
    return subprocess.list2cmdline(_command())


def _desktop_exec_argument(arg: str) -> str:
    # Desktop entries decode the string value before parsing the quoted Exec arguments.
    quoted = "".join("\\" + char if char in '"`$\\' else char for char in arg.replace("%", "%%"))
    escaped = quoted.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
    return f'"{escaped}"'


def enabled() -> bool:
    if sys.platform == "win32":
        import winreg  # noqa: PLC0415

        try:
            with winreg.OpenKey(winreg.HKEY_CURRENT_USER, _RUN_KEY) as key:
                winreg.QueryValueEx(key, NAME)
            return True
        except OSError:
            return False
    if sys.platform == "darwin":
        try:
            with _AGENT.open("rb") as agent:
                config = plistlib.load(agent)
        except (OSError, plistlib.InvalidFileException, ExpatError):
            return False
        if not isinstance(config, dict) or config.get("RunAtLoad") is not True:
            return False
        args = config.get("ProgramArguments")
        if not isinstance(args, list) or len(args) < 2 or not all(isinstance(arg, str) for arg in args):
            return False
        program = Path(args[0])
        return args[-1] == "--tray" and program.is_absolute() and program.is_file() and os.access(program, os.X_OK)
    desktop = ConfigParser(interpolation=None)
    try:
        with _DESKTOP.open(encoding="utf-8") as entry:
            desktop.read_file(entry)
        section = desktop["Desktop Entry"]
        return (
            section.get("Type") == "Application"
            and bool(section.get("Exec", "").strip())
            and not section.getboolean("Hidden", fallback=False)
            and section.getboolean("X-GNOME-Autostart-enabled", fallback=True)
        )
    except (OSError, UnicodeError, ConfigError, KeyError, ValueError):
        return False


def set_enabled(on: bool) -> None:
    """Turns start at sign-in on or off for this person; raises OSError when the system refuses."""
    if sys.platform == "win32":
        import winreg  # noqa: PLC0415

        with winreg.CreateKey(winreg.HKEY_CURRENT_USER, _RUN_KEY) as key:
            if on:
                winreg.SetValueEx(key, NAME, 0, winreg.REG_SZ, _windows_line())
            else:
                try:
                    winreg.DeleteValue(key, NAME)
                except FileNotFoundError:
                    pass
        return
    path = _AGENT if sys.platform == "darwin" else _DESKTOP
    if not on:
        path.unlink(missing_ok=True)
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    if sys.platform == "darwin":
        content = plistlib.dumps(
            {
                "Label": "net.pythia.Pythia",
                "ProgramArguments": _command(),
                "RunAtLoad": True,
            }
        )
    else:
        command = " ".join(_desktop_exec_argument(arg) for arg in _command())
        content = (
            "[Desktop Entry]\nType=Application\nName=Pythia\nIcon=net.pythia.Pythia\n"
            f"Exec={command}\nX-GNOME-Autostart-enabled=true\n"
        ).encode("utf-8")
    with tempfile.TemporaryDirectory(prefix=".pythia-autostart-", dir=path.parent) as staging:
        staged = Path(staging) / path.name
        staged.write_bytes(content)
        staged.replace(path)
