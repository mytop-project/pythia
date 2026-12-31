"""Starting one of Pythia's games for a paired handheld.

Owner, 2026-10-16: the agent launching only for Steam Link is the Steam
case; "given windowcast, yeah, have it be able to do general launches". So
Pythia registers a launcher with the agent's service
(``pythia._native.service.set_launcher``): for a handheld the person let
start games here ("Let it start games here" on Devices), every key that is not
Steam's comes here. Steam keys stay the agent's (Steam Link).

This is an exception to Pythia's "never launches anything" boundary, made on
purpose and recorded with it (``pythia.plugins``, 2026-10-16). A key is only
looked up, never run: it names one of this computer's tracked games
(``library.keys_of``: the key Pythia hands the agent, or its legacy ``title:`` key). The game then starts,
first way that applies:
- a variant with a runner set up (Lutris's runners: linux, wine...) starts
  as ``pythia pythia:rungameid/<game id>`` would, in a Pythia process of its
  own, so the window process never carries a game;
- else its store's launcher, through a manager plugin's hand-off
  (``pythia.plugins.manager``: Epic's, for instance);
- else the handheld is told why it cannot start.
The agent adds Windowcast stream details when the handheld requests a stream
and the host is ready to provide it.
"""

import os
import subprocess
import sys

from pythia import datadir, running
from pythia.droidtop.library import keys_of
from pythia.droidtop.native import submodule
from pythia.identity import get_system_uuid
from pythia.runner_owner import RunnerOwner
from pythia.util import selfcmd
from pythia.util.log import logger


def launch_for_handheld(key: str, title: str = "") -> dict | None:
    """The agent's launcher: None when ``key`` is not one of this computer's
    tracked games, else the outcome as the protocol has it."""
    if key.startswith("steam:"):
        return None
    uuid = get_system_uuid()
    entries = [e for e in datadir.list_all_entries() if e.get("system_uuid") == uuid and key in keys_of(e)]
    from pythia import play
    from pythia.droidtop import paired_preflight

    variant = play.folder_variant(entries[0]) if entries else None
    refused = paired_preflight.check(entries, (variant or {}).get("path"), requested_key=key)
    if refused:
        return {"result": "failed", "message": refused}
    if not entries:
        return None
    if len({entry.get("game_id") for entry in entries}) != 1 or not entries[0].get("game_id"):
        return {"result": "failed", "message": "Choose a game that identifies one local library entry."}
    from pythia.plugins import manager as manager_plugins  # noqa: PLC0415
    from pythia.plugins.context import PluginContext  # noqa: PLC0415

    name = title or entries[0].get("canonical_name") or key
    with_runner = next((e for e in entries if any(v.get("runner") for v in _variants(e))), None)
    if with_runner is not None:
        return _run_in_pythia(with_runner["game_id"], name)
    ctx = PluginContext(log=lambda message: logger.info("%s", message))
    usable = [(p, d) for p, d in manager_plugins.find_for_game(entries) if p.is_available(ctx)]
    if not usable:
        # A folder game's own program (mytop-project/tracker#629), as Play on this computer starts it; a
        # store game goes through its launcher first, which keeps its sign-in and DRM.
        for entry in entries:
            _, launch = play.launch_of(entry)
            if launch:
                outcome = play.play(entry["game_id"], [entry])
                if outcome.get("status") != "ok":
                    return {"result": "failed", "message": outcome.get("message", "")}
                if outcome.get("install"):
                    return {
                        "result": "failed",
                        "message": f"Install {name} on this computer before starting it remotely",
                    }
                if outcome.get("url"):
                    return {
                        "result": "failed",
                        "message": f"Select the Steam entry for {name} on your handheld to start it through Steam",
                    }
                return {"result": "started"}
        return {
            "result": "failed",
            "message": f"{name} cannot start here yet: choose how it runs on its page in Pythia, "
            "or install it with its store's launcher",
        }
    plugin, detection = usable[0]
    logger.info("Starting %s for a handheld through %s", name, plugin.display_name)
    if not plugin.open(detection, ctx):
        return {"result": "failed", "message": f"{plugin.display_name} did not start {name}"}
    return {"result": "started"}


def _variants(entry: dict):
    for group in entry.get("versions") or []:
        yield from group.get("variants") or []


def _run_in_pythia(game_id: str, name: str) -> dict:
    """Starts the game as ``pythia pythia:rungameid/<game_id>``, in a process
    of its own that runs until the game stops, once Lutris's own check says
    it can (installed, with its runner and configuration); else the handheld
    gets that check's words."""
    from pythia.exceptions import GameConfigError  # noqa: PLC0415
    from pythia.game import Game  # noqa: PLC0415

    tracker = running.TRACKER
    with tracker.reserve_folder_start(game_id) as admitted:
        if not admitted:
            return {"result": "failed", "message": f"{name} is already starting or running."}
        try:
            game = Game(game_id)
            game.check_launchable()
        except GameConfigError as ex:
            return {"result": "failed", "message": f"{name} cannot start here: {ex}"}
        prefix = _wine_prefix(game)
        command = selfcmd.module_command("pythia.launch", f"pythia:rungameid/{game_id}")
        try:
            if sys.platform == "linux":
                proc = RunnerOwner(
                    game_id, "runner", command, wine_prefix=prefix, stdin=subprocess.DEVNULL, start_new_session=True
                )
            else:
                proc = subprocess.Popen(command, stdin=subprocess.DEVNULL, start_new_session=True)  # noqa: S603 (no handheld text in it)
        except (OSError, RuntimeError) as ex:
            return {"result": "failed", "message": f"Pythia could not start {name}: {ex}"}
        tracker.track(game_id, proc, "runner")
    logger.info("Starting %s for a handheld (%s)", name, " ".join(command))
    return {"result": "started"}


def _wine_prefix(game) -> str | None:
    """The prefix a Wine runner game names, so its session owns that prefix's server; None for any other
    runner, or a Wine game left on Wine's default prefix, which is not one game's to hold."""
    if getattr(game, "runner_name", None) != "wine":
        return None
    try:
        path = game.runner.prefix_path
    except Exception:  # noqa: BLE001 -- a runner that cannot say leaves the session as before
        return None
    return path if isinstance(path, str) and os.path.isdir(path) else None


def supported() -> bool:
    """Whether this build can start Pythia's own games for a handheld."""
    return hasattr(submodule("service"), "set_launcher")


def register() -> bool:
    """Hands launch_for_handheld to the agent's service; False (and Steam
    games only) when the native module has no set_launcher, as builds before
    droidtop-agent's bindings took it in did not (mytop-project/tracker#867)."""
    if not supported():
        logger.info("Handhelds can start only Steam games here: this build cannot start Pythia's own for them yet")
        return False
    submodule("service").set_launcher(launcher=launch_for_handheld)
    return True
