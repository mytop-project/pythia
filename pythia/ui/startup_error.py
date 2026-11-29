"""Report an error before the Pythia window exists."""

import sys

from pythia.util.log import logger


def request_existing_window() -> int | None:
    """Ask the resident host to open its window and report a failed request."""
    from pythia import instance

    messages: list[str] = []
    result = instance.request("show", on_line=messages.append)
    if result not in (None, 0):
        report_startup_error(
            "\n".join(messages) or "The running Pythia instance could not open its window.",
            background=False,
        )
    return result


def report_startup_error(message: str, *, background: bool) -> None:
    logger.error("%s", message)
    if getattr(sys, "frozen", False) and sys.platform == "win32" and sys.__stderr__ is None and not background:
        from ctypes import windll  # noqa: PLC0415

        windll.user32.MessageBoxW(None, message, "Pythia", 0x10)
