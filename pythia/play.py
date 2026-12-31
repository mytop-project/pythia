"""The game page's primary slot: Play, Install or Update, and what each does.

UX review 2026-10-16 (tracker coordination/pythia/ux-review-2026-10-16.md),
A12, with the owner's decision (docs/SPEC.md 1.1): a game page has one
primary slot, first and largest, holding Play, Install or Update. A game
installed on this computer plays through Steam when it has a Steam id and
Steam is here (Steam first), else through Pythia's own runner, the way
pythia.droidtop.launch starts it for a handheld. "Open in <launcher>" is an
ordinary action, never this slot.

Decision 1.2: an update or install Pythia cannot do yet is never hidden. It
is drawn disabled with its reason, with "Open store page" beside it when the
game has a store link.
"""

import os
import sqlite3

from pythia import datadir, running
from pythia.identity import get_system_uuid
from pythia.util.log import logger
from pythia.util.steam.appid import steam_appid

# A store id -> its page, for "Open store page".
STORE_PAGES = {
    "f95": "https://f95zone.to/threads/{id}/",
    "steam": "https://store.steampowered.com/app/{id}/",
    "gog": "https://www.gog.com/game/{id}",
    "dlsite": "https://www.dlsite.com/maniax/work/=/product_id/{id}.html",
}
NO_INSTALL = "Pythia knows no store to install it from. Install it with its store or launcher, then add its folder."
# Each store's own installer, by its link (mytop-project/tracker#630): the store downloads and installs the
# game, and "Find store games" then adds it here. The person's account and DRM stay the store's.
# GOG Galaxy and the Epic Games Launcher exist on Windows (and macOS) only.
WINDOWS_ONLY_INSTALLERS = ("gog", "egs")
NO_INSTALL_LINUX = (
    "On Linux Pythia installs Steam games through Steam. A GOG or Epic game installs with GOG's offline "
    "installer (its store page) or a launcher such as Heroic; then Find store games or Add game folder adds it."
)
INSTALL_LINKS = {
    "steam": ("Steam", "steam://install/{id}"),
    "gog": ("GOG Galaxy", "goggalaxy://openGameView/{id}"),
    "egs": ("the Epic Games Launcher", "com.epicgames.launcher://apps/{id}?action=install&silent=false"),
}
NO_UPDATE = "Pythia records updates but does not download them yet."
NO_RUNNER = "Nothing starts it here yet: choose how it runs."
NO_AVAILABLE_FOLDER = (
    "The recorded game folders are unavailable. Reconnect their storage or add the game from its current folder."
)
NO_ROM = "The ROM file is unavailable. Reconnect its storage or scan its folder again."
NO_EMULATOR = "Pythia knows no emulator for {system}."
NO_EPIC = "Epic's games start in Epic's launcher: More > Open in Epic Games Store."


def _entries(game_id: str) -> list[dict]:
    return [e for e in datadir.list_all_entries() if e.get("game_id") == game_id]


def _variants(entry: dict):
    for group in entry.get("versions") or []:
        yield from group.get("variants") or []


def _ids(entries: list[dict], platform: str) -> list[str]:
    return [
        str(p["id"])
        for e in entries
        for p in e.get("platform_ids") or []
        if p.get("platform") == platform and p.get("id")
    ]


def store_page(entries: list[dict]) -> str | None:
    for e in entries:
        for p in e.get("platform_ids") or []:
            ident = str(p.get("id") or "")
            if ident.startswith(("http://", "https://")):
                return ident
            pattern = STORE_PAGES.get(p.get("platform") or "")
            if pattern and ident:
                return pattern.format(id=ident)
    return None


def _steam_here() -> bool:
    from pythia.util.steam.config import get_steam_dir  # noqa: PLC0415

    try:
        return bool(get_steam_dir())
    except Exception:  # noqa: BLE001 -- no Steam is an answer, not an error
        return False


def _runner_check(game_id: str) -> str | None:
    """None when Lutris's own check says the game can start, else its words."""
    from pythia.game import Game  # noqa: PLC0415

    try:
        Game(game_id).check_launchable()
    except Exception as ex:  # noqa: BLE001 -- GameConfigError, or a game Lutris does not know
        return str(ex) or type(ex).__name__
    return None


def folder_variant(own: dict | None) -> dict | None:
    """Pick an available base game folder before considering standalone add-ons.
    Within either group, use the preferred version or the most recently detected folder."""
    if not own:
        return None
    current = own.get("current_version")
    best = None
    for group in own.get("versions") or []:
        for variant in group.get("variants") or []:
            path = variant.get("path")
            if not path or not os.path.isdir(path):
                continue
            kind = variant.get("kind")
            if kind == "rom":
                continue  # a ROM is started by its emulator (rom_variant), never as a folder
            rank = (
                kind not in ("mod", "patch", "translation"),
                current is not None and group.get("version") == current,
                variant.get("detected_at") or "",
            )
            if best is None or rank > best[0]:
                best = (rank, variant)
    return best[1] if best else None


def rom_variant(own: dict | None) -> dict | None:
    """The ROM a ROM game plays (pythia.retro): its first ROM variant whose file is here, else its first one."""
    roms = [v for v in _variants(own or {}) if v.get("kind") == "rom" and v.get("path")]
    return next((v for v in roms if os.path.exists(v["path"])), roms[0] if roms else None)


def emulator_of(variant: dict) -> dict:
    """How a ROM runs here: ``system``, ``emulator`` (the game's own choice, else its system's, else None),
    ``chose`` (the game has its own) and ``command`` or the ``reason`` it cannot run."""
    from pythia.retro import emulators  # noqa: PLC0415

    system = str(variant.get("system") or "")
    state = emulators.system_state(system)
    own_choice = variant.get("emulator")
    if own_choice and state and own_choice not in {c["id"] for c in state["choices"]}:
        own_choice = None
    choice = own_choice or (state or {}).get("chosen")
    found = {"system": system, "emulator": choice, "chose": bool(own_choice), "command": None, "reason": None}
    if not os.path.exists(variant["path"]):
        found["reason"] = NO_ROM
    elif not choice:
        found["reason"] = NO_EMULATOR.format(system=(state or {}).get("name") or system or "this system")
    else:
        found["command"], found["reason"] = emulators.command(choice, variant["path"])
    return found


def launch_of(own: dict | None) -> tuple[dict | None, dict | None]:
    """A folder game's folder and what Play starts in it (the person's choice,
    else Pythia's pick), either None when there is none."""
    from pythia import folder_launch  # noqa: PLC0415

    variant = folder_variant(own)
    if variant is None:
        return None, None
    chosen = variant.get("launch")
    if chosen and chosen.get("exe"):
        return variant, chosen
    return variant, folder_launch.pick(variant["path"], (own or {}).get("canonical_name") or "")


def install_state(entries: list[dict]) -> dict:
    """Install for a game not on this computer: through the first store it is
    owned on (else known on) that has an installer link."""
    import sys  # noqa: PLC0415

    owned = {o.get("platform") for e in entries for o in e.get("ownership") or []}
    stores = sorted(INSTALL_LINKS, key=lambda store: (store not in owned, list(INSTALL_LINKS).index(store)))
    no_launcher = sys.platform.startswith("linux")
    skipped = False
    for store in stores:
        if no_launcher and store in WINDOWS_ONLY_INSTALLERS:
            skipped = skipped or bool(_ids(entries, store))
            continue
        appid = steam_appid(entries) if store == "steam" else next(iter(_ids(entries, store)), None)
        if appid:
            name, link = INSTALL_LINKS[store]
            return {
                "action": "install",
                "enabled": True,
                "via": store,
                "store": name,
                "appid": appid,
                "url": link.format(id=appid),
                "reason": None,
            }
    return {"action": "install", "enabled": False, "via": None, "reason": NO_INSTALL_LINUX if skipped else NO_INSTALL}


def state(game_id: str, entries: list[dict] | None = None) -> dict:
    """``primary`` (``action`` play or install, ``enabled``, ``via`` steam or
    runner, ``reason`` when disabled), ``update`` (``available``, ``version``,
    ``reason``) and ``store_url``. ``entries`` are the game's records when the
    caller has them (the backend's library), so the library is not read again."""
    entries = entries if entries is not None else _entries(game_id)
    if not entries:
        return {"status": "error", "message": f"No game {game_id} in the library"}
    uuid = get_system_uuid()
    own = next((e for e in entries if e.get("system_uuid") == uuid), None)
    installed = own is not None and any(v.get("path") for v in _variants(own))
    updates = (own or {}).get("available_updates") or []
    update = {
        "available": bool(updates),
        "version": (updates[0].get("version") if updates else None),
        "enabled": False,
        "reason": NO_UPDATE if updates else None,
    }
    steam = steam_appid(entries, own)
    if not installed:
        primary = install_state(entries)
    elif steam and _steam_here():
        primary = {"action": "play", "enabled": True, "via": "steam", "reason": None, "appid": steam}
    elif (rom := rom_variant(own)) is not None:
        # A ROM game (pythia.retro): its system's emulator, or the one chosen for it.
        how = emulator_of(rom)
        primary = {
            "action": "play",
            "enabled": how["command"] is not None,
            "via": "emulator",
            "reason": how["reason"],
            "system": how["system"],
            "emulator": how["emulator"],
            "choose": True,
            "folder": rom["path"],
        }
    elif any(v.get("runner") for v in _variants(own or {})):
        refused = _runner_check(game_id)
        primary = {"action": "play", "enabled": refused is None, "via": "runner", "reason": refused}
    else:
        # A folder game (mytop-project/tracker#629): its own program, natively or through Wine.
        from pythia import folder_launch  # noqa: PLC0415

        variant, launch = launch_of(own)
        missing = folder_launch.missing_program(variant["path"], launch) if variant and launch else None
        if _ids(entries, "egs"):
            # Epic's games check for its launcher; started from their folder they mostly quit at once.
            primary = {"action": "play", "enabled": False, "via": None, "reason": NO_EPIC}
        elif launch and not missing and (launch.get("via") != "wine" or folder_launch.wine()):
            primary = {"action": "play", "enabled": True, "via": "folder", "reason": None, "launch": launch}
        else:
            if launch:
                reason = missing or folder_launch.NO_WINE
            elif variant:
                reason = folder_launch.why_not(variant["path"], (own or {}).get("canonical_name") or "")
            else:
                reason = NO_AVAILABLE_FOLDER
            primary = {"action": "play", "enabled": False, "via": None, "reason": reason}
            # Without Wine, the fix is one button (mytop-project/tracker#629): Pythia sets it up.
            from pythia import wine_setup  # noqa: PLC0415

            if reason == folder_launch.NO_WINE and wine_setup.supported():
                primary["fix"] = "wine"
        primary["choose"] = variant is not None
        if variant is not None:
            primary["folder"] = variant["path"]
            preferred = (own or {}).get("current_version")
            if preferred and not any(
                group.get("version") == preferred and any(item is variant for item in group.get("variants") or [])
                for group in (own or {}).get("versions") or []
            ):
                primary["fallback_from_version"] = preferred
    if primary["action"] == "play" and primary["enabled"] and primary["via"] != "emulator":
        from pythia.droidtop import paired_preflight

        selected = primary.get("folder") or (folder_variant(own) or {}).get("path")
        refused = paired_preflight.check(entries, selected)
        if refused:
            primary.update(enabled=False, reason=refused)
    return {"status": "ok", "primary": primary, "update": update, "store_url": store_page(entries)}


def steam_launch_url(appid: str) -> str:
    """The play handoff for an app ID validated by steam_appid."""
    return f"steam://rungameid/{appid}"


def _launch_target_changed() -> dict:
    return {
        "status": "error",
        "code": "game_launch_target_changed",
        "message": "The launch target changed. Check the game page and try again.",
    }


def play(
    game_id: str,
    entries: list[dict] | None = None,
    expected_action: str = "",
    expected_via: str = "",
    expected_appid: str = "",
) -> dict:
    """Starts the game the way state() says. Steam's start is a ``url`` the
    backend hands to the desktop (steam://rungameid/<id>); a runner start runs Pythia's
    own ``pythia:rungameid`` in a process of its own."""
    entries = entries if entries is not None else _entries(game_id)
    current = state(game_id, entries)
    if current.get("status") != "ok":
        return current
    primary = current["primary"]
    if expected_action and primary["action"] != expected_action:
        return {
            "status": "error",
            "code": "game_action_changed",
            "message": "The available game action changed. Check the game page and try again.",
        }
    if (expected_via and primary.get("via") != expected_via) or (
        expected_appid and primary.get("appid") != expected_appid
    ):
        return _launch_target_changed()
    if primary["action"] == "install" and primary["enabled"]:
        logger.info("Installing %s through %s", entries[0].get("canonical_name") or game_id, primary["store"])
        return {"status": "ok", "via": primary["via"], "url": primary["url"], "install": True}
    if primary["action"] != "play" or not primary["enabled"]:
        return {"status": "error", "message": primary.get("reason") or "It cannot start here"}
    if primary["via"] != "emulator":
        from pythia.droidtop import paired_preflight

        own = next((e for e in entries if e.get("system_uuid") == get_system_uuid()), None)
        variant = folder_variant(own)
        selected = primary.get("folder") or (variant or {}).get("path")
        refused = paired_preflight.check(entries, selected)
        if refused:
            return {"status": "error", "code": paired_preflight.BLOCKED_CODE, "message": refused}
    name = entries[0].get("canonical_name") or game_id
    if primary["via"] == "steam":
        logger.info("Starting %s through Steam", name)
        return {"status": "ok", "via": "steam", "url": steam_launch_url(primary["appid"])}
    if primary["via"] == "folder":
        return _play_folder(game_id, name, primary["folder"], primary["launch"])
    if primary["via"] == "emulator":
        return _play_rom(game_id, name, primary["folder"], primary["emulator"])
    from pythia.droidtop.launch import _run_in_pythia  # noqa: PLC0415

    result = _run_in_pythia(game_id, name)
    if result.get("result") != "started":
        return {"status": "error", "message": result.get("message", "")}
    return {"status": "ok", "via": "runner"}


def _own(game_id: str) -> dict | None:
    uuid = get_system_uuid()
    return next((e for e in _entries(game_id) if e.get("system_uuid") == uuid), None)


def record_steam_activity(game_id: str, expected_uri: str) -> bool:
    """Record an observed start against the local install used for the handoff."""
    from pythia import folder_launch  # noqa: PLC0415
    from pythia.database import games as games_db  # noqa: PLC0415

    entries = _entries(game_id)
    uuid = get_system_uuid()
    own = next((entry for entry in entries if entry.get("system_uuid") == uuid), None)
    appid = steam_appid(entries, own)
    if own is None or appid is None or steam_launch_url(appid) != expected_uri:
        return False
    variant = folder_variant(own)
    if variant is None:
        return False
    variant["lastplayed"] = folder_launch.now()
    variant["playcount"] = int(variant.get("playcount") or 0) + 1
    games_db.save_entry_and_sync_cache(own)
    return True


def _play_folder(game_id: str, name: str, expected_folder: str, expected_program: dict) -> dict:
    """Starts a folder game's program and notes when it was played, which the
    library's Continue playing shelf reads."""
    from pythia import folder_launch  # noqa: PLC0415
    from pythia.database import games as games_db  # noqa: PLC0415

    own = _own(game_id)
    variant, launch = launch_of(own)
    if variant is None:
        return {"status": "error", "message": NO_AVAILABLE_FOLDER}
    if own is None or not launch:
        return {"status": "error", "message": NO_RUNNER}
    if variant["path"] != expected_folder or any(
        launch.get(field) != expected_program.get(field) for field in ("exe", "via")
    ):
        return _launch_target_changed()
    from pythia.droidtop import paired_preflight

    refused = paired_preflight.check([own], variant["path"])
    if refused:
        return {"status": "error", "code": paired_preflight.BLOCKED_CODE, "message": refused}
    tracker = running.TRACKER
    with tracker.reserve_folder_start(game_id) as admitted:
        if not admitted:
            return {"status": "error", "message": f"{name} is already starting or running."}
        try:
            proc = folder_launch.start(variant["path"], launch, game_id)
        except (OSError, RuntimeError) as ex:
            return {"status": "error", "message": f"{name} did not start: {ex}"}
        tracker.track(game_id, proc, "folder")
    result = {"status": "ok", "via": "folder"}
    try:
        variant["lastplayed"] = folder_launch.now()
        variant["playcount"] = int(variant.get("playcount") or 0) + 1
        games_db.save_entry_and_sync_cache(own)
    except (OSError, sqlite3.Error, ValueError, TypeError):
        logger.exception("Could not record Activity for folder game %s", game_id)
        result["activity_warning"] = "Could not record this launch in Activity."
    logger.info("Started %s from its folder", name)
    return result


def _play_rom(game_id: str, name: str, expected_rom: str, expected_emulator: str) -> dict:
    """Starts a ROM with its emulator, in a process of its own that pythia.running follows, and notes the play."""
    import subprocess  # noqa: PLC0415

    from pythia import folder_launch  # noqa: PLC0415
    from pythia.database import games as games_db  # noqa: PLC0415

    own = _own(game_id)
    variant = rom_variant(own)
    if own is None or variant is None:
        return {"status": "error", "message": NO_ROM}
    how = emulator_of(variant)
    if variant["path"] != expected_rom or how["emulator"] != expected_emulator:
        return _launch_target_changed()
    if how["command"] is None:
        return {"status": "error", "message": how["reason"] or NO_RUNNER}
    kwargs: dict = {"cwd": os.path.dirname(variant["path"]) or None, "stdin": subprocess.DEVNULL}
    if folder_launch.on_windows():
        kwargs["creationflags"] = getattr(subprocess, "DETACHED_PROCESS", 0x8) | getattr(
            subprocess, "CREATE_NEW_PROCESS_GROUP", 0x200
        )
    else:
        kwargs["start_new_session"] = True
    try:
        proc = subprocess.Popen(how["command"], **kwargs)  # noqa: S603 -- the person's emulator and ROM
    except OSError as ex:
        return {"status": "error", "message": f"{name} did not start: {ex}"}
    running.TRACKER.track(game_id, proc, "emulator")
    result = {"status": "ok", "via": "emulator"}
    try:
        variant["lastplayed"] = folder_launch.now()
        variant["playcount"] = int(variant.get("playcount") or 0) + 1
        games_db.save_entry_and_sync_cache(own)
    except (OSError, sqlite3.Error, ValueError, TypeError):
        logger.exception("Could not record Activity for ROM game %s", game_id)
        result["activity_warning"] = "Could not record this launch in Activity."
    logger.info("Started %s with %s", name, how["emulator"])
    return result


def _rom_launch_choices(own: dict, variant: dict) -> dict:
    from pythia import folder_launch  # noqa: PLC0415
    from pythia.retro import emulators  # noqa: PLC0415

    how = emulator_of(variant)
    state = emulators.system_state(how["system"])
    return {
        "status": "ok",
        "folder": variant["path"],
        "candidates": [],
        "current": {"exe": variant["path"], "via": "emulator"},
        "chose": how["chose"],
        "vias": ["emulator"],
        "windows": folder_launch.on_windows(),
        "system": how["system"],
        "emulator": how["emulator"],
        "emulators": (state or {}).get("choices") or [],
    }


def launch_choices(game_id: str) -> dict:
    """What "Choose how it runs" offers: the folder, the programs in it
    (``candidates``), what Play starts now (``current``, and whether the person
    ``chose`` it), the ways a program can run here (``vias``) and Wine's path."""
    from pythia import folder_launch  # noqa: PLC0415

    own = _own(game_id)
    rom = rom_variant(own)
    if own is not None and rom is not None:
        return _rom_launch_choices(own, rom)
    variant, launch = launch_of(own)
    if variant is None:
        return {"status": "error", "message": "It has no folder on this computer."}
    vias = ["native"] + ([] if folder_launch.on_windows() else ["wine"])
    return {
        "status": "ok",
        "folder": variant["path"],
        "candidates": folder_launch.candidates(variant["path"], (own or {}).get("canonical_name") or ""),
        "current": launch,
        "chose": bool(variant.get("launch")),
        "vias": vias,
        "wine": folder_launch.wine(),
        "windows": folder_launch.on_windows(),
    }


def set_launch(game_id: str, exe: str, via: str, expected_folder: str = "") -> dict:
    """Keeps the person's choice of what Play starts; an empty ``exe`` goes
    back to Pythia's pick. Only this computer's record holds it."""
    from pathlib import Path  # noqa: PLC0415

    from pythia.database import games as games_db  # noqa: PLC0415

    own = _own(game_id)
    rom = rom_variant(own)
    if own is not None and rom is not None:
        return _set_rom_emulator(own, rom, exe, via, expected_folder)
    variant = folder_variant(own)
    if own is None or variant is None:
        return {"status": "error", "message": "It has no folder on this computer."}
    if expected_folder and variant["path"] != expected_folder:
        return {
            "status": "error",
            "code": "launch_folder_changed",
            "message": "The selected game folder changed. Choose how to run the game again.",
        }
    if not exe:
        variant.pop("launch", None)
    else:
        if via not in ("native", "wine"):
            return {"status": "error", "message": f"{via} is not a way to run it."}
        root = Path(variant["path"]).resolve()
        target = (root / exe).resolve()
        if root not in target.parents or not target.is_file():
            return {"status": "error", "message": f"{exe} is not a file in its folder."}
        variant["launch"] = {"exe": target.relative_to(root).as_posix(), "via": via}
    games_db.save_entry_and_sync_cache(own)
    return {"status": "ok"}


def _set_rom_emulator(own: dict, variant: dict, choice: str, via: str, expected_rom: str) -> dict:
    """Keeps a ROM game's own emulator (``via`` emulator, ``choice`` a choice id of its system); an empty choice
    goes back to its system's."""
    from pythia.database import games as games_db  # noqa: PLC0415
    from pythia.retro import emulators  # noqa: PLC0415

    if expected_rom and variant["path"] != expected_rom:
        return {
            "status": "error",
            "code": "launch_folder_changed",
            "message": "The ROM changed. Choose how to run the game again.",
        }
    if not choice:
        variant.pop("emulator", None)
    else:
        if via != "emulator":
            return {"status": "error", "message": f"{via} is not a way to run a ROM."}
        if choice not in {c["id"] for c in emulators.choices(str(variant.get("system") or ""))}:
            return {"status": "error", "message": f"{choice} is not a way to run this game."}
        variant["emulator"] = choice
    games_db.save_entry_and_sync_cache(own)
    return {"status": "ok"}
