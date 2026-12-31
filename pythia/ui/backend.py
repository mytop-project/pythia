"""
Qt backend adapter -- the *only* module either UI front end (bigpicture or desktop)
talks to. Wraps pythia.onboarding/scanning/datadir with Qt Signals and runs long
operations on a background thread, mirroring the log-callback pattern
renpy_patch.patch's own GUI already uses, translated to Qt's signal/slot mechanism.

Note on `decisionNeeded`: onboarding.onboard()'s decision-resolution is per-path and
synchronous. For a single onboard() (start_onboard), this adapter blocks the worker
thread on a real ambiguous match and waits for resolveDecision() -- exactly mirroring
cli.py's interactive `onboard` command. For a bulk scan (start_scan),
scanning.scan_library() itself has no pause points (matching how `pythia scan` already
behaves non-interactively) -- ambiguous results are instead collected and surfaced as a
review queue *after* the scan completes, one decisionNeeded at a time, each resolvable
the same way (resolving one just re-onboards that specific path with the corrected
decision).

Every slot a page reads goes through the same contract (2026-10-14, the web UI
wiring): a dict with `status` "ok", "unavailable" (the feature has no backend yet;
`message` says so in plain words) or "error" (`message` is the reason). A slot that
raises is caught by `_guarded`, logged with its name and redacted arguments, and
reported to the page as an "error" result -- a page never sees a raw exception and
never has to guess why it got nothing. Everything logged through Pythia's logger
(pythia.util.log) is also kept in `_ui_log` and emitted as `uiLog`, which the web
UI's Activity page and its error console (--error-console / `error_console = True`
in pythia.conf) both read; there is no second logging path.
"""

import datetime
import functools
import json
import logging
import os
import threading
import uuid
from collections.abc import Callable
from pathlib import Path
from time import monotonic
from typing import Any, TypedDict

from pythia import (
    account_metadata,
    datadir,
    downloads,
    game_collections,
    gaming_api,
    gaming_query,
    job_transfer,
    library_roots,
    onboarding,
    reconciliation,
    running,
    running_external,
    scanning,
)
from pythia.database import games as games_db
from pythia.identity import get_setting, get_system_uuid, set_setting
from pythia.ipc import results as ipc_results
from pythia.ipc.declarations import Event, method
from pythia.util import desktop_open
from pythia.util.log import logger


class _LibraryUpdateCheck(TypedDict):
    checked: int
    updated: int
    errors: list[str]
    cancelled: bool


_UI_LOG_LIMIT = 500
_JOB_LIMIT = 100
_JOB_LOG_LINES = 40
_JOB_PAUSE_POLL_SECONDS = 0.25
_JOB_LOG_LINE_LENGTH = 256
_STEAM_START_TIMEOUT = 60
_GAME_ALREADY_RUNNING = "This game is already running."
_LAUNCH_IN_PROGRESS = "A launch or install request is already in progress for this game."
# Slot arguments that are secrets: never written to the log, shown as "***".
_SECRET_ARG_SLOTS = account_metadata.SECRET_ARGUMENTS
# Provider exceptions may contain credentials in their own text/traceback.
_SENSITIVE_ACCOUNT_SLOTS = account_metadata.SENSITIVE_SLOTS


def _account_slot_failure(slot: str):
    return account_metadata.safe_failure(slot, logger)


def _jsonable(obj):
    """Strip non-JSON-safe types (just Path, in practice) so results are safe to hand
    to QML or serialize -- everything else datadir/onboarding produce is already
    plain str/int/bool/dict/list."""
    if isinstance(obj, Path):
        return str(obj)
    if isinstance(obj, dict):
        return {k: _jsonable(v) for k, v in obj.items()}
    if isinstance(obj, list):
        return [_jsonable(v) for v in obj]
    return obj


def _now() -> str:
    return datetime.datetime.now(datetime.timezone.utc).isoformat()


def _redact(name: str, args: tuple) -> str:
    secret = _SECRET_ARG_SLOTS.get(name, set())
    shown = ["***" if i in secret else repr(a) for i, a in enumerate(args)]
    return ", ".join(shown)


CONTROLLER_CONFIRM_BUTTONS = ("south", "east")
CONTROLLER_LABEL_FAMILIES = ("xbox", "playstation", "nintendo")
CONTROLLER_DEAD_ZONE_MIN = 10
CONTROLLER_DEAD_ZONE_MAX = 90
CONTROLLER_DEAD_ZONE_DEFAULT = 55


def _controller_settings(settings) -> dict:
    """Settings > Controls as get_ui_config gives it, each value checked so a hand-edited pythia.conf cannot
    hand the screens something they do not draw."""
    confirm = settings.read_setting("controller_confirm")
    try:
        dead_zone = int(settings.read_setting("controller_dead_zone") or CONTROLLER_DEAD_ZONE_DEFAULT)
    except ValueError:
        dead_zone = CONTROLLER_DEAD_ZONE_DEFAULT
    try:
        stored = json.loads(settings.read_setting("controller_labels") or "{}")
    except ValueError:
        stored = {}
    labels = {
        str(name): family
        for name, family in (stored.items() if isinstance(stored, dict) else ())
        if family in CONTROLLER_LABEL_FAMILIES
    }
    return {
        "controller_confirm": confirm if confirm in CONTROLLER_CONFIRM_BUTTONS else "south",
        "controller_dead_zone": min(max(dead_zone, CONTROLLER_DEAD_ZONE_MIN), CONTROLLER_DEAD_ZONE_MAX),
        "controller_labels": labels,
    }


def _guarded(fn):
    """Every slot a page calls: an exception becomes a logged, typed error result
    instead of a silent null over QWebChannel."""

    @functools.wraps(fn)
    def wrapper(self, *args):
        try:
            return fn(self, *args)
        except Exception as exc:  # noqa: BLE001 -- the page needs the reason, whatever it was
            if fn.__name__ in _SENSITIVE_ACCOUNT_SLOTS:
                return _account_slot_failure(fn.__name__)
            logger.exception(
                "%s(%s) failed: %s", fn.__name__, _redact(fn.__name__, args), exc, extra={"ui_slot": fn.__name__}
            )
            return {"status": "error", "slot": fn.__name__, "message": str(exc) or exc.__class__.__name__}

    return wrapper


# How long one read of the agent's events waits for the next one, and the
# kinds after which the handheld panels redraw (a sync, an arrival, a launch,
# a save copy).
_AGENT_EVENTS_WAIT_S = 30
_HANDHELD_EVENT_KINDS = {"session", "library", "arrived", "launch", "saves"}


def _off_the_main_thread(fn):
    """A slot whose work reads or writes the library on disk, asks plugins or
    uses the network: it runs on a thread of its own through
    Backend._answer_later, so the window never waits on it. The page's call()
    waits for the answer the same way."""

    @functools.wraps(fn)
    def wrapper(self, *args):
        return self._answer_later(fn.__name__, lambda: fn(self, *args))

    # Read by pythia.ipc.schema: this slot answers "pending" and settles through asyncResult.
    wrapper.answers_later = True  # type: ignore[attr-defined]
    return wrapper


_LEVELS = {"error": logging.ERROR, "warn": logging.WARNING, "info": logging.INFO, "debug": logging.DEBUG}


def _pairing_operation(fn):
    """Pairing dispatch reserves its generation on the calling thread, then answers asynchronously."""
    fn.answers_later = True
    return fn


class _UiLogHandler(logging.Handler):
    """Turns every record of Pythia's logger into one UI log entry. The backend's
    own messages carry `ui_source` ("pythia" for progress, "web" for the page's
    errors) and `ui_slot` as record extras; everything else is "python"."""

    def __init__(self, backend):
        super().__init__(level=logging.NOTSET)
        self._backend = backend

    def emit(self, record):
        level = record.levelname.lower()
        if level == "warning":
            level = "warn"
        entry = {
            "ts": datetime.datetime.fromtimestamp(record.created, datetime.timezone.utc).isoformat(),
            "level": level,
            "source": getattr(record, "ui_source", "python"),
            "slot": getattr(record, "ui_slot", None),
            "message": record.getMessage(),
        }
        self._backend._keep(entry)


class Backend:
    logLine = Event("string")
    # Dict and list payloads are declared as QVariant, not a bare Python object:
    # QWebChannel (the web UI) can only serialize QVariant values, and QML reads
    # both the same way.
    decisionNeeded = Event("any")  # a preview-shaped dict: {"path", "name", "candidates", ...}
    onboardComplete = Event("any")
    scanComplete = Event("any")
    gamesChanged = Event()
    frontendActivationRequested = Event()
    downloadDetected = Event("string")  # a new file's path, from a watched Downloads folder
    mergeCandidatesReady = Event("any")
    mergeComplete = Event("any")
    accountSyncComplete = Event("string", "any")
    updateCheckComplete = Event("any")
    platformEnableComplete = Event("any")
    jobsChanged = Event("any")  # the whole job list, newest first
    intakeChanged = Event("any")  # {"detected": [...], "decisions": [...]}
    uiLog = Event("any")  # one {"ts", "level", "source", "slot", "message"} entry
    handheldsChanged = Event()  # a handheld was paired, forgotten or changed
    libraryFoldersChanged = Event()  # a library folder was added or removed
    modesChanged = Event()  # manager mode turned on or off (pythia.modes)
    pairingFinished = Event("any")  # {"status": "ok", "paired": name} or an error result
    asyncResult = Event("any")  # a slow slot's answer: {"request": id, ...its result}
    lookChanged = Event("any")  # a Look's live counts, its proposals, or that it was added (pythia.look)
    padAction = Event("string")  # a controller press, named (pythia.pad), only while Pythia has the focus
    kdeconnectEvent = Event("any")  # one KDE Connect event (pythia.droidtop.kdeconnect), on the GUI thread
    # For a front end that reads the library as cards (pythia.gaming_api); gamesChanged above is unchanged.
    gamesVersionChanged = Event("string")  # the library was read again; the version get_games answers with now
    gameStarted = Event("any")  # a game Pythia started is running: {"game_id", "via", "started_at", "pid"}
    gameStopped = Event("any")  # it ended: the same, and "exit_code" (None when not known)
    # The person's collections changed here or on another computer: {"kind": "created" | "renamed" |
    # "deleted" | "members" | "synced", "id" (the collection; absent for "synced"), "version"}
    # (pythia.game_collections).
    collectionsChanged = Event("any")

    def __init__(
        self,
        error_console: bool = False,
        *,
        on_quit: Callable[[], None] | None = None,
        choose_path: Callable[[str, bool], str] | None = None,
        pad_reader: Callable[[Callable[[str], None]], Any] | None = None,
        aniki_jobs=None,
        aniki_driver=None,
    ):
        super().__init__()
        self._on_quit = on_quit
        self._choose_path = choose_path
        self._pad_reader = pad_reader
        self._read_clipboard: Callable[[], str] | None = None
        self._write_clipboard: Callable[[str], None] | None = None
        self._ring: Callable[[], None] | None = None
        self._decision_event = threading.Event()
        self._decision_result = None
        self._live_decision_path: str | None = None
        self._live_decision_lock = threading.Lock()
        self._watch_stop_event = None
        self._watch_start_lock = threading.Lock()
        self._watcher: dict[str, Any] | None = None
        self._async_requests = 0
        self._games = []
        self._games_by_id: dict[str, dict] = {}
        self._cards: list[dict] = []
        self._games_version = ""
        self._games_refresh_sequence = 0
        self._games_published_sequence = 0
        self._collections_version = ""
        self._lock = threading.Lock()
        self._preparing_games: set[str] = set()
        self._launching_games: set[str] = set()
        self._steam_launch_until: dict[str, tuple[str, float]] = {}
        self._app_update_running = False
        self._syncing_accounts: set[str] = set()
        self._plugin_enable_lock = threading.Lock()
        from pythia.pairing_offers import PairingOffers

        self._pairing_offers = PairingOffers()
        self._pair_start_lock = threading.Lock()
        self._ui_log: list[dict] = []
        # Opt-in only: the qualified production launcher/driver must be supplied by the host.
        # The durable records are rows of this one jobs list, not a second scheduler.
        if (aniki_jobs is None) != (aniki_driver is None):
            raise ValueError("Aniki requires both its host rows and a qualified driver.")
        self._aniki_jobs = aniki_jobs
        self._aniki_driver = aniki_driver
        self._jobs: list[dict] = [record.ui_row() for record in aniki_jobs.records()] if aniki_jobs else []
        self._cancels: dict[str, threading.Event] = {}  # a job's cancel flag, set by cancel_job
        self._resumes: dict[str, threading.Event] = {}  # set while a pausable job may go on; pause_job clears it
        self._retries: dict[str, Callable[[], dict]] = {}  # how retry_job starts a failed or stopped job again
        self._detected: list[dict] = []
        self._watch_error: str | None = None
        # Scan decisions waiting survive a restart (pythia.intake_store; UX review A16).
        from pythia import intake_store

        self._decisions: list[dict] = intake_store.load()
        self._error_console = error_console
        self._pad = None
        from pythia.look import LookSlot

        self._look = LookSlot()
        self._adding_reviews: set[str | None] = set()
        self._onboarding_paths: set[str] = set()
        self._merge_lock = threading.Lock()
        self._store_scan_lock = threading.Lock()
        self._update_check_lock = threading.Lock()
        self._copying_shared_games: set[tuple[str, str]] = set()
        self._wine_setup_lock = threading.Lock()
        self._log_handler = _UiLogHandler(self)
        logger.addHandler(self._log_handler)
        self.refresh_games()
        running.TRACKER.subscribe(self._on_running_game)
        # Games running that Pythia did not start (Steam's, or already running when Pythia came up) are read from
        # Steam's own state and the operating system's processes, and told like the ones it started.
        self._running_observer = running_external.watch(self._library_records, get_system_uuid(), running.TRACKER)
        # The library folders are scanned on their own, a minute after start and then every scan_minutes.
        self._library_scan_stop = threading.Event()
        self._library_scan_running = threading.Lock()
        self._save_archive_lock = threading.Lock()
        threading.Thread(target=self._scan_library_folders_loop, daemon=True, name="pythia-library-scan").start()
        self._follow_agent_events()
        from pythia.droidtop import service

        service.when_start_finished(self.modesChanged.emit)
        # The handhelds' state changed (a pairing, a session): droidtop-agent's
        # folder gets it too while the agent is off (pythia.droidtop.takeover).
        self.handheldsChanged.connect(self._sync_with_agent)

    # ---- KDE Connect (docs/SPEC.md 6.1, mytop-project/tracker#645) -----------------------------------------------
    def attach_desktop_events(self, read, write, changed, ring, dispatch):
        """Bind clipboard operations and dispatch incoming device events on the desktop's owner thread."""
        from pythia.droidtop import kdeconnect

        self._read_clipboard = read
        self._write_clipboard = write
        self._ring = ring
        self.kdeconnectEvent.connect(self._on_kdeconnect)
        kdeconnect.on_event(lambda event: dispatch(lambda: self.kdeconnectEvent.emit(event)))
        changed(self._send_clipboard)

    def _send_clipboard(self):
        from pythia.droidtop import kdeconnect
        from pythia.droidtop.native import AgentError

        text = self._read_clipboard() if self._read_clipboard else ""
        if not text or not kdeconnect.is_on():
            return

        def send():
            try:
                kdeconnect.call("clipboard_set", text=text)
            except AgentError:
                pass  # KDE Connect is not running

        threading.Thread(target=send, name="kdeconnect-clipboard", daemon=True).start()

    def _on_kdeconnect(self, event: dict):
        kind = event.get("event")
        plugin = event.get("plugin") or {}
        what = plugin.get("plugin")
        if kind == "pair_request":
            self._record(
                "warn", "kdeconnect", f"{event.get('name')} asks to pair. Pair only if it shows {event.get('key')}"
            )
        elif kind == "paired":
            self._record("info", "kdeconnect", "Paired a KDE Connect device")
        elif what == "clipboard":
            if self._write_clipboard is not None:
                self._write_clipboard(plugin.get("text", ""))
        elif what == "file_received":
            self._record("info", "kdeconnect", f"Received {plugin.get('name')} in {plugin.get('path')}")
        elif what == "file_failed":
            self._record("warn", "kdeconnect", f"Could not receive {plugin.get('name')}: {plugin.get('why')}")
        elif what == "share_url":
            self._record("info", "kdeconnect", f"Link from a paired device: {plugin.get('url')}")
        elif what == "share_text":
            self._record("info", "kdeconnect", f"Text from a paired device: {plugin.get('text')}")
        elif what == "notification":
            self._record(
                "info", "kdeconnect", f"{plugin.get('app')}: {plugin.get('title')} {plugin.get('text')}".strip()
            )
        elif what == "ring":
            self._record("warn", "kdeconnect", "A paired device is looking for this computer")
            if self._ring is not None:
                self._ring()
        elif what == "ping":
            self._record("info", "kdeconnect", plugin.get("message") or "Ping from a paired device")

    def _sync_with_agent(self):
        from pythia.droidtop import takeover

        takeover.sync_soon()

    # ---- UI log (one buffer: the event log, the error console and logLine) ------
    def _keep(self, entry: dict):
        """Called by the log handler for every record, from any thread."""
        with self._lock:
            self._ui_log.append(entry)
            del self._ui_log[:-_UI_LOG_LIMIT]
        self.uiLog.emit(entry)

    def _record(self, level: str, source: str, message: str, slot=None):
        """One path for everything the UI shows: Pythia's logger, whose handler
        keeps the entry and emits uiLog."""
        logger.log(_LEVELS.get(level, logging.INFO), "%s", message, extra={"ui_source": source, "ui_slot": slot})

    def _log(self, message: str):
        """A progress line: the old logLine signal plus the UI log, one call."""
        self.logLine.emit(message)
        self._record("info", "pythia", message)

    def _unavailable(self, slot: str, message: str, title: str | None = None) -> dict:
        """A feature with no backend yet answers honestly, and the attempt is logged
        so a run's console shows what the page asked for. `title` names a different
        reason than "not built yet" (a missing optional module, say)."""
        self._record("warn", "python", f"{slot}: not available ({message})", slot)
        result = {"status": "unavailable", "slot": slot, "message": message}
        if title:
            result["title"] = title
        return result

    def _follow_agent_events(self):
        """While this process serves droidtop handhelds, what the agent's service
        does (a handheld asked to start a game, synced, a session ended, a
        version arrived) goes into the one UI log as source "agent", so the
        Activity page and the error console show it; the handheld panels redraw
        after a sync or an arrival. One background thread; nothing without the
        agent module."""
        from pythia import droidtop

        if not droidtop.available():
            return

        def run():
            from pythia.droidtop import AgentError, service

            seen = 0
            while True:
                try:
                    new = service.events(seen, wait=_AGENT_EVENTS_WAIT_S)
                except AgentError as ex:
                    self._record("warn", "agent", f"What the droidtop agent does is not shown here: {ex}")
                    return
                except Exception as ex:  # noqa: BLE001 -- a background thread: log once and stop
                    logger.exception("Following the droidtop agent's events failed: %s", ex)
                    return
                if not new:
                    continue
                seen = new[-1]["seq"]
                for event in new:
                    level = event.get("level") if event.get("level") in ("info", "warn") else "info"
                    self._record(level, "agent", event.get("message", ""), event.get("kind"))
                if any(event.get("kind") in _HANDHELD_EVENT_KINDS for event in new):
                    self.handheldsChanged.emit()
                # A favourite marked or unmarked on a handheld reaches this computer's records, and so the
                # other computers sharing the library folder (pythia.favourites).
                if any(event.get("kind") == "library" for event in new):
                    try:
                        from pythia import favourites

                        if favourites.take_from_handhelds():
                            self.refresh_games()
                    except Exception as ex:  # noqa: BLE001 -- a background thread: say so, keep following
                        logger.exception("Taking favourites from the handhelds failed: %s", ex)

        threading.Thread(target=run, name="droidtop-events", daemon=True).start()

    def _answer_later(self, slot: str, work) -> dict:
        """A slot whose work touches the disk or the network answers at once with
        {"status": "pending", "request": id}; `work()` runs on a thread of its own
        and its result (or the error it raised, logged like _guarded's) arrives
        as asyncResult with the same id. The page's call() waits for it, so to a
        page a slow slot reads like any other."""
        with self._lock:
            self._async_requests += 1
            request = f"{slot}-{self._async_requests}"

        def run():
            from pythia.droidtop import AgentError

            try:
                result = work()
            except AgentError as exc:  # the agent refused, in words a page can show: no traceback
                if slot in _SENSITIVE_ACCOUNT_SLOTS:
                    result = _account_slot_failure(slot)
                else:
                    self._record("warn", "python", f"{slot}: {exc}", slot)
                    result = {"status": "error", "slot": slot, "message": str(exc)}
            except Exception as exc:  # noqa: BLE001 -- the page needs the reason, whatever it was
                if slot in _SENSITIVE_ACCOUNT_SLOTS:
                    result = _account_slot_failure(slot)
                else:
                    logger.exception("%s failed: %s", slot, exc, extra={"ui_slot": slot})
                    result = {"status": "error", "slot": slot, "message": str(exc) or exc.__class__.__name__}
            self.asyncResult.emit(_jsonable({**result, "request": request}))

        threading.Thread(target=run, name=slot, daemon=True).start()
        return {"status": "pending", "slot": slot, "request": request}

    # ---- jobs: the backend's own operations, start to finish -------------------
    def _job_start(
        self,
        kind: str,
        title: str,
        detail: str = "",
        cancellable: bool = False,
        retry: Callable[[], dict] | None = None,
    ) -> str:
        # A job that stops between two items can wait there too (pause_job), all but the folder watch, which only
        # waits for files. ``retry`` is the start retry_job calls again once the job failed or was stopped.
        pausable = cancellable and kind != "watch"
        job = {
            "id": f"{kind}-{uuid.uuid4().hex}",
            "kind": kind,
            "title": title,
            "detail": detail,
            "state": "running",
            "transfer_active": False,
            "started_at": _now(),
            "ended_at": None,
            "summary": "",
            "log": [],
            # Whether cancel_job can stop it between two items (its worker checks the flag), and whether it did.
            "cancellable": cancellable,
            "cancelled": False,
            "pausable": pausable,
            "paused": False,
            "retryable": retry is not None,
        }
        with self._lock:
            self._jobs.insert(0, job)
            if cancellable:
                self._cancels[str(job["id"])] = threading.Event()
            if pausable:
                resume = threading.Event()
                resume.set()
                self._resumes[str(job["id"])] = resume
            if retry is not None:
                self._retries[str(job["id"])] = retry
        self.jobsChanged.emit(_jsonable(self._jobs))
        return str(job["id"])

    def _job_transfer(self, job_id: str, active: bool, done=None, total=None, speed=None):
        with self._lock:
            entry = next((row for row in self._jobs if row["id"] == job_id), None)
            changed = False
            if entry is not None and entry["state"] == "running":
                was_active = entry.get("transfer_active") is True
                changed = job_transfer.set_transfer_report(entry, active, done, total, speed)
                if (not active and was_active) or (active and job_transfer.known_bytes(done, total) is None):
                    changed = entry.pop("progress_percent", None) is not None or changed
        if changed:
            self.jobsChanged.emit(self.get_jobs()["jobs"])

    def _admit_aniki_job(self, request):
        """Internal host-only admission. No plugin or IPC route admits raw URLs."""
        from pythia.aniki_jobs import AnikiJobError

        if self._aniki_jobs is None or self._aniki_driver is None:
            raise AnikiJobError("Aniki downloads are not enabled on this host.")
        job_id, created = self._aniki_jobs.admit(request)
        if created:
            self._start_aniki_job(job_id)
        return job_id

    def _start_aniki_job(self, job_id: str):
        from pythia.aniki_jobs import AnikiJobError

        if self._aniki_jobs is None or self._aniki_driver is None:
            raise AnikiJobError("Aniki downloads are not enabled on this host.")
        with self._lock:
            record = self._aniki_jobs.begin(job_id)
            self._jobs[:] = [record.ui_row(), *(j for j in self._jobs if j["id"] != job_id)]
            cancel = threading.Event()
            self._cancels[job_id] = cancel
        self.jobsChanged.emit(_jsonable(self._jobs))

        def report_transfer(active, done=None, total=None, speed=None):
            # A delayed report from an old attempt cannot rewrite another attempt's telemetry.
            with self._lock:
                current = self._aniki_jobs.get(job_id)
                if current is None or current.attempt_id != record.attempt_id or current.state != "running":
                    return
                row = next((j for j in self._jobs if j["id"] == job_id), None)
                if row is None:
                    return
                changed = job_transfer.set_transfer_report(row, active is True, done, total, speed)
            if changed:
                self.jobsChanged.emit(self.get_jobs()["jobs"])

        def work():
            # Native GIDs and URL/credential resolution live in this attempt's driver, never in the UI row.
            try:
                complete = self._aniki_driver.run(
                    record.request,
                    job_id,
                    record.attempt_id,
                    cancel.is_set,
                    report_transfer,
                )
                outcome = "done" if complete is True else "stopped" if cancel.is_set() else "failed"
            except Exception:  # The driver may hold sensitive source addresses; do not log its exception.
                outcome = "failed"
            with self._lock:
                if not self._aniki_jobs.finish(job_id, record.attempt_id, outcome):
                    return  # a stale attempt cannot finish a restarted job
                result = self._aniki_jobs.get(job_id).ui_row()
                self._jobs[:] = [result if j["id"] == job_id else j for j in self._jobs]
                self._cancels.pop(job_id, None)
            self.jobsChanged.emit(_jsonable(self._jobs))

        try:
            threading.Thread(target=work, name="pythia-aniki-job", daemon=True).start()
        except RuntimeError:
            with self._lock:
                self._aniki_jobs.finish(job_id, record.attempt_id, "failed")
                result = self._aniki_jobs.get(job_id).ui_row()
                self._jobs[:] = [result if j["id"] == job_id else j for j in self._jobs]
                self._cancels.pop(job_id, None)
            self.jobsChanged.emit(_jsonable(self._jobs))
            raise AnikiJobError("The guarded download worker could not start.") from None

    def _job_log(self, job_id: str, line: str):
        with self._lock:
            job = next((j for j in self._jobs if j["id"] == job_id), None)
            if job is not None:
                shortened = len(line) > _JOB_LOG_LINE_LENGTH
                job["log"].append(f"{line[: _JOB_LOG_LINE_LENGTH - 1]}…" if shortened else line)
                if len(job["log"]) > _JOB_LOG_LINES:
                    del job["log"][:-_JOB_LOG_LINES]
                    shortened = True
                if shortened:
                    job["log_truncated"] = True
        self._log(line)

    def _cancel_flag(self, job_id: str):
        """What a worker asks between two items: has cancel_job asked this job to stop? While pause_job holds the
        job, the question waits there until resume_job or cancel_job, so the job pauses between two items."""
        event = self._cancels.get(job_id)
        if event is None:
            return lambda: False
        resume = self._resumes.get(job_id)
        if resume is None:
            return event.is_set

        def should_cancel() -> bool:
            while not resume.is_set() and not event.is_set():
                resume.wait(_JOB_PAUSE_POLL_SECONDS)
            return event.is_set()

        return should_cancel

    def _job_finish(self, job_id: str, summary: str, ok: bool = True, cancelled: bool = False):
        """Ends a job. A job that was cancelled ends as "done" (what it did stays) with ``cancelled`` true."""
        with self._lock:
            job = next((j for j in self._jobs if j["id"] == job_id), None)
            if job is not None:
                job["state"] = "done" if ok else "failed"
                job["summary"] = summary
                job["ended_at"] = _now()
                job["cancelled"] = cancelled
                job.pop("stopping", None)
                job["paused"] = False
                job_transfer.set_transfer_report(job, False)
                # Keep every running job addressable until its worker reports an outcome.
                finished = sorted(
                    (entry for entry in self._jobs if entry["state"] != "running" and not entry.get("durable_aniki")),
                    # Keep recovery shortcuts ahead of routine history within the same limit.
                    key=lambda entry: (
                        entry["state"] == "failed"
                        and bool(entry.get("copied_folder"))
                        and not entry.get("copied_imported"),
                        entry["ended_at"] or "",
                    ),
                    reverse=True,
                )
                expired = {entry["id"] for entry in finished[_JOB_LIMIT:]}
                if expired:
                    self._jobs[:] = [entry for entry in self._jobs if entry["id"] not in expired]
                    for gone in expired:
                        self._retries.pop(gone, None)
            self._cancels.pop(job_id, None)
            resume = self._resumes.pop(job_id, None)
            if resume is not None:
                resume.set()
        self.jobsChanged.emit(_jsonable(self._jobs))
        self._record("info" if ok else "warn", "pythia", summary)

    def _emit_intake(self):
        self.intakeChanged.emit({key: value for key, value in self.get_intake().items() if key != "status"})

    # ---- games list -----------------------------------------------------------
    def refresh_games(self):
        with self._lock:
            self._games_refresh_sequence += 1
            sequence = self._games_refresh_sequence
        games = datadir.list_known_games()
        from pythia import favourites
        from pythia.covers import cover_url

        records = [
            {
                "game_id": gid,
                "entries": _jsonable(entries),
                "cover": cover_url(entries),
                "favourite": favourites.is_favourite(entries),
            }
            for gid, entries in sorted(games.items())
        ]
        # Card conversion may log, for example when platform data is missing.
        # The UI log uses this same lock; compute before entering publication.
        # The sequence check still prevents a slower refresh replacing a newer one.
        from pythia.plugins.library import steam_updates_enabled

        cards = gaming_api.cards(records, get_system_uuid(), steam_enabled=steam_updates_enabled())
        version = gaming_api.version(cards)
        with self._lock:
            if sequence < self._games_published_sequence:
                return
            self._games = records
            self._games_by_id = {record["game_id"]: record for record in records}
            self._cards = cards
            self._games_version = version
            self._games_published_sequence = sequence
        self.gamesChanged.emit()
        self.gamesVersionChanged.emit(version)
        # A collection another computer changed arrives with the library folder, as its games do.
        collections_version = game_collections.version()
        if self._collections_version and collections_version != self._collections_version:
            self.collectionsChanged.emit({"kind": "synced", "version": collections_version})
        self._collections_version = collections_version
        # While this process serves droidtop handhelds, the library is theirs too.
        from pythia.droidtop import library as droidtop_library

        droidtop_library.export_soon()

    @property
    def games(self):
        return self._games

    @staticmethod
    def _check_job_path(value: str, want: str) -> tuple[str, str]:
        from pythia import path_check

        path = desktop_open.local_path(value)
        return path, path_check.check(os.path.abspath(path) if path else "", want)

    # ---- onboard a single path (interactive) -----------------------------------
    @method("string", returns="answer")
    @_guarded
    def start_onboard(self, path_str: str):
        path_str, reason = self._check_job_path(path_str, "game")
        if reason:
            return {"status": "error", "message": reason}
        path_key = os.path.normcase(os.path.abspath(path_str))
        with self._lock:
            if path_key in self._onboarding_paths:
                return {"status": "error", "message": "This game is already being added. See Activity for progress."}
            self._onboarding_paths.add(path_key)
        started = False
        try:
            job = self._job_start("onboard", f"Add {Path(path_str).name or path_str}", path_str)
            try:
                threading.Thread(target=self._onboard_worker, args=(path_str, job, path_key), daemon=True).start()
                started = True
            except RuntimeError:
                logger.exception("Could not start game import")
                message = "Could not start adding this game. Try again."
                self._job_finish(job, message, ok=False)
                return {"status": "error", "message": message}
        finally:
            if not started:
                with self._lock:
                    self._onboarding_paths.discard(path_key)
        return {"status": "ok"}

    def _onboard_worker(self, path_str: str, job: str, path_key: str | None = None):
        try:
            self._onboard_path(path_str, job)
        except Exception:  # noqa: BLE001 -- a worker failure must end the visible job
            logger.exception("Game import failed for %s", path_str)
            message = "Could not add this game. See the Pythia log for details."
            self._job_finish(job, message, ok=False)
            self.onboardComplete.emit({"status": "error", "message": message})
        finally:
            if path_key is not None:
                with self._lock:
                    self._onboarding_paths.discard(path_key)

    def _onboard_path(self, path_str: str, job: str):
        from pythia import archives

        source_path = path_str
        if archives.is_archive(Path(path_str)):
            # A downloaded archive: unpacked beside itself, then added as that folder.
            try:
                folder = archives.unpack(Path(path_str))
            except (archives.ArchiveError, OSError) as ex:
                self._job_log(job, f"error: {ex}")
                self._job_finish(job, f"Could not unpack {Path(path_str).name}: {ex}", ok=False)
                self.onboardComplete.emit({"status": "error", "message": str(ex)})
                return
            self._job_log(job, f"Unpacked {Path(path_str).name} into {folder}")
            path_str = str(folder)
        pv = onboarding.preview(path_str)
        if pv["status"] != "ok":
            self._job_log(job, f"error: {pv['message']}")
            self._job_finish(job, pv["message"], ok=False)
            self.onboardComplete.emit(_jsonable(pv))
            return

        decision = None
        if pv["candidates"]["certain"] is None and pv["candidates"]["suggested"]:
            decision = self._ask_live(pv, job)

        self._job_log(job, f"Onboarding '{pv['path']}' ...")
        result = onboarding.onboard(path_str, decision=decision)
        ok = result.get("status") == "ok"
        summary = f"Added {result.get('name') or Path(path_str).name}" if ok else result.get("message", "")
        try:
            self.refresh_games()
        except Exception:  # noqa: BLE001 -- report the import outcome even if the view cannot reload
            logger.exception("Could not refresh the library after importing %s", path_str)
            warning = "Could not refresh the library. See the Pythia log."
            summary = f"{summary}. {warning}" if summary else warning
            result = {**result, "warning": warning}
        if ok:
            imported = os.path.normcase(os.path.abspath(path_str))
            with self._lock:
                for previous in self._jobs:
                    copied = previous.get("copied_folder")
                    if (
                        previous["state"] == "failed"
                        and copied
                        and os.path.normcase(os.path.abspath(copied)) == imported
                    ):
                        previous["copied_imported"] = True
        self._job_finish(job, summary, ok)
        if ok:
            self.forget_detected(source_path)
        self.onboardComplete.emit(_jsonable(result))

    # ---- scan a library (automatic; ambiguous results reviewed afterward) -----
    @method("string", returns="answer")
    @_guarded
    def start_scan(self, path_str: str):
        """Scans a folder and records what it finds: the big-picture UI's
        scan (bigpicture/qml/HomeScreen.qml). The web UI looks first
        (start_look) and adds what the person keeps."""
        path_str, reason = self._check_job_path(path_str, "folder")
        if reason:
            return {"status": "error", "message": reason}
        job = self._job_start(
            "scan",
            f"Scan {path_str}",
            "Finds every game folder inside",
            cancellable=True,
            retry=lambda: self.start_scan(path_str),
        )
        try:
            threading.Thread(target=self._scan_worker, args=(path_str, job), daemon=True).start()
        except RuntimeError:
            logger.exception("Could not start the library scan")
            message = "Could not start the library scan. Try again."
            self._job_finish(job, message, ok=False)
            return {"status": "error", "message": message}
        return {"status": "ok", "job": job}

    # ---- Look, Review, Add (pythia.look; UX review A16) ------------------------
    @method("string", returns="answer")
    @_guarded
    def start_look(self, path_str: str):
        """Looks through a folder for games without writing anything; its
        proposals arrive as lookChanged, with live counts while it walks. A
        Look started while another runs replaces it (pythia.look.LookSlot)."""
        path_str, reason = self._check_job_path(path_str, "folder")
        if reason:
            return {"status": "error", "message": reason}
        job = self._job_start(
            "scan", f"Look in {Path(path_str).name or path_str}", "Nothing is added until you Add", cancellable=True
        )
        self.lookChanged.emit(_jsonable(self._look.start(job, path_str)))
        try:
            threading.Thread(target=self._look_worker, args=(path_str, job), daemon=True).start()
        except RuntimeError:
            logger.exception("Could not start looking for games")
            message = "Could not start looking for games. Try again."
            self._job_finish(job, message, ok=False)
            if self._look.fail(job):
                self.lookChanged.emit({"status": "error", "message": message})
            return {"status": "error", "message": message}
        return {"status": "ok", "job": job}

    def _look_worker(self, path_str: str, job: str):
        from pythia import look

        def progress(counts):
            shown = self._look.progress(job, counts)
            if shown is not None:
                self.lookChanged.emit(_jsonable(shown))

        try:
            cancelled = self._cancel_flag(job)
            result = look.look(
                path_str,
                progress=progress,
                should_cancel=lambda: cancelled() or not self._look.is_current(job),
            )
        except Exception as exc:  # noqa: BLE001 -- a worker failure must end the visible job
            logger.exception("Folder review failed for %s", path_str)
            message = (
                f"Could not look in {path_str}: {exc}"
                if isinstance(exc, OSError)
                else "Could not scan this folder. See the Pythia log for details."
            )
            self._job_finish(job, message, ok=False)
            failure = {"status": "error", "message": message, "job": job}
            if self._look.finish(job, failure):
                self.lookChanged.emit(failure)
            return
        if result.get("status") == "cancelled":
            message = "Scan stopped. No games were added."
            stopped = {"status": "none", "message": message}
            if self._look.finish(job, stopped):
                self.lookChanged.emit(stopped)
            self._job_finish(job, message, cancelled=True)
            return
        result["job"] = job
        if not self._look.finish(job, result):
            self._job_finish(job, "Replaced by a newer Look; nothing was added")
            return
        self._job_finish(job, result["summary"] + ". Review them, then Add.")
        self.lookChanged.emit(_jsonable(result))

    @method(returns="answer")
    @_guarded
    def get_look(self):
        """The current Look: looking (with counts), its proposals, or none."""
        return _jsonable(self._look.get() or {"status": "none"})

    @method("any", returns="answer")
    @_guarded
    def add_from_look(self, rows):
        """Adds the games Review kept, as reviewed (pythia.look.add)."""
        reviewed_job = (self._look.get() or {}).get("job")
        if isinstance(rows, dict):
            if not reviewed_job or rows.get("review_job") != reviewed_job:
                return {"status": "error", "message": "This review has changed. Review the current scan and try again."}
            rows = rows.get("rows")
        rows = [dict(r) for r in rows or []]
        kept = [r for r in rows if r.get("keep", True)]
        if not kept:
            return {"status": "error", "message": "Select at least one game to add."}
        with self._lock:
            if reviewed_job in self._adding_reviews:
                return {"status": "error", "message": "This review is already being added. See Activity for progress."}
            self._adding_reviews.add(reviewed_job)
        title = f"Add {len(kept)} game{'s' if len(kept) != 1 else ''}"
        try:
            job = self._job_start("onboard", title, "From the reviewed Look", cancellable=True)
        except Exception:
            with self._lock:
                self._adding_reviews.discard(reviewed_job)
            raise
        try:
            threading.Thread(target=self._add_worker, args=(rows, job, reviewed_job), daemon=True).start()
        except RuntimeError:
            with self._lock:
                self._adding_reviews.discard(reviewed_job)
            logger.exception("Could not start adding reviewed games")
            message = "Could not start adding the reviewed games. Try again."
            self._job_finish(job, message, ok=False)
            return {"status": "error", "message": message}
        return {"status": "ok", "job": job}

    def _add_worker(self, rows, job, reviewed_job):
        try:
            self._add_review(rows, job, reviewed_job)
        finally:
            with self._lock:
                self._adding_reviews.discard(reviewed_job)

    def _add_review(self, rows, job, reviewed_job):
        from pythia import look

        try:
            result = look.add(rows, should_cancel=self._cancel_flag(job))
        except Exception:  # noqa: BLE001 -- a worker failure must end the visible job
            logger.exception("Could not add reviewed games")
            self._job_finish(job, "Could not add the reviewed games. See the Pythia log for details.", ok=False)
            return
        for f in result["failures"]:
            self._job_log(job, f"not added: {f['name']} {f['path']}: {f['message']}")
        text = f"Added {result['games']} game{'s' if result['games'] != 1 else ''} ({result['folders']} folders)"
        if result["failures"]:
            text += f", {len(result['failures'])} not added"
        if result.get("cancelled"):
            text = "Stopped: " + text
        ok = not result["failures"] or bool(result["games"])
        try:
            self.refresh_games()
        except Exception:  # noqa: BLE001 -- the completed writes must still be reported
            logger.exception("Could not refresh the library after adding reviewed games")
            text += ". Could not refresh the library. See the Pythia log."
            ok = False
        self._job_finish(job, text, ok=ok, cancelled=bool(result.get("cancelled")))
        pending = result.pop("pending", [])
        if reviewed_job is not None and pending:
            current = self._look.get() or {}
            review = {
                **current,
                "status": "ok",
                "job": reviewed_job,
                "proposals": pending,
                "summary": f"{len(pending)} game entries still have folders to add. {text}",
            }
            if self._look.finish(reviewed_job, review):
                self.lookChanged.emit(_jsonable(review))
            return
        if reviewed_job is not None and self._look.fail(reviewed_job):
            self.lookChanged.emit(_jsonable({**result, "status": "added", "summary": text}))

    @method()
    def discard_look(self):
        self._look.clear()
        self.lookChanged.emit({"status": "none"})

    @method("string", returns="answer")
    @_guarded
    def discard_look_review(self, review_job: str):
        """Dismiss one review without clearing a newer scan."""
        if not review_job or not self._look.fail(review_job):
            return {"status": "error", "message": "This review has changed. Refresh the review and try again."}
        self.lookChanged.emit({"status": "none"})
        return {"status": "ok"}

    @method(returns="answer")
    @_guarded
    def start_store_scan(self):
        """Records the games the stores on this computer have installed (Steam,
        Epic, GOG, Amazon, itch, Battle.net, the Linux launchers), found by
        droidtop's scanner from the stores' own records (pythia.store_installs)."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("start_store_scan")
        if not self._store_scan_lock.acquire(blocking=False):
            return {"status": "error", "message": "A store scan is already running. See Activity for progress."}

        def run():
            try:
                self._store_scan_worker(job)
            finally:
                self._store_scan_lock.release()

        started = False
        try:
            job = self._job_start(
                "scan", "Store games", "Finds the games each store on this computer has installed", cancellable=True
            )
            try:
                threading.Thread(target=run, daemon=True).start()
                started = True
            except RuntimeError:
                logger.exception("Could not start scanning for store games")
                message = "Could not start looking for installed store games. Try again."
                self._job_finish(job, message, ok=False)
                return {"status": "error", "message": message}
        finally:
            if not started:
                self._store_scan_lock.release()
        return {"status": "ok", "job": job}

    def _store_scan_worker(self, job: str):
        from pythia import store_installs
        from pythia.droidtop import AgentError

        last_percent = -1

        def progress(processed, total):
            nonlocal last_percent
            percent = processed * 100 // total
            if percent == last_percent:
                return
            last_percent = percent
            with self._lock:
                entry = next((j for j in self._jobs if j["id"] == job), None)
                if entry is not None:
                    entry["progress_percent"] = percent
                    entry["detail"] = f"Processed {processed} of {total} installations"
            self.jobsChanged.emit(self.get_jobs()["jobs"])

        try:
            counts = store_installs.record_new(should_cancel=self._cancel_flag(job), on_progress=progress)
        except AgentError as ex:
            self._job_finish(job, f"Could not ask the stores: {ex}", ok=False)
            return
        except Exception:  # noqa: BLE001 -- report failure in Activity
            logger.exception("Could not record installed store games")
            self._job_finish(job, "Could not record installed store games. See the Pythia log.", ok=False)
            return
        for failure in counts["failures"]:
            self._job_log(job, f"  could not record {failure['folder']}: {failure['message']}")
        summary = (
            f"{counts['found']} store game{'s' if counts['found'] != 1 else ''} found: {counts['recorded']} recorded, "
            f"{counts['already']} already in the library"
        )
        if counts["linked"]:
            summary += f", {counts['linked']} existing store links updated"
        if counts["failed"]:
            summary += f", {counts['failed']} failed"
        if counts["cancelled"]:
            summary = "Stopped: " + summary
        ok = not counts["failed"]
        try:
            self.refresh_games()
        except Exception:  # noqa: BLE001 -- report the completed writes even if the view cannot reload
            logger.exception("Could not refresh the library after the store scan")
            summary += ". Could not refresh the library. See the Pythia log."
            ok = False
        self._job_finish(job, summary, ok=ok, cancelled=counts["cancelled"])

    def _scan_worker(self, path_str: str, job: str, roms_only: bool = False):
        self._job_log(job, f"Scanning '{path_str}' ...")
        try:
            if roms_only:
                from pythia.retro import library as retro_library

                results = retro_library.import_root(Path(path_str).resolve(), self._cancel_flag(job))
            else:
                results = scanning.scan_library(path_str, should_cancel=self._cancel_flag(job))
        except library_roots.RootUnavailable as exc:
            # Not scanned at all: the games recorded there are unavailable, not deleted.
            self._job_finish(job, str(exc), ok=False)
            self.scanComplete.emit([])
            return False
        except OSError as exc:
            self._job_finish(job, f"Could not scan {path_str}: {exc}", ok=False)
            self.scanComplete.emit([])
            return False
        except Exception:  # noqa: BLE001 -- a plugin error must also finish the visible scan job
            logger.exception("Library scan failed for %s", path_str)
            self._job_finish(
                job, f"Could not finish scanning {path_str}. See the diagnostics log for details.", ok=False
            )
            self.scanComplete.emit([])
            return False
        missing = [r for r in results if r["status"] == "missing"]
        results = [r for r in results if r["status"] != "missing"]
        for r in results:
            game_path = r.get("game_path")
            if r["status"] == "ok":
                source = f"{game_path} -> " if game_path else ""
                self._job_log(job, f"  {source}game_id {r['game_id']}")
                if r.get("moved_from"):
                    self._job_log(job, f"  found again under a new name, was {r['moved_from']}")
            elif r["status"] == "skipped":
                self._job_log(job, f"  left out: {r['message']}")
            else:
                message = r["message"]
                source = f"{game_path}: " if game_path and game_path not in message else ""
                self._job_log(job, f"  error: {source}{message}")
        for r in missing:
            self._job_log(job, f"  missing: {r['message']}")
        refreshed = True
        try:
            self.refresh_games()
        except Exception:  # noqa: BLE001 -- the scan may already have recorded games
            logger.exception("Could not refresh the library after scanning %s", path_str)
            refreshed = False
        ok = sum(1 for r in results if r["status"] == "ok")
        skipped = sum(1 for r in results if r["status"] == "skipped")
        bad = len(results) - ok - skipped
        stopped = self._cancel_flag(job)()
        self._job_finish(
            job,
            ("Stopped: " if stopped else "")
            + f"{ok} game{'s' if ok != 1 else ''} found"
            + (f", {skipped} folder{'s' if skipped != 1 else ''} left out (ROMs or a launcher)" if skipped else "")
            + (f", {bad} could not be added" if bad else "")
            + (
                f", {len(missing)} recorded folder{'s' if len(missing) != 1 else ''} no longer there (kept)"
                if missing
                else ""
            )
            + (". Could not refresh the library. See the diagnostics log." if not refreshed else ""),
            ok=refreshed and (stopped or ok > 0 or bad == 0),
            cancelled=stopped,
        )
        self.scanComplete.emit(_jsonable(results))

        for r in results:
            if r["status"] == "ok" and r["candidates"]["suggested"]:
                self._queue_decision(_jsonable(scanning.decision_for(r)))
        return refreshed and bad == 0 and not stopped

    def _queue_decision(self, preview: dict, *, live: bool = False):
        path = preview["path"]
        with self._lock:
            if not live and self._live_decision_path == path:
                return
            self._decisions = [d for d in self._decisions if d.get("path") != path]
            self._decisions.append(preview)
            self._keep_decisions()
            if live:
                self._live_decision_path = path
        self._emit_intake()
        self.decisionNeeded.emit(preview)

    def _keep_decisions(self):
        """Writes the waiting decisions to disk; called with self._lock held."""
        from pythia import intake_store

        intake_store.save(_jsonable(list(self._decisions)))

    # ---- decision resolution ---------------------------------------------------
    def _ask_live(self, preview: dict, job_id: str):
        """Block the calling (background) thread until the UI resolves this decision."""
        with self._live_decision_lock:
            self._decision_event.clear()
            self._decision_result = None
            try:
                self._queue_decision(_jsonable(preview), live=True)
                with self._lock:
                    job = next((j for j in self._jobs if j["id"] == job_id), None)
                    if job is not None:
                        job["review_path"] = preview["path"]
                self.jobsChanged.emit(self.get_jobs()["jobs"])
                self._decision_event.wait()
                return self._decision_result
            finally:
                with self._lock:
                    self._live_decision_path = None
                    job = next((j for j in self._jobs if j["id"] == job_id), None)
                    if job is not None:
                        job.pop("review_path", None)
                self.jobsChanged.emit(self.get_jobs()["jobs"])

    @method("string", "any", returns="answer")
    @_guarded
    def resolveDecision(self, path_str: str, decision):
        from pythia.ipc import ui_contract

        decision = dict(decision) if decision else None
        with self._lock:
            pending = next((d for d in self._decisions if d.get("path") == path_str), None)
            if pending is None:
                return ui_contract.unavailable("This game no longer needs review.", slot="resolveDecision")
            live = self._live_decision_path == path_str
            self._decisions = [d for d in self._decisions if d.get("path") != path_str]
            self._keep_decisions()
        if live:
            self._decision_result = decision
            self._decision_event.set()
            self._emit_intake()
            return ui_contract.ok("resolveDecision")
        # No live onboard is waiting -- this is a post-scan review item, which the
        # scan already recorded as a new game (`recorded`, the game id it made).
        recorded = (decision or {}).pop("recorded_game_id", None) or pending.get("recorded_game_id")
        if scanning.keeps_scan_record(decision, recorded):
            self._emit_intake()
            self._record("info", "pythia", f"Kept {Path(path_str).name} as a new game", "resolveDecision")
            return ui_contract.ok("resolveDecision")
        job = self._job_start("onboard", f"Record {Path(path_str).name}", path_str)
        try:
            threading.Thread(
                target=self._reonboard_worker, args=(path_str, decision, job, recorded), daemon=True
            ).start()
        except RuntimeError:
            logger.exception("Could not start a game review")
            message = "Could not start applying this review. Try again."
            with self._lock:
                if not any(entry.get("path") == path_str for entry in self._decisions):
                    self._decisions.append(pending)
                    self._keep_decisions()
            self._job_finish(job, message, ok=False)
            self._emit_intake()
            return ui_contract.error(message, slot="resolveDecision", code="review-start-failed")
        self._emit_intake()
        return ui_contract.ok("resolveDecision")

    def _reonboard_worker(self, path_str, decision, job, recorded=None):
        try:
            result = scanning.resolve_decision(path_str, decision, recorded)
        except Exception:  # noqa: BLE001 -- the review job must end even when its worker fails
            logger.exception("Game review failed for %s", path_str)
            result = {"status": "error", "message": "Could not apply this review. See the Pythia log for details."}
        ok = result.get("status") == "ok"
        self._job_finish(
            job, f"Recorded {result.get('name') or Path(path_str).name}" if ok else result.get("message", ""), ok
        )
        self.onboardComplete.emit(_jsonable(result))
        self.refresh_games()

    # ---- download watching -----------------------------------------------------
    @method("string", "string", "string", returns="answer")
    @_guarded
    def start_watch_for(self, plugin_id: str, command_str: str, watch_dir_str: str):
        """start_watch for one downloader plugin: only that plugin's card and
        row say Watching (mytop-project/tracker#538 retest D4)."""
        return self.start_watch(command_str, watch_dir_str, plugin_id)

    @method("string", "string", returns="answer")
    @_guarded
    def start_watch(self, command_str: str, watch_dir_str: str, plugin_id: str = ""):
        """Launch `command_str` (a single executable path -- no argument splitting
        yet) and watch `watch_dir_str` for new files, emitting downloadDetected for
        each. See downloads.launch_and_watch; this doesn't move or import anything
        itself, that's a separate start_onboard() call once the user picks one.
        Nothing starts while manager mode is off (pythia.modes)."""
        from pythia import modes, path_check

        manager = modes.manager_mode()
        if not manager["on"] and "downloads" in manager["pages"]:
            self._record("warn", "pythia", "Not watching: manager mode is off", "start_watch")
            return self._unavailable("start_watch", "Turn on Manager mode in Settings to watch a download folder.")
        if plugin_id:
            from pythia.plugins.downloader import enabled_plugins

            if not any(plugin.id == plugin_id for plugin in enabled_plugins()):
                return {
                    "status": "error",
                    "message": "This downloader is unavailable. Enable it in Plugins or choose another downloader.",
                }
        watch_dir_str = desktop_open.local_path(watch_dir_str.strip())
        reason = path_check.check(watch_dir_str, "folder")
        if reason:
            return {"status": "error", "message": reason}
        command_str = desktop_open.local_path(command_str.strip())
        reason = path_check.check(command_str, "program")
        if reason:
            return {"status": "error", "message": reason}
        with self._watch_start_lock:
            with self._lock:
                watcher = self._watcher
                stop_event = self._watch_stop_event
                if (
                    watcher
                    and stop_event is not None
                    and not stop_event.is_set()
                    and watcher["folder"] == watch_dir_str
                    and watcher["program"] == command_str
                    and watcher["plugin"] == (plugin_id or None)
                ):
                    return {"status": "ok", "already_watching": True}
            return self._start_download_watcher(command_str, watch_dir_str, plugin_id)

    def _start_download_watcher(self, command_str: str, watch_dir_str: str, plugin_id: str):
        job = self._job_start(
            "watch", f"Watching {watch_dir_str}", f"Running {command_str}" if command_str else "", cancellable=True
        )
        with self._lock:
            stop_event = self._cancels[job]
        try:
            worker = threading.Thread(
                target=self._watch_worker, args=(command_str, watch_dir_str, stop_event, job), daemon=True
            )
            with self._lock:
                stopped_before_start = stop_event.is_set()
                if not stopped_before_start:
                    worker.start()
                    if self._watch_stop_event is not None:
                        self._watch_stop_event.set()
                    self._watch_stop_event = stop_event
                    self._watch_error = None
                    self._watcher = {
                        "program": command_str,
                        "folder": watch_dir_str,
                        "plugin": plugin_id or None,
                        "started_at": _now(),
                        "job": job,
                    }
        except RuntimeError:
            logger.exception("Could not start the download folder watch")
            message = "Could not start the folder watch. Try again."
            self._job_finish(job, message, ok=False)
            return {"status": "error", "message": message}
        if stopped_before_start:
            self._job_finish(job, "Folder watch cancelled before starting.", cancelled=True)
            return {"status": "error", "message": "The folder watch was cancelled before starting."}
        self._emit_intake()
        return {"status": "ok"}

    def _on_new_file(self, path: Path, stop_event: threading.Event):
        path_str = str(path)
        with self._lock:
            if self._watch_stop_event is not stop_event or stop_event.is_set():
                return
            if any(entry["path"] == path_str for entry in self._detected):
                return
            self._detected.insert(0, {"path": path_str, "at": _now()})
        self._emit_intake()
        self.downloadDetected.emit(path_str)

    def _watch_worker(self, command_str, watch_dir_str, stop_event, job):
        failure = None

        def detected(path: Path) -> None:
            self._on_new_file(path, stop_event)

        def read_error(unavailable: bool) -> None:
            with self._lock:
                if not self._watcher or self._watcher.get("job") != job or stop_event.is_set():
                    return
                self._watcher["folder_unavailable"] = unavailable
            self._emit_intake()

        try:
            if command_str:
                process = downloads.launch_and_watch(
                    [command_str],
                    Path(watch_dir_str),
                    detected,
                    stop_event=stop_event,
                    on_read_error=read_error,
                    create_folder=False,
                )
                if process is not None and not stop_event.is_set() and process.returncode not in (None, 0):
                    failure = f"{Path(command_str).name} exited with code {process.returncode}."
            else:
                downloads.watch(Path(watch_dir_str), detected, stop_event=stop_event, on_read_error=read_error)
        except OSError as e:
            failure = f"Could not watch '{watch_dir_str}': {e}"
            self._job_finish(job, failure, ok=False)
        except Exception:  # noqa: BLE001 -- end the visible job when the watcher fails
            logger.exception("Download folder watch failed for %s", watch_dir_str)
            failure = f"Could not watch '{watch_dir_str}'. Try starting the folder watch again."
            self._job_finish(job, failure, ok=False)
        else:
            stopped = stop_event.is_set()
            self._job_finish(
                job,
                failure or ("Stopped watching" if stopped else "Folder watch finished."),
                ok=failure is None,
                cancelled=stopped and failure is None,
            )
        finally:
            with self._lock:
                if self._watcher and self._watcher.get("job") == job:
                    self._watcher = None
                    self._watch_stop_event = None
                    self._watch_error = failure
            self._emit_intake()

    @method(returns="answer")
    @_guarded
    def stop_watch(self):
        return self._stop_watch()

    @method("string", returns="answer")
    @_guarded
    def stop_watch_if_current(self, watch_id: str):
        """Stop the folder watch identified by a Downloads snapshot."""
        return self._stop_watch(expected_job=watch_id)

    def _stop_watch(self, expected_job: str | None = None):
        with self._lock:
            stop_event = self._watch_stop_event
            if stop_event is None:
                return {"status": "ok", "already_stopped": True}
            watch_job = self._watcher.get("job") if self._watcher else None
            if expected_job is not None and expected_job != watch_job:
                return {
                    "status": "error",
                    "message": "The folder watch changed. Review the current watch and try again.",
                }
            if stop_event.is_set():
                return {"status": "ok"}
            job = next((j for j in self._jobs if j["id"] == watch_job and j["state"] == "running"), None)
            if job is not None:
                job["stopping"] = True
            stop_event.set()
        if job is not None:
            self.jobsChanged.emit(self.get_jobs()["jobs"])
        self._emit_intake()
        return {"status": "ok"}

    @method("string", returns="answer")
    @_guarded
    def forget_detected(self, path: str):
        with self._lock:
            remaining = [d for d in self._detected if d["path"] != path]
            if len(remaining) == len(self._detected):
                return {"status": "ok"}
            self._detected = remaining
        self._emit_intake()
        return {"status": "ok"}

    # ---- reconciliation ---------------------------------------------------------
    @method()
    def refresh_merge_candidates(self):
        threading.Thread(target=self._merge_candidates_worker, daemon=True).start()

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    def get_merge_candidates(self):
        pairs = reconciliation.find_merge_candidates()
        dismissed = set(json.loads(get_setting("dismissed_merge_groups") or "[]"))
        groups = _jsonable(reconciliation.merge_groups(pairs))
        return {
            "status": "ok",
            "has_dismissed_groups": bool(dismissed),
            "groups": [
                group
                for group in groups
                if self._merge_group_key(member["game_id"] for member in group["members"]) not in dismissed
            ],
        }

    @staticmethod
    def _merge_group_key(game_ids):
        return json.dumps(sorted(set(game_ids)), separators=(",", ":"))

    @method("any", returns="answer")
    @_guarded
    @_off_the_main_thread
    def dismiss_merge_group(self, game_ids):
        if not isinstance(game_ids, list) or any(not isinstance(value, str) or not value for value in game_ids):
            return {"status": "error", "message": "Choose game records to keep separate."}
        if len(set(game_ids)) < 2:
            return {"status": "error", "message": "Choose at least two different game records."}
        key = self._merge_group_key(game_ids)
        with self._lock:
            dismissed = set(json.loads(get_setting("dismissed_merge_groups") or "[]"))
            dismissed.add(key)
            set_setting("dismissed_merge_groups", json.dumps(sorted(dismissed)))
        return {"status": "ok"}

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    def restore_dismissed_merge_groups(self):
        with self._lock:
            set_setting("dismissed_merge_groups", "[]")
        return {"status": "ok"}

    def _merge_candidates_worker(self):
        try:
            candidates = reconciliation.find_merge_candidates()
        except Exception as exc:  # noqa: BLE001 -- reported to the page, not swallowed
            self._record("error", "python", f"refresh_merge_candidates failed: {exc}", "refresh_merge_candidates")
            self.mergeCandidatesReady.emit({"status": "error", "message": str(exc)})
            return
        self.mergeCandidatesReady.emit(_jsonable(candidates))

    @method("string", "string", returns="answer")
    @_guarded
    def merge_games(self, surviving_id: str, retired_id: str):
        if not surviving_id or not retired_id or surviving_id == retired_id:
            return {"status": "error", "message": "Choose two different game records to combine."}
        return self._start_merge_job(
            "Fold two records into one",
            f"{retired_id} into {surviving_id}",
            self._merge_worker,
            surviving_id,
            retired_id,
        )

    def _merge_worker(self, surviving_id, retired_id, job):
        try:
            result = reconciliation.merge(surviving_id, retired_id)
            self.refresh_games()
        except Exception:  # noqa: BLE001 -- a worker failure must end the visible job
            logger.exception("Could not complete the game record merge")
            result = {"status": "error", "message": "Could not complete the merge. See the Pythia log for details."}
        ok = result.get("status") == "ok"
        self._job_finish(job, "Folded" if ok else result.get("message", ""), ok)
        self.mergeComplete.emit(_jsonable(result))

    @method("string", "any", returns="answer")
    @_guarded
    def merge_cluster(self, surviving_id: str, retired_ids):
        """Folds every record of a Reconciliation cluster into one, one after
        another in one job (UX review A16: "Combine as versions")."""
        retired = list(dict.fromkeys(r for r in retired_ids or [] if isinstance(r, str) and r and r != surviving_id))
        if not surviving_id or not retired:
            return {"status": "error", "message": "Choose at least two different records to combine."}
        return self._start_merge_job(
            f"Combine {len(retired) + 1} records",
            f"into {surviving_id}",
            self._merge_cluster_worker,
            surviving_id,
            retired,
            cancellable=True,
        )

    def _start_merge_job(self, title, detail, worker, *args, cancellable=False):
        if not self._merge_lock.acquire(blocking=False):
            return {"status": "error", "message": "A merge is already running. See Activity for progress."}

        def run():
            try:
                worker(*args, job)
            finally:
                self._merge_lock.release()

        started = False
        try:
            job = self._job_start("merge", title, detail, cancellable=cancellable)
            try:
                threading.Thread(target=run, daemon=True).start()
                started = True
            except RuntimeError:
                logger.exception("Could not start combining game records")
                message = "Could not start combining the records. Try again."
                self._job_finish(job, message, ok=False)
                self.mergeComplete.emit({"status": "error", "message": message})
                return {"status": "error", "message": message}
        finally:
            if not started:
                self._merge_lock.release()
        return {"status": "ok", "job": job}

    def _merge_cluster_worker(self, surviving_id, retired, job):
        failed = []
        stop = self._cancel_flag(job)
        attempted = 0
        last_percent = 0
        for retired_id in retired:
            if stop():
                break
            attempted += 1
            try:
                result = reconciliation.merge(surviving_id, retired_id)
            except Exception:  # noqa: BLE001 -- report this record and continue the selected group
                logger.exception("Could not combine game record %s", retired_id)
                result = {"status": "error", "message": f"Could not combine {retired_id}. See the Pythia log."}
            if result.get("status") != "ok":
                failed.append(result.get("message", retired_id))
                self._job_log(job, f"not folded {retired_id}: {result.get('message')}")
            percent = attempted * 100 // len(retired)
            if percent != last_percent:
                last_percent = percent
                with self._lock:
                    entry = next((j for j in self._jobs if j["id"] == job), None)
                    if entry is not None:
                        entry["progress_percent"] = percent
                        entry["detail"] = f"Processed {attempted} of {len(retired)} records"
                self.jobsChanged.emit(self.get_jobs()["jobs"])
        done = attempted - len(failed)
        skipped = len(retired) - attempted
        parts = [f"Combined {done} of {len(retired)} selected records into the record you kept."]
        if failed:
            parts.append(f"{len(failed)} could not be combined. See the job log.")
        if skipped:
            parts.append(f"{skipped} were skipped when the merge stopped.")
        try:
            self.refresh_games()
        except Exception:  # noqa: BLE001 -- the job must finish even when the view cannot reload
            logger.exception("Could not refresh the library after combining records")
            parts.append("Could not refresh the library. See the Pythia log.")
            failed.append(parts[-1])
        self._job_finish(job, " ".join(parts), not failed, cancelled=skipped > 0)
        self.mergeComplete.emit({"status": "ok" if not failed else "error", "message": "; ".join(failed)})

    # ---- notes ------------------------------------------------------------------
    @method("string", "string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def save_notes(self, game_id: str, text: str):
        """Update this system's own entry for `game_id`'s free-text notes field
        (part of the schema since Milestone 3). No-op if this system doesn't own
        that game_id -- notes are per-system-written, same as everything else."""
        uuid = get_system_uuid()
        for entry in datadir.list_all_entries():
            if entry.get("system_uuid") == uuid and entry.get("game_id") == game_id:
                entry["notes"] = text
                games_db.save_entry_and_sync_cache(entry)
                self.refresh_games()
                return {"status": "ok"}
        return {
            "status": "error",
            "message": "This computer has no record of that game, so notes cannot be saved here.",
        }

    @method("string", "boolean", returns="answer")
    @_guarded
    def set_favourite(self, game_id: str, on: bool):
        """Marks a game the person's favourite, or not. It is the person's, so it
        reaches every computer sharing the library and every paired handheld
        (pythia.favourites); the newest mark wins wherever it was made."""
        from pythia import favourites

        result = favourites.set_favourite(game_id, on)
        self.refresh_games()
        return result

    @method("string", "string", returns="answer")
    @_guarded
    def set_current_version(self, game_id: str, version: str):
        """ "Set as current" (UX review A13): the version this computer treats as
        the game's current one, shown on rows and the hero instead of the
        latest installed, and the answer when versions cannot be ordered. An
        empty ``version`` clears it. Recorded in the entry's history."""
        uuid = get_system_uuid()
        for entry in datadir.list_all_entries():
            if entry.get("system_uuid") == uuid and entry.get("game_id") == game_id:
                labels = [g.get("version") or "" for g in entry.get("versions") or []]
                if version and version not in labels:
                    return {"status": "error", "message": f"{version} is not one of this game's versions here."}
                if version:
                    entry["current_version"] = version
                else:
                    entry.pop("current_version", None)
                datadir.add_timeline_event(entry, "current_set", version or "cleared")
                games_db.save_entry_and_sync_cache(entry)
                self.refresh_games()
                return {"status": "ok", "current": version or None}
        return {"status": "error", "message": "This computer has no record of that game."}

    # ---- a folder's kind and language (UX review A14) --------------------------
    @method(returns="answer")
    @_guarded
    def get_folder_vocabulary(self):
        """The kinds a folder can be and the languages Pythia names, for the
        Versions section's choices and its folder names."""
        return {"status": "ok", "kinds": list(datadir.KINDS), "languages": dict(datadir.LANGUAGE_NAMES)}

    def _edit_variant(self, game_id: str, path: str, change) -> dict:
        uuid = get_system_uuid()
        for entry in datadir.list_all_entries():
            if entry.get("system_uuid") != uuid or entry.get("game_id") != game_id:
                continue
            for group in entry.get("versions") or []:
                for variant in group.get("variants") or []:
                    if variant.get("path") == path:
                        message = change(entry, group, variant)
                        if message:
                            return {"status": "error", "message": message}
                        games_db.save_entry_and_sync_cache(entry)
                        self.refresh_games()
                        return {"status": "ok"}
            return {"status": "error", "message": "That folder is not one of this game's folders here."}
        return {"status": "error", "message": "This computer has no record of that game."}

    @method("string", "string", "string", "string", returns="answer")
    @_guarded
    def set_variant_details(self, game_id: str, path: str, kind: str, language: str):
        """A folder's kind (game, mod, patch or translation) and language, as the
        person sets them; a rescan keeps them. An empty kind leaves the current detection in place.
        A language of "unchanged" leaves the saved language in place."""

        def change(entry, group, variant):
            if kind and kind not in datadir.KINDS:
                return f"Kind is one of {', '.join(datadir.KINDS)}."
            if language and language not in datadir.LANGUAGE_NAMES and language not in ("mtl", "unchanged"):
                return f"Pythia does not know the language {language!r}."
            if kind:
                variant["kind"] = kind
                variant["kind_set_by_person"] = True
            if language != "unchanged":
                variant["language"] = language or None
            current_kind = variant.get("kind") or "game"
            current_language = variant.get("language") or "no language"
            datadir.add_timeline_event(entry, "folder_described", f"{path}: {current_kind}, {current_language}")
            return None

        return self._edit_variant(game_id, path, change)

    @method("string", "string", "string", returns="answer")
    @_guarded
    def link_variant_to_version(self, game_id: str, path: str, base_version: str):
        """Links a translation, patch or mod folder to the version it applies to
        (one action); an empty ``base_version`` unlinks it."""

        def change(entry, group, variant):
            labels = [g.get("version") or "" for g in entry.get("versions") or []]
            if base_version and base_version not in labels:
                return f"{base_version} is not one of this game's versions here."
            if base_version:
                variant["base_version"] = base_version
            else:
                variant.pop("base_version", None)
            datadir.add_timeline_event(entry, "folder_linked", f"{path} -> {base_version or 'unlinked'}")
            return None

        return self._edit_variant(game_id, path, change)

    # ---- store links on a game or a folder (pythia.store_links; UX review A15) ---
    def _edit_links(self, game_id: str, path: str, change) -> dict:
        """``change(holder, entry)`` on the game's entry (``path`` empty) or on its folder at ``path``."""
        uuid = get_system_uuid()
        for entry in datadir.list_all_entries():
            if entry.get("system_uuid") != uuid or entry.get("game_id") != game_id:
                continue
            holder: dict | None = entry
            if path:
                holder = next(
                    (v for g in entry.get("versions") or [] for v in g.get("variants") or [] if v.get("path") == path),
                    None,
                )
                if holder is None:
                    return {"status": "error", "message": "That folder is not one of this game's folders here."}
            result = change(holder, entry)
            if result.get("status") == "ok":
                games_db.save_entry_and_sync_cache(entry)
                self.refresh_games()
            return result
        return {"status": "error", "message": "This computer has no record of that game."}

    @method("string", "string", "string", returns="answer")
    @_guarded
    def set_store_link(self, game_id: str, path: str, text: str):
        """Records a pasted store link or id on the game (``path`` empty) or on
        one folder. ``link`` says the store and whether Pythia checks it for
        updates (only F95zone does yet)."""
        from pythia import store_links

        try:
            link = store_links.parse(text)
        except store_links.LinkError as ex:
            return {"status": "error", "message": str(ex)}

        def change(holder, entry):
            store_links.put(holder, link)
            datadir.add_timeline_event(entry, "store_linked", f"{path or 'game'}: {link['platform']} {link['id']}")
            return {"status": "ok", "link": store_links.describe(link)}

        return self._edit_links(game_id, path, change)

    @method("string", "string", "string", returns="answer")
    @_guarded
    def remove_store_link(self, game_id: str, path: str, platform: str):
        from pythia import store_links

        def change(holder, entry):
            if not store_links.remove(holder, platform):
                return {"status": "error", "message": f"No {platform} link there."}
            datadir.add_timeline_event(entry, "store_unlinked", f"{path or 'game'}: {platform}")
            return {"status": "ok"}

        return self._edit_links(game_id, path, change)

    @method(returns="answer")
    @_guarded
    def describe_store_links(self):
        """Store names and which stores have an update check, for the page."""
        from pythia import store_links

        return {"status": "ok", "stores": store_links.STORE_NAMES, "update_checks": sorted(store_links.UPDATE_CHECKS)}

    @method(returns="answer")
    @_guarded
    def read_clipboard(self):
        """The clipboard's text, for "Paste link"."""
        if self._read_clipboard is None:
            return self._unavailable("read_clipboard", "Clipboard access belongs to the desktop frontend.")
        return {"status": "ok", "text": self._read_clipboard()}

    # 2026-08-04, Lutris-base port: the old direct-launch variant flag (set_variant_
    # direct) isn't ported -- Lutris's own "linux" runner already covers "just run
    # this executable directly, no compatibility layer needed" (see
    # pythia/runners/linux.py), so there's no reason to keep a second, narrower
    # mechanism for the same thing.

    # ---- settings -----------------------------------------------------------
    # Real backing for both front ends' Settings screens (2026-08-03 -- big-picture
    # had none at all until this point; desktop already talks to these modules
    # directly since it's plain QtWidgets/Python, but QML's only bridge to Python is
    # this `backend` context object, so these slots exist specifically for it).
    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    def get_system_info(self):
        from pythia.identity import app_data_dir

        this_uuid = get_system_uuid()
        others: dict = {}
        for entry in datadir.list_all_entries():
            uuid = entry.get("system_uuid")
            if uuid and uuid != this_uuid:
                others[uuid] = others.get(uuid, 0) + 1
        return _jsonable(
            {
                "status": "ok",
                "system_uuid": this_uuid,
                "sync_folder": str(datadir.datadir_path()),
                "app_data_folder": str(app_data_dir()),
                "other_systems": [{"uuid": u, "count": c} for u, c in others.items()],
            }
        )

    @method(returns="answer")
    @_guarded
    def get_downloader_plugins(self):
        from pythia.plugins import DownloaderPlugin
        from pythia.plugins.registry import all_plugins, filter_enabled

        registered = all_plugins()
        downloaders = [p for p in registered if isinstance(p, DownloaderPlugin)]
        enabled = {id(p) for p in filter_enabled(downloaders, registered)}
        return _jsonable(
            [
                {
                    "id": p.id,
                    "display_name": p.display_name,
                    "enabled": id(p) in enabled,
                    # Whether the plugin can fetch without opening its own window.
                    "headless": type(p).get_download_info is not DownloaderPlugin.get_download_info,
                    "platforms": list(p.platforms),
                }
                for p in downloaders
            ]
        )

    @method(returns="answer")
    @_guarded
    def get_all_plugins(self):
        """Every registered plugin, every category -- real inventory (2026-08-03),
        for the "Plugins" page in any front end. `origin` distinguishes built-in
        from third-party (pip entry-point or drop-in folder), matching the
        registry's own three discovery paths rather than guessing."""
        from pythia.plugins import LibraryPlugin
        from pythia.plugins.registry import (
            all_plugins,
            categories_of,
            discover_external,
            discover_folder_plugins,
            filter_enabled,
            identity_counts,
        )

        external_instances = {id(p) for p in discover_external()}
        folder_instances = {id(p) for p in discover_folder_plugins()}
        registered = all_plugins()
        counts = identity_counts(registered)
        enabled = {id(p) for p in filter_enabled(registered, registered)}

        def origin(plugin) -> str:
            if id(plugin) in folder_instances:
                return "Drop-in folder"
            if id(plugin) in external_instances:
                return "Python package"
            return "Built-in"

        return _jsonable(
            [
                {
                    "id": p.id,
                    "display_name": p.display_name,
                    "categories": categories_of(p),
                    "version": p.version,
                    "author": p.author,
                    "enabled": id(p) in enabled,
                    "origin": origin(p),
                    "identity_conflict": not p.id or counts[p.id] != 1,
                    **(
                        {
                            "source_capabilities": {
                                "local_discovery": (
                                    type(p).discover_installed is not LibraryPlugin.discover_installed
                                    or type(p).is_root is not LibraryPlugin.is_root
                                    or type(p).shortcut_roots is not LibraryPlugin.shortcut_roots
                                ),
                                "account": bool(p.credential_fields or p.browser_connect),
                            }
                        }
                        if isinstance(p, LibraryPlugin)
                        else {}
                    ),
                }
                for p in sorted(registered, key=lambda p: p.display_name)
            ]
        )

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def get_capabilities(self, category: str):
        """The plugins of one category with that category's own real state: a game
        source's account, a launcher's presence on this computer, an engine
        plugin's tooling. A plugin whose check raises is listed with the reason
        instead of taking the page down."""
        from pythia.plugins import DownloaderPlugin, EnginePlugin, LibraryPlugin, ManagerPlugin
        from pythia.plugins.context import PluginContext
        from pythia.plugins.registry import CATEGORY_CLASSES, all_plugins, filter_enabled, identity_counts

        if category not in CATEGORY_CLASSES:
            return {"status": "error", "message": f"Unknown plugin category '{category}'."}
        registered = all_plugins()
        counts = identity_counts(registered)
        category_plugins = [p for p in registered if isinstance(p, CATEGORY_CLASSES[category])]
        enabled = {id(p) for p in filter_enabled(category_plugins, registered)}
        ctx = PluginContext(log=self._log)
        out = []
        for p in sorted(category_plugins, key=lambda p: p.display_name):
            item = {
                "id": p.id,
                "display_name": p.display_name,
                "version": p.version,
                "enabled": id(p) in enabled,
                "state": {},
            }
            if not p.id or counts.get(p.id) != 1:
                item["state"] = {"unknown": "This plugin identity is missing or ambiguous."}
                out.append(item)
                continue
            try:
                if category == "library" and isinstance(p, LibraryPlugin):
                    item["state"] = {
                        "has_account": bool(p.credential_fields or p.browser_connect),
                        "connected": p.is_connected() if (p.credential_fields or p.browser_connect) else None,
                        "update_facets": list(p.update_facets),
                    }
                elif category == "manager" and isinstance(p, ManagerPlugin):
                    item["state"] = {"available": bool(p.is_available(ctx)), "sources": list(p.compatible_sources)}
                elif category == "engine" and isinstance(p, EnginePlugin):
                    caps = p.capabilities(ctx)
                    item["state"] = {"installed": caps.get("installed"), "tool_version": caps.get("version")}
                elif category == "downloader" and isinstance(p, DownloaderPlugin):
                    item["state"] = {
                        "watching": downloads.downloader_watching(self._watcher, p.id),
                        "platforms": list(p.platforms),
                    }
            except NotImplementedError:
                item["state"] = {"unknown": "This plugin does not report its state."}
            except Exception as exc:  # noqa: BLE001 -- one plugin's failure is that row's state
                self._record(
                    "warn", "python", f"get_capabilities({category}): {p.id} failed: {exc}", "get_capabilities"
                )
                item["state"] = {"error": str(exc)}
            out.append(item)
        return _jsonable({"status": "ok", "category": category, "plugins": out})

    @method("string", "boolean", returns="answer")
    @_guarded
    def set_plugin_enabled(self, plugin_id: str, enabled: bool):
        from pythia.plugins.registry import all_plugins, get_enabled_plugin_ids, identity_counts, set_enabled_plugin_ids

        # This is an application feature setting, not a sandbox grant. A duplicate
        # registered ID cannot authorize a change to either installed instance.
        registered = identity_counts(all_plugins())
        if not plugin_id or registered.get(plugin_id) != 1:
            return {"status": "unavailable", "message": "This plugin identity is missing or ambiguous."}
        if type(enabled) is not bool:
            return {"status": "error", "message": "Expected a plugin enablement choice."}
        with self._plugin_enable_lock:
            allowed = get_enabled_plugin_ids()
            current = set(allowed) if allowed is not None else set(registered)
            if enabled:
                current.add(plugin_id)
            else:
                current.discard(plugin_id)
                # The historical registry interprets an empty list as unrestricted.
                # Do not report a disable that would actually turn everything on.
                if not any(pid and registered.get(pid) == 1 for pid in current):
                    return {"status": "unavailable", "message": "This build cannot disable its last enabled plugin."}
            set_enabled_plugin_ids(sorted(current))
        from pythia.plugins.library import f95_plugin, steam_plugin

        if plugin_id in (f95_plugin.id, steam_plugin.id):
            try:
                self.refresh_games()
            except Exception:
                logger.exception("Could not refresh update actions after provider enablement changed")
        return {"status": "ok"}

    @method(returns="answer")
    @_guarded
    def get_account_plugins(self):
        """Every LibraryPlugin declaring credential_fields (PluginMeta's generic
        secret-storage schema) -- same generic, zero-hardcoding pattern desktop's
        Settings Accounts section uses."""
        from pythia import credentials
        from pythia.plugins import library as library_plugins
        from pythia.plugins.registry import filter_enabled

        libraries, registered = account_metadata.registered_libraries()
        enabled = filter_enabled(libraries, registered)
        registrations = account_metadata.account_registrations(libraries, registered)
        copies = credentials.describe_credential_copies(
            {
                pid: tuple(field["key"] for field in account_metadata.credential_fields(plugin))
                for pid, plugin in registrations
                if plugin is not None
            }
        )
        rows = []
        for pid, plugin in registrations:
            connected = None
            if plugin is not None:
                try:
                    connected = plugin.is_connected()
                except Exception:  # noqa: BLE001 -- provider errors may contain credentials
                    logger.warning("Could not check account status for %s", pid)
            rows.append(
                account_metadata.account_row(
                    pid,
                    plugin,
                    copies.get(pid),
                    connected,
                    bulk_sync=account_metadata.provider_enabled(plugin, enabled),
                    provider_managed=library_plugins.egs_plugin,
                    pythia_synced=(
                        library_plugins.steam_plugin,
                        library_plugins.gog_plugin,
                        library_plugins.itch_plugin,
                    ),
                )
            )
        return _jsonable(rows)

    @method("string", returns="answer")
    @_guarded
    def open_account_login(self, plugin_id: str):
        """Opens a store's own sign-in page in the person's browser (GOG, Epic;
        mytop-project/tracker#630): they sign in there, then paste back what it shows."""

        plugin = account_metadata.registered_account_provider(plugin_id)
        if plugin is None or account_metadata.browser_prompt(plugin) is None:
            return {"status": "error", "message": f"{plugin_id} does not sign in through a browser."}
        if not desktop_open.open_web(plugin.browser_login_url()):
            return {"status": "error", "message": "The browser did not open.", "url": plugin.browser_login_url()}
        return {"status": "ok", "url": plugin.browser_login_url()}

    @method("string", "string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def finish_account_connect(self, plugin_id: str, pasted: str):
        """Finishes a store's browser sign-in with what the person pasted."""

        plugin = account_metadata.registered_account_provider(plugin_id)
        if plugin is None or account_metadata.browser_prompt(plugin) is None:
            return {"status": "error", "message": f"{plugin_id} does not sign in through a browser."}
        if not plugin.connect_with(pasted):
            return {
                "status": "error",
                "message": f"That was not what {plugin.display_name}'s page shows after signing in, "
                f"or {plugin.display_name} refused it. Paste {plugin.browser_connect['paste']}.",
            }
        return {"status": "ok"}

    @method("string", "string", "string", returns="answer")
    @_guarded
    def set_account_credential(self, plugin_id: str, key: str, value: str):
        plugin = account_metadata.registered_account_provider(plugin_id)
        if plugin is None or plugin.browser_connect:
            return {"status": "error", "message": "This account has no manual credential field available."}
        if key not in {field["key"] for field in account_metadata.credential_fields(plugin)}:
            return {"status": "error", "message": "This credential field is not declared."}
        plugin.set_credential(key, value)
        return {"status": "ok"}

    @method("string", returns="answer")
    @_guarded
    def clear_local_account_credentials(self, plugin_id: str):
        """Remove this system's stored values for the account."""
        from pythia import credentials

        plugin = account_metadata.registered_account_provider(plugin_id)
        if plugin is None:
            return {"status": "error", "message": "This game source has no unambiguous account settings."}
        fields = {plugin_id: tuple(field["key"] for field in account_metadata.credential_fields(plugin))}
        with self._lock:
            if plugin_id in self._syncing_accounts:
                return {
                    "status": "error",
                    "message": "Wait for the account sync to finish before clearing credentials.",
                }
            before = credentials.describe_credential_copies(fields)[plugin_id]["local_copy"]
            if before is None:
                return {"status": "error", "message": "Could not read this computer's saved credential copy."}
            if before:
                credentials.clear_local_credentials(plugin_id)
            after = credentials.describe_credential_copies(fields)[plugin_id]["local_copy"]
            if after is not False:
                return {"status": "error", "message": "Could not confirm the local copy is gone."}
        return {
            "status": "ok",
            "message": "No local saved copy remains. Synced copies or provider sessions may still exist.",
        }

    @method("string", returns="answer")
    @_guarded
    def sync_account(self, plugin_id: str):
        from pythia.plugins import library as library_plugins

        plugin = account_metadata.registered_library_provider(plugin_id)
        if plugin is None:
            return {"status": "error", "message": "This game source identity is unavailable or ambiguous."}
        if not account_metadata.provider_enabled(plugin, library_plugins.enabled_plugins()):
            return {"status": "error", "message": "This game source is disabled. Turn it on before syncing."}
        if not plugin.is_connected():
            return {"status": "error", "message": f"Connect {plugin.display_name} before syncing its library."}
        started = self._start_account_sync(plugin_id, plugin)
        return {"status": "ok", "already_syncing": not started}

    def _start_account_sync(self, plugin_id: str, expected_provider) -> bool:
        with self._lock:
            if plugin_id in self._syncing_accounts:
                return False
            self._syncing_accounts.add(plugin_id)

        def work(job_id: str):
            try:
                self._sync_account_worker(plugin_id, job_id, expected_provider)
            finally:
                with self._lock:
                    self._syncing_accounts.discard(plugin_id)

        job = None
        try:
            job = self._job_start(
                f"sync:{plugin_id}",
                f"Sync {plugin_id}",
                "Owned games",
                cancellable=True,
                retry=lambda: self.sync_account(plugin_id),
            )
            threading.Thread(target=work, args=(job,), daemon=True).start()
        except Exception as exc:  # noqa: BLE001 -- release the reservation if startup fails
            message = "Could not start account sync. Try again."
            with self._lock:
                self._syncing_accounts.discard(plugin_id)
            if job is not None:
                self._job_finish(job, message, ok=False)
            raise RuntimeError(message) from exc
        return True

    def _sync_account_worker(self, plugin_id: str, job: str, expected_provider):
        try:
            from pythia.plugins import library as library_plugins

            plugin = account_metadata.registered_library_provider(plugin_id)
            if plugin is None or plugin is not expected_provider:
                result = {"status": "error", "message": "The game source changed before syncing. Try again."}
            elif not account_metadata.provider_enabled(plugin, library_plugins.enabled_plugins()):
                # Recheck after queueing; a running sync still has its own cancellation action.
                result = {"status": "error", "message": "The game source was disabled before syncing."}
            else:
                result = onboarding.sync_owned(plugin, should_cancel=self._cancel_flag(job))
        except Exception:  # noqa: BLE001 -- provider exceptions may contain credential-bearing URLs
            logger.warning("sync_account(%s) failed", plugin_id)
            result = {"status": "error", "message": "Could not sync this account. Check the connection and try again."}
        ok = result.get("status") == "ok"
        self._job_finish(
            job,
            f"{result.get('linked', 0)} linked, {result.get('created', 0)} new" if ok else result.get("message", ""),
            ok,
            cancelled=bool(result.get("cancelled")),
        )
        try:
            self.refresh_games()
        except Exception:  # noqa: BLE001 -- the sync result is already recorded
            logger.exception("Could not refresh the library after syncing %s", plugin_id)
        self.accountSyncComplete.emit(plugin_id, _jsonable(result))

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    def sync_all_accounts(self):
        """Library > Refresh all sources: every connected game source, one job each.
        Zero connected sources is a real answer, not an error."""
        from pythia.plugins.registry import filter_enabled, get_enabled_plugin_ids

        started = []
        failed = []
        already_syncing = []
        libraries, registered = account_metadata.registered_libraries()
        enabled = filter_enabled(libraries, registered)
        allowed = get_enabled_plugin_ids()
        for pid, plugin in account_metadata.account_registrations(libraries, registered):
            if allowed is not None and pid not in allowed:
                continue
            if plugin is None or not account_metadata.provider_enabled(plugin, enabled):
                failed.append(pid)
                continue
            try:
                if not plugin.is_connected():
                    continue
                if self._start_account_sync(pid, plugin):
                    started.append(pid)
                else:
                    already_syncing.append(pid)
            except Exception:  # noqa: BLE001 -- one source must not prevent the others; exception can contain secrets
                logger.warning("Could not start account sync for %s", pid)
                failed.append(pid)
        return {"status": "ok", "started": started, "failed": failed, "already_syncing": already_syncing}

    @method("string")
    def import_f95(self, db_path: str):
        """One-shot F95Checker db.sqlite3 import (see plugins/library/f95.py) --
        previously CLI-only (`pythia f95-import`), never reachable from the
        desktop UI at all until now. Reuses accountSyncComplete since the
        result shape (linked/created/status) is identical to a real account
        sync's, even though F95's import isn't an ongoing sync."""
        job = self._job_start(
            "sync:f95", "Import from F95Checker", db_path, cancellable=True, retry=lambda: self.import_f95(db_path)
        )
        threading.Thread(target=self._import_f95_worker, args=(db_path, job), daemon=True).start()

    def _import_f95_worker(self, db_path: str, job: str):
        from pythia.plugins.library import f95 as f95_module
        from pythia.plugins.library.f95 import plugin as f95_plugin

        if db_path:
            f95_module.set_db_path(db_path)
        try:
            result = onboarding.sync_owned(f95_plugin, should_cancel=self._cancel_flag(job))
        except Exception as exc:  # noqa: BLE001
            self._record("error", "python", f"import_f95 failed: {exc}", "import_f95")
            logger.exception("import_f95 failed")
            result = {"status": "error", "message": str(exc)}
        self.refresh_games()
        ok = result.get("status") == "ok"
        self._job_finish(
            job,
            f"{result.get('linked', 0)} linked, {result.get('created', 0)} new" if ok else result.get("message", ""),
            ok,
        )
        self.accountSyncComplete.emit(f95_plugin.id, _jsonable(result))

    @method(returns="answer")
    @_guarded
    def check_updates(self):
        """Check source updates: F95zone remotely and Steam's local installed manifests."""
        if not self._update_check_lock.acquire(blocking=False):
            return {"status": "error", "message": "An update check is already running. See Activity for progress."}
        started = False
        try:
            job = self._job_start(
                "updates",
                "Check for updates",
                "F95zone and local Steam installations",
                cancellable=True,
                retry=self.check_updates,
            )
            try:
                threading.Thread(target=self._check_updates_worker, args=(job,), daemon=True).start()
                started = True
            except RuntimeError:
                logger.exception("Could not start checking for updates")
                message = "Could not start the update check. Try again."
                self._job_finish(job, message, ok=False)
                return {"status": "error", "message": message}
        finally:
            if not started:
                self._update_check_lock.release()
        return {"status": "ok", "job": job}

    def _check_updates_worker(self, job: str):
        try:
            self._run_update_check(job)
        finally:
            self._update_check_lock.release()

    def _run_update_check(self, job: str):
        from pythia.plugins.library import native_update_providers

        try:

            def log(line):
                self._job_log(job, line)

            should_cancel = self._cancel_flag(job)
            result: _LibraryUpdateCheck = {"checked": 0, "updated": 0, "errors": [], "cancelled": bool(should_cancel())}
            for provider in native_update_providers():
                if should_cancel():
                    result["cancelled"] = True
                    break
                checked = provider.check_library_updates(log=log, should_cancel=should_cancel)
                result["checked"] += checked.get("checked", 0)
                result["updated"] += checked.get("updated", 0)
                result["errors"].extend(checked.get("errors") or [])
                if checked.get("cancelled") or should_cancel():
                    result["cancelled"] = True
                    break
        except Exception as exc:  # noqa: BLE001
            self._record("error", "python", f"check_updates failed: {exc}", "check_updates")
            logger.exception("check_updates failed")
            self._job_finish(job, str(exc), ok=False)
            self.updateCheckComplete.emit({"status": "error", "message": str(exc)})
            return
        errors = result.get("errors") or []
        for error in errors:
            self._job_log(job, f"Update check failed: {error}")
        summary = f"{result.get('checked', 0)} checked, {result.get('updated', 0)} with an update"
        if errors:
            summary += f", {len(errors)} failed. See the job log."
        if result.get("cancelled"):
            summary = "Stopped: " + summary
        ok = not errors
        try:
            self.refresh_games()
        except Exception:  # noqa: BLE001 -- retain the recorded check results
            logger.exception("Could not refresh the library after checking for updates")
            summary += ". Could not refresh the library. See the Pythia log."
            ok = False
        self._job_finish(job, summary, ok=ok, cancelled=bool(result.get("cancelled")))
        self.updateCheckComplete.emit(_jsonable({"status": "ok" if ok else "error", "message": summary, **result}))

    @method(returns="string")
    def get_system_uuid(self) -> str:
        return get_system_uuid()

    @method(returns="string")
    def get_ui_mode(self) -> str:
        return get_setting("ui_mode") or ""

    @method("string")
    def set_ui_mode(self, mode: str):
        set_setting("ui_mode", mode)

    # ---- Start in (pythia.start_shell; UX review A8) --------------------------
    @method(returns="answer")
    @_guarded
    def get_start(self):
        """``start_in`` (auto, desktop, handheld or last), ``shell`` (the one to
        start in now) and ``device`` (whether this is a handheld, and its
        maker and model)."""
        from pythia import start_shell

        device = start_shell.detect()
        return {
            "status": "ok",
            "start_in": start_shell.start_in(),
            "shell": start_shell.initial_shell(device),
            "device": device,
        }

    @method("string", returns="answer")
    @_guarded
    def set_start_in(self, value: str):
        from pythia import start_shell

        start_shell.set_start_in(value)
        return {"status": "ok", "start_in": value}

    @method("string", returns="answer")
    @_guarded
    def remember_shell(self, shell: str):
        """A confirmed, deliberate switch of shell (A4), what "Remember last" starts in."""
        from pythia import start_shell

        start_shell.remember(shell)
        return {"status": "ok"}

    # ---- the game page's primary slot (pythia.play; UX review A12) -------------
    def _entries_of(self, game_id: str) -> list[dict] | None:
        """The game's records as the library already holds them (refresh_games),
        or None to read them from disk."""
        with self._lock:
            game = next((g for g in self._games if g.get("game_id") == game_id), None)
        return list(game["entries"]) if game else None

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetPlayStateResult)
    def get_play_state(self, game_id: str):
        """Play, Install or Update for the game page's primary slot, each with
        whether it can run and why not, and the game's store page."""
        from pythia import play

        state = play.state(game_id, self._entries_of(game_id))
        primary = state.get("primary")
        if primary and primary.get("action") == "play":
            if running.TRACKER.is_running(game_id):
                state["primary"] = {**primary, "enabled": False, "running": True, "reason": _GAME_ALREADY_RUNNING}
            else:
                steam_url = play.steam_launch_url(primary["appid"]) if primary.get("via") == "steam" else None
                with self._lock:
                    launching = game_id in self._launching_games
                    now = monotonic()
                    steam_starting = steam_url is not None and any(
                        uri == steam_url and until > now for uri, until in self._steam_launch_until.values()
                    )
                if launching or steam_starting:
                    reason = "Steam is still starting this game." if steam_starting else _LAUNCH_IN_PROGRESS
                    state["primary"] = {**primary, "enabled": False, "starting": True, "reason": reason}
        return state

    @method(returns="answer")
    @_guarded
    def get_wine_setup(self):
        """Windows games on Linux (mytop-project/tracker#629): whether Pythia sets up
        Wine here, the builds it set up (newest first), and the system's Wine."""
        import shutil

        from pythia import folder_launch, wine_setup

        with self._lock:
            running_job = next(
                (job["id"] for job in self._jobs if job["kind"] == "wine" and job["state"] == "running"), None
            )
        return {
            "status": "ok",
            "running_job": running_job,
            "supported": wine_setup.supported(),
            "windows": folder_launch.on_windows(),
            "builds": wine_setup.builds(),
            "system": shutil.which("wine") or shutil.which("wine64"),
            "using": folder_launch.wine(),
        }

    @method(returns="answer")
    @_guarded
    def set_up_windows_games(self):
        """Fetches and unpacks the latest Wine build into Pythia's runners
        folder, as a job on the Activity page."""
        from pythia import wine_setup

        if not wine_setup.supported():
            return self._unavailable("set_up_windows_games", "Pythia cannot set up Wine on this system.")
        if not self._wine_setup_lock.acquire(blocking=False):
            return {"status": "error", "message": "Windows game setup is already running. See Activity."}
        job = None
        try:
            job = self._job_start("wine", "Set up Windows games", "Wine build")
            threading.Thread(target=self._wine_setup_worker, args=(job,), daemon=True).start()
        except Exception:  # noqa: BLE001 -- release the setup lock if the job cannot start
            self._wine_setup_lock.release()
            logger.exception("Could not start setting up Windows games")
            message = "Could not start Windows game setup. Try again."
            if job is not None:
                self._job_finish(job, message, ok=False)
            return {"status": "error", "message": message}
        return {"status": "ok", "job": job}

    def _wine_setup_worker(self, job: str):
        try:
            self._install_wine_for_job(job)
        finally:
            self._wine_setup_lock.release()

    def _install_wine_for_job(self, job: str):
        from pythia import wine_setup

        last: list[int | None] = [None]

        def progress(done: int, total: int):
            measured = job_transfer.known_bytes(done, total)
            step = done * 10 // total if measured is not None else -1
            if step != last[0]:
                last[0] = step
                with self._lock:
                    entry = next((row for row in self._jobs if row["id"] == job), None)
                    if entry is not None:
                        job_transfer.set_transfer_report(entry, True, done, total)
                        entry["detail"] = "Downloading Wine"
                        if measured is not None:
                            entry["progress_percent"] = done * 100 // total
                        else:
                            entry.pop("progress_percent", None)
                self._job_log(
                    job,
                    f"Downloaded {done // 2**20} of {total // 2**20} MB"
                    if measured is not None
                    else "Downloading Wine",
                )
                self.jobsChanged.emit(self.get_jobs()["jobs"])

        try:
            build = wine_setup.latest()
            self._job_log(job, f"Wine {build['version']} ({build['name']}), {build['size'] // 2**20} MB")

            def transfer_state(active):
                self._job_transfer(job, active)
                if not active:
                    with self._lock:
                        entry = next((row for row in self._jobs if row["id"] == job), None)
                        if entry is not None and entry["state"] == "running":
                            entry["detail"] = "Preparing Wine"
                    self.jobsChanged.emit(self.get_jobs()["jobs"])

            done = wine_setup.install(progress, build, transfer_state=transfer_state)
        except wine_setup.SetupError as ex:
            self._job_finish(job, str(ex), ok=False)
            return
        except Exception:  # noqa: BLE001 -- a worker failure must end the visible job
            logger.exception("Windows game setup failed")
            self._job_finish(job, "Could not set up Windows games. See the Pythia log for details.", ok=False)
            return
        self._job_finish(job, f"Windows games are set up: {done['name']}")
        self.refresh_games()

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetLaunchChoicesResult)
    def get_launch_choices(self, game_id: str):
        """What "Choose how it runs" offers for a folder game: the programs in
        its folder, what Play starts now, and the ways it can run here."""
        from pythia import play

        return play.launch_choices(game_id)

    @method("string", "string", "string", "string", returns="answer")
    @_guarded
    def set_launch(self, game_id: str, exe: str, via: str, expected_folder: str = ""):
        """Keeps what Play starts for a folder game; an empty exe goes back to
        Pythia's own pick."""
        from pythia import play

        result = play.set_launch(game_id, exe, via, expected_folder)
        if result.get("status") == "ok":
            self.refresh_games()
        return result

    @method("string", "string", "string", "string", returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.PlayGameResult)
    def play_game(self, game_id: str, expected_action: str = "", expected_via: str = "", expected_appid: str = ""):
        """Starts the game through its store, Pythia's runner, or the folder's own program."""
        with self._lock:
            if game_id in self._launching_games:
                return {"status": "error", "message": _LAUNCH_IN_PROGRESS}
            now = monotonic()
            self._steam_launch_until = {
                key: request for key, request in self._steam_launch_until.items() if request[1] > now
            }
            if game_id in self._steam_launch_until:
                return {"status": "error", "message": "Steam is still starting this game."}
            self._launching_games.add(game_id)
        try:
            if running.TRACKER.is_running(game_id):
                return {"status": "error", "message": _GAME_ALREADY_RUNNING}
            return self._play_game(game_id, expected_action, expected_via, expected_appid)
        finally:
            with self._lock:
                self._launching_games.remove(game_id)

    def _play_game(self, game_id: str, expected_action: str, expected_via: str, expected_appid: str) -> dict:
        from pythia import play

        result = play.play(game_id, self._entries_of(game_id), expected_action, expected_via, expected_appid)
        if result.get("status") == "ok" and result.get("url"):
            starts_steam = result.get("via") == "steam" and not result.get("install")
            url = result["url"]
            opened = False
            if starts_steam:
                # Register before the desktop call so a fast Steam start can clear the pending request.
                with self._lock:
                    now = monotonic()
                    if any(uri == url and until > now for uri, until in self._steam_launch_until.values()):
                        return {"status": "error", "message": "Steam is still starting this game."}
                    self._steam_launch_until[game_id] = (url, now + _STEAM_START_TIMEOUT)
            try:
                if starts_steam and running.TRACKER.is_running(game_id):
                    return {"status": "error", "message": _GAME_ALREADY_RUNNING}
                opened = desktop_open.open_store_uri(url)
                if starts_steam and not opened:
                    # A desktop opener can fail after handing off the URI. Trust a confirmed Steam start.
                    opened = any(
                        game["game_id"] == game_id and game["via"] == "steam" for game in running.TRACKER.games()
                    )
            finally:
                if starts_steam and not opened:
                    with self._lock:
                        self._steam_launch_until.pop(game_id, None)
            if not opened:
                store = {"steam": "Steam", "gog": "GOG Galaxy", "egs": "The Epic Games Launcher"}.get(
                    result.get("via") or "", "Its launcher"
                )
                return {
                    "status": "error",
                    "code": "store_handoff_failed",
                    "message": f"{store} did not open. Check that it is installed and set to open its game links.",
                }
        if result.get("status") == "ok":
            action = "Install requested for" if result.get("install") else "Launch requested for"
            self._record("info", "pythia", f"{action} {game_id} ({result.get('via')})", "play_game")
        if result.get("via") == "folder":
            try:
                self.refresh_games()  # Its last-played time, for Continue playing.
            except Exception:
                logger.exception("Could not refresh the library after launching %s", game_id)
                result.setdefault("activity_warning", "Could not refresh Activity after launching this game.")
        return result

    # ---- launcher hand-off --------------------------------------------------
    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def find_manager_for_game(self, game_id: str):
        """Every (manager plugin, source kind) this game could be handed off to --
        lets the UI show/hide an "Open" action and pick which source to use if more
        than one applies, without launching anything itself (see
        pythia.plugins.manager.find_for_game())."""
        from pythia.plugins import manager as manager_plugins
        from pythia.plugins.context import PluginContext

        entries = self._entries_of(game_id)
        if entries is None:
            entries = datadir.list_known_games().get(game_id, [])
        candidates = manager_plugins.find_for_game(entries)
        ctx = PluginContext(log=self._log)
        return _jsonable(
            {
                "status": "ok",
                "managers": [
                    {
                        "manager_id": p.id,
                        "manager_name": p.display_name,
                        "kind": d["kind"],
                        "available": bool(p.is_available(ctx)),
                    }
                    for p, d in candidates
                ],
            }
        )

    @method("string", "string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def open_in_manager(self, game_id: str, manager_id: str):
        """Real, side-effecting hand-off -- launches an external application (the
        manager plugin's own tool, e.g. Steam). Never the game's own executable;
        Pythia's "never launches anything" boundary stays on the game itself. Callers
        should confirm with the user before calling this, same as cli.py's `open`."""
        from pythia.plugins import manager as manager_plugins
        from pythia.plugins.context import PluginContext

        entries = self._entries_of(game_id)
        if entries is None:
            entries = datadir.list_known_games().get(game_id, [])
        candidates = manager_plugins.find_for_game(entries)
        match = next((c for c in candidates if c[0].id == manager_id), None)
        if match is None:
            return self._unavailable("open_in_manager", "This game manager is no longer available for this game.")
        plugin, detection = match
        ctx = PluginContext(log=self._log)
        if not plugin.is_available(ctx):
            return self._unavailable("open_in_manager", f"{plugin.display_name} is unavailable on this computer.")
        if not plugin.open(detection, ctx):
            return {"status": "error", "message": f"Could not hand off this game to {plugin.display_name}."}
        return {"status": "ok"}

    # ---- engine enablement (EnginePlugin.platform_status / enable) ----------------
    def _own_install(self, game_id: str):
        """This computer's first installed variant of a game: (entry, group, variant)."""
        uuid = get_system_uuid()
        known = self._entries_of(game_id)
        for entry in known if known is not None else datadir.list_all_entries():
            if entry.get("system_uuid") != uuid or entry.get("game_id") != game_id:
                continue
            for group in entry.get("versions", []):
                for variant in group.get("variants", []):
                    if variant.get("path"):
                        return entry, group, variant
        return None, None, None

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def get_platform_status(self, game_id: str):
        """What this install needs per platform, from the engine plugin that owns its
        kind. Honest answers: no install here, no engine plugin for the kind, or the
        plugin's own report."""
        from pythia.plugins import engine as engine_plugins
        from pythia.plugins.context import PluginContext

        entry, _group, variant = self._own_install(game_id)
        if variant is None:
            return {"status": "ok", "installed": False, "engine": None, "platforms": {}}
        kind = (variant.get("source") or {}).get("kind")
        plugin, _detection = engine_plugins.identify(Path(variant["path"]), current_kind=kind)
        if plugin is None:
            return {
                "status": "ok",
                "installed": True,
                "engine": None,
                "kind": kind,
                "path": variant["path"],
                "platforms": {},
            }
        try:
            report = plugin.platform_status(Path(variant["path"]), PluginContext(log=self._log))
        except NotImplementedError:
            return {"status": "ok", "installed": True, "engine": plugin.display_name, "kind": kind, "platforms": {}}
        return _jsonable(
            {
                "status": "ok",
                "installed": True,
                "engine": plugin.display_name,
                "engine_id": plugin.id,
                "kind": kind,
                "path": variant["path"],
                "platforms": report,
            }
        )

    @method("string", "string")
    def enable_platform(self, game_id: str, platform: str, expected_path: str = ""):
        """Run the engine plugin's own remediation for one platform (Ren'Py's
        renpy_patch, for instance). Writes into the game folder; the page confirms first."""
        with self._lock:
            if game_id in self._preparing_games:
                raise ValueError("Engine setup is already running for this game. See Activity for progress.")
            self._preparing_games.add(game_id)

        def prepare(job_id: str):
            try:
                self._enable_worker(game_id, platform, job_id, expected_path)
            finally:
                with self._lock:
                    self._preparing_games.discard(game_id)

        job = None
        try:
            job = self._job_start("enable", f"Enable {platform}", expected_path or game_id)
            threading.Thread(target=prepare, args=(job,), daemon=True).start()
        except Exception:
            with self._lock:
                self._preparing_games.discard(game_id)
            if job is not None:
                self._job_finish(job, "Could not start engine setup. Try again.", ok=False)
            raise

    def _enable_worker(self, game_id: str, platform: str, job: str, expected_path: str = ""):
        try:
            from pythia.plugins import engine as engine_plugins
            from pythia.plugins.context import PluginContext

            _entry, _group, variant = self._own_install(game_id)
            if expected_path and (variant is None or str(variant["path"]) != expected_path):
                raise ValueError("The game folder changed. Reopen Engine Compatibility and confirm the current folder.")
            plugin = None
            if variant is not None:
                kind = (variant.get("source") or {}).get("kind")
                plugin, _detection = engine_plugins.identify(Path(variant["path"]), current_kind=kind)
            if plugin is None:
                result = {"status": "error", "message": "No engine plugin can prepare this install."}
            else:
                ctx = PluginContext(log=lambda line: self._job_log(job, line))
                try:
                    result = plugin.enable(Path(variant["path"]), [platform], ctx)
                except NotImplementedError:
                    result = {"status": "error", "message": f"{plugin.display_name} cannot prepare installs yet."}
                if not isinstance(result, dict) or result.get("status") not in ("ok", "error"):
                    result = {"status": "error", "message": f"{plugin.display_name} did not confirm engine setup."}
        except Exception as exc:  # noqa: BLE001
            self._record("error", "python", f"enable_platform({game_id}, {platform}) failed: {exc}", "enable_platform")
            logger.exception("enable_platform failed")
            result = {"status": "error", "message": str(exc)}
        ok = result["status"] == "ok"
        summary = (
            f"{platform} ready" if ok else result.get("message") or "The engine plugin could not prepare this install."
        )
        self._job_finish(job, summary, ok)
        completion = {**result, "game_id": game_id, "platform": platform}
        if not ok:
            completion["message"] = summary
        self.platformEnableComplete.emit(_jsonable(completion))

    # ---- the web UI's own needs (2026-10-14, pythia/ui/desktop/web) -------------
    # Small, real operations the browser page cannot do itself: native pickers,
    # opening a folder, renaming or forgetting a record, rebuilding the index.
    @method("string", returns="string")
    def pick_folder(self, title: str) -> str:
        return self._choose_path(title or "Choose a folder", True) if self._choose_path else ""

    @method("string", returns="string")
    def pick_file(self, title: str) -> str:
        return self._choose_path(title or "Choose a file", False) if self._choose_path else ""

    @method(returns="answer")
    @_guarded
    def start_pad(self):
        """Starts reading game controllers (pythia.pad), once; each press then
        arrives as padAction while one of Pythia's windows has the focus.
        ``available`` is false, with ``reason``, when they cannot be read."""
        if self._pad_reader is None:
            return self._unavailable("start_pad", "Controller input is handled by the shared frontend.")
        if self._pad is None:
            self._pad = self._pad_reader(self.padAction.emit)
            self._pad.start()
        return {
            "status": "ok",
            "available": self._pad.problem is None,
            "reason": self._pad.problem,
            "pads": self._pad.pads(),
        }

    @method("string", "string", returns="answer")
    @_guarded
    def check_path(self, path_str: str, want: str):
        """Whether a dialog's path will do before anything starts
        (pythia.path_check; want is game, folder, writable or program).
        ``reason`` is empty when it will."""
        from pythia import path_check

        return {"status": "ok", "reason": path_check.check(desktop_open.local_path(path_str), want)}

    @method("string", returns="answer")
    @_guarded
    def open_path(self, path: str):
        """Open a folder (or file) in the system's own file manager."""
        if not path:
            return {"status": "error", "message": "No folder to open."}
        if not Path(path).exists():
            return {"status": "error", "message": f"{path} does not exist on this computer."}
        if not desktop_open.open_path(path):
            return {"status": "error", "message": f"The system could not open {path}."}
        return {"status": "ok"}

    @method("string", returns="answer")
    @_guarded
    def open_url(self, url: str):
        """Help links: the browser opens http(s) only."""
        if not url.startswith(("http://", "https://")):
            return {"status": "error", "message": "Only web links can be opened."}
        if not desktop_open.open_web(url):
            return {"status": "error", "message": f"The system could not open {url}."}
        return {"status": "ok"}

    @method("string", "string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def rename_game(self, game_id: str, name: str):
        """Change this system's own canonical name for a game; other systems keep
        theirs (one writer per file). Recorded in the entry's history."""
        name = (name or "").strip()
        if not name:
            return {"status": "error", "message": "A name is needed."}
        uuid = get_system_uuid()
        for entry in datadir.list_all_entries():
            if entry.get("system_uuid") == uuid and entry.get("game_id") == game_id:
                old = entry.get("canonical_name") or ""
                if old == name:
                    return {"status": "ok"}
                entry["canonical_name"] = name
                datadir.add_timeline_event(entry, "renamed", f"{old} -> {name}")
                games_db.save_entry_and_sync_cache(entry)
                self.refresh_games()
                return {"status": "ok"}
        return {"status": "error", "message": "This computer has no record of that game, so it cannot be renamed here."}

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def forget_game(self, game_id: str):
        """Remove this system's record of a game. Files on disk are untouched."""
        games_db.delete_game(game_id, strict=True)
        self.refresh_games()
        return {"status": "ok"}

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    def rebuild_index(self):
        games_db.rebuild_cache()
        self.refresh_games()
        return {"status": "ok"}

    @method(returns="answer")
    @_guarded
    def get_app_info(self):
        import platform
        import sys

        from pythia import settings
        from pythia.util.log import LOG_FILENAME

        return {
            "status": "ok",
            "version": settings.VERSION,
            "platform": f"{platform.system()} {platform.release()} ({platform.machine()})",
            "os": platform.system(),
            "machine": platform.machine(),
            "python": sys.version.split()[0],
            "schema_version": datadir.SCHEMA_VERSION,
            "log_file": LOG_FILENAME,
            "config_file": settings.CONFIG_FILE,
            "issues_url": "https://github.com/mytop-project/pythia/issues",
            "docs_url": "https://github.com/mytop-project/pythia#readme",
        }

    @method(returns="answer")
    @_guarded
    def get_ui_config(self):
        """What the page needs to know at start: whether the error console is on
        (--error-console, or `error_console = True` in pythia.conf), log level, and sign-in startup."""
        from pythia import autostart, settings

        return {
            "status": "ok",
            "error_console": self._error_console or settings.sio.read_bool_setting("error_console", False),
            "log_level": logging.getLevelName(logger.level).lower(),
            "start_at_sign_in": autostart.enabled(),
            "library_names_under_images": settings.sio.read_bool_setting("library_names_under_images", True),
            "library_card_size": settings.read_setting("library_card_size") or "STANDARD",
            "gaming_theme_file": settings.read_setting("gaming_theme_file") or "",
            "gaming_screensaver": settings.read_setting("gaming_screensaver") or "OFF",
            "gaming_screensaver_look": settings.read_setting("gaming_screensaver_look"),
            **_controller_settings(settings),
        }

    @method("string", returns="answer")
    @_guarded
    def set_gaming_screensaver(self, mode: str):
        from pythia import settings

        if mode not in {"OFF", "AFTER_2", "AFTER_5", "AFTER_10"}:
            return {"status": "error", "message": "Unknown screensaver timeout."}
        settings.write_setting("gaming_screensaver", mode)
        return {"status": "ok"}

    @method("string", "boolean", "boolean", returns="answer")
    @_guarded
    def set_gaming_screensaver_look(self, content: str, dim: bool, show_name: bool):
        from pythia import settings

        if content not in {"COVERS", "SCREENSHOTS", "CLOCK", "BLACK"}:
            return {"status": "error", "message": "Unknown screensaver content."}
        settings.write_setting(
            "gaming_screensaver_look", json.dumps({"content": content, "dim": dim, "show_name": show_name})
        )
        return {"status": "ok"}

    @method("string", returns="answer")
    @_guarded
    def set_controller_confirm(self, button: str):
        """Which face button confirms in Pythia's screens (Settings > Controls): ``south``, the bottom one, as
        Pythia always did, or ``east``, the right one, as Nintendo's consoles do. The other one goes back."""
        from pythia import settings

        if button not in CONTROLLER_CONFIRM_BUTTONS:
            return {"status": "error", "message": "Unknown confirm button."}
        settings.write_setting("controller_confirm", button)
        return {"status": "ok"}

    @method("integer", returns="answer")
    @_guarded
    def set_controller_dead_zone(self, percent: int):
        """How far a stick leans, in percent of its travel, before it moves through Pythia's screens."""
        from pythia import settings

        if isinstance(percent, bool) or not isinstance(percent, int):
            return {"status": "error", "message": "The dead zone is a whole number of percent."}
        if not CONTROLLER_DEAD_ZONE_MIN <= percent <= CONTROLLER_DEAD_ZONE_MAX:
            low, high = CONTROLLER_DEAD_ZONE_MIN, CONTROLLER_DEAD_ZONE_MAX
            return {"status": "error", "message": f"The dead zone is between {low} and {high} percent."}
        settings.write_setting("controller_dead_zone", str(percent))
        return {"status": "ok"}

    @method("string", "string", returns="answer")
    @_guarded
    def set_controller_labels(self, controller: str, family: str):
        """The button labels shown for one controller, by its name: ``xbox``, ``playstation`` or ``nintendo``
        glyphs in place of the ones the controller reports, or ``""`` for those it reports. Only the labels
        change; which button confirms is set_controller_confirm's."""
        from pythia import settings

        controller = (controller or "").strip()
        if not controller:
            return {"status": "error", "message": "No controller named."}
        if family and family not in CONTROLLER_LABEL_FAMILIES:
            return {"status": "error", "message": "Unknown button labels."}
        labels = _controller_settings(settings)["controller_labels"]
        if family:
            labels[controller] = family
        else:
            labels.pop(controller, None)
        settings.write_setting("controller_labels", json.dumps(labels, sort_keys=True))
        return {"status": "ok"}

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetGamingThemeCatalogResult)
    def get_gaming_theme_catalog(self):
        """Return ES-DE's desktop theme catalog for the shared Gaming Mode browser."""
        from pythia import gaming_theme_catalog, settings

        try:
            themes = gaming_theme_catalog.read(
                Path(settings.DATA_DIR) / "gaming-themes", Path(settings.CACHE_DIR) / "gaming-theme-index.json"
            )
        except (OSError, ValueError) as ex:
            logger.warning("Could not read the community theme catalog: %s", ex)
            return {
                "status": "error",
                "message": "Could not load the theme catalog. Check your connection and try again.",
            }
        return {"status": "ok", "themes": themes}

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetGamingThemePreviewResult)
    def get_gaming_theme_preview(self, theme_id: str):
        """Return a local screenshot from the theme catalog when one is available."""
        from pythia import gaming_theme_catalog, settings

        try:
            path = gaming_theme_catalog.preview(theme_id, Path(settings.CACHE_DIR) / "gaming-theme-index.json")
        except (OSError, ValueError):
            path = None
        if path is None:
            return {"status": "unavailable", "message": "No preview is available for this theme."}
        return {"status": "ok", "path": str(path)}

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.InstallGamingThemeResult)
    def install_gaming_theme(self, theme_id: str):
        """Install a community theme by catalog ID and return its local theme.xml."""
        import subprocess

        from pythia import gaming_theme_catalog, settings

        try:
            theme = gaming_theme_catalog.install(
                theme_id,
                Path(settings.DATA_DIR) / "gaming-themes",
                Path(settings.CACHE_DIR) / "gaming-theme-index.json",
            )
        except ValueError as ex:
            return {"status": "error", "message": str(ex)}
        except (OSError, subprocess.SubprocessError) as ex:
            logger.warning("Could not install the community theme: %s", ex)
            return {"status": "error", "message": "Could not download the theme. Check your connection and try again."}
        return {"status": "ok", "path": str(theme)}

    @method("string", returns="answer")
    @_guarded
    def set_gaming_theme_file(self, path: str):
        from pythia import settings

        settings.write_setting("gaming_theme_file", path)
        return {"status": "ok"}

    @method("string", returns="answer")
    @_guarded
    def set_library_card_size(self, size: str):
        from pythia import settings

        if size not in {"SMALLEST", "SMALL", "STANDARD", "LARGE", "LARGEST"}:
            return {"status": "error", "message": "Unknown library card size."}
        settings.write_setting("library_card_size", size)
        return {"status": "ok"}

    @method("boolean", returns="answer")
    @_guarded
    def set_library_names_under_images(self, enabled: bool):
        from pythia import settings

        settings.write_setting("library_names_under_images", enabled)
        return {"status": "ok"}

    @method("boolean", returns="answer")
    @_guarded
    def set_start_at_sign_in(self, enabled: bool):
        from pythia import autostart

        try:
            autostart.set_enabled(enabled)
        except OSError:
            logger.exception("Could not change start at sign-in")
            action = "enable" if enabled else "disable"
            return {
                "status": "error",
                "message": f"Could not {action} start at sign-in. See the diagnostic log for details.",
            }
        return {"status": "ok"}

    @method("string", returns="answer")
    @_guarded
    def set_log_level(self, level: str):
        from pythia import settings

        value = {"normal": logging.INFO, "verbose": logging.INFO, "debug": logging.DEBUG, "info": logging.INFO}.get(
            level
        )
        if value is None:
            return {"status": "error", "message": "Log level must be Normal or Debug."}
        logger.setLevel(value)
        settings.write_setting("log_level", logging.getLevelName(value).lower())
        return {"status": "ok"}

    # ---- the UI log, jobs and intake: what the pages read on load ---------------
    @method(returns="answer")
    @_guarded
    def get_ui_log(self):
        with self._lock:
            return {"status": "ok", "entries": list(self._ui_log)}

    @method(returns="answer")
    @_guarded
    def clear_ui_log(self):
        with self._lock:
            self._ui_log.clear()
        return {"status": "ok"}

    @method("string", "string", "string", returns="answer")
    @_guarded
    def report_web_error(self, level: str, message: str, context: str):
        """The page's own errors (window.onerror, unhandled rejections, console.error)
        come here so they land in Pythia's log and the one UI log."""
        level = level if level in ("error", "warn", "info") else "error"
        self._record(level, "web", f"{message}" + (f" ({context})" if context else ""), None)
        return {"status": "ok"}

    @method(returns="answer")
    @_guarded
    def get_jobs(self):
        with self._lock:
            return _jsonable({"status": "ok", "jobs": list(self._jobs)})

    @method(returns="answer")
    @_guarded
    def clear_finished_jobs(self):
        return self._clear_finished_jobs()

    @method("any", returns="answer")
    @_guarded
    def clear_selected_finished_jobs(self, job_ids):
        if not isinstance(job_ids, list) or any(not isinstance(job_id, str) for job_id in job_ids):
            return {"status": "error", "message": "Expected a list of finished job IDs."}
        return self._clear_finished_jobs(set(job_ids))

    @method("string", returns="answer")
    @_guarded
    def pause_job(self, job_id: str):
        """Holds a running job between two items, where it would stop for cancel_job (``pausable``): what it is
        doing now finishes, then it waits until resume_job. Stopping a paused job still works (cancel_job)."""
        return self._set_job_paused(job_id, True, "pause_job")

    @method("string", returns="answer")
    @_guarded
    def resume_job(self, job_id: str):
        """Lets a paused job go on from where it waited."""
        return self._set_job_paused(job_id, False, "resume_job")

    def _set_job_paused(self, job_id: str, paused: bool, slot: str):
        from pythia.ipc import ui_contract

        # Why it cannot change is worked out under the lock and answered after it: an answer logs, and logging
        # takes the same lock.
        refused = None
        with self._lock:
            job = next((j for j in self._jobs if j["id"] == job_id), None)
            resume = self._resumes.get(job_id)
            if job is None:
                refused = "gone"
            elif job["state"] != "running":
                refused = f"This job already ended ({job['state']})."
            elif resume is None or not job.get("cancellable"):
                refused = f"Pythia cannot pause this {job['kind']} job now; it runs to its end."
            elif job.get("stopping"):
                refused = "This job is stopping."
            else:
                job["paused"] = paused
                if paused:
                    resume.clear()
                else:
                    resume.set()
        if refused == "gone":
            return ui_contract.error("This job is no longer in Activity.", slot=slot, code="no-such-job")
        if refused is not None:
            return self._unavailable(slot, refused)
        self.jobsChanged.emit(self.get_jobs()["jobs"])
        return ui_contract.ok(slot, job=job_id, paused=paused)

    @method("string", returns="answer")
    @_guarded
    def retry_job(self, job_id: str):
        """Starts a job that failed or was stopped again, the same way it was started (``retryable``): a scan, a
        ROMs folder scan, an account sync, the F95Checker import or the update check. The new job takes the old
        one's place in the list; the answer is the start's own (with ``job``, the new job's id, where it has one)."""
        from pythia.ipc import ui_contract

        with self._lock:
            job = next((j for j in self._jobs if j["id"] == job_id), None)
            retry = self._retries.get(job_id)
        if job is None:
            return ui_contract.error("This job is no longer in Activity.", slot="retry_job", code="no-such-job")
        if job["state"] == "running":
            return self._unavailable("retry_job", "This job is still running.")
        if job["state"] == "done" and not job.get("cancelled"):
            return self._unavailable("retry_job", "This job finished; there is nothing to retry.")
        if job.get("durable_aniki"):
            if not job.get("retryable") or getattr(self, "_aniki_driver", None) is None:
                return self._unavailable("retry_job", "This Aniki transfer cannot be retried now.")
            self._start_aniki_job(job_id)
            return ui_contract.ok("retry_job", job=job_id)
        if retry is None:
            return self._unavailable("retry_job", f"Pythia cannot start a {job['kind']} job again from here.")
        # A start that returns nothing has started (import_f95), as the channel's own wrapping says.
        answer = retry() or {"status": "ok"}
        if answer.get("status") == "ok":
            self._clear_finished_jobs({job_id})
        return answer

    @method("string", returns="answer")
    @_guarded
    def discard_job(self, job_id: str):
        """Explicitly discard a stopped/failed Aniki job's partial, never a finished game."""
        from pythia.ipc import ui_contract

        with self._lock:
            job = next((j for j in self._jobs if j["id"] == job_id), None)
            if job is None or not job.get("durable_aniki") or getattr(self, "_aniki_driver", None) is None:
                return {"status": "unavailable", "slot": "discard_job", "message": "No Aniki partial to discard."}
            record = self._aniki_jobs.get(job_id)
            if not job.get("discardable"):
                return {
                    "status": "unavailable",
                    "slot": "discard_job",
                    "message": "Stop the transfer before discarding.",
                }
            try:
                self._aniki_driver.discard(record.request, job_id)
            except Exception:
                return {
                    "status": "error",
                    "slot": "discard_job",
                    "message": "The staged transfer could not be discarded.",
                }
            if not self._aniki_jobs.discarded(job_id):
                return {"status": "error", "slot": "discard_job", "message": "The transfer changed while discarding."}
            result = self._aniki_jobs.get(job_id).ui_row()
            self._jobs[:] = [result if j["id"] == job_id else j for j in self._jobs]
        self.jobsChanged.emit(_jsonable(self._jobs))
        return ui_contract.ok("discard_job", job=job_id)

    def _clear_finished_jobs(self, job_ids: set[str] | None = None):
        with self._lock:
            previous_count = len(self._jobs)
            remaining = []
            for j in self._jobs:
                if j["state"] == "running" or (job_ids is not None and j["id"] not in job_ids):
                    remaining.append(j)
                elif j.get("durable_aniki") and not self._aniki_jobs.clear(j["id"]):
                    # Clearing history must not erase the only handle to retained partial bytes.
                    remaining.append(j)
            self._jobs = remaining
            cleared = previous_count - len(self._jobs)
            kept = {j["id"] for j in self._jobs}
            for gone in [job_id for job_id in self._retries if job_id not in kept]:
                self._retries.pop(gone, None)
        self.jobsChanged.emit(_jsonable(self._jobs))
        return {"status": "ok", "cleared": cleared}

    @method(returns="answer")
    @_guarded
    def get_intake(self):
        """Downloads & intake: files the watcher saw and scan results waiting for a
        decision. Both lists are real and both start empty."""
        with self._lock:
            watcher = self._watcher and {k: v for k, v in self._watcher.items() if k != "job"}
            if watcher is not None:
                watcher["watch_id"] = self._watcher["job"]
                watcher["stopping"] = self._watch_stop_event is not None and self._watch_stop_event.is_set()
            return _jsonable(
                {
                    "status": "ok",
                    "detected": list(self._detected),
                    "decisions": list(self._decisions),
                    "watcher": watcher,
                    "watch_error": self._watch_error,
                }
            )

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def export_library_report(self, dest_dir: str):
        """Bulk > Export report: this computer's records as one JSON file."""
        local = desktop_open.local_path(dest_dir)
        if not local.strip():
            return {"status": "error", "message": "Choose a folder for the library report."}
        dest = Path(local).absolute()
        if not dest.is_dir():
            return {"status": "error", "message": f"{dest} is not a folder."}
        stamp = datetime.datetime.now().strftime("%Y%m%d-%H%M%S-%f")
        path = dest / f"pythia-library-{stamp}.json"
        games = self._games
        payload = json.dumps(games, indent=2)
        output = path.open("x", encoding="utf-8")
        try:
            with output:
                output.write(payload)
        except OSError:
            try:
                path.unlink(missing_ok=True)
            except OSError:
                logger.exception("Could not remove the incomplete library report")
            raise
        return {"status": "ok", "path": str(path), "folder": str(dest), "games": len(games)}

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def export_diagnostics(self, dest_dir: str):
        """Settings > Advanced > Export diagnostics: the log file plus app, system
        and plugin facts. No credentials are included."""
        from pythia.util.log import LOG_FILENAME

        local = desktop_open.local_path(dest_dir)
        if not local.strip():
            return {"status": "error", "message": "Choose a folder for the diagnostics export."}
        dest = Path(local).absolute()
        if not dest.is_dir():
            return {"status": "error", "message": f"{dest} is not a folder."}
        stamp = datetime.datetime.now().strftime("%Y%m%d-%H%M%S-%f")
        report = dest / f"pythia-diagnostics-{stamp}.json"
        data = {
            "app": self.get_app_info(),
            "system": self.get_system_info(),
            "plugins": self.get_all_plugins(),
            "ui_log": self.get_ui_log().get("entries", []),
            "jobs": self.get_jobs().get("jobs", []),
        }
        payload = json.dumps(data, indent=2, default=str)
        output = report.open("x", encoding="utf-8")
        try:
            with output:
                output.write(payload)
        except OSError:
            try:
                report.unlink(missing_ok=True)
            except OSError:
                logger.exception("Could not remove the incomplete diagnostic report")
            raise
        result = {"status": "ok", "report": str(report), "folder": str(dest), "log": None}
        source = Path(LOG_FILENAME)
        if source.is_file():
            copied = dest / f"pythia-{stamp}.log"
            created = False
            try:
                log_data = source.read_bytes()
                with copied.open("xb") as log_output:
                    created = True
                    log_output.write(log_data)
            except OSError:
                logger.exception("Could not copy the diagnostic log")
                result["warning"] = "The report was saved, but the diagnostic log could not be copied."
                if created:
                    try:
                        copied.unlink(missing_ok=True)
                    except OSError:
                        logger.exception("Could not remove the incomplete diagnostic log")
            else:
                result["log"] = str(copied)
        return result

    @method()
    def quit_app(self):
        if self._on_quit is None:
            return self._unavailable("quit_app", "This backend has no application window to close.")
        self._on_quit()

    # ---- handhelds: this computer as the droidtop agent (pythia.droidtop) --------
    # Pythia's own droidtop module (pythia._native, on droidtop-agent's crates).
    # In a source tree that was never built there is none: every slot here
    # answers "unavailable" with how to build it.
    def _agent_unavailable(self, slot: str) -> dict:
        from pythia.droidtop import why_unavailable

        return self._unavailable(
            slot,
            why_unavailable() or "Pythia's droidtop module is not built.",
            title="Pythia's droidtop module is not built",
        )

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    def get_agent_status(self):
        """This computer as handhelds know it, whether this process serves
        them (or why not), the addresses a handheld can use, and droidtop-agent
        (running, starting at sign-in, turned off by Pythia). Off the main
        thread: it looks through the running processes."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("get_agent_status")
        from pythia.droidtop import launch, pair, service, store, takeover
        from pythia.droidtop.native import submodule

        serving = service.serving()
        remote_play = None
        desktop_watch = None
        if serving.get("state") == "serving":
            supports_remote_play = getattr(submodule("agent"), "supports_remote_play", None)
            if supports_remote_play is not None:
                remote_play = supports_remote_play()
            supports_desktop_watch = getattr(submodule("agent"), "supports_desktop_watch", None)
            if supports_desktop_watch is not None:
                desktop_watch = supports_desktop_watch()
        return _jsonable(
            {
                "status": "ok",
                "identity": store.identity(),
                "serving": serving,
                "places": pair.places(),
                "agent": takeover.status(),
                "host_launch": launch.supported(),
                # Each game started here for a handheld: starting, running, failed (with why), handed over or ended.
                "remote_launches": launch.REMOTE.states(),
                "remote_play": remote_play,
                "desktop_watch": desktop_watch,
            }
        )

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    def turn_agent_back_on(self):
        """droidtop-agent serves the handhelds again: its start at sign-in is
        put back as it was, with Pythia's state written into its folder, and
        Pythia stops serving them from its next start."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("turn_agent_back_on")
        from pythia.droidtop import takeover

        done = takeover.turn_agent_back_on()
        self.modesChanged.emit()
        kept = ", ".join(done["entries"]) or "no start entry kept"
        self._record("info", "pythia", f"droidtop-agent turned back on ({kept})")
        return {"status": "ok", **done}

    @method(returns="answer")
    @_guarded
    def serve_from_pythia_again(self):
        """Sync with droidtop on, which is the person's consent (docs/SPEC.md
        1.7): Pythia takes droidtop-agent's place and serves now."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("serve_from_pythia_again")
        from pythia.droidtop import service, takeover

        takeover.serve_from_pythia_again()
        service.start_in_background(on_finished=self.modesChanged.emit)
        self.modesChanged.emit()
        return {"status": "ok"}

    @method(returns="answer")
    @_guarded
    def get_handhelds(self):
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("get_handhelds")
        from pythia.droidtop import store

        devices = []
        for device in store.devices():
            seen = device.get("last_seen_ms")
            if isinstance(seen, (int, float)) and seen > 0:
                try:
                    local_seen = datetime.datetime.fromtimestamp(seen / 1000)
                except (OverflowError, OSError, ValueError):
                    pass
                else:
                    device = {**device, "last_seen_local": local_seen.strftime("%Y-%m-%d %H:%M")}
            devices.append(device)
        return _jsonable({"status": "ok", "devices": devices})

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    def get_handheld_games(self):
        """Each paired handheld with the games the shared library says are
        installed on it (what it last synced to this computer)."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("get_handheld_games")
        from pythia.droidtop import store

        return _jsonable({"status": "ok", "handhelds": store.games_by_device(store.library(), store.devices())})

    @method("string", returns="answer")
    @_guarded
    def pair_with_code(self, code: str):
        """Pairs with a device showing `code`, on a job of its own (it waits
        on the network); pairingFinished says how it went."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("pair_with_code")
        with self._pair_start_lock:
            with self._lock:
                already_pairing = any(job["kind"] == "pair" and job["state"] == "running" for job in self._jobs)
            if already_pairing:
                return {"status": "error", "message": "Pairing is already in progress. See Activity for its status."}
            job = self._job_start("pair", "Pair a device", "Using a code from the other device")
            try:
                threading.Thread(target=self._pair_worker, args=(code.strip(), job), daemon=True).start()
            except RuntimeError:
                logger.exception("Could not start pairing with a device")
                message = "Could not start pairing. Try again."
                self._job_finish(job, message, ok=False)
                return {"status": "error", "message": message}
        return {"status": "ok", "job": job}

    def _pair_worker(self, code: str, job: str):
        from pythia.droidtop import AgentError, pair

        try:
            name = pair.pair(code)
            result = {"status": "ok", "paired": name}
            self._job_finish(job, f"Paired with {name}")
        except AgentError as exc:
            result = {"status": "error", "message": str(exc)}
            self._job_finish(job, str(exc), ok=False)
        except Exception:  # noqa: BLE001 -- the pairing job must finish even when the worker fails
            logger.exception("Pairing with a handheld failed")
            message = "Could not finish pairing. Try again with a new code."
            result = {"status": "error", "message": message}
            self._job_finish(job, message, ok=False)
        self.pairingFinished.emit(result)
        self.handheldsChanged.emit()

    @method(returns="answer")
    @_guarded
    @_pairing_operation
    def show_pairing_code(self):
        """This computer shows a code for 10 minutes: the code, the addresses
        with their labels and the invitation text; pairing_status says how
        it is going."""
        return self._pairing_dispatch("show_pairing_code")

    @method(returns="answer")
    @_guarded
    @_pairing_operation
    def pairing_status(self):
        return self._pairing_dispatch("pairing_status")

    @method(returns="answer")
    @_guarded
    @_pairing_operation
    def cancel_pairing(self):
        return self._pairing_dispatch("cancel_pairing")

    # ---- one code on both screens (docs/SPEC.md 7.1, 7.2) ------------------------
    @method(returns="answer")
    @_guarded
    @_pairing_operation
    def start_pair_offer(self):
        """This computer can be picked by a handheld or another computer while
        the pairing sheet is open; pair_compare_status follows it."""
        return self._pairing_dispatch("start_pair_offer")

    @method(returns="answer")
    @_guarded
    @_pairing_operation
    def pair_compare_status(self):
        return self._pairing_dispatch("pair_compare_status")

    @method(returns="answer")
    @_guarded
    @_pairing_operation
    def find_computers(self):
        """Other computers on this network offering to pair (another Pythia
        with its Devices page open)."""
        return self._pairing_dispatch("find_computers")

    @method("any", returns="answer")
    @_guarded
    @_pairing_operation
    def pick_computer(self, computer):
        """Starts comparing with a computer find_computers listed: the code."""
        return self._pairing_dispatch("pick_computer", args=[dict(computer)])

    @method("boolean", returns="answer")
    @_guarded
    @_pairing_operation
    def confirm_pairing(self, same: bool):
        """The person's answer to "same code on both screens?"; waits for the
        other device's."""
        return self._pairing_dispatch("confirm_pairing", args=[bool(same)])

    @method(returns="answer")
    @_guarded
    @_pairing_operation
    def stop_pair_offer(self):
        return self._pairing_dispatch("stop_pair_offer")

    def _pairing_dispatch(
        self,
        name: str,
        owner: object | None = None,
        alive: Callable[[], bool] = lambda: True,
        args: list[Any] | None = None,
    ):
        from pythia.pairing_offers import PairingChanged

        if not alive():
            return {"status": "error", "message": "The pairing window has disconnected."}
        kind = "code" if name in ("show_pairing_code", "cancel_pairing", "pairing_status") else "compare"
        if name in ("start_pair_offer", "show_pairing_code"):
            generation = self._pairing_offers.reserve(owner, kind)
        elif name in ("stop_pair_offer", "cancel_pairing"):
            generation = self._pairing_offers.request_stop(owner, kind)
        elif name == "pick_computer":
            generation = self._pairing_offers.reserve_pick(owner)
        elif name == "find_computers":
            self._pairing_offers.begin_discovery(owner)
            generation = self._pairing_offers.latest(owner, kind)
        else:
            generation = self._pairing_offers.latest(owner, kind)

        def work():
            try:
                return self._pairing_call(name, owner, alive, generation, args or [])
            except PairingChanged as exc:
                return {"status": "error", "message": str(exc)}

        return self._answer_later(name, work)

    def _pairing_call(
        self, name: str, owner: object | None, alive: Callable[[], bool], generation: int | None, args: list[Any]
    ):
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable(name)
        from pythia.droidtop import pair

        if name == "find_computers":
            return _jsonable({"status": "ok", "computers": pair.find()})
        if name == "start_pair_offer":
            return self._pairing_offers.begin(
                owner, "compare", lambda: _jsonable({"status": "ok", **pair.offer()}), pair.stop, alive, generation
            )
        if name == "show_pairing_code":
            return self._pairing_offers.begin(
                owner, "code", lambda: _jsonable({"status": "ok", **pair.show()}), pair.cancel, alive, generation
            )
        if name in ("pair_compare_status", "pairing_status"):
            compare = name == "pair_compare_status"
            status = self._pairing_offers.observe(
                owner, "compare" if compare else "code", pair.compare_status if compare else pair.status, alive
            )
            if status.get("state") == "paired":
                self.handheldsChanged.emit()
            return _jsonable({"status": "ok", **status})
        if name == "pick_computer":
            if generation is None:
                return {"status": "error", "message": "Start pairing again before choosing another computer."}
            prepared = self._pairing_offers.begin(
                owner,
                "compare",
                lambda: {"operation": pair.prepare_pick(dict(args[0]))},
                pair.stop,
                alive,
                generation,
            )
            if "operation" not in prepared:
                return prepared
            result = prepared["operation"].finish()
            if not self._pairing_offers.remember_comparison(owner, generation, result.get("code"), alive):
                return {"status": "error", "message": "The pairing request changed before its code arrived."}
            return _jsonable({"status": "ok", **result})
        if name == "confirm_pairing":
            operation = self._pairing_offers.prepare(
                owner,
                "compare",
                generation,
                lambda code: pair.prepare_confirm(code or ""),
                alive,
                needs_code=True,
            )
            # The native handle is frozen above; its cancellation handle permits Stop during this wait.
            paired = operation.finish(bool(args[0]))
            self.handheldsChanged.emit()
            return {"status": "ok", "paired": paired}
        if name not in ("stop_pair_offer", "cancel_pairing"):
            raise ValueError("Unknown pairing operation")
        self._pairing_offers.stop(owner, "compare" if name == "stop_pair_offer" else "code", generation)
        return {"status": "ok"}

    def _pairing_from_ipc(self, name: str, args: list[Any], owner: object, alive: Callable[[], bool]):
        return self._pairing_dispatch(name, owner, alive, args)

    def _release_ipc_pairing(self, owner: object) -> None:
        # Native startup/withdrawal stays off both Qt's UI thread and the IPC writer/read loops.
        def release():
            try:
                self._pairing_offers.release(owner)
            except Exception:  # noqa: BLE001 -- cleanup failure must be recorded without stopping the server
                logger.exception("The disconnected UI's pairing offer could not be withdrawn")

        threading.Thread(target=release, name="pairing-disconnect", daemon=True).start()

    @method(returns="answer")
    @_guarded
    def pairing_network_explained(self):
        """Whether Pythia has said why pairing needs the network (SPEC 7.5)."""
        from pythia import settings

        return {"status": "ok", "explained": settings.read_bool_setting("pairing_network_explained", False)}

    @method(returns="answer")
    @_guarded
    def mark_pairing_network_explained(self):
        from pythia import settings

        settings.write_setting("pairing_network_explained", True)
        return {"status": "ok"}

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def device_syncs(self, device_id: str):
        """What syncs with a paired device (UX review AG6), from the sync model."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("device_syncs")
        from pythia.droidtop import store, syncs

        device = next((d for d in store.devices() if d.get("id") == device_id), None)
        if device is None:
            return {"status": "error", "message": "That device is not paired."}
        return _jsonable(
            {"status": "ok", "name": device.get("name"), "rows": syncs.what_syncs(device, store.settings())}
        )

    @method("string", returns="answer")
    @_guarded
    def forget_handheld(self, device_id: str):
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("forget_handheld")
        from pythia.droidtop import store

        store.unpair(device_id)
        self.handheldsChanged.emit()
        return {"status": "ok"}

    @method("string", "boolean", returns="answer")
    @_guarded
    def set_handheld_launch(self, device_id: str, allowed: bool):
        """Whether a handheld may start games here (to stream them with Steam Link)."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("set_handheld_launch")
        from pythia.droidtop import store

        store.set_launch(device_id, allowed)
        self.handheldsChanged.emit()
        return {"status": "ok"}

    @method("string", "boolean", "integer", returns="answer")
    @_guarded
    @_off_the_main_thread
    def set_handheld_desktop_watch(self, device_id: str, allowed: bool, paired_ms: int):
        """Permit or revoke whole-desktop sharing for the exact reviewed pairing."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("set_handheld_desktop_watch")
        from pythia.droidtop import store

        store.set_desktop_watch(device_id, allowed, paired_ms)
        self.handheldsChanged.emit()
        return {"status": "ok"}

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def device_offered(self, device_id: str):
        """What a paired device offers this computer, and its games
        (droidtop-agent DESIGN section 20)."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("device_offered")
        from pythia.droidtop import remote

        return _jsonable({"status": "ok", **remote.offered(device_id)})

    @method("string", "string", "string", returns="answer")
    @_guarded
    def accept_offered_game(self, device_id: str, key: str, title: str):
        """Copies a game a paired device offers into this computer's first
        game folder, as a job with its progress."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("accept_offered_game")
        if not device_id or not key:
            return {"status": "error", "message": "Choose a game shared by a paired device."}
        from pythia.droidtop import rom_copy, store

        if key.startswith("rom:"):
            from pythia.retro import systems as retro_systems

            try:
                if retro_systems.retro_system(rom_copy.system_id(key)) is None:
                    raise ValueError("This console is not supported by Pythia.")
                # The UI identifies a paired device by its full key, not a title or prefix.
                if not any(d.get("id") == device_id and d.get("trusted") for d in store.devices()):
                    raise ValueError("Choose a trusted paired device.")
                rom_copy.destination(key, store.library_folders())
            except (OSError, ValueError) as exc:
                return {"status": "error", "message": str(exc)}
        elif not store.library_folders()["games"]:
            return {
                "status": "error",
                "message": "Add a game folder under Library folders before copying a shared game.",
            }
        identity = (device_id, key)
        with self._lock:
            if identity in self._copying_shared_games:
                return {"status": "error", "message": "This game is already being copied or imported. See Activity."}
            self._copying_shared_games.add(identity)
        job = None
        try:
            job = self._job_start("accept", f"Copy {title}", "Reaching the device")
            threading.Thread(target=self._accept_reserved_game, args=(device_id, key, title, job), daemon=True).start()
        except Exception:  # noqa: BLE001 -- release the reservation if setup fails
            with self._lock:
                self._copying_shared_games.discard(identity)
            logger.exception("Could not start copying a shared game")
            message = "Could not start copying this game. Try again."
            if job is not None:
                self._job_finish(job, message, ok=False)
            return {"status": "error", "message": message}
        return {"status": "ok", "job": job}

    def _accept_reserved_game(self, device_id: str, key: str, title: str, job: str):
        try:
            self._accept_worker(device_id, key, title, job)
        finally:
            with self._lock:
                self._copying_shared_games.discard((device_id, key))

    def _accept_worker(self, device_id: str, key: str, title: str, job: str):
        import json
        import tempfile

        from pythia.droidtop import AgentError, remote, rom_copy, store

        console = None
        if key.startswith("rom:"):
            try:
                console = rom_copy.destination(key, store.library_folders())
            except (AgentError, OSError, ValueError) as exc:
                self._job_finish(job, str(exc), ok=False)
                return

        progress = Path(tempfile.gettempdir()) / f"pythia-accept-{job}.json"
        done = threading.Event()

        def watch():
            while not done.wait(1.0):
                try:
                    p = json.loads(progress.read_text())
                except (OSError, ValueError):
                    p = None
                total = p.get("total") if isinstance(p, dict) else None
                copied = p.get("done") if isinstance(p, dict) else None
                measured = job_transfer.known_bytes(copied, total)
                with self._lock:
                    if done.is_set():
                        return
                    one = next((j for j in self._jobs if j["id"] == job), None)
                    if one is None or one.get("state") != "running":
                        return
                    changed = job_transfer.set_transfer_report(one, True, copied, total)
                    if measured is None:
                        percent = None
                        detail = "Copying shared game"
                    else:
                        received, expected = measured
                        percent = received * 100 // expected
                        detail = f"{percent}% of {expected // (1024 * 1024)} MiB"
                    if one.get("progress_percent") != percent or one.get("detail") != detail:
                        changed = True
                        if percent is None:
                            one.pop("progress_percent", None)
                        else:
                            one["progress_percent"] = percent
                        one["detail"] = detail
                if changed:
                    self.jobsChanged.emit(self.get_jobs()["jobs"])

        try:
            threading.Thread(target=watch, daemon=True).start()
        except RuntimeError:
            logger.exception("Could not start the shared game copy progress watcher")
        try:
            self._job_transfer(job, True)
            accepted = remote.accept(device_id, key, title, progress)
        except remote.CopyReceiptError as exc:
            self._job_finish(job, f"Copy returned but was not added: {exc}", ok=False)
            return
        except AgentError as exc:
            self._job_finish(job, f"{title} was not copied: {exc}", ok=False)
            return
        except Exception:  # noqa: BLE001 -- a worker failure must end the visible job
            logger.exception("Could not copy a shared game")
            self._job_finish(job, "Could not copy this game. See the Pythia log for details.", ok=False)
            return
        finally:
            done.set()
            try:
                progress.unlink(missing_ok=True)
            except OSError:
                logger.warning("Could not remove the shared game copy progress file", exc_info=True)

        folder = accepted.get("folder") if isinstance(accepted, dict) else None
        if not isinstance(folder, str) or not folder.strip():
            self._job_finish(
                job, "The copy did not report a game folder. Check the destination before retrying.", ok=False
            )
            return
        # Import the copy like any other game folder, asking if a match is ambiguous.
        with self._lock:
            one = next((j for j in self._jobs if j["id"] == job), None)
            if one is not None:
                one.pop("progress_percent", None)
                job_transfer.set_transfer_report(one, False)
                one["detail"] = "Adding the copied game to the library"
                one["copied_folder"] = folder
        self.jobsChanged.emit(self.get_jobs()["jobs"])
        self._job_log(job, f"Copied {title} into {folder}")
        if console is not None:
            self._import_copied_rom(accepted, device_id, key, console, job)
        else:
            self._onboard_worker(folder, job)

    def _import_copied_rom(self, accepted: dict, device_id: str, key: str, console: Path, job: str):
        from pythia.droidtop import rom_copy, store
        from pythia.retro import library as retro_library
        from pythia.retro import systems as retro_systems

        try:
            if rom_copy.destination(key, store.library_folders()) != console:
                raise ValueError("The selected ROM library changed. Review the copied file before importing.")
            system = retro_systems.retro_system(rom_copy.system_id(key))
            if system is None:
                raise ValueError("This console is not supported by Pythia.")
            rom = rom_copy.received_file(accepted, device_id, key, console, system["extensions"])
            result = retro_library.import_copied_rom(rom, system, console)
        except Exception as exc:  # noqa: BLE001 -- a copied file is kept for recovery
            logger.exception("Could not add the copied ROM")
            self._job_finish(job, f"ROM copied but not added: {exc}", ok=False)
            return
        ok = result.get("status") == "ok"
        summary = f"Added {result['name']}" if ok else result.get("message", "The ROM was not added.")
        try:
            self.refresh_games()
        except Exception:  # noqa: BLE001 -- the persisted import still succeeded
            logger.exception("Could not refresh the library after importing a copied ROM")
            warning = "Could not refresh the library. See the Pythia log."
            result = {**result, "warning": warning}
            summary += f". {warning}"
        self._job_finish(job, summary, ok=ok)
        self.onboardComplete.emit(_jsonable(result))

    @method("string", "string", "string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def play_on_device(self, device_id: str, key: str, title: str):
        """Asks a paired device to start a game there and stream it."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("play_on_device")
        from pythia.droidtop import remote

        started, said = remote.play_said(remote.play_on(device_id, key, title))
        return {"status": "ok" if started else "error", "message": said}

    @method("string", "string", "boolean", returns="answer")
    @_guarded
    def set_device_offer(self, device_id: str, what: str, on: bool):
        """What this computer offers a paired device: ``library`` or ``saves``
        (droidtop-agent docs/DESIGN.md section 20; saves need the library)."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("set_device_offer")
        if what not in ("library", "saves"):
            return {"status": "error", "message": "Only the library or the saves can be offered."}
        from pythia.droidtop import store

        store.set_offer(device_id, **{what: on})
        self.handheldsChanged.emit()
        return {"status": "ok"}

    # ---- features with no backend yet -------------------------------------------
    # Each page still calls its slot through the normal path; the slot answers
    # "unavailable" with the reason and logs the attempt. When the feature lands,
    # only the slot body changes.
    @method(returns="answer")
    @_guarded
    def get_save_backups(self):
        """The copies of saves the droidtop agent keeps on this computer when a
        sync with a handheld would overwrite saves that differ: one row per
        copy, the newest from each device first."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("get_save_backups")
        from pythia.droidtop import saves

        def work():
            with self._save_archive_lock:
                return {"status": "ok", "backups": self._save_backup_rows(saves)}

        return self._answer_later("get_save_backups", work)

    @staticmethod
    def _save_backup_rows(saves) -> list[dict]:
        rows = []
        for game in saves.copies():
            for copy in game["copies"]:
                stamp = copy["stamp"]
                when = (
                    f"{stamp[0:4]}-{stamp[4:6]}-{stamp[6:8]}T{stamp[9:11]}:{stamp[11:13]}:{stamp[13:15]}Z"
                    if len(stamp) >= 15
                    else None
                )
                backup_label = "Latest backup from " if copy["newest"] else "Earlier backup from "
                rows.append(
                    {
                        "key": game.get("key"),
                        "title": game.get("title") or "",
                        "game": game.get("title") or "A game from a handheld, with no title known",
                        "system": backup_label + copy["device"],
                        "last_snapshot": when,
                        "state": "To look at" if not copy["newest"] and not copy["reviewed"] else "Kept",
                        "size": f"{copy['files']} file{'' if copy['files'] == 1 else 's'}",
                        "path": copy["path"],
                    }
                )
        return rows

    @method("string", "string", "string", returns="answer")
    @_guarded
    def restore_save_copy(self, key: str, path: str, title: str):
        """Puts a kept copy of saves back where the game keeps them; the agent
        keeps what is there now as this computer's own copy first."""
        from pythia import droidtop
        from pythia.ipc import ui_contract

        if not droidtop.available():
            return self._agent_unavailable("restore_save_copy")
        from pythia.droidtop import saves

        def work():
            with self._save_archive_lock:
                selected = next(
                    (
                        row
                        for row in self._save_backup_rows(saves)
                        if key and path and row["key"] == key and row["path"] == path
                    ),
                    None,
                )
                if selected is None:
                    return ui_contract.error(
                        "That saved copy is no longer listed for this game. Refresh Save backups and choose it again.",
                        slot="restore_save_copy",
                        code="save-copy-unavailable",
                    )
                saved_title = selected["title"]
                files = saves.restore(key, path, saved_title)
            self._record("info", "python", f"Put back {files} save files for {saved_title or key}", "restore_save_copy")
            return {"status": "ok", "files": files}

        return self._answer_later("restore_save_copy", work)

    @method("string", "boolean", returns="answer")
    @_guarded
    @_off_the_main_thread
    def get_game_saves(self, game_id: str, fetch: bool):
        """Where the droidtop agent finds this game's saves on this computer: the
        `patterns` it knows (None: none known) and the `files` there now. With
        `fetch`, the agent first downloads the Ludusavi manifest if it has none."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("get_game_saves")
        from pythia.droidtop import library, saves

        entries = self._entries_of(game_id)
        if entries is None:
            entries = datadir.list_known_games().get(game_id) or []
        if not entries:
            return {"status": "error", "message": "This game is no longer in the library."}
        mine = [e for e in entries if e.get("system_uuid") == get_system_uuid()]
        entry = (mine or entries)[0]
        key, title = library.game_key(entry), entry.get("canonical_name") or ""
        return {"status": "ok", "key": key, **saves.lookup(key, title, fetch=fetch)}

    @method(returns="answer")
    @_guarded
    def back_up_saves_now(self):
        """Keeps a copy of the saves of every game this computer has in the
        library, where their save location is known (droidtop's saves crate and
        the Ludusavi manifest), as this computer's own copy on the Save backups
        page: the copy kept before moves into the dated archive."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("back_up_saves_now")
        from pythia.droidtop import library, saves

        def work():
            uuid = get_system_uuid()
            games = [
                {"key": library.game_key(e), "title": e.get("canonical_name") or ""}
                for e in datadir.list_all_entries()
                if e.get("system_uuid") == uuid
            ]
            with self._save_archive_lock:
                done = saves.back_up_all(games)
            self._record(
                "info",
                "pythia",
                f"Backed up the saves of {done['backed_up']} game(s) ({done['files']} file(s)); "
                f"{done['no_saves']} had none here yet, {done['unknown']} have no known save location",
                "back_up_saves_now",
            )
            return {"status": "ok", **done, "games": len(games)}

        return self._answer_later("back_up_saves_now", work)

    @method("string", returns="answer")
    @_guarded
    def back_up_game_saves(self, game_id: str):
        """Keep a copy of the selected game's local saves."""
        from pythia import droidtop
        from pythia.ipc import ui_contract

        if not droidtop.available():
            return self._agent_unavailable("back_up_game_saves")
        from pythia.droidtop import library, saves

        def work():
            game = self._game_of(game_id)
            local = {
                library.game_key(entry): entry.get("canonical_name") or ""
                for entry in (game or {}).get("entries", [])
                if entry.get("system_uuid") == get_system_uuid()
            }
            if not local:
                return ui_contract.error(
                    "This game has no local library entry to back up.", slot="back_up_game_saves", code="no-local-game"
                )
            with self._save_archive_lock:
                done = saves.back_up_all([{"key": key, "title": title} for key, title in local.items()])
            return {"status": "ok", **done}

        return self._answer_later("back_up_game_saves", work)

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    def get_launcher_entries(self):
        """What each launcher on this computer lists (droidtop's scanner reads the
        stores' own records), against the library: tracked, drifted (in the
        library under another folder) or not in the library."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("get_launcher_entries")
        from pythia import store_installs
        from pythia.droidtop import store

        name = store.identity().get("name") or ""
        return {"status": "ok", "system": name, "entries": store_installs.entries()}

    @method("string", "string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def record_launcher_entry(self, folder: str, key: str):
        """Records a launcher's game folder in the library, with its store id."""
        from pythia import store_installs

        if not self._store_scan_lock.acquire(blocking=False):
            return {
                "status": "error",
                "message": "Store games are already being processed. Try again when that finishes.",
            }
        try:
            result = store_installs.record(folder, key)
            try:
                self.refresh_games()
            except Exception:  # noqa: BLE001 -- preserve the result of the completed write
                logger.exception("Could not refresh the library after recording a store installation")
                result = {**result, "warning": "Could not refresh the library. See the Pythia log."}
        finally:
            self._store_scan_lock.release()
        return _jsonable(result)

    @method(returns="answer")
    @_guarded
    def get_tools(self):
        return self._unavailable("get_tools", "Downloadable tools are not managed on this platform yet.")

    # ---- library folders (scanned on their own; owner, 2026-11-21: "games aren't being auto-added") ----------
    @method(returns="answer")
    @_guarded
    def get_library_folders(self):
        """The library folders, one list with the droidtop agent's (pythia.droidtop.store.library_folders): each with
        its ``kind`` (``games`` or ``roms``) and whether it is ``present`` on this computer, and how often they are
        scanned (``scan_minutes``)."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("get_library_folders")
        from pythia.droidtop import store
        from pythia.retro import library as retro_library

        folders = store.library_folders()
        rows = [
            {"path": path, "kind": kind, "present": self._library_folder_present(path, kind)}
            for kind in ("games", "roms")
            for path in folders[kind]
        ]
        # ES-DE's ROM root, scanned when no ROMs folder is configured and it exists (pythia.retro.library).
        rows += [
            {"path": root["path"], "kind": "roms", "present": True, "default": True}
            for root in retro_library.rom_roots(list(folders["roms"]))
            if root["default"]
        ]
        return _jsonable({"status": "ok", "folders": rows, "scan_minutes": store.scan_minutes()})

    def _library_folder_present(self, path: str, kind: str) -> bool:
        """Whether a library folder can be scanned now: a games folder that is empty while games are recorded in it
        is an unmounted drive or share, not an empty library (pythia.library_roots)."""
        if kind != "games":
            return Path(path).is_dir()
        recorded = library_roots.own_variants_under(
            Path(path).resolve(), self._library_entries_here(), get_system_uuid()
        )
        return library_roots.is_available(path, len(recorded))

    def _library_entries_here(self) -> list[dict]:
        return [entry for record in self._library_records() for entry in record.get("entries") or []]

    @method("string", "string", returns="answer")
    @_guarded
    def add_library_folder(self, path_str: str, kind: str):
        """Adds a games or ROMs folder to the library folders. A games folder is scanned at once: what it holds is
        added, and what Pythia is unsure of waits in Review."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("add_library_folder")
        from pythia.droidtop import store

        kind = "roms" if kind == "roms" else "games"
        path_str = desktop_open.local_path(path_str)
        if not Path(path_str).is_dir():
            return {"status": "error", "message": f"{path_str} is not a folder on this computer"}
        with self._lock:
            folders = store.library_folders()
            if path_str in folders[kind]:
                return {"status": "ok", "already_tracked": True}
            folders[kind].append(path_str)
            store.set_library_folders(**{kind: folders[kind]})
        self.libraryFoldersChanged.emit()
        if kind == "games":
            self.start_scan(path_str)
        else:
            # A ROMs folder: its ES-DE system folders' ROMs become library records, nothing else (pythia.retro).
            self._start_rom_scan(path_str)
        return {"status": "ok"}

    def _start_rom_scan(self, path_str: str):
        job = self._job_start(
            "scan",
            f"Scan {Path(path_str).name or path_str}",
            "A ROMs folder",
            cancellable=True,
            retry=lambda: self._start_rom_scan(path_str),
        )
        try:
            threading.Thread(target=self._scan_worker, args=(path_str, job, True), daemon=True).start()
        except RuntimeError:
            logger.exception("Could not start the ROMs folder scan")
            self._job_finish(job, "Could not start the ROMs folder scan. Try again.", ok=False)

    @method("string", "string", returns="answer")
    @_guarded
    def remove_library_folder(self, path_str: str, kind: str = ""):
        """Stops tracking a library folder. Nothing in it is touched, and the games already added stay."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("remove_library_folder")
        from pythia.droidtop import store

        with self._lock:
            folders = store.library_folders()
            if kind and kind not in folders:
                return {"status": "error", "message": "Unknown library folder type."}
            kinds = (kind,) if kind else ("games", "roms")
            store.set_library_folders(**{name: [path for path in folders[name] if path != path_str] for name in kinds})
        self.libraryFoldersChanged.emit()
        return {"status": "ok"}

    def _scan_library_folders_loop(self):
        """Scans every games folder a minute after Pythia starts and then every ``scan_minutes``: new games are
        added, unsure ones wait in Review (_scan_worker). One pass at a time; nothing is scanned without the agent's
        module, which keeps the list."""
        wait = 60
        while not self._library_scan_stop.wait(wait):
            from pythia import droidtop

            if not droidtop.available():
                return
            from pythia.droidtop import store

            try:
                self.scan_library_folders_now()
                wait = store.scan_minutes() * 60
            except Exception as ex:  # noqa: BLE001 -- the loop outlives one failed pass
                logger.warning("Scanning the library folders failed: %s", ex)
                wait = 30 * 60

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    def rescan_library(self):
        """Runs the same registered-folder discovery used by the scheduled scan."""
        from pythia import droidtop

        if not droidtop.available():
            return self._agent_unavailable("rescan_library")
        return self.scan_library_folders_now()

    def scan_library_folders_now(self):
        """One pass over present registered games and ROM folders; both callers share one lock."""
        from pythia.droidtop import store
        from pythia.retro import library as retro_library

        if not self._library_scan_running.acquire(blocking=False):
            return {"status": "unavailable", "message": "A library scan is already running. See Downloads."}
        scanned = failed = missing = 0
        try:
            folders = store.library_folders()
            roms = [root["path"] for root in retro_library.rom_roots(list(folders["roms"]))]
            for path, roms_only in [*((p, False) for p in folders["games"]), *((p, True) for p in roms)]:
                if not self._library_folder_present(path, "roms" if roms_only else "games"):
                    missing += 1
                    continue
                job = self._job_start(
                    "scan", f"Scan {Path(path).name or path}", "A library folder: new games are added"
                )
                if self._scan_worker(path, job, roms_only):
                    scanned += 1
                else:
                    failed += 1
        finally:
            self._library_scan_running.release()
        summary = {"scanned": scanned, "failed": failed, "missing": missing}
        if failed:
            return {
                "status": "error",
                "message": f"{failed} library folder scan(s) did not finish successfully. See Downloads.",
                **summary,
            }
        if not scanned:
            return {
                "status": "unavailable",
                "message": "No tracked library folders are present. Add a folder in Settings.",
                **summary,
            }
        message = f"Scanned {scanned} library folder{'s' if scanned != 1 else ''}."
        if missing:
            message += f" {missing} unavailable folder{'s' if missing != 1 else ''} skipped."
        return {"status": "ok", "message": message, **summary}

    # ---- retro games (pythia.retro; tracker #1002, Design B) -------------------------------------------------
    def _rom_roots(self) -> list[str]:
        from pythia.retro import library as retro_library

        return [root["path"] for root in retro_library.rom_roots()]

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetBiosStatusResult)
    def get_bios_status(self, system: str = ""):
        """Which BIOS files a system needs (every system of the BIOS registry when ``system`` is empty), whether
        each is here with a known checksum, and the folders looked in (pythia.retro.bios)."""
        from pythia.retro import bios

        return _jsonable(bios.status(system, self._rom_roots()))

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetRomFoldersResult)
    def get_rom_folders(self):
        """The ROM roots used here (the configured ROMs folders, else ES-DE's ``~/ES-DE/ROMs``) and the ES-DE
        system folders in each, with how many ROMs each holds (pythia.retro.library)."""
        from pythia.retro import library as retro_library

        return _jsonable(retro_library.rom_folders())

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetSystemEmulatorsResult)
    def get_system_emulators(self, system: str = ""):
        """The ways a retro system can run here and the one chosen (pythia.retro.emulators); with ``system``
        empty, every system the library has ROMs of."""
        from pythia.retro import emulators

        if system:
            ids = [system]
        else:
            with self._lock:
                games = list(self._games)
            ids = sorted(
                {
                    str(variant["system"])
                    for game in games
                    for entry in game.get("entries") or []
                    for group in entry.get("versions") or []
                    for variant in group.get("variants") or []
                    if variant.get("kind") == "rom" and variant.get("system")
                }
            )
        rows = [row for row in (emulators.system_state(i) for i in ids) if row is not None]
        if system and not rows:
            return {"status": "error", "message": f"{system} is not a retro system Pythia knows."}
        return _jsonable({"status": "ok", "systems": rows})

    @method("string", "string", returns="answer")
    @_guarded
    def set_system_emulator(self, system: str, choice_id: str = ""):
        """Keeps the way a retro system runs on this computer (a choice id from get_system_emulators); an empty
        choice goes back to the default."""
        from pythia.retro import emulators

        return emulators.set_choice(system, choice_id)

    # ---- the machine's controls (pythia.system; tracker #1002, step 6c: the Quick Menu's sections) ---------------
    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetAudioStatusResult)
    def get_audio_status(self):
        """The default sound output's volume and mute, and the outputs to choose from (pythia.system.audio)."""
        from pythia.system import audio

        return audio.status()

    @method("integer", returns="answer")
    @_guarded
    @_off_the_main_thread
    def set_audio_volume(self, percent: int):
        """Sets the default output's volume, 0 to 100."""
        from pythia.system import audio

        return audio.set_volume(percent)

    @method("boolean", returns="answer")
    @_guarded
    @_off_the_main_thread
    def set_audio_muted(self, muted: bool):
        from pythia.system import audio

        return audio.set_muted(muted)

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def set_audio_output(self, output_id: str):
        """Makes one of get_audio_status's outputs the default."""
        from pythia.system import audio

        return audio.set_output(output_id)

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetDisplayStatusResult)
    def get_display_status(self):
        """Each screen backlight's brightness as a percentage (pythia.system.display)."""
        from pythia.system import display

        return display.status()

    @method("integer", "string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def set_display_brightness(self, percent: int, backlight_id: str = ""):
        """Sets a backlight's brightness (the first one when ``backlight_id`` is empty); never fully dark."""
        from pythia.system import display

        return display.set_brightness(percent, backlight_id)

    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetPerformanceStatusResult)
    def get_performance_status(self):
        """CPU load, memory in use, the hottest sensor and its level, and the power profile
        (pythia.system.performance)."""
        from pythia.system import performance

        return performance.status()

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def set_power_profile(self, profile: str):
        """Switches power-profiles-daemon's profile (one of get_performance_status's ``power_profiles``)."""
        from pythia.system import performance

        return performance.set_power_profile(profile)

    @method(returns="answer")
    @_guarded
    def get_plugin_repositories(self):
        return self._unavailable(
            "get_plugin_repositories", "Plugin repositories are planned; plugins are installed by hand today."
        )

    @method(returns="answer")
    @_guarded
    def get_scan_settings(self):
        return self._unavailable(
            "get_scan_settings",
            "Scan behaviour cannot be changed yet; a scan links exact matches and asks about the rest.",
        )

    @method("string", "string", returns="answer")
    @_guarded
    def set_engine_kind(self, game_id: str, kind: str):
        return self._unavailable(
            "set_engine_kind",
            "Correcting an engine by hand is not built yet; rescan after enabling the right engine plugin.",
        )

    @method("string", "string", "string", "string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def apply_update(self, game_id: str, version: str, source: str = "", source_record: str = ""):
        from pythia.plugins.library import steam_plugin, steam_updates_enabled

        if bool(source) != bool(source_record):
            return {"status": "error", "message": "The update source selection is incomplete. Check updates again."}
        if source and source != "steam":
            return self._unavailable(
                "apply_update", "Pythia records this source's updates but does not download or apply them yet."
            )
        if not steam_updates_enabled():
            return self._unavailable("apply_update", "Steam update review is disabled.")
        reviewed = steam_plugin.review_library_update(game_id, version, source, source_record)
        if reviewed is not None:
            return reviewed
        return self._unavailable(
            "apply_update", "Pythia records this source's updates but does not download or apply them yet."
        )

    @method(returns="answer")
    @_guarded
    def reset_identity(self):
        return self._unavailable("reset_identity", "Resetting this computer's identity is not built yet.")

    @method("boolean", returns="answer")
    @_guarded
    def set_resident_watcher(self, enabled: bool):
        return self._unavailable(
            "set_resident_watcher", "A resident watcher is not built yet; use Watch a folder on the Downloads page."
        )

    @method("string", returns="answer")
    @_guarded
    def set_sync_folder(self, path: str):
        return self._unavailable("set_sync_folder", "The library folder is set by PYTHIA_DATADIR_OVERRIDE for now.")

    # ---- modes (pythia.modes): agent mode forces manager mode ----------------
    @method("boolean", returns="answer")
    @_guarded
    @_off_the_main_thread
    def get_app_update(self, check: bool):
        from pythia import settings, updater

        reason = updater.updatable()
        if reason:
            return {"status": "ok", "available": False, "line": reason}
        with self._lock:
            running = self._app_update_running
        result = updater.check() if check and not running else {}
        current = result.get("channel") or settings.read_setting(updater.SETTING)
        return {
            "status": "ok",
            "available": True,
            "running": running,
            "channel": current if current in updater.LANES else "",
            "state": result.get("state", ""),
            "line": result.get("line", ""),
            "version": (result.get("info") or {}).get("versionName", ""),
        }

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def set_app_update_channel(self, channel: str):
        from pythia import updater

        reason = updater.updatable()
        if reason:
            return self._unavailable("set_app_update_channel", reason)
        updater.set_lane(channel)
        return {"status": "ok", "channel": channel}

    @method("string", "string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def install_app_update(self, version: str, channel: str):
        from pythia import updater

        reason = updater.updatable()
        if reason or self._on_quit is None:
            return self._unavailable("install_app_update", reason or "Pythia cannot restart from this session.")
        if channel not in updater.LANES or not updater.BUILD_TAG.fullmatch(f"v{version}"):
            raise ValueError("Check for updates before choosing an installer.")
        with self._lock:
            if self._app_update_running:
                raise ValueError("A Pythia update is already in progress. See Activity.")
            self._app_update_running = True
        job = None
        try:
            job = self._job_start("app-update", "Update Pythia", version, cancellable=True)
            threading.Thread(target=self._install_app_update_worker, args=(job, version, channel), daemon=True).start()
        except Exception:
            with self._lock:
                self._app_update_running = False
            if job is not None:
                self._job_finish(job, "Could not start the Pythia update. Try again.", ok=False)
            raise
        return {"status": "ok", "job": job}

    def _install_app_update_worker(self, job: str, version: str, channel: str) -> None:
        import shutil

        from pythia import updater

        cancelled = self._cancel_flag(job)
        last_percent = -1

        def report_progress(fraction: float) -> None:
            nonlocal last_percent
            percent = int(fraction * 20) * 5
            if percent == last_percent:
                return
            last_percent = percent
            with self._lock:
                entry = next((item for item in self._jobs if item["id"] == job), None)
                if entry is None:
                    return
                entry["progress_percent"] = percent
            self.jobsChanged.emit(self.get_jobs()["jobs"])

        last_bytes_at = -1.0

        def report_bytes(done: int, total: int):
            nonlocal last_bytes_at
            now = monotonic()
            measured = job_transfer.known_bytes(done, total)
            if measured is None or done == total or now - last_bytes_at >= 0.5:
                last_bytes_at = now
                self._job_transfer(job, True, done, total)

        installer = None
        try:
            result = updater.check()
            if cancelled():
                raise updater.UpdateCancelled
            if result.get("state") == "error":
                raise ValueError(result["line"])
            info = result.get("info") or {}
            if result.get("state") != "newer" or result.get("channel") != channel or info.get("versionName") != version:
                raise ValueError("The available update changed. Check for updates again.")
            self._job_log(job, f"Downloading Pythia {version}")
            self._job_transfer(job, True)
            try:
                installer = updater.download(
                    info, progress=report_progress, cancelled=cancelled, bytes_progress=report_bytes
                )
            finally:
                self._job_transfer(job, False)
            with self._lock:
                if cancelled():
                    raise updater.UpdateCancelled
                self._cancels.pop(job, None)
                entry = next((item for item in self._jobs if item["id"] == job), None)
                if entry is not None:
                    entry["cancellable"] = False
                    entry["detail"] = "Starting installer"
            self.jobsChanged.emit(self.get_jobs()["jobs"])
            updater.apply(installer)
        except Exception as exc:  # noqa: BLE001 -- keep the app open and show the failure in Activity
            with self._lock:
                self._cancels.pop(job, None)
                was_cancelled = cancelled()
            if installer is not None:
                shutil.rmtree(os.path.dirname(installer), ignore_errors=True)
            try:
                if was_cancelled or isinstance(exc, updater.UpdateCancelled):
                    self._job_finish(job, "Pythia update cancelled.", cancelled=True)
                else:
                    logger.exception("Could not prepare the Pythia update")
                    self._job_finish(job, str(exc) or "Could not prepare the Pythia update.", ok=False)
            finally:
                with self._lock:
                    self._app_update_running = False
            return
        self._job_finish(job, "Installer started. Pythia will close.")
        if self._on_quit is not None:
            self._on_quit()

    @method(returns="answer")
    @_guarded
    def get_modes(self):
        """Manager mode (``on``, ``locked`` while Pythia is the agent, the
        ``reason``, the ``pages`` it covers) and agent mode."""
        from pythia import modes

        return {
            "status": "ok",
            "manager": modes.manager_mode(),
            "agent": modes.agent_mode(),
            "sync": modes.sync_with_droidtop(),
            "service": modes.service_mode(),
        }

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def set_service_mode(self, action: str):
        """Service mode (docs/SPEC.md 1.10): ``enable``, ``disable`` or
        ``uninstall`` windowcast's secure-screen helper. Windows asks for
        administrator approval; this waits for the person. The page shows the
        consent before ``enable``."""
        from pythia import modes, secure_screen

        if action not in ("enable", "disable", "uninstall"):
            return {"status": "error", "message": f"{action} is not enable, disable or uninstall"}
        try:
            done = secure_screen.change(action)
        except Exception as ex:  # noqa: BLE001 -- the reason is the answer
            return {"status": "error", "message": str(ex), "service": modes.service_mode()}
        self.modesChanged.emit()
        return {"status": "ok", "message": done, "service": modes.service_mode()}

    @method("boolean", returns="answer")
    @_guarded
    def set_manager_mode(self, on: bool):
        """Turns manager mode on or off; refused, with the reason, while Pythia
        is the agent (owner, 2026-10-16: "agent mode should force manager mode")."""
        from pythia import modes

        try:
            manager = modes.set_manager_mode(on)
        except modes.ModeLocked as ex:
            self._record("warn", "pythia", f"Manager mode stays on: {ex}", "set_manager_mode")
            return {"status": "error", "message": str(ex), "locked": True}
        self._record("info", "pythia", f"Manager mode {'on' if manager['on'] else 'off'}", "set_manager_mode")
        self.modesChanged.emit()
        return {"status": "ok", "manager": manager}

    @method("string", "string", returns="answer")
    @_guarded
    def set_option(self, key: str, value: str):
        """Switches on the Settings pages whose feature has no backend yet. Each key
        gains a body when its feature lands; until then the page's switch asks,
        hears "unavailable" and goes back."""
        messages = {
            "resident_watcher": "A resident watcher is not built yet; use Watch a folder on the Downloads page.",
            "warn_conflicts": "Conflict warnings between computers are not built yet.",
            "scan_link_exact": "Scan behaviour cannot be changed yet.",
            "scan_uncertain": "Scan behaviour cannot be changed yet.",
            "serve_lan": "Game transfer between computers is planned; no transfer protocol is chosen yet.",
        }
        if key not in messages:
            return {"status": "error", "message": f"Unknown option '{key}'."}
        return self._unavailable(f"set_option:{key}", messages[key])

    @method("string", returns="answer")
    @_guarded
    def move_app_data(self, path: str):
        return self._unavailable(
            "move_app_data", "Moving the application data is not built yet; set PYTHIA_DATA_DIR before starting Pythia."
        )

    @method(returns="answer")
    @_guarded
    def get_transfer_settings(self):
        return self._unavailable(
            "get_transfer_settings", "Game transfer between computers is planned; no transfer protocol is chosen yet."
        )

    @method(returns="answer")
    @_guarded
    def get_storage_roles(self):
        return self._unavailable("get_storage_roles", "Storage roles arrive with save backups and game transfer.")

    # ---- the library as a gaming front end reads it (pythia.gaming_api; mytop-project/tracker#920) -----------------
    @method(returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetGamesResult)
    def reload_games(self):
        """Read this computer's library records again and return the current cards."""
        self.refresh_games()
        return self.get_games()

    @method(returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.GetGamesResult)
    def get_games(self, since_version: str = ""):
        """Every game as one card, from the library as it is held in memory: ``version`` (changes when any card
        does) and ``games`` (id, title, sort_name, platforms, runner, installed, last_played in epoch seconds,
        playtime_hours, favourite, art roles known, year, added, stores, sources, has_update). Given the
        ``since_version`` a client already has, a library that has not changed answers ``unchanged`` and no
        cards. gamesVersionChanged carries the new version whenever the library is read again."""
        from pythia.ipc import ui_contract

        with self._lock:
            version, cards = self._games_version, self._cards
        if since_version and since_version == version:
            return ui_contract.ok("get_games", version=version, unchanged=True, games=[])
        return _jsonable(ui_contract.ok("get_games", version=version, unchanged=False, games=cards))

    @method(returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.GetGameSystemsResult)
    def get_game_systems(self):
        """The platforms the library has: ``id``, ``name``, ``count`` (games), ``installed``, ``favourites`` and
        ``last_played`` each; a game on several platforms counts under each, one without any under "Unknown
        platform". Counted from the cards in one pass."""
        from pythia.ipc import ui_contract

        with self._lock:
            version, cards = self._games_version, self._cards
        return ui_contract.ok("get_game_systems", version=version, systems=gaming_api.systems(cards))

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    def get_game_thumbnail(self, game_id: str):
        """Return a small cover for a visible native library row."""
        from base64 import b64encode

        game = self._game_of(game_id)
        path, _ = gaming_api.art_path(game.get("entries") or [], "cover") if game else (None, None)
        if path is None:
            return self._unavailable("get_game_thumbnail", "This game has no cover.")
        try:
            info = path.stat()
            pixels = gaming_api.cover_thumbnail(path, (info.st_mtime_ns, info.st_ctime_ns, info.st_size))
        except OSError:
            return self._unavailable("get_game_thumbnail", "This cover could not be read.")
        if pixels is None:
            return self._unavailable("get_game_thumbnail", "This cover is too large.")
        return {"status": "ok", "data": b64encode(pixels).decode("ascii")}

    def _library_records(self) -> list[dict]:
        with self._lock:
            return list(self._games)

    def _game_of(self, game_id: str) -> dict | None:
        with self._lock:
            return self._games_by_id.get(game_id)

    @method("string", returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.GetGameDetailResult)
    def get_game_detail(self, game_id: str):
        """One game's page from the library held in memory: ``fields`` is what Pythia records (title, year, notes,
        platforms, runners, store ids, ownership, versions, updates, play facts) and ``missing`` names, as an
        ``unavailable`` answer each, what it does not record (genre, developer, publisher, description, rating).
        Nothing is guessed."""
        from pythia.ipc import ui_contract

        game = self._game_of(game_id)
        if game is None:
            return ui_contract.error(f"No game {game_id} in the library", slot="get_game_detail", code="no-such-game")
        from pythia.plugins.library import steam_updates_enabled

        return _jsonable(
            ui_contract.ok(
                "get_game_detail", **gaming_api.detail(game, get_system_uuid(), steam_enabled=steam_updates_enabled())
            )
        )

    @method("string", "string", returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetGameArtResult)
    def get_game_art(self, game_id: str, role: str):
        """The local file of a game's art for ``role`` (cover, banner, logo, background, icon, screenshot): ``path``,
        ``uri``, ``mime`` and ``size``, from the art already on this computer (Lutris's folders, Steam's library
        art). ``unavailable`` with the reason when there is none. Nothing is downloaded."""
        from pythia.ipc import ui_contract

        game = self._game_of(game_id)
        if game is None:
            return ui_contract.error(f"No game {game_id} in the library", slot="get_game_art", code="no-such-game")
        return gaming_api.art(game.get("entries") or [], role)

    @method("string", "string", "integer", "integer", returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetGameArtDataResult)
    def get_game_art_data(self, game_id: str, role: str, offset: int = 0, length: int = gaming_api.DEFAULT_CHUNK):
        """The bytes of a game's art file for ``role``, for a client on another computer that cannot open the file
        get_game_art names: ``length`` bytes from ``offset`` (at most 1 MiB) as ``data`` (base64), with ``mime``, the
        file's whole ``size``, this chunk's ``length`` and ``eof``. A client asks again from offset + length until
        ``eof``. ``unavailable`` with the reason when there is no such art."""
        from pythia.ipc import ui_contract

        game = self._game_of(game_id)
        if game is None:
            return ui_contract.error(f"No game {game_id} in the library", slot="get_game_art_data", code="no-such-game")
        return gaming_api.art_bytes(game.get("entries") or [], role, offset, length)

    @method("string", returns="answer")
    @_guarded
    @_off_the_main_thread
    @ipc_results.returns(ipc_results.GetGameArtListResult)
    def get_game_art_list(self, game_id: str):
        """Every art role a game has on this computer in one answer: ``roles`` (cover, banner, logo, background, icon,
        each its file's ``path``, ``uri``, ``mime`` and ``size``, or None), ``missing`` (why, for each that is None) and
        ``screenshots`` (Steam's, newest first; ``screenshot:<index>`` is the role get_game_art and get_game_art_data
        take for one). Nothing is downloaded."""
        from pythia.ipc import ui_contract

        game = self._game_of(game_id)
        if game is None:
            return ui_contract.error(f"No game {game_id} in the library", slot="get_game_art_list", code="no-such-game")
        return _jsonable(ui_contract.ok("get_game_art_list", **gaming_api.art_list(game.get("entries") or [])))

    @method("any", returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.QueryGamesResult)
    def query_games(self, query):
        """The library filtered and ordered as ``query`` says, in one pass over the cards held in memory
        (pythia.gaming_query): ``games`` (one page of cards), ``total`` (all that match) and ``facets``, how many
        games each system (droidtop-platforms id and name), runner, store, installed, favourite and decade of
        year has, each facet's counts leaving out its own filter. ``version`` is get_games's. An unusable query
        is an error that says which part."""
        from pythia.ipc import ui_contract

        with self._lock:
            version, cards = self._games_version, self._cards
        if query in (None, ""):
            query = {}
        members = None
        try:
            if isinstance(query, dict) and query.get("collection") not in (None, ""):
                found = next((c for c in game_collections.merged() if c["id"] == query["collection"]), None)
                if found is None:
                    return ui_contract.error(
                        f"No collection {query['collection']}", slot="query_games", code="no-such-collection"
                    )
                members = set(found["game_ids"])
            answer = gaming_query.run(cards, query, members)
        except gaming_query.QueryError as ex:
            return ui_contract.error(str(ex), slot="query_games", code="bad-query")
        return _jsonable(ui_contract.ok("query_games", version=version, **answer))

    # ---- collections ------------------------------------------------------------------------------------------------
    def _collections_changed(self, kind: str, collection_id: str) -> None:
        version = game_collections.version()
        self._collections_version = version
        self.collectionsChanged.emit({"kind": kind, "id": collection_id, "version": version})

    @method(returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.GetCollectionsResult)
    def get_collections(self):
        """The person's collections, each with its ``id``, ``name``, ``game_ids`` and ``count``, by name. They are
        kept in the library folder with the games (pythia.game_collections), so they are the same on every
        computer sharing it. ``version`` changes when any collection does."""
        from pythia.ipc import ui_contract

        collections = game_collections.merged()
        return ui_contract.ok("get_collections", version=game_collections.version(collections), collections=collections)

    def _collection_call(self, slot: str, change, kind: str, collection_id: str | None = None, **fields):
        from pythia.ipc import ui_contract

        try:
            result = change()
        except game_collections.CollectionError as ex:
            return ui_contract.error(str(ex), slot=slot, code=ex.code)
        collection = result[0] if isinstance(result, tuple) else result
        changed = collection["id"] if isinstance(collection, dict) else collection_id
        self._collections_changed(kind, str(changed or ""))
        extra = {"changed": result[1]} if isinstance(result, tuple) else {}
        return ui_contract.ok(slot, collection=collection if isinstance(collection, dict) else None, **extra, **fields)

    @method("string", returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.CollectionResult)
    def create_collection(self, name: str):
        """Makes an empty collection called ``name`` (no other has that name, ignoring case); answers it."""
        return self._collection_call("create_collection", lambda: game_collections.create(name), "created")

    @method("string", "string", returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.CollectionResult)
    def create_collection_with_game(self, name: str, game_id: str):
        """Creates a collection with a known game in it in one write."""
        from pythia.ipc import ui_contract

        known, _ = self._known_games([game_id])
        if not known:
            return ui_contract.error(
                "The game is no longer in the library.", slot="create_collection_with_game", code="no-such-game"
            )
        return self._collection_call(
            "create_collection_with_game", lambda: game_collections.create(name, game_ids=known), "created"
        )

    @method("string", "string", returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.CollectionResult)
    def rename_collection(self, collection_id: str, name: str):
        """Renames a collection; the newest name wins on every computer."""
        return self._collection_call(
            "rename_collection", lambda: game_collections.rename(collection_id, name), "renamed", collection_id
        )

    @method("string", returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.DeleteCollectionResult)
    def delete_collection(self, collection_id: str):
        """Deletes a collection (its games stay in the library) on every computer."""

        def change():
            game_collections.delete(collection_id)
            return collection_id

        return self._collection_call("delete_collection", change, "deleted", collection_id, deleted=True)

    @method("string", "any", returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.CollectionMembersResult)
    def add_to_collection(self, collection_id: str, game_ids):
        """Adds games (a list of game ids) to a collection. ``changed`` lists those that were not in it already,
        ``unknown`` those the library does not have (and that were not added)."""
        known, unknown = self._known_games(game_ids)
        return self._collection_call(
            "add_to_collection",
            lambda: game_collections.add_games(collection_id, known),
            "members",
            collection_id,
            unknown=unknown,
        )

    @method("string", "any", returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.CollectionMembersResult)
    def remove_from_collection(self, collection_id: str, game_ids):
        """Takes games (a list of game ids) out of a collection; ``changed`` lists those that were in it."""
        ids = [g for g in game_ids if isinstance(g, str)] if isinstance(game_ids, list) else []
        return self._collection_call(
            "remove_from_collection",
            lambda: game_collections.remove_games(collection_id, ids),
            "members",
            collection_id,
        )

    def _known_games(self, game_ids) -> tuple[list[str], list[str]]:
        ids = [g for g in game_ids if isinstance(g, str)] if isinstance(game_ids, list) else []
        with self._lock:
            have = {g.get("game_id") for g in self._games}
        return [g for g in ids if g in have], [g for g in ids if g not in have]

    # ---- running games ----------------------------------------------------------------------------------------------
    def _on_running_game(self, kind: str, info: dict):
        steam_request = None
        if kind == "started" and info.get("via") == "steam":
            with self._lock:
                steam_request = self._steam_launch_until.pop(info["game_id"], None)
        (self.gameStarted if kind == "started" else self.gameStopped).emit(_jsonable(info))
        if steam_request is not None and steam_request[1] > monotonic():
            from pythia import play

            try:
                if play.record_steam_activity(info["game_id"], steam_request[0]):
                    self.refresh_games()
            except Exception:  # noqa: BLE001 -- Activity persistence must not interrupt running-state updates
                logger.exception("Could not record Activity for Steam game %s", info["game_id"])
        if kind == "stopped" and info.get("via") == "runner":
            # The separate runner process saved Activity before it exited.
            try:
                self.refresh_games()
            except Exception:  # noqa: BLE001 -- an Activity read failure must not interrupt running-state updates
                logger.exception("Could not refresh Activity after runner game %s stopped", info["game_id"])

    @method(returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.GetRunningGamesResult)
    def get_running_games(self):
        """The games of the library that are running, oldest first: ``game_id``, ``via`` ("folder" and "runner" are
        games Pythia started; "steam" a game Steam started, read from Steam's own running-app state; "process" a game
        found running by its folder, already running when Pythia came up or started by another program), ``started_at``
        (epoch seconds, None when Pythia did not see it start), ``pid`` and ``quittable``. A game of Steam's is not
        quittable: Steam ends it, and has no route that ends one game from outside."""
        from pythia.ipc import ui_contract

        return ui_contract.ok(
            "get_running_games",
            games=running.TRACKER.games(),
            scope="Games Pythia started, games Steam says it is running, and games found running by their folder",
        )

    @method("string", returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.QuitGameResult)
    def quit_game(self, game_id: str):
        """Asks a running game to end (its process group gets SIGTERM; taskkill on Windows): one Pythia started, or one
        found running by its folder. The end is told as gameStopped. ``unavailable`` with the reason for a game
        Steam started (Steam ends it), and for one Pythia has no hold of."""
        from pythia.ipc import ui_contract

        if not running.TRACKER.quit(game_id):
            return self._unavailable("quit_game", running.TRACKER.why_not(game_id))
        self._record("info", "pythia", f"Asked {game_id} to end", "quit_game")
        return ui_contract.ok("quit_game", game_id=game_id, asked=True)

    # ---- jobs ------------------------------------------------------------------------------------------------------
    @method("string", returns="answer")
    @_guarded
    @ipc_results.returns(ipc_results.CancelJobResult)
    def cancel_job(self, job_id: str):
        """Stops a running job where Pythia can. The folder watch stops (stop_watch). A scan, a look, adding a
        reviewed look, a store scan, a sync, an update check and combining records stop between two items: the
        job's flag is set and its worker ends at the next item, what it did staying done (the job then ends with
        ``cancelled`` true). A Pythia update can stop before handing off the installer. Other jobs may not support
        cancellation and
        the answer says so (``unavailable``); a job that already ended says that."""
        from pythia.ipc import ui_contract

        with self._lock:
            job = next((j for j in self._jobs if j["id"] == job_id), None)
            watch_stop = self._watch_stop_event if self._watcher and self._watcher.get("job") == job_id else None
        if job is None:
            return ui_contract.error("This job is no longer in Activity.", slot="cancel_job", code="no-such-job")
        if job["state"] != "running":
            return self._unavailable("cancel_job", f"This job already ended ({job['state']}).")
        if watch_stop is not None:
            with self._lock:
                state = job["state"]
                if state == "running":
                    job["stopping"] = True
                    watch_stop.set()
            if state != "running":
                return self._unavailable("cancel_job", f"This job already ended ({state}).")
            self.jobsChanged.emit(self.get_jobs()["jobs"])
            self._emit_intake()
            return ui_contract.ok("cancel_job", job=job_id, stopping=True)
        with self._lock:
            flag = self._cancels.get(job_id)
            state = job["state"]
            requested = False
            if state == "running" and job.get("cancellable") and flag is not None:
                requested = True
                job["stopping"] = True
                flag.set()
        if requested:
            self.jobsChanged.emit(self.get_jobs()["jobs"])
            return ui_contract.ok("cancel_job", job=job_id, stopping=True)
        if state != "running":
            return self._unavailable("cancel_job", f"This job already ended ({state}).")
        return self._unavailable(
            "cancel_job",
            f"Pythia cannot stop a {job['kind']} job half way; it runs to its end. "
            "The folder watch, scans, looks, store scans, syncs, update checks and combining records can be stopped.",
        )
