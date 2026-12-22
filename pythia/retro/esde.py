"""ES-DE's ROM folders and the ROMs in them.

ES-DE keeps one folder per system under its ROM root (``~/ES-DE/ROMs/snes``), named with the system's id, which is
droidtop-platforms' id (both come from ES-DE's own list). A folder is a system folder when its name is a retro
system's id (case ignored) and it holds a file with one of that system's extensions; it is looked for in the folder
scanned, its children and its grandchildren, so a ROM root, a system folder or the folder above the ROM root
(``~/ES-DE``, ``~/Emulation``) can be scanned alike.

The ROMs of a system folder are listed ES-DE's way: subfolders are looked into, a folder whose name ends with one
of the system's extensions is one ROM ("directories interpreted as files"), a ``.m3u``, ``.cue`` or ``.gdi`` hides
the files it names, a folder holding ``noload.txt`` is skipped, and so are hidden folders and media folders.
"""

import os
import re
from pathlib import Path
from typing import Any

from pythia import platform_systems
from pythia.retro import systems as retro_systems

# Folders that hold a frontend's media, not ROMs (Skraper's, ES-DE's, EmuDeck's).
MEDIA_FOLDERS = frozenset(
    {
        "media",
        "images",
        "videos",
        "manuals",
        "downloaded_media",
        "gamelists",
        "covers",
        "screenshots",
        "marquees",
        "fanart",
        "titlescreens",
        "boxart",
        "box2dfront",
        "snap",
        "wheel",
    }
)
_LIST_FILES = (".m3u", ".cue", ".gdi")
_CUE_FILE = re.compile(r'^\s*FILE\s+(?:"([^"]+)"|(\S+))', re.IGNORECASE)
# A .gdi track line: number, sector, type, sector size, file name (quoted when it has spaces), offset.
_GDI_TRACK = re.compile(r'^\s*\d+\s+\d+\s+\d+\s+\d+\s+(?:"([^"]+)"|(\S+))')
_MAX_DEPTH = 4


def esde_homes() -> list[Path]:
    """Where ES-DE (and EmulationStation before it) keeps its own files, the first that exists first."""
    homes = []
    if os.environ.get("ESDE_APPDATA_DIR"):
        homes.append(Path(os.environ["ESDE_APPDATA_DIR"]).expanduser())
    homes += [Path.home() / "ES-DE", Path.home() / ".emulationstation"]
    return homes


def default_root() -> Path:
    """ES-DE's default ROM root; used when it exists and no ROMs folder is configured."""
    return Path.home() / "ES-DE" / "ROMs"


def _skipped(folder: Path) -> bool:
    name = folder.name
    return name.startswith((".", "$")) or name.casefold() in MEDIA_FOLDERS


def _subfolders(folder: Path) -> list[Path]:
    try:
        return sorted(p for p in folder.iterdir() if p.is_dir() and not _skipped(p))
    except OSError:
        return []


def _has_rom(folder: Path, extensions: frozenset[str], depth: int = 0) -> bool:
    try:
        children = list(folder.iterdir())
    except OSError:
        return False
    for child in children:
        if child.suffix[1:].lower() in extensions and not child.name.startswith("."):
            return True
    if depth >= _MAX_DEPTH:
        return False
    return any(_has_rom(c, extensions, depth + 1) for c in children if c.is_dir() and not _skipped(c))


def system_folder(folder: Path, systems: platform_systems.Systems | None = None) -> dict[str, Any] | None:
    """``id``, ``name`` and ``path`` when ``folder`` is a system folder, else None."""
    system = retro_systems.retro_system(folder.name.casefold(), systems)
    if system is None or not _has_rom(folder, frozenset(system["extensions"])):
        return None
    return {"id": system["id"], "name": system["name"], "path": str(folder)}


def system_folders(root: Path | str, systems: platform_systems.Systems | None = None) -> list[dict[str, Any]]:
    """The system folders in ``root``: itself, its children or its grandchildren, never one inside another."""
    root = Path(root)
    if not root.is_dir():
        return []
    found = system_folder(root, systems)
    if found is not None:
        return [found]
    folders: list[dict[str, Any]] = []
    for child in _subfolders(root):
        found = system_folder(child, systems)
        if found is not None:
            folders.append(found)
            continue
        folders += [f for f in (system_folder(g, systems) for g in _subfolders(child)) if f is not None]
    return folders


def _named_by(list_file: Path) -> set[Path]:
    """The files a .m3u, .cue or .gdi names, resolved beside it."""
    try:
        text = list_file.read_text("utf-8", errors="replace")
    except OSError:
        return set()
    suffix = list_file.suffix.lower()
    named: set[Path] = set()
    for line in text.splitlines():
        if suffix == ".m3u":
            value = line.strip()
            if not value or value.startswith("#"):
                continue
        else:
            match = (_CUE_FILE if suffix == ".cue" else _GDI_TRACK).match(line)
            if not match:
                continue
            value = match.group(1) or match.group(2)
        named.add((list_file.parent / value.replace("\\", "/")).resolve())
    return named


def list_roms(folder: Path | str, extensions: list[str] | frozenset[str]) -> list[Path]:
    """The ROMs of a system folder, sorted by path."""
    wanted = frozenset(e.lower() for e in extensions)
    roms: list[Path] = []

    def walk(current: Path, depth: int) -> None:
        if (current / "noload.txt").exists():
            return
        try:
            children = sorted(current.iterdir())
        except OSError:
            return
        for child in children:
            if child.name.startswith("."):
                continue
            is_rom = child.suffix[1:].lower() in wanted
            if child.is_dir():
                if is_rom:
                    roms.append(child)
                elif depth < _MAX_DEPTH and not _skipped(child):
                    walk(child, depth + 1)
            elif is_rom:
                roms.append(child)

    walk(Path(folder), 0)
    hidden: set[Path] = set()
    for rom in roms:
        if rom.is_file() and rom.suffix.lower() in _LIST_FILES:
            hidden |= _named_by(rom) - {rom.resolve()}
    return [rom for rom in roms if rom.resolve() not in hidden]


def rom_title(rom: Path) -> str:
    """A ROM's name without its extension and its No-Intro tags: ``Chrono Trigger (USA).sfc`` -> Chrono Trigger."""
    stem = rom.stem if rom.suffix else rom.name
    title = re.sub(r"\s*[\(\[][^\)\]]*[\)\]]", "", stem).strip()
    return title or stem
