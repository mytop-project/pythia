"""Open files and web links through the desktop without a GUI toolkit."""

import os
import subprocess
import sys
import webbrowser
from pathlib import Path
from urllib.parse import urlsplit
from urllib.request import url2pathname

from pythia.util.log import logger


def local_path(value: str) -> str:
    if not value.startswith("file:"):
        return os.path.expanduser(value)
    url = urlsplit(value)
    if url.netloc and url.netloc.lower() != "localhost":
        return url2pathname(f"//{url.netloc}{url.path}")
    return url2pathname(url.path)


def open_path(value: str) -> bool:
    path = str(Path(value).absolute())
    try:
        if sys.platform == "win32":
            os.startfile(path)  # type: ignore[attr-defined]
            return True
        opener = "open" if sys.platform == "darwin" else "xdg-open"
        return subprocess.run([opener, path], check=False, timeout=15).returncode == 0
    except (OSError, subprocess.TimeoutExpired):
        logger.warning("The desktop could not open the requested path")
        return False


def open_web(value: str) -> bool:
    try:
        url = urlsplit(value)
        if url.scheme not in ("http", "https") or not url.hostname:
            return False
        return webbrowser.open(value)
    except (ValueError, OSError, webbrowser.Error):
        return False


# The store launchers' own links, which Play and Install hand to the desktop (pythia.play): steam://rungameid/<id>,
# steam://install/<id>, goggalaxy://openGameView/<id>, com.epicgames.launcher://apps/<id>. open_web takes only
# http and https, so these have their own route and nothing else goes through it.
LAUNCHER_SCHEMES = ("steam", "goggalaxy", "com.epicgames.launcher")


def open_launcher(value: str) -> bool:
    """Hands a store launcher's link to the desktop, which starts that launcher; False when the link is not one of
    LAUNCHER_SCHEMES' or nothing on this computer handles it."""
    try:
        url = urlsplit(value)
        if url.scheme.lower() not in LAUNCHER_SCHEMES or not (url.netloc or url.path):
            return False
        if sys.platform == "win32":
            os.startfile(value)  # type: ignore[attr-defined]
            return True
        opener = "open" if sys.platform == "darwin" else "xdg-open"
        return subprocess.run([opener, value], check=False, timeout=15).returncode == 0
    except (ValueError, OSError, subprocess.TimeoutExpired):
        logger.warning("The desktop could not open the launcher link")
        return False
