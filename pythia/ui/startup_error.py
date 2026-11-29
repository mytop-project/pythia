"""Report an error before the Pythia window exists."""

import sys

from pythia.util.log import logger


def report_startup_error(message: str, *, background: bool) -> None:
    logger.error("%s", message)
    if getattr(sys, "frozen", False) and sys.platform == "win32" and sys.__stderr__ is None and not background:
        from ctypes import windll  # noqa: PLC0415

        windll.user32.MessageBoxW(None, message, "Pythia", 0x10)
