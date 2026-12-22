"""Which BIOS files each system needs, and whether they are on this computer with the right checksum.

The list is droidtop-platforms' BIOS registry (Batocera's ``batocera-systems``: per system, its files, each with
the MD5 sums known to be good), the monolithic ``legacy/bios-database.json`` carried beside
``platforms-database.json``. A file is named as Batocera names it under its own ``/userdata`` (``bios/scph5501.bin``,
``bios/dc/dc_boot.bin``): the part after ``bios/`` is looked for in each BIOS folder, then its bare name.

The BIOS folders, in order: RetroArch's system directory from each ``retroarch.cfg`` (the native, the Flatpak and
Pythia's own RetroArch), Pythia's own RetroArch system folder, and ``bios`` beside each ROM root (EmuDeck's and
Batocera's layout, ``~/Emulation/roms`` and ``~/Emulation/bios``). Nothing is downloaded or moved.

A file's ``state``: ``ok`` (found, a known MD5), ``wrong_checksum`` (found, an MD5 the registry does not list),
``unchecked`` (found, the registry lists no MD5) or ``missing``. Some systems list alternatives (any one of three
3DO BIOS files will do), so ``ready`` (every file found and matching) is strict and ``matched`` says how many do.
"""

import hashlib
import json
import os
import threading
from pathlib import Path
from typing import Any

from pythia.retro import emulators
from pythia.util.log import logger

DATABASE = Path(__file__).resolve().parents[1] / "data" / "droidtop-platforms" / "legacy" / "bios-database.json"

_md5_lock = threading.Lock()
_md5_cache: dict[tuple[str, int, int], str] = {}


def load_database(path: Path | None = None) -> dict[str, dict[str, Any]]:
    """The registry's systems by id (``name``, ``files``: ``file`` and ``md5``); missing or bad data is none."""
    path = path or DATABASE
    try:
        data = json.loads(Path(path).read_text("utf-8"))
    except FileNotFoundError:
        logger.info("No BIOS registry at %s", path)
        return {}
    except (OSError, ValueError) as ex:
        logger.warning("Could not read the BIOS registry at %s: %s", path, ex)
        return {}
    found = data.get("systems") if isinstance(data, dict) else None
    return {str(k): v for k, v in found.items() if isinstance(v, dict)} if isinstance(found, dict) else {}


def search_dirs(rom_roots: list[str] | None = None) -> list[Path]:
    """The BIOS folders looked in, in order, without repeats."""
    dirs = [Path(d) for d in emulators.retroarch_system_dirs()]
    dirs += [Path(root).parent / "bios" for root in rom_roots or []]
    return list(dict.fromkeys(dirs))


def md5_of(path: Path) -> str | None:
    """A file's MD5, kept while its size and modification time stay the same."""
    try:
        stat = path.stat()
    except OSError:
        return None
    key = (str(path), stat.st_size, stat.st_mtime_ns)
    with _md5_lock:
        if key in _md5_cache:
            return _md5_cache[key]
    digest = hashlib.md5()  # noqa: S324 -- the registry's checksum, not a secret
    try:
        with path.open("rb") as handle:
            for chunk in iter(lambda: handle.read(1 << 20), b""):
                digest.update(chunk)
    except OSError:
        return None
    value = digest.hexdigest()
    with _md5_lock:
        _md5_cache[key] = value
    return value


def _find(name: str, dirs: list[Path]) -> Path | None:
    relative = name.replace("\\", "/")
    if relative.startswith("bios/"):
        relative = relative[len("bios/") :]
    for candidate in [d / relative for d in dirs] + [d / os.path.basename(relative) for d in dirs]:
        if candidate.is_file():
            return candidate
    return None


def file_status(item: dict[str, Any], dirs: list[Path]) -> dict[str, Any]:
    known = [str(m).lower() for m in item.get("md5") or [] if m]
    name = str(item.get("file") or "")
    found = _find(name, dirs) if name else None
    md5 = md5_of(found) if found is not None else None
    if found is None:
        state = "missing"
    elif not known:
        state = "unchecked"
    else:
        state = "ok" if md5 in known else "wrong_checksum"
    return {"file": name, "state": state, "found": str(found) if found else None, "md5": md5, "known_md5": known}


def system_status(ident: str, info: dict[str, Any], dirs: list[Path]) -> dict[str, Any]:
    files = [file_status(item, dirs) for item in info.get("files") or [] if isinstance(item, dict)]
    present = sum(1 for f in files if f["found"])
    matched = sum(1 for f in files if f["state"] in ("ok", "unchecked"))
    return {
        "id": ident,
        "name": str(info.get("name") or ident),
        "needed": len(files),
        "present": present,
        "matched": matched,
        "ready": matched == len(files),
        "files": files,
    }


def status(
    system: str = "", rom_roots: list[str] | None = None, database: dict[str, dict[str, Any]] | None = None
) -> dict[str, Any]:
    """``systems`` (one, or every system of the registry when ``system`` is empty) and ``search_dirs`` (``path``,
    ``present``). A system the registry does not list needs nothing: ``needed: 0, ready: true``."""
    database = database if database is not None else load_database()
    dirs = search_dirs(rom_roots)
    present_dirs = [d for d in dirs if d.is_dir()]
    if system:
        info = database.get(system)
        if info is None:
            from pythia import platform_systems  # noqa: PLC0415

            known = platform_systems.load().get(system)
            info = {"name": known["name"] if known else system, "files": []}
        rows = [system_status(system, info, present_dirs)]
    else:
        rows = [system_status(ident, info, present_dirs) for ident, info in sorted(database.items())]
    return {
        "status": "ok",
        "systems": rows,
        "search_dirs": [{"path": str(d), "present": d.is_dir()} for d in dirs],
    }
