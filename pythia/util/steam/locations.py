"""Steam data directories shared by library discovery and running-game detection."""

import sys

LINUX_STEAM_DATA_DIRS = (
    "~/.steam/debian-installation",
    "~/.steam",
    "~/.local/share/steam",
    "~/.local/share/Steam",
    "~/snap/steam/common/.local/share/Steam",
    "~/.steam/steam",
    # Flatpak Steam (com.valvesoftware.Steam). Current builds keep everything
    # under the app's sandboxed HOME at .local/share/Steam; older builds used
    # data/steam. Both are listed so either layout is detected.
    "~/.var/app/com.valvesoftware.Steam/.local/share/Steam",
    "~/.var/app/com.valvesoftware.Steam/.steam",
    "~/.var/app/com.valvesoftware.Steam/.local/share/steam",
    "~/.var/app/com.valvesoftware.Steam/data/steam",
    "~/.var/app/com.valvesoftware.Steam/data/Steam",
    "/usr/share/steam",
    "/usr/local/share/steam",
)



def unix_steam_data_dirs() -> tuple[str, ...]:
    if sys.platform == "darwin":
        return ("~/Library/Application Support/Steam",)
    return LINUX_STEAM_DATA_DIRS
