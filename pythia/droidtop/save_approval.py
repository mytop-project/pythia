"""Local-only approval contract for a future checked PC save-sync client.

A receipt's keep_in_step switch does not authorize arbitrary save roots.
This first scope is an explicitly selected existing copied game's base and
literal files under it. No peer connection, save writes, or readiness result
is produced by approving a scope or constructing a request.

An approval is bound to one pairing of the device, not only its ID: the
agent's durable ``paired_ms`` for that device (the same pairing generation
that reviewed desktop sharing uses). Forgetting and pairing the device again
gives it a new generation, so an earlier approval stops preparing.
"""

import hashlib
import json
import os
import re
import secrets
import stat
from collections.abc import Mapping
from dataclasses import asdict, dataclass
from pathlib import Path

from pythia.droidtop import paired_preflight

_ID = re.compile(r"[a-f0-9]{64}")
_NONCE = re.compile(r"[a-f0-9]{32}")
_PEER = re.compile(r"[a-f0-9]{64}")
_SCHEMA = 3


@dataclass(frozen=True)
class Scope:
    peer: str
    pairing_ms: int
    key: str
    root: str
    root_device: int
    root_inode: int
    parent_device: int
    parent_inode: int
    version: str | None
    accepted_at_ms: int
    names: tuple[str, ...]


@dataclass(frozen=True)
class CheckedRequest:
    """Inputs for the future native Sync v0.5 sync_expected operation only."""

    approval_id: str
    peer: str
    pairing_ms: int
    key: str
    root: str
    root_device: int
    root_inode: int
    parent_device: int
    parent_inode: int
    version: str | None
    accepted_at_ms: int
    expected_names: tuple[str, ...]
    baseline_path: Path
    archive_dir: Path


def _real_directory(root: str) -> tuple[Path, os.stat_result]:
    if not isinstance(root, (str, Path)):
        raise ValueError("Choose an approved existing game folder.")
    path = Path(root)
    if not path.is_absolute() or path.resolve(strict=True) != path:
        raise ValueError("Choose the existing real game folder, not a symbolic link or relative path.")
    info = path.stat()
    if not stat.S_ISDIR(info.st_mode):
        raise ValueError("The approved game folder is unavailable.")
    return path, info


def _literal_name(root: Path, root_device: int, name: str) -> tuple[int, int]:
    # Match Sync's literal canonical names, never a directory template.
    if not isinstance(name, str) or not name.startswith("<base>/") or len(name) > 1024:
        raise ValueError("Choose literal save files under the copied game folder.")
    parts = name[len("<base>/") :].split("/")
    if any(
        not part
        or part in {".", ".."}
        or len(part) > 255
        or part.lower().endswith(".dtpart")
        or any(c in part for c in "\\:*?[]")
        or any(ord(c) < 32 or ord(c) == 127 for c in part)
        for part in parts
    ):
        raise ValueError("A save name must be a safe, literal file path.")
    file = root.joinpath(*parts)
    parent, parent_info = _real_directory(str(file.parent))
    if parent_info.st_dev != root_device:
        raise ValueError("The selected save file is on a different mount.")
    # Missing file is valid for a new save, but its approved parent must
    # already exist. Links, directories, devices, FIFOs are not save files.
    try:
        info = file.lstat()
    except FileNotFoundError:
        return parent_info.st_dev, parent_info.st_ino
    if not stat.S_ISREG(info.st_mode) or info.st_nlink != 1 or info.st_dev != root_device or parent != file.parent:
        raise ValueError("Select a regular save file in the approved game folder.")
    return parent_info.st_dev, parent_info.st_ino


def _pairing(trusted_peers: Mapping[str, int], peer: object) -> int:
    """The current pairing generation of an exactly trusted peer, or refusal."""
    if not isinstance(trusted_peers, Mapping) or not isinstance(peer, str) or _PEER.fullmatch(peer) is None:
        raise ValueError("Choose the exact currently trusted paired device.")
    generation = trusted_peers.get(peer)
    if not isinstance(generation, int) or isinstance(generation, bool) or generation <= 0:
        raise ValueError("Choose the exact currently trusted paired device.")
    return generation


def scope_for(
    receipts: list[dict],
    trusted_peers: Mapping[str, int],
    peer: str,
    key: str,
    root: str,
    names: tuple[str, ...],
) -> Scope:
    pairing_ms = _pairing(trusted_peers, peer)
    if not isinstance(key, str) or not key or key.startswith("rom:"):
        raise ValueError("This approval supports a copied PC game, not a ROM or title search.")
    path, info = _real_directory(root)
    aliases = paired_preflight.aliases(root)
    matches = [row for row in receipts if row["key"] == key or paired_preflight.aliases(row["folder"]) & aliases]
    if len(matches) != 1:
        raise ValueError("The paired-copy receipt is missing or ambiguous.")
    receipt = matches[0]
    if (
        receipt["key"] != key
        or receipt["from"] != peer
        or receipt["keep_in_step"] is not True
        or receipt["folder"] != root
        or type(receipt.get("at_ms")) is not int
        or receipt["at_ms"] <= 0
        or (receipt.get("version") is not None and not isinstance(receipt["version"], str))
    ):
        raise ValueError("The selected peer, game and folder must match one current managed copy.")
    if not isinstance(names, tuple) or len(names) != 1:
        raise ValueError("Select one exact save file.")
    parent_device, parent_inode = _literal_name(path, info.st_dev, names[0])
    return Scope(
        peer,
        pairing_ms,
        key,
        root,
        info.st_dev,
        info.st_ino,
        parent_device,
        parent_inode,
        receipt.get("version"),
        receipt["at_ms"],
        names,
    )


def _approval_id(scope: dict, nonce: str) -> str:
    if not isinstance(nonce, str) or _NONCE.fullmatch(nonce) is None:
        raise ValueError("Invalid paired save approval nonce.")
    payload = json.dumps(
        {"schema": _SCHEMA, "nonce": nonce, "scope": scope}, sort_keys=True, separators=(",", ":")
    ).encode()
    return hashlib.sha256(payload).hexdigest()


class ApprovalStore:
    """Private metadata only; each new explicit approval has a new baseline ID."""

    def __init__(self, directory: Path):
        self.directory = directory

    def _folder(self, create: bool = False) -> Path:
        if create:
            # The agent already owns its existing data directory. Never
            # follow a missing or linked ancestor to construct new storage.
            _real_directory(str(self.directory.parent))
            self.directory.mkdir(mode=0o700, exist_ok=True)
        path, info = _real_directory(str(self.directory))
        if os.name != "nt" and (info.st_uid != os.getuid() or info.st_mode & 0o077):
            raise ValueError("Paired save approvals need a private directory owned by this user.")
        return path

    def _path(self, approval_id: str) -> Path:
        if not isinstance(approval_id, str) or _ID.fullmatch(approval_id) is None:
            raise ValueError("Invalid paired save approval ID.")
        return self._folder() / f"{approval_id}.json"

    @staticmethod
    def _read(path: Path) -> dict:
        info = path.lstat()
        if not stat.S_ISREG(info.st_mode) or info.st_nlink != 1:
            raise ValueError("Invalid paired save approval file.")
        if os.name != "nt" and (info.st_uid != os.getuid() or info.st_mode & 0o077):
            raise ValueError("Paired save approval is not private.")
        flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0)
        with os.fdopen(os.open(path, flags), "r", encoding="utf-8") as f:
            opened = os.fstat(f.fileno())
            if (opened.st_dev, opened.st_ino) != (info.st_dev, info.st_ino):
                raise ValueError("The approval file changed while opening it.")
            data = json.load(f)
        if not isinstance(data, dict):
            raise ValueError("Invalid paired save approval.")
        return data

    def _write(self, path: Path, data: dict, create: bool = False) -> None:
        temp = path.with_name(f".{path.name}.{secrets.token_hex(8)}.tmp")
        fd = os.open(temp, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(data, f, sort_keys=True)
            f.flush()
            os.fsync(f.fileno())
        if create:
            # No overwrite of a previous approval ID, even on an unexpected
            # collision. Hard link publishes the fully written metadata.
            os.link(temp, path)
            temp.unlink()
        else:
            os.replace(temp, path)

    def register(
        self,
        receipts: list[dict],
        trusted_peers: Mapping[str, int],
        peer: str,
        key: str,
        root: str,
        names: tuple[str, ...],
        *,
        confirmed: bool,
    ) -> str:
        if confirmed is not True:
            raise ValueError("Explicitly approve the displayed peer, game folder and literal save files.")
        scope = scope_for(receipts, trusted_peers, peer, key, root, names)
        directory = self._folder(create=True)
        nonce = secrets.token_hex(16)
        data = asdict(scope)
        approval_id = _approval_id(data, nonce)
        self._write(
            directory / f"{approval_id}.json",
            {"schema": _SCHEMA, "active": True, "approval_id": approval_id, "nonce": nonce, "scope": data},
            create=True,
        )
        return approval_id

    def prepare(self, approval_id: str, receipts: list[dict], trusted_peers: Mapping[str, int]) -> CheckedRequest:
        path = self._path(approval_id)
        data = self._read(path)
        if data.get("schema") == 1:
            raise ValueError("Review and approve one exact save file again.")
        if data.get("schema") == 2:
            # Schema two was bound to the device ID alone, which survives
            # forgetting and pairing the device again. It stays revocable.
            raise ValueError("Review and approve this device's save file again for its current pairing.")
        if data.get("schema") != _SCHEMA or data.get("approval_id") != approval_id or data.get("active") is not True:
            raise ValueError("That save scope is not currently approved.")
        saved = data.get("scope")
        if not isinstance(saved, dict) or not isinstance(saved.get("names"), list):
            raise ValueError("Invalid paired save scope.")
        nonce = data.get("nonce")
        if not isinstance(nonce, str):
            raise ValueError("Invalid paired save approval nonce.")
        if _approval_id(saved, nonce) != approval_id:
            raise ValueError("The approval content does not match its identity.")
        peer, key, root = saved.get("peer"), saved.get("key"), saved.get("root")
        if not isinstance(peer, str):
            raise ValueError("Choose the exact currently trusted paired device.")
        current_pairing = _pairing(trusted_peers, peer)
        if saved.get("pairing_ms") != current_pairing:
            raise ValueError("This device was paired again after the save file was approved. Review it again.")
        if not isinstance(key, str):
            raise ValueError("This approval supports a copied PC game, not a ROM or title search.")
        if not isinstance(root, str):
            raise ValueError("Choose an approved existing game folder.")
        current = scope_for(receipts, trusted_peers, peer, key, root, tuple(saved["names"]))
        expected = asdict(current)
        expected["names"] = list(current.names)
        if saved != expected:
            raise ValueError("The paired copy or approved save root changed. Review the scope again.")
        baseline = path.with_suffix(".baseline.json")
        archive = path.with_suffix(".archive")
        for target in (baseline, baseline.with_suffix(".tmp"), archive):
            if target.is_symlink():
                raise ValueError("Paired save state contains an unexpected symbolic link.")
        if (baseline.exists() and not baseline.is_file()) or (archive.exists() and not archive.is_dir()):
            raise ValueError("Paired save state has an unexpected file type.")
        # The native client must authenticate the exact peer, confirm it offers
        # saves, revalidate the root, and call sync_expected against these
        # literal names. A prepared request never authorizes a launch.
        return CheckedRequest(
            approval_id,
            current.peer,
            current.pairing_ms,
            current.key,
            current.root,
            current.root_device,
            current.root_inode,
            current.parent_device,
            current.parent_inode,
            current.version,
            current.accepted_at_ms,
            current.names,
            baseline,
            archive,
        )

    def revoke(self, approval_id: str) -> None:
        path = self._path(approval_id)
        data = self._read(path)
        if data.get("schema") not in (1, 2, _SCHEMA) or data.get("approval_id") != approval_id:
            raise ValueError("Invalid paired save approval.")
        self._write(path, {**data, "active": False})


def current_pairings(devices: list[dict]) -> dict[str, int]:
    """Each currently trusted paired device's durable pairing generation.

    ``devices`` is the native agent store's list. A device without a positive
    ``paired_ms``, or listed more than once, has no usable pairing here.
    """
    pairings: dict[str, int] = {}
    excluded: set[str] = set()
    for device in devices:
        device_id = device.get("id") if isinstance(device, dict) else None
        if not isinstance(device_id, str):
            continue
        if device_id in pairings or device_id in excluded:
            pairings.pop(device_id, None)
            excluded.add(device_id)
            continue
        generation = device.get("paired_ms")
        if device.get("trusted") is True and type(generation) is int and generation > 0:
            pairings[device_id] = generation
        else:
            excluded.add(device_id)
    return pairings


def _local_inputs() -> tuple[ApprovalStore, list[dict], dict[str, int]]:
    from pythia.droidtop import store
    from pythia.droidtop.native import FOLDER

    receipts = paired_preflight.read_receipts(paired_preflight.ledger_paths())
    trusted = current_pairings(store.devices())
    return ApprovalStore(Path(FOLDER) / "paired-save-approvals"), receipts, trusted


def register_local(peer: str, key: str, root: str, names: tuple[str, ...], *, confirmed: bool) -> str:
    """For a future local confirmation UI only, never an IPC or peer operation."""
    if confirmed is not True:
        raise ValueError("Approval requires explicit confirmation.")
    approvals, receipts, trusted = _local_inputs()
    return approvals.register(receipts, trusted, peer, key, root, names, confirmed=confirmed)


def prepare_local(approval_id: str) -> CheckedRequest:
    """Construct a future native request from current local evidence; no sync."""
    approvals, receipts, trusted = _local_inputs()
    return approvals.prepare(approval_id, receipts, trusted)


def revoke_local(approval_id: str) -> None:
    """For a future local permission-revocation UI; keeps old baseline metadata."""
    from pythia.droidtop.native import FOLDER

    ApprovalStore(Path(FOLDER) / "paired-save-approvals").revoke(approval_id)
