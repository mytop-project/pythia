"""Report an error before the Pythia window exists."""

import subprocess
import sys

from pythia.util.log import logger


def request_existing_window(*, native_only: bool = False) -> int | None:
    """Ask the resident host to open its window and report a failed request."""
    from pythia import instance

    messages: list[str] = []
    result = instance.request("show_native" if native_only else "show", on_line=messages.append)
    if native_only and result == 2 and messages == ["This Pythia does not know 'show_native'."]:
        messages = ["The running Pythia instance cannot confirm it uses the shared UI. Quit it and start Pythia again with --ui native."]
    if result not in (None, 0):
        report_startup_error(
            "\n".join(messages) or "The running Pythia instance could not open its window.",
            background=False,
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
    try:
        subprocess.run(
            command, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=3, check=False,
        )
    except (OSError, subprocess.TimeoutExpired):
        # Startup errors are already logged when desktop notifications are unavailable.
        pass
