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
import threading
import time

from pythia import datadir, running
from pythia.droidtop.library import keys_of
from pythia.droidtop.native import submodule
from pythia.identity import get_system_uuid
from pythia.runner_owner import RunnerOwner
from pythia.util import selfcmd
from pythia.util.log import logger

# How long a start for a handheld waits to see the game stay up before it answers. A game that ends within it
# (a missing library, a crash at start, a program that quits at once) is a failed start, not a stream of nothing.
SETTLE_SECONDS = 3.0


class RemoteLaunches:
    """Each game started for a handheld, as one visible state: ``starting``, then ``running`` or ``failed``, and
    ``ended`` once the game stops. Kept while Pythia runs; the person sees each step in Activity, and
    get_agent_status lists them (``remote_launches``)."""

    def __init__(self, tracker_of=lambda: running.TRACKER, settle_seconds: float | None = None):
        self._tracker_of = tracker_of
        self._settle = settle_seconds
        self._lock = threading.Condition()
        self._states: dict[str, dict] = {}
        self._stops: dict[str, tuple[int, int | None]] = {}
        self._subscribed = None

    def _follow(self) -> None:
        tracker = self._tracker_of()
        with self._lock:
            if self._subscribed is tracker:
                return
            self._subscribed = tracker
        tracker.subscribe(self._on_tracker)

    def _on_tracker(self, kind: str, info: dict) -> None:
        if kind != "stopped":
            return
        game_id = str(info.get("game_id") or "")
        title = None
        with self._lock:
            count, _ = self._stops.get(game_id, (0, None))
            self._stops[game_id] = (count + 1, info.get("exit_code"))
            state = self._states.get(game_id)
            if state is not None and state["state"] == "running":
                state.update(state="ended", exit_code=info.get("exit_code"), at=int(time.time()))
                title = state["title"]
            self._lock.notify_all()
        if title is not None:
            logger.info("%s, started for a handheld, has ended", title)

    def still_running(self, game_id: str) -> bool:
        """Whether a game started for a handheld is still up, so a repeated request reconnects to it."""
        with self._lock:
            if self._states.get(game_id, {}).get("state") != "running":
                return False
        tracker = self._tracker_of()
        tracker.is_running(game_id)  # Settles a stop the watcher has not told yet.
        with self._lock:
            return self._states.get(game_id, {}).get("state") == "running" and tracker.is_tracked(game_id)

    def requested(self, game_id: str, title: str) -> int:
        """Marks the request and returns the stop count it is measured from."""
        self._follow()
        with self._lock:
            self._states[game_id] = {"game_id": game_id, "title": title, "state": "starting", "at": int(time.time())}
            logger.info("Starting %s for a handheld", title)
            return self._stops.get(game_id, (0, None))[0]

    def settle(self, game_id: str, title: str, before: int, outcome: dict, tracked: bool) -> dict:
        """The answer to the handheld once the start is known: a followed game that ends within SETTLE_SECONDS
        failed; one still up is running."""
        if outcome.get("result") != "started":
            return self._fail(game_id, title, outcome)
        if not tracked:
            with self._lock:
                self._states[game_id].update(state="handed over", at=int(time.time()))
            logger.info("%s was handed to its launcher for a handheld", title)
            return outcome
        deadline = time.monotonic() + (SETTLE_SECONDS if self._settle is None else self._settle)
        with self._lock:
            while self._stops.get(game_id, (0, None))[0] == before:
                left = deadline - time.monotonic()
                if left <= 0:
                    break
                self._lock.wait(min(left, 0.25))
                self._lock.release()
                try:
                    self._tracker_of().is_running(game_id)  # Asks the processes now, not at the next poll.
                finally:
                    self._lock.acquire()
            stopped = self._stops.get(game_id, (0, None))
        if stopped[0] != before:
            code = stopped[1]
            said = f" (exit code {code})" if isinstance(code, int) else ""
            message = f"{title} stopped right after starting{said}."
            return self._fail(game_id, title, {"result": "failed", "message": message})
        with self._lock:
            self._states[game_id].update(state="running", at=int(time.time()))
        logger.info("%s is running for a handheld", title)
        return outcome

    def _fail(self, game_id: str, title: str, outcome: dict) -> dict:
        message = outcome.get("message") or f"{title} did not start"
        with self._lock:
            self._states[game_id] = {
                "game_id": game_id,
                "title": title,
                "state": "failed",
                "message": message,
                "at": int(time.time()),
            }
        logger.warning("Starting %s for a handheld failed: %s", title, message)
        return {**outcome, "result": "failed", "message": message}

    def states(self) -> list[dict]:
        with self._lock:
            return sorted((dict(s) for s in self._states.values()), key=lambda s: (-s["at"], s["game_id"]))


REMOTE = RemoteLaunches()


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
    name = title or entries[0].get("canonical_name") or key
    game_id = entries[0]["game_id"]
    if REMOTE.still_running(game_id):
        # Asked again after the handheld lost its connection: the game it started is still up, so it reconnects to it
        # instead of being refused as already running.
        logger.info("%s is still running for a handheld; answering the new request with it", name)
        return {"result": "started"}
    before = REMOTE.requested(game_id, name)
    outcome, tracked = _start_for_handheld(entries, name)
    return REMOTE.settle(game_id, name, before, outcome, tracked)


def _start_for_handheld(entries: list[dict], name: str) -> tuple[dict, bool]:
    """Starts the game the first way that applies: the outcome, and whether Pythia follows its process."""
    from pythia import play  # noqa: PLC0415
    from pythia.plugins import manager as manager_plugins  # noqa: PLC0415
    from pythia.plugins.context import PluginContext  # noqa: PLC0415

    with_runner = next((e for e in entries if any(v.get("runner") for v in _variants(e))), None)
    if with_runner is not None:
        outcome = _run_in_pythia(with_runner["game_id"], name)
        return outcome, outcome.get("result") == "started"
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
                    return {"result": "failed", "message": outcome.get("message", "")}, False
                if outcome.get("install"):
                    return {
                        "result": "failed",
                        "message": f"Install {name} on this computer before starting it remotely",
                    }, False
                if outcome.get("url"):
                    return {
                        "result": "failed",
                        "message": f"Select the Steam entry for {name} on your handheld to start it through Steam",
                    }, False
                return {"result": "started"}, outcome.get("via") in ("folder", "runner", "emulator")
        return {
            "result": "failed",
            "message": f"{name} cannot start here yet: choose how it runs on its page in Pythia, "
            "or install it with its store's launcher",
        }, False
    plugin, detection = usable[0]
    logger.info("Starting %s for a handheld through %s", name, plugin.display_name)
    if not plugin.open(detection, ctx):
        return {"result": "failed", "message": f"{plugin.display_name} did not start {name}"}, False
    # Its launcher starts it, outside what Pythia follows: the handheld hears that it was handed over.
    return {"result": "started"}, False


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
