"""The machine's own controls for the Quick Menu (tracker #1002, step 6c): sound (audio), screen brightness (display),
and load, warmth and power profile (performance). Each module reads through the desktop's own command-line tools
or ``/sys`` and never needs root; where a tool is missing the answer says so in words a screen can show."""

import shutil
import subprocess
import sys

TIMEOUT_SECONDS = 3


def tool(name: str) -> str | None:
    """The path of a command-line tool, or None where it is not installed (or this is not Linux)."""
    if not sys.platform.startswith("linux"):
        return None
    return shutil.which(name)


def run(args: list[str]) -> str | None:
    """Runs a tool and answers what it printed, or None when it could not run or failed."""
    try:
        done = subprocess.run(args, capture_output=True, text=True, timeout=TIMEOUT_SECONDS, check=False)  # noqa: S603
    except (OSError, subprocess.SubprocessError):
        return None
    return done.stdout if done.returncode == 0 else None


def clamp_percent(value: int) -> int:
    return max(0, min(100, int(value)))
