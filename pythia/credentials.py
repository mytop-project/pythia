"""
Synced plugin credentials -- `datadir/credentials/{system_uuid}.json`.

2026-08-03: originally, `PluginMeta.get_credential`/`set_credential` wrote to
`local.db` (never synced), on the reasoning "secrets shouldn't go in the shared
sync folder." That was wrong for Pythia's actual use case: a login flow with real
friction (GOG's multi-step OAuth authorization-code dance, in particular) would have
to be independently repeated on every synced system -- exactly the tedium Pythia
exists to eliminate on awkward-input devices (the GPD Win 4/Retroid Pocket 5 case
this whole project started from). So credentials now live inside `datadir/`, the
same folder Syncthing already watches, and sync automatically.

**Real, accepted tradeoff, stated plainly rather than buried**: this means Steam Web
API keys, itch.io API keys, and GOG OAuth refresh tokens are all readable by anything
with read access to the synced folder -- another Syncthing peer, a cloud backup of
that folder, etc. There is no encryption at rest here. This is a conscious choice
(2026-08-03, explicit user instruction) favoring "log in once, works everywhere"
over defense against someone who already has access to your sync folder; it is not
defense against a hostile sync peer. Revisiting this with real encryption (e.g. a
per-system passphrase-derived key) is real, deferred future work, not implemented.

Sync-safety model: same single-writer-per-file rule as every other file in datadir/
(see datadir.py's own module docstring) -- a system only ever writes
`credentials/{its own system_uuid}.json`; every other system's credentials file is
read-only synced data. One file per system (not per plugin) bundling every
credential that system has ever set, keyed by plugin id then field key. A system
reading the merged view prefers its own file if present, otherwise the first other
system's file that has a value for that plugin/key -- "whoever logged in most
recently wins" is deliberately not attempted; that needs real conflict semantics
(see the plan's Milestone 6A "no deterministic merge semantics" gap) this module
doesn't try to solve.

Kept out of `datadir/`'s own top-level *.json glob on purpose (datadir.
list_all_entries() only globs the top level, not recursively) so this never gets
misparsed as a game entry.
"""

import json
import os
import tempfile
import threading
from pathlib import Path

from pythia.identity import datadir_path, get_system_uuid

_write_lock = threading.Lock()


def _credentials_dir():
    d = datadir_path() / "credentials"
    d.mkdir(parents=True, exist_ok=True)
    return d


def _own_path():
    return _credentials_dir() / f"{get_system_uuid()}.json"


def _read(path) -> dict:
    if not path.is_file():
        return {}
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except (OSError, json.JSONDecodeError):
        return {}


def get_credential(plugin_id: str, key: str) -> str | None:
    """This system's own value if it has one, else the first other system's synced
    value that has it (see module docstring for why this isn't a real merge)."""
    own = _read(_own_path())
    value = (own.get(plugin_id) or {}).get(key)
    if value:
        return value

    this_uuid = get_system_uuid()
    for path in sorted(_credentials_dir().glob("*.json")):
        if path.stem == this_uuid:
            continue
        other = _read(path)
        value = (other.get(plugin_id) or {}).get(key)
        if value:
            return value
    return None


def set_credential(plugin_id: str, key: str, value: str):
    with _write_lock:
        path = _own_path()
        data = _read(path)
        data.setdefault(plugin_id, {})[key] = value
        _write(path, data)


def has_local_credentials(plugin_id: str) -> bool:
    return bool(_read(_own_path()).get(plugin_id))


def clear_local_credentials(plugin_id: str) -> None:
    with _write_lock:
        path = _own_path()
        data = _read(path)
        if plugin_id in data:
            del data[plugin_id]
            _write(path, data)


def _write(path: Path, data: dict) -> None:
    handle, temp = tempfile.mkstemp(prefix=".credentials-", suffix=".tmp", dir=path.parent)
    try:
        with os.fdopen(handle, "w", encoding="utf-8") as out:
            json.dump(data, out, indent=2)
        os.replace(temp, path)
    except BaseException:
        Path(temp).unlink(missing_ok=True)
        raise


# Read-only account presentation metadata. This intentionally observes the
# existing synced credential store; it neither migrates it nor changes which
# credential get_credential() chooses.
_MAX_OBSERVED_CREDENTIAL_FILE_BYTES = 1024 * 1024
_MAX_OBSERVED_PEER_FILES = 128


def _record_presence(path: Path, plugin_ids: set[str]) -> dict:
    """Only record presence and non-empty declared storage keys; never values.

    Missing is known absent. An unreadable, oversized, malformed or symbolic
    file is unknown, not signed out. A strict bounded observation is separate
    from legacy credential selection; it is never execution/permission authority.
    """
    import stat

    unknown = {pid: None for pid in plugin_ids}
    absent = {pid: (False, frozenset()) for pid in plugin_ids}
    try:
        if path.is_symlink():
            return unknown
        flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_NONBLOCK", 0)
        flags |= getattr(os, "O_BINARY", 0)
        with os.fdopen(os.open(path, flags), "rb") as source:
            info = os.fstat(source.fileno())
            if not stat.S_ISREG(info.st_mode) or info.st_size > _MAX_OBSERVED_CREDENTIAL_FILE_BYTES:
                return unknown
            raw = source.read(_MAX_OBSERVED_CREDENTIAL_FILE_BYTES + 1)
        if len(raw) > _MAX_OBSERVED_CREDENTIAL_FILE_BYTES:
            return unknown
        records = json.loads(raw)
    except FileNotFoundError:
        return absent
    except (OSError, ValueError, UnicodeError):
        return unknown
    if not isinstance(records, dict):
        return unknown
    result = {}
    for pid in plugin_ids:
        record = records.get(pid, {})
        if not isinstance(record, dict) or any(not isinstance(value, str) for value in record.values()):
            result[pid] = None
        else:
            result[pid] = (bool(record), frozenset(str(key) for key, value in record.items() if value))
    return result


def describe_credential_copies(declared: dict[str, tuple[str, ...]]) -> dict:
    """Return bounded host-observed copy provenance, with no values or peer IDs.

    The aggregate 'source' is the observed source of nonempty *declared store
    fields*, not evidence that an account session works or must use those fields.
    Local values take precedence exactly as in get_credential(); peers may
    still have copies when a local copy is removed. Unknown/malformed data
    cannot be reported as absent or effective. This is a read only snapshot.
    """
    import itertools
    import sqlite3
    import uuid

    ids = set(declared)
    if not ids:
        return {}
    unknown = {pid: None for pid in ids}
    directory = datadir_path() / "credentials"
    try:
        system = get_system_uuid()
        if str(uuid.UUID(system)) != system:
            raise ValueError("invalid local identity")
        entries = list(itertools.islice(directory.iterdir(), 1025))
        files = sorted(p for p in entries[:1024] if p.match("*.json") and p.stem != system)
        own = _record_presence(directory / f"{system}.json", ids)
        peers = [_record_presence(p, ids) for p in files[:_MAX_OBSERVED_PEER_FILES]]
        if len(entries) > 1024 or len(files) > _MAX_OBSERVED_PEER_FILES:
            peers.append(unknown)
    except FileNotFoundError:
        own = {pid: (False, frozenset()) for pid in ids}
        peers = []
    except (OSError, ValueError, TypeError, sqlite3.Error):
        own, peers = unknown, [unknown]

    summaries = {}
    for pid, keys in declared.items():
        local = own[pid]
        inherited = [peer[pid] for peer in peers]
        local_copy = local[0] if local is not None else None
        inherited_copy = (
            True
            if any(record is not None and record[0] for record in inherited)
            else None
            if any(record is None for record in inherited)
            else False
        )
        fields = {}
        for key in keys:
            if local is None:
                source = "unknown"
            elif key in local[1]:
                source = "local"
            elif any(record is not None and key in record[1] for record in inherited):
                source = "inherited"
            elif any(record is None for record in inherited):
                source = "unknown"
            else:
                source = "none"
            fields[key] = source
        known = set(fields.values())
        source = (
            "unknown"
            if not keys or "unknown" in known
            else "mixed"
            if {"local", "inherited"} <= known
            else "local"
            if "local" in known
            else "inherited"
            if "inherited" in known
            else "none"
        )
        summaries[pid] = {
            "source": source,
            "local_copy": local_copy,
            "inherited_copy": inherited_copy,
            "fields": fields,
        }
    return summaries
