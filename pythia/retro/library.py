"""A system folder's ROMs recorded as library records, which is what a scan does with a ROM folder.

Each ROM is one record of this computer (pythia.datadir) with one variant: ``kind: "rom"``, ``path`` the ROM,
``system`` the droidtop-platforms id, ``platforms`` the system's name, ``source`` ``{"kind": "rom"}`` and the
media found for it (``media``: role -> file, from its gamelist or ES-DE's downloaded media). A ROM already recorded
is found by its path and updated in place, so a rescan adds nothing twice.

A gamelist's values fill a new record: its name, description, developer, publisher, genre, players, rating and
year, its play count and last play, and its favourite mark. On a record already kept they fill only what is
empty, and a name the person gave (a ``renamed`` event) is never replaced. A ROM its gamelist hides is left out.
"""

import datetime
import uuid
from collections.abc import Callable
from pathlib import Path
from typing import Any

from pythia import datadir, platform_systems
from pythia.identity import get_system_uuid, new_game_id
from pythia.retro import esde, gamelist
from pythia.retro import systems as retro_systems
from pythia.util.log import logger

ENTRY_FIELDS = ("description", "developer", "publisher", "genre", "players", "rating")
_FROM_GAMELIST = {"desc": "description", "developer": "developer", "publisher": "publisher", "genre": "genre"}
_FROM_GAMELIST |= {"players": "players", "rating": "rating"}


def rom_variants(entry: dict[str, Any]) -> list[dict[str, Any]]:
    return [
        variant
        for group in entry.get("versions") or []
        for variant in group.get("variants") or []
        if variant.get("kind") == "rom" and variant.get("path")
    ]


def _own_by_rom() -> dict[str, dict[str, Any]]:
    me = get_system_uuid()
    found: dict[str, dict[str, Any]] = {}
    for entry in datadir.list_all_entries():
        if entry.get("system_uuid") == me:
            for variant in rom_variants(entry):
                found[str(variant["path"])] = entry
    return found


def _renamed(entry: dict[str, Any]) -> bool:
    return any(event.get("type") == "renamed" for event in entry.get("timeline_events") or [])


def _new_entry(name: str) -> dict[str, Any]:
    return {
        "system_uuid": get_system_uuid(),
        "game_id": new_game_id(),
        "game_id_source": "local",
        "game_uuid": str(uuid.uuid4()),
        "canonical_name": name,
        "platform_ids": [],
        "ownership": [],
        "managed_externally": False,
        "version_management_enabled": True,
        "notes": "",
        "versions": [],
        "available_updates": [],
    }


def record_rom(
    rom: Path, system: dict[str, Any], meta: dict[str, Any], media: dict[str, str], own: dict[str, dict[str, Any]]
) -> dict[str, Any]:
    """Records one ROM (or updates its record) and answers like onboarding.onboard does."""
    from pythia.database import games as games_db  # noqa: PLC0415

    path = str(rom)
    now = datetime.datetime.now(datetime.timezone.utc).isoformat()
    entry = own.get(path)
    created = entry is None
    if entry is None:
        entry = _new_entry(meta.get("name") or esde.rom_title(rom))
        entry["versions"] = [{"version": "", "variants": []}]
        own[path] = entry
        datadir.add_timeline_event(entry, "game_added", f"{system['name']} ROM")
    elif meta.get("name") and not _renamed(entry) and entry.get("canonical_name") == esde.rom_title(rom):
        entry["canonical_name"] = meta["name"]
    for source, target in _FROM_GAMELIST.items():
        if meta.get(source) not in (None, "") and entry.get(target) in (None, ""):
            entry[target] = meta[source]
    variant = next((v for v in rom_variants(entry) if v["path"] == path), None)
    if variant is None:
        variant = {"id": new_game_id()[:12], "mods": [], "language": None, "flags": [], "path": path}
        entry["versions"][0]["variants"].append(variant)
        if meta.get("playcount"):
            variant["playcount"] = meta["playcount"]
        if meta.get("lastplayed"):
            variant["lastplayed"] = meta["lastplayed"]
    variant.update(
        {
            "kind": "rom",
            "system": system["id"],
            "platforms": [system["name"]],
            "source": {"kind": "rom", "extra": {"system": system["id"]}},
            "detected_at": now,
        }
    )
    if meta.get("year") and not variant.get("year"):
        variant["year"] = meta["year"]
    all_media = {**media, **(meta.get("media") or {})}
    if all_media:
        variant["media"] = all_media
    games_db.save_entry_and_sync_cache(entry)
    if created and meta.get("favorite"):
        from pythia import favourites  # noqa: PLC0415

        try:
            favourites.set_favourite(entry["game_id"], True, tell_handhelds=False)
        except Exception as ex:  # noqa: BLE001 -- a favourite mark is not worth failing the scan
            logger.warning("Could not mark %s a favourite: %s", path, ex)
    return {
        "status": "ok",
        "game_id": entry["game_id"],
        "candidates": {"certain": None, "suggested": []},
        "path": path,
        "game_path": path,
        "name": entry["canonical_name"],
        "rom": True,
        "created": created,
    }


def import_copied_rom(rom: Path, system: dict[str, Any], console: Path) -> dict[str, Any]:
    """Record only the native-verified copied file, keeping ES-DE metadata and hidden flags."""
    meta = gamelist.read_for_system(console, system["id"]).get(str(rom.resolve()), {})
    if meta.get("hidden"):
        return {"status": "skipped", "game_path": str(rom), "message": f"{rom.name} is hidden in ES-DE."}
    return record_rom(rom, system, meta, gamelist.downloaded_media(console, system["id"], rom), _own_by_rom())


def import_system_folder(
    folder: dict[str, Any],
    own: dict[str, dict[str, Any]] | None = None,
    should_cancel: Callable[[], bool] | None = None,
    systems: platform_systems.Systems | None = None,
) -> list[dict[str, Any]]:
    """Records the ROMs of one system folder (``id`` and ``path``, from esde.system_folders)."""
    system = retro_systems.retro_system(folder["id"], systems)
    if system is None:
        return []
    own = own if own is not None else _own_by_rom()
    base = Path(folder["path"])
    metas = gamelist.read_for_system(base, system["id"])
    results = []
    for rom in esde.list_roms(base, system["extensions"]):
        if should_cancel is not None and should_cancel():
            break
        meta = metas.get(str(rom.resolve()), {})
        if meta.get("hidden"):
            results.append({"status": "skipped", "game_path": str(rom), "message": f"{rom.name} is hidden in ES-DE."})
            continue
        try:
            results.append(record_rom(rom, system, meta, gamelist.downloaded_media(base, system["id"], rom), own))
        except (OSError, ValueError) as ex:
            logger.warning("Could not record the ROM %s: %s", rom, ex)
            results.append({"status": "error", "game_path": str(rom), "message": f"Could not record {rom.name}: {ex}"})
    return results


def import_root(
    root: Path | str, should_cancel: Callable[[], bool] | None = None, folders: list[dict[str, Any]] | None = None
) -> list[dict[str, Any]]:
    """Records the ROMs of every system folder in ``root`` (esde.system_folders)."""
    folders = folders if folders is not None else esde.system_folders(root)
    if not folders:
        return []
    own = _own_by_rom()
    results: list[dict[str, Any]] = []
    for folder in folders:
        if should_cancel is not None and should_cancel():
            break
        results += import_system_folder(folder, own, should_cancel)
    return results


def configured_rom_folders() -> list[str]:
    """The ROMs folders of the library folders (pythia.droidtop.store), none without the agent's module."""
    from pythia import droidtop  # noqa: PLC0415

    if not droidtop.available():
        return []
    from pythia.droidtop import store  # noqa: PLC0415

    try:
        return list(store.library_folders().get("roms") or [])
    except Exception as ex:  # noqa: BLE001 -- the agent's store failing leaves no configured folder
        logger.warning("Could not read the ROMs folders: %s", ex)
        return []


def rom_roots(configured: list[str] | None = None) -> list[dict[str, Any]]:
    """The ROM roots used here: the configured ROMs folders, or ES-DE's default root when none is configured and
    it exists. Each ``path`` and whether it is the ``default``."""
    configured = configured if configured is not None else configured_rom_folders()
    if configured:
        return [{"path": path, "default": False} for path in configured]
    root = esde.default_root()
    return [{"path": str(root), "default": True}] if root.is_dir() else []


def rom_folders(configured: list[str] | None = None, count: bool = True) -> dict[str, Any]:
    """``default_root`` and ``folders``: each ROM root (``path``, ``present``, ``default``) with its system folders
    (``id``, ``name``, ``path`` and how many ``roms``)."""
    folders = []
    for root in rom_roots(configured):
        found = esde.system_folders(root["path"])
        for folder in found:
            system = retro_systems.retro_system(folder["id"])
            folder["roms"] = len(esde.list_roms(folder["path"], system["extensions"])) if count and system else 0
        folders.append({**root, "present": Path(root["path"]).is_dir(), "systems": found})
    return {"status": "ok", "default_root": str(esde.default_root()), "folders": folders}
