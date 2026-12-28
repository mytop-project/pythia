"""Report an error before the Pythia window exists."""

import os
import shutil
import stat
import subprocess
import sys
from pathlib import Path

from pythia.util.desktop_open import desktop_process_environment
from pythia.util.log import logger


def bundled_frontend() -> Path:
    name = "pythia-ui.exe" if sys.platform == "win32" else "pythia-ui"
    host = Path(sys.executable)
    # The Linux deb and rpm expose /usr/bin/pythia as a link into the package directory.
    if sys.platform.startswith("linux"):
        host = host.resolve()
    host_dir = host.parent
    flat = host_dir / "native-ui" / name
    if sys.platform == "darwin":
        helper = host_dir.parent / "Helpers" / "PythiaUI.app"
        if helper.exists() or helper.is_symlink():
            return helper / "Contents" / "MacOS" / name
    return flat


def wayland_socket_identity(environment: dict[str, str]) -> str | None:
    """Identify the socket actually named by this session, without searching other displays."""
    display = environment.get("WAYLAND_DISPLAY", "")
    if not display:
        return None
    if not os.path.isabs(display):
        runtime = environment.get("XDG_RUNTIME_DIR", "")
        if not os.path.isabs(runtime):
            return None
        display = os.path.join(runtime, display)
    try:
        info = os.stat(display)
    except OSError:
        return None
    if not stat.S_ISSOCK(info.st_mode):
        return None
    return f"{info.st_dev}:{info.st_ino}"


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
    if sys.platform.startswith("linux") and os.environ.get("LAVENDER_SESSION") == "1" and native_only and not web_only:
        display_socket = wayland_socket_identity(dict(os.environ))
        if display_socket is None:
            report_startup_error("Lavender's current Wayland display is not available.", background=background)
            return 1
        # Older residents may ignore extra fields on show_native. A distinct
        # authenticated operation lets them refuse instead of silently opening
        # Gaming Mode on the wrong compositor.
        operation = "native_session"
        args = {**(args or {}), "display_socket": display_socket, "show": not background}
    if error_console and not background:
        args = {**(args or {}), "error_console": True}
    result = instance.request(operation, args, on_line=messages.append)
    if native_only and result == 2 and messages == [f"This Pythia does not know '{operation}'."]:
        messages = [
            "The running Pythia instance cannot confirm it uses the current desktop. Quit it and try again."
            if operation == "native_session"
            else "The running Pythia instance cannot confirm it uses the shared UI. Quit it and try again."
        ]
    if web_only and result == 2 and messages == [f"This Pythia does not know '{operation}'."]:
        messages = ["Quit the running Pythia instance before opening the HTML test UI with --ui web."]
    if result not in (None, 0):
        report_startup_error(
            "\n".join(messages) or "The running Pythia instance could not open its window.",
            background=background,
        )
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
