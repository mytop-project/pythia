"""Admission and local import of the one ROM returned by the native sync agent.

The agent authenticates the peer and verifies the entire transfer before it
returns Accepted. This layer validates its receipt and selects that one file,
not a PC-game importer or a scan of unrelated ROMs.
"""

import re
from pathlib import Path


def system_id(key: str) -> str:
    if not key.startswith("rom:"):
        raise ValueError("This is not a shared ROM.")
    system, sep, game = key[4:].partition("/")
    if not sep or not game or re.fullmatch(r"[a-z0-9_-]+", system) is None:
        raise ValueError("The shared ROM has an invalid console or game key.")
    return system


def destination(key: str, folders: dict[str, list[str]]) -> Path:
    system = system_id(key)
    roots = folders.get("roms") or []
    if not roots:
        raise ValueError("Choose a ROM library under Library folders before copying a shared ROM.")
    root = Path(roots[0])
    console = root / system
    # No secondary/default drive and no creation of a previously missing mount.
    if not root.is_absolute() or not console.is_dir() or console.resolve(strict=True) != console:
        raise ValueError("The selected ROM library or console folder is unavailable. Reconnect its drive.")
    return console


def received_file(receipt: dict, peer: str, key: str, console: Path, extensions: list[str]) -> Path:
    if not isinstance(receipt, dict) or receipt.get("from") != peer or receipt.get("key") != key:
        raise ValueError("The copy receipt does not match the requested device and ROM.")
    folder = receipt.get("folder")
    if not isinstance(folder, str) or not folder:
        raise ValueError("The copy did not report a ROM folder.")
    path = Path(folder)
    if (
        path.parent != console
        or not path.is_dir()
        or path.resolve(strict=True) != path
        or console.resolve(strict=True) != console
    ):
        raise ValueError("The copied ROM is not in the approved console folder.")
    files = list(path.iterdir())
    if len(files) != 1:
        raise ValueError("The copied ROM folder does not contain exactly one file.")
    rom = files[0]
    # A descriptor is not a self-contained ROM even if its suffix is recognised.
    if (
        rom.is_symlink()
        or not rom.is_file()
        or rom.resolve(strict=True) != rom
        or rom.suffix.lower() in {".cue", ".m3u", ".gdi", ".ccd", ".toc"}
        or rom.suffix.lower().lstrip(".") not in extensions
    ):
        raise ValueError("The copied file is not a supported single-file ROM.")
    return rom
