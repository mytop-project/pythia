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
        if isinstance(v.get("path"), str) and v["path"]
        and v.get("kind") not in ("rom", "mod", "patch", "translation")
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
            if len(appids) != 1 or None in appids:
                raise ValueError("The game has no unique valid Steam AppID.")
            appid = next(iter(appids))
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
            evidence = {"platform": "steam", "source": SOURCE, "appid": appid,
                        "version": version, "evidence": "local_manifest"}
            # Preserve the first observation on unchanged evidence.
            when = next((u.get("detected_at") for u in old if all(u.get(k) == v for k, v in evidence.items())), None)
            evidence["detected_at"] = when or datetime.datetime.now(datetime.timezone.utc).isoformat()
            remaining.append(evidence)
            log(f"{title}: Steam reports an update is required.")
        if remaining != previous:
            entry["available_updates"] = remaining
            save_entry_and_sync_cache(entry)
    return {"checked": checked, "updated": updated, "errors": errors, "cancelled": cancelled}
