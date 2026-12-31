"""Library folders that go away and come back: a removable drive or a network share.

A scan must tell a folder that is not there now from games that were deleted. A
library folder that is missing, unreadable, or empty while games are recorded in
it is *unavailable*: an unmounted drive or share usually leaves its mount point
as an empty folder, and scanning it would look like every game had gone. Such a
folder is not scanned at all, and nothing recorded in it is changed. Pythia never
removes a game because its folder is gone; it reports it as missing instead.

A game folder renamed while its drive was away comes back under a new name. Each
folder variant keeps a ``content_signature``: the names, sizes and whole-second
modification times of the files in its first two levels, which a rename keeps.
When a scan finds an untracked folder whose signature is that of exactly one
variant recorded in the same library folder whose own folder is now missing, the
variant moves to the new folder, so the game keeps its id, play time, launch
choice and notes, and no second game is added. A changed game (new or resized
files) does not match, and goes through the usual onboarding and Review.
"""

import hashlib
import os
from pathlib import Path

from pythia.util.log import logger

# The files read for a signature: enough to tell games apart, bounded for very large folders.
SIGNATURE_DEPTH = 2
SIGNATURE_MAX_FILES = 4000
# A folder this sparse has no signature: too little to tell two games apart.
SIGNATURE_MIN_FILES = 2


class RootUnavailable(OSError):
    """A library folder that is not on this computer now; ``str()`` says why in the person's words."""


def _under(path: str, root: Path) -> bool:
    try:
        return Path(path).is_relative_to(root)
    except (TypeError, ValueError):
        return False


def own_variants_under(root: Path | str, entries: list[dict], system_uuid: str) -> list[tuple[dict, dict]]:
    """This computer's (entry, variant) pairs whose folder is recorded inside ``root``."""
    root = Path(root)
    return [
        (entry, variant)
        for entry in entries
        if entry.get("system_uuid") == system_uuid
        for group in entry.get("versions") or []
        for variant in group.get("variants") or []
        if isinstance(variant.get("path"), str) and variant["path"] and _under(variant["path"], root)
    ]


def check_available(root: Path | str, recorded: int) -> None:
    """Raises RootUnavailable unless ``root`` can be scanned: it is a readable folder, and not an empty one while
    ``recorded`` games are recorded in it."""
    root = Path(root)
    try:
        with os.scandir(root) as listing:
            empty = next(listing, None) is None
    except FileNotFoundError:
        raise RootUnavailable(f"{root} is not on this computer now; its drive or share may be disconnected.")
    except NotADirectoryError:
        raise RootUnavailable(f"{root} is not a folder.")
    except OSError as exc:
        raise RootUnavailable(f"{root} cannot be read now ({exc.strerror or exc}).")
    if empty and recorded:
        raise RootUnavailable(
            f"{root} is empty, but {recorded} game folder{'s are' if recorded != 1 else ' is'} recorded there: "
            "its drive or share is probably not connected. Nothing was changed."
        )


def is_available(root: Path | str, recorded: int) -> bool:
    try:
        check_available(root, recorded)
    except RootUnavailable:
        return False
    return True


def content_signature(folder: Path | str) -> str | None:
    """A fingerprint of a game folder that a rename or a move to another name keeps; None when it cannot be read or
    holds too little to tell games apart."""
    folder = Path(folder)
    rows: list[str] = []
    pending = [(folder, 0)]
    try:
        while pending:
            current, depth = pending.pop()
            with os.scandir(current) as listing:
                for item in listing:
                    if item.is_symlink():
                        continue
                    if item.is_dir():
                        if depth + 1 < SIGNATURE_DEPTH:
                            pending.append((Path(item.path), depth + 1))
                        continue
                    if not item.is_file():
                        continue
                    info = item.stat()
                    relative = Path(item.path).relative_to(folder).as_posix()
                    rows.append(f"{relative}\0{info.st_size}\0{int(info.st_mtime)}")
                    if len(rows) > SIGNATURE_MAX_FILES:
                        return None
    except OSError:
        return None
    if len(rows) < SIGNATURE_MIN_FILES:
        return None
    digest = hashlib.sha256("\n".join(sorted(rows)).encode("utf-8", "surrogateescape"))
    return digest.hexdigest()[:32]


class RenameMatcher:
    """For one scan of an available library folder: the recorded variants inside it whose folder is missing,
    by signature, so an untracked folder found by the scan can take a variant over instead of becoming a game."""

    def __init__(self, root: Path | str, entries: list[dict], system_uuid: str):
        self.tracked = set()
        self._missing: dict[str, list[tuple[dict, dict]]] = {}
        for entry, variant in own_variants_under(root, entries, system_uuid):
            self.tracked.add(variant["path"])
            signature = variant.get("content_signature")
            if signature and not os.path.lexists(variant["path"]):
                self._missing.setdefault(signature, []).append((entry, variant))

    @property
    def missing(self) -> list[tuple[dict, dict]]:
        return [pair for pairs in self._missing.values() for pair in pairs]

    def take(self, folder: Path) -> tuple[dict, dict] | None:
        """The one missing variant ``folder`` is the renamed copy of, removed from the pool, or None. Two missing
        variants with the same signature (identical copies) are left alone: which one moved cannot be known."""
        path = str(folder)
        if not self._missing or path in self.tracked:
            return None
        signature = content_signature(folder)
        found = self._missing.get(signature) if signature else None
        if signature is None or not found or len(found) != 1:
            return None
        del self._missing[signature]
        return found[0]


def move_variant(entry: dict, variant: dict, folder: Path) -> None:
    """Points ``variant`` at ``folder`` and records the move in the game's history; the caller saves the entry."""
    from pythia import datadir  # noqa: PLC0415

    old = variant["path"]
    variant["path"] = str(folder)
    if variant.get("directory") == old:
        variant["directory"] = str(folder)
    datadir.add_timeline_event(entry, "folder_moved", f"{old} -> {folder}")
    logger.info("Found %s again as %s; kept its record", old, folder)
