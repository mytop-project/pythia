"""The copies of games' saves kept on this computer (``pythia._native.saves``).

Saves are synced through the agent core, whose rule is that nobody wins: when only one side changed since the last
sync it is taken, deletions included; when both changed, nothing moves and the person chooses which set to keep.
The set that is replaced is kept as that device's copy."""

from pythia.droidtop.native import plain_path, submodule


def copies() -> list[dict]:
    """Every game's kept copies: ``key``, ``title``, ``dir`` and ``copies``,
    each with ``device``, ``stamp`` (UTC, ``20261008T224500Z``), ``files``,
    ``path``, ``newest`` and ``reviewed``. Paths are plain (plain_path)."""
    games = submodule("saves").copies()
    for game in games:
        game["dir"] = plain_path(game.get("dir"))
        for copy in game.get("copies") or []:
            copy["path"] = plain_path(copy.get("path"))
    return games


def lookup(key: str, title: str = "", fetch: bool = False) -> dict:
    """Where a game keeps its saves here: ``patterns`` (None when nothing is
    known) and the ``files`` there now, each with ``name`` and ``path``;
    ``syncthing``, the locations the Syncthing here already syncs (``pattern``,
    ``label``, ``path``), left to it, and ``all_by_syncthing``. With
    ``fetch``, the Ludusavi manifest is fetched first when there is none yet.
    May rescan (slow)."""
    return submodule("saves").lookup(key, title, fetch=fetch)


def restore(key: str, path: str, title: str = "") -> int:
    """Puts the kept copy at ``path`` back where the game keeps its saves;
    what is there now is kept first as this computer's own copy. Returns how
    many files it put back. May rescan (slow)."""
    return submodule("saves").restore(key, path, title)


def back_up(key: str, title: str = "") -> dict:
    """Keeps a copy of a game's saves as they are here now, as this computer's
    own copy: ``files`` copied (0 when it has none here) and ``known`` (False
    when no save location is known for it)."""
    return submodule("saves").back_up(key=key, title=title)


def back_up_all(games: list[dict]) -> dict:
    """back_up() for each of ``games`` (``key``, ``title``): how many were
    ``backed_up`` (with ``files`` in all), had ``no_saves`` here yet, had
    ``unknown`` save locations, and each ``failure`` (title and message)."""
    from pythia.droidtop.native import AgentError  # noqa: PLC0415

    out: dict = {"backed_up": 0, "files": 0, "no_saves": 0, "unknown": 0, "failures": []}
    for game in games:
        try:
            done = back_up(game["key"], game.get("title", ""))
        except AgentError as ex:
            out["failures"].append({"title": game.get("title") or game["key"], "message": str(ex)})
            continue
        if not done["known"]:
            out["unknown"] += 1
        elif done["files"]:
            out["backed_up"] += 1
            out["files"] += done["files"]
        else:
            out["no_saves"] += 1
    return out


def configure_gba_profile(key: str, config: str, approved_root: str, confirmed: bool) -> dict:
    """Opt in to one exact native Linux GBA/mGBA battery save.

    The person must select the config and its save directory and confirm
    RetroArch is closed. No automatic emulator or directory guessing.
    The service rechecks the exact same profile and process gate each request.
    """
    import shutil
    import sys
    from pathlib import Path

    from pythia.retro import emulators

    if not confirmed:
        raise ValueError("Approve the exact save directory and close RetroArch before syncing.")
    if sys.platform != "linux" or not key.startswith("rom:gba/"):
        raise ValueError("The initial battery save profile supports native Linux GBA only.")
    state = emulators.system_state("gba")
    native = shutil.which("retroarch")
    command = emulators.retroarch_command()
    if not state or state.get("chosen") != "libretro:mgba" or not state.get("ready"):
        raise ValueError("Choose the installed mGBA core in RetroArch first.")
    if not native or command != [native]:
        raise ValueError("Use native RetroArch; managed and Flatpak config paths are not qualified yet.")
    selected = Path(config)
    actual = emulators.retroarch_configs()[0] / "retroarch.cfg"
    if not selected.is_absolute() or selected != actual or selected.resolve(strict=True) != selected:
        raise ValueError("Select the actual real native RetroArch configuration.")
    root = Path(approved_root)
    if not root.is_absolute() or root.resolve(strict=True) != root or not root.is_dir():
        raise ValueError("Select the exact real RetroArch save directory.")
    return submodule("saves").configure_gba_profile(key, str(selected), str(root), confirmed)


def clear_console_profile(key: str) -> dict:
    """Withdraw the in-memory console save permission immediately."""
    return submodule("saves").clear_console_profile(key)
