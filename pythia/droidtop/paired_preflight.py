"""Fail-closed launch admission for explicitly paired PC game copies.

The admitted native agent can receive and serve saves, but has no outgoing
prelaunch sync call yet. A saved keep_in_step option is intent, not proof of
readiness. Observe both agent ledgers: a service takeover must not lose an
existing managed-copy decision just because one ledger is missing or older.
No save contents, network calls, native agent startup or save writes here.
"""

import json
import os
import re
from pathlib import Path

BLOCKED_CODE = "paired_saves_not_ready"
NOT_READY = (
    "Paired saves are enabled for this game, but this Pythia build cannot verify prelaunch synchronization. "
    "The game was not started."
)
INVALID_RECEIPT = "Pythia could not verify this game's paired-copy record. Review the copy before starting it."


def ledger_paths() -> tuple[Path, ...]:
    from pythia.droidtop.native import FOLDER
    from pythia.util.xdg import get_user_data_dir

    local = Path(FOLDER) / "accepted.json"
    other = (
        Path(os.environ.get("DROIDTOP_AGENT_HOME") or Path(get_user_data_dir()) / "droidtop-agent") / "accepted.json"
    )
    return tuple(dict.fromkeys((local, other)))


def read_receipts(paths: tuple[Path, ...]) -> list[dict]:
    """Never silently turn an unreadable existing ledger into an empty one."""
    rows = []
    for path in paths:
        try:
            if path.is_symlink():
                raise ValueError("Paired-copy ledger is a link.")
            content = json.loads(path.read_text(encoding="utf-8"))
        except FileNotFoundError:
            continue
        if not isinstance(content, list):
            raise ValueError("Invalid paired-copy ledger.")
        for row in content:
            if not isinstance(row, dict):
                raise ValueError("Invalid paired-copy receipt.")
            managed = row.get("keep_in_step", False)
            key, peer, folder = row.get("key"), row.get("from"), row.get("folder")
            if (
                not isinstance(managed, bool)
                or not isinstance(key, str)
                or not key
                or not isinstance(peer, str)
                or re.fullmatch(r"[0-9a-f]{64}", peer) is None
                or not isinstance(folder, str)
                or not Path(folder).is_absolute()
            ):
                raise ValueError("Invalid paired-copy identity.")
            normalized = {
                "key": key,
                "from": peer,
                "folder": folder,
                "keep_in_step": managed,
                "version": row.get("version"),
                "at_ms": row.get("at_ms"),
            }
            if normalized not in rows:
                rows.append(normalized)
    return rows


def path_key(path: str) -> str:
    return os.path.normcase(os.path.abspath(path))


def aliases(path: str) -> set[str]:
    """Match exact local paths even when a path is represented by an alias."""
    return {path_key(path), path_key(os.path.realpath(path))}


def reason(receipts: list[dict], keys: set[str], folders: set[str], selected: str | None) -> str | None:
    wanted = set().union(*(aliases(path) for path in folders if path))
    if selected:
        wanted.update(aliases(selected))
    matches = [
        row
        for row in receipts
        if not row["key"].startswith("rom:") and (row["key"] in keys or aliases(row["folder"]) & wanted)
    ]
    managed = [row for row in matches if row["keep_in_step"]]
    if not managed:
        return None
    # Multiple receipts, a title/ID change, moved/unmounted copy, or alternate
    # selected version cannot release opted-in admission.
    if len(matches) != 1 or len(managed) != 1:
        return INVALID_RECEIPT
    receipt = managed[0]
    folder = receipt["folder"]
    if (
        receipt["key"] not in keys
        or not selected
        or path_key(folder) != path_key(selected)
        or not Path(folder).is_dir()
        or Path(folder).resolve() != Path(folder)
    ):
        return INVALID_RECEIPT
    return NOT_READY


def _active(receipts: list[dict]) -> bool:
    return any(row["keep_in_step"] and not row["key"].startswith("rom:") for row in receipts)


def _check(receipts: list[dict], entries: list[dict], selected: str | None, requested_key: str = "") -> str | None:
    if not _active(receipts):
        return None
    from pythia.droidtop.library import game_key
    from pythia.identity import get_system_uuid

    local = [e for e in entries if e.get("system_uuid") == get_system_uuid()]
    keys = {game_key(e) for e in local}
    if requested_key:
        keys.add(requested_key)
    folders = {
        v["path"]
        for e in local
        for group in e.get("versions") or []
        for v in group.get("variants") or []
        if v.get("path") and v.get("kind") != "rom"
    }
    return reason(receipts, keys, folders, selected)


def check(entries: list[dict], selected: str | None, requested_key: str = "") -> str | None:
    """The real launch gates use local game records and the selected folder.

    Equality only: no title search or peer-supplied path. An absent ledger means
    no known opt-in; legacy unmanaged launches remain unchanged.
    """
    try:
        return _check(read_receipts(ledger_paths()), entries, selected, requested_key)
    except (OSError, ValueError, TypeError):
        return INVALID_RECEIPT


def check_game_id(game_id: str, selected: str | None) -> str | None:
    """Runner and CLI use the same gate without looking up arbitrary titles."""
    try:
        receipts = read_receipts(ledger_paths())
        if not _active(receipts):
            return None
        from pythia import datadir
        from pythia.identity import get_system_uuid

        entry = datadir.find_entry_file(get_system_uuid(), game_id)
        return _check(receipts, [datadir.load_entry(entry)] if entry else [], selected)
    except (OSError, ValueError, TypeError):
        return INVALID_RECEIPT
