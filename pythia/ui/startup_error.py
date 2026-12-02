"""Report an error before the Pythia window exists."""

import os
import shutil
import subprocess
import sys
from html import escape
from pathlib import Path

from pythia.util.log import logger


def bundled_frontend() -> Path:
    name = "pythia-ui.exe" if sys.platform == "win32" else "pythia-ui"
    # Distribution packages can expose the launcher through a symlink in PATH.
    # The shared frontend lives next to the installed host binary.
    host_dir = Path(sys.executable).resolve().parent
    flat = host_dir / "native-ui" / name
    if sys.platform == "darwin":
        helper = host_dir.parent / "Helpers" / "PythiaUI.app"
        if helper.exists() or helper.is_symlink():
            return helper / "Contents" / "MacOS" / name
    return flat


def desktop_process_environment() -> dict[str, str]:
    """Restore the system library search path for executables outside the bundle."""
    environment = os.environ.copy()
    if getattr(sys, "frozen", False) and sys.platform.startswith("linux"):
        original = environment.pop("LD_LIBRARY_PATH_ORIG", None)
        if original is None:
            environment.pop("LD_LIBRARY_PATH", None)
        else:
            environment["LD_LIBRARY_PATH"] = original
    return environment


def request_existing_window(
    *,
    native_only: bool = False,
    web_only: bool = False,
    preview_path: str | None = None,
    background: bool = False,
    error_console: bool = False,
) -> int | None:
    """Open the resident window, or check the resident frontend for a background launch."""
    from pythia import instance

    messages: list[str] = []
    operation = "show_native_preview" if preview_path else "show_native" if native_only else "show"
    args = {"path": os.path.expanduser(preview_path)} if preview_path else None
    if web_only:
        operation = "check_web_frontend" if background else "show_web"
    elif background:
        operation = "check_native_frontend" if native_only else "ping"
    if error_console and not background:
        args = {**(args or {}), "error_console": True}
    result = instance.request(operation, args, on_line=messages.append)
    if native_only and result == 2 and messages == [f"This Pythia does not know '{operation}'."]:
        messages = ["The running Pythia instance cannot confirm it uses the shared UI. Quit it and try again."]
    if web_only and result == 2 and messages == [f"This Pythia does not know '{operation}'."]:
        messages = ["Quit the running Pythia instance before opening the HTML test UI with --ui web."]
    if result not in (None, 0):
        fallback = (
            "Could not verify the running Pythia frontend."
            if background
            else "The running Pythia instance could not open its window."
        )
        report_startup_error("\n".join(messages) or fallback, background=background)
    return result


def report_startup_error(message: str, *, background: bool) -> None:
    logger.error("%s", message)
    if background or not getattr(sys, "frozen", False):
        return
    if sys.platform == "win32" and sys.__stderr__ is None:
        from ctypes import windll  # noqa: PLC0415

        windll.user32.MessageBoxW(None, message, "Pythia", 0x10)
        return
    if sys.stderr is not None and sys.stderr.isatty():
        return
    title = "Pythia could not open"
    if sys.platform.startswith("linux"):
        command = ["notify-send", "--urgency=critical", "--app-name=Pythia", "--", title, message]
    elif sys.platform == "darwin":
        script = "on run argv\ndisplay notification (item 1 of argv) with title (item 2 of argv)\nend run"
        command = ["/usr/bin/osascript", "-e", script, "--", message, title]
    else:
        return
    environment = desktop_process_environment()
    try:
        result = subprocess.run(
            command,
            env=environment,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=3,
            check=False,
        )
        if result.returncode == 0:
            return
    except (OSError, subprocess.TimeoutExpired):
        pass

    if not sys.platform.startswith("linux") or not (environment.get("DISPLAY") or environment.get("WAYLAND_DISPLAY")):
        return
    if zenity := shutil.which("zenity", path=environment.get("PATH")):
        dialog = [zenity, "--error", "--no-markup", f"--title={title}", f"--text={message}"]
    elif kdialog := shutil.which("kdialog", path=environment.get("PATH")):
        # KDialog accepts rich text. Escape executable paths and OS error text first.
        text = "<qt>" + escape(message).replace("\n", "<br>") + "</qt>"
        dialog = [kdialog, "--title", title, "--error", text]
    else:
        return
    try:
        subprocess.Popen(  # noqa: S603 -- local desktop error dialog
            dialog,
            env=environment,
            start_new_session=True,
            stdin=subprocess.DEVNULL,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
    except OSError:
        # The original error is already logged.
        pass
