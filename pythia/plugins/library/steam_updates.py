"""Steam's local pending-update evidence, not a network release query.

Use the exact app ID and Steam installation already recorded in this
computer's library. Steam owns the download; no API key, app launch or
download is required to observe its manifest.
"""

import datetime
from pathlib import Path

from pythia.util.steam.appid import normalize_appid
from pythia.util.steam.appmanifest import AppManifest, is_steam_support_app
from pythia.util.steam.config import get_steamapps_dirs

SOURCE = "steam"


def _paths(entry: dict) -> set[Path]:
    return {
        Path(v["path"]).resolve()
        for group in entry.get("versions") or []
        for v in group.get("variants") or []
        if isinstance(v.get("path"), str) and v["path"] and v.get("kind") not in ("rom", "mod", "patch", "translation")
    }


def _manifest(appid: str, folders: list[str], installed: set[Path]) -> AppManifest:
    matched = {}
    for folder in folders:
        path = Path(folder) / f"appmanifest_{appid}.acf"
        if not path.is_file():
            continue
        try:
            manifest = AppManifest(str(path))
            values = manifest.app_state
            if not isinstance(values, dict) or normalize_appid(values.get("appid")) != appid:
                continue
            name = values.get("installdir")
            if not isinstance(name, str) or not name or Path(name).name != name or name in (".", ".."):
                continue
            local = path.parent / "common" / name
            if not local.is_dir() or local.resolve() not in installed:
                continue
            matched[path.resolve()] = manifest
        except (OSError, TypeError, ValueError, IndexError, RuntimeError):
            continue
    if len(matched) != 1:
        raise ValueError("No unique readable Steam manifest matches the installed game.")
    return next(iter(matched.values()))


def _pending(manifest: AppManifest) -> tuple[bool, str | None]:
    values = manifest.app_state
    flags = values.get("StateFlags")
    build = normalize_appid(values.get("buildid"))
    if not isinstance(flags, str) or not flags.isascii() or not flags.isdecimal() or not build:
        raise ValueError("Steam's manifest has no usable installed build or state.")
    number = int(flags)
    if number == 0:
        raise ValueError("Steam has not reported a usable game state.")
    states = manifest.states
    if "Update Required" in states:
        target = normalize_appid(values.get("TargetBuildID"))
        return True, target if target != build else None
    # Validation, downloads and incomplete installation are not proof that
    # Steam has cleared its earlier pending-update state.
    if number not in (4, 4 | 64):  # Fully installed, optionally running
        raise ValueError("Steam is not reporting a settled installed state.")
    return False, None


def run_update_check(log=None, should_cancel=None) -> dict:
    from pythia import datadir
    from pythia.database.games import save_entry_and_sync_cache
    from pythia.identity import get_system_uuid

    log = log or (lambda _line: None)
    checked = updated = 0
    errors = []
    cancelled = False
    folders = None
    system_uuid = get_system_uuid()
    for entry in datadir.list_all_entries():
        if entry.get("system_uuid") != system_uuid:
            continue
        links = [p.get("id") for p in entry.get("platform_ids") or [] if p.get("platform") == "steam"]
        if not links:
            continue
        if should_cancel is not None and should_cancel():
            cancelled = True
            break
        appids = {normalize_appid(link) for link in links}
        title = entry.get("canonical_name") or "Steam game"
        try:
            installed = _paths(entry)
            if not installed:
                continue  # An owned but uninstalled title is not an update.
            if len(appids) != 1:
                raise ValueError("The game has no unique valid Steam AppID.")
            appid = next(iter(appids))
            if appid is None:
                raise ValueError("The game has no unique valid Steam AppID.")
            if is_steam_support_app(appid, title):
                continue
            if folders is None:
                folders = list(get_steamapps_dirs())
            manifest = _manifest(appid, folders, installed)
            if is_steam_support_app(appid, manifest.name):
                continue
            pending, version = _pending(manifest)
        except (OSError, TypeError, ValueError, RuntimeError) as exc:
            errors.append(f"{title}: {exc}")
            continue
        checked += 1
        previous = entry.get("available_updates") or []
        old = [u for u in previous if u.get("source") == SOURCE]
        remaining = [u for u in previous if u.get("source") != SOURCE]
        if pending:
            updated += 1
            evidence = {
                "platform": "steam",
                "source": SOURCE,
                "appid": appid,
                "version": version,
                "evidence": "local_manifest",
            }
            # Preserve the first observation on unchanged evidence.
            when = next((u.get("detected_at") for u in old if all(u.get(k) == v for k, v in evidence.items())), None)
            evidence["detected_at"] = when or datetime.datetime.now(datetime.timezone.utc).isoformat()
            remaining.append(evidence)
            log(f"{title}: Steam reports an update is required.")
        if remaining != previous:
            entry["available_updates"] = remaining
            save_entry_and_sync_cache(entry)
    return {"checked": checked, "updated": updated, "errors": errors, "cancelled": cancelled}


def review_update(game_id: str, version: str, source: str = "", source_record: str = "") -> dict | None:
    """Hand a still-pending, exact local Steam game back to Steam's library.

    None means the selected update belongs to another source. This does not
    start, install, validate or observe a Steam download.
    With source and source_record, only the exact Steam row is selected, even
    if another provider reports the same version. Partial selectors are refused.
    """
    from pythia import datadir
    from pythia.identity import get_system_uuid
    from pythia.util import desktop_open

    if source or source_record:
        if not (source and source_record):
            return {"status": "error", "message": "The update source selection is incomplete. Check updates again."}
        if source != SOURCE:
            return None
        if normalize_appid(source_record) != source_record:
            return {"status": "error", "message": "The Steam update selection is not valid. Check updates again."}
    local = get_system_uuid()
    entries = [e for e in datadir.list_all_entries() if e.get("game_id") == game_id and e.get("system_uuid") == local]
    if len(entries) != 1:
        return {"status": "error", "message": "No unique local game record. Check updates again."}
    entry = entries[0]
    recorded = [u for u in entry.get("available_updates") or [] if isinstance(u, dict)]
    updates = [u for u in recorded if (u.get("version") or "") == version]
    if source:
        updates = [u for u in updates if u.get("source") == SOURCE and u.get("appid") == source_record]
        if len(updates) != 1:
            return {
                "status": "error",
                "message": "The selected Steam update is no longer uniquely recorded. Check updates again.",
            }
    elif not updates and any(u.get("source") == SOURCE for u in recorded):
        return {"status": "error", "message": "The selected update is no longer recorded. Check updates again."}
    if not any(u.get("source") == SOURCE for u in updates):
        return None
    if len(updates) != 1:
        return {
            "status": "error",
            "message": "More than one source reports this version. Review the game's Steam library manually.",
        }
    update = updates[0]
    appid = normalize_appid(update.get("appid"))
    links = {normalize_appid(p.get("id")) for p in entry.get("platform_ids") or [] if p.get("platform") == "steam"}
    if not appid or links != {appid} or update.get("platform") != "steam" or update.get("evidence") != "local_manifest":
        return {"status": "error", "message": "The Steam update no longer matches this game. Check updates again."}
    try:
        manifest = _manifest(appid, list(get_steamapps_dirs()), _paths(entry))
        pending, current_version = _pending(manifest)
        if not pending or current_version != update.get("version") or is_steam_support_app(appid, manifest.name):
            raise ValueError("Steam's reported update changed.")
    except (OSError, TypeError, ValueError, RuntimeError):
        return {
            "status": "error",
            "message": "Steam's local update state changed or is unavailable. Check updates again.",
        }
    # Steam's own View in Library action uses this exact URI. Opening an app
    # page is not a request to run the game or start downloading anything.
    if not desktop_open.open_store_uri(f"steam://nav/games/details/{appid}"):
        return {"status": "error", "message": "Could not hand off to Steam. Open its library manually."}
    return {
        "status": "ok",
        "via": "steam",
        "appid": appid,
        "message": "Handed off to Steam. Manage the update in Steam; Pythia has not started or verified a download.",
    }
