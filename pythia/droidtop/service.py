"""Serving paired handhelds while Pythia runs (``pythia._native.service``):
the same service as ``droidtop-agent run``, on the agent's own threads."""

import threading
from collections.abc import Callable

from pythia.droidtop.native import AgentError, available, submodule, why_unavailable
from pythia.util.log import logger

_serving_lock = threading.Lock()
_startup = threading.Condition()
_starting = False
_startup_error: str | None = None
_completion_callbacks: list[Callable[[], None]] = []


def serve() -> dict:
    """Hands the agent Pythia's library, then serves paired handhelds (LAN,
    discovery, WireGuard, the rendezvous, the cloud share). Raises AgentError
    when another agent (droidtop-agent, or another Pythia) already serves
    this computer: that one keeps serving, over the same files."""
    from pythia.droidtop import library  # noqa: PLC0415 (library imports the agent modules)

    with _serving_lock:
        library.export()
        return submodule("service").serve()


def serving() -> dict:
    """Current service state, independent of the person's configured choice."""
    # The native service holds its own lock while binding. Report the actual
    # startup attempt without blocking UI reads behind that lock.
    with _startup:
        if _starting:
            return {"state": "starting"}
    status = submodule("service").serving()
    with _startup:
        if _starting:
            return {"state": "starting"}
        startup_error = _startup_error
    if status.get("state") != "serving" and startup_error:
        return {**status, "state": "failed", "reason": startup_error}
    return status


def wait_for_start(timeout: float = 30.0) -> dict:
    """Wait for the current startup attempt, not for an unbounded service lifetime."""
    with _startup:
        _startup.wait_for(lambda: not _starting, timeout=timeout)
    return serving()


def when_start_finished(callback: Callable[[], None]) -> None:
    """Refresh a newly opened frontend if startup is still in progress."""
    with _startup:
        if _starting and callback not in _completion_callbacks:
            _completion_callbacks.append(callback)


def _finish_start(error: str | None) -> None:
    global _starting, _startup_error
    with _startup:
        _startup_error = error
        _starting = False
        callbacks = tuple(_completion_callbacks)
        _completion_callbacks.clear()
        _startup.notify_all()
    for callback in callbacks:
        try:
            callback()
        except Exception:  # a front end listener must not break the service state
            logger.exception("Could not update handheld sync status")


def start_in_background(on_finished: Callable[[], None] | None = None) -> None:
    """Start the configured service once, including takeover and library export.

    Concurrent startup requests join the same attempt. Failure leaves the
    configured choice unchanged so the person can retry.
    """
    global _starting, _startup_error
    if not available():
        logger.info("Not serving droidtop handhelds: %s", why_unavailable())
        return
    with _startup:
        if on_finished is not None and on_finished not in _completion_callbacks:
            _completion_callbacks.append(on_finished)
        if _starting:
            return
        _starting = True
        _startup_error = None

    def run():
        error = None
        try:
            from pythia.droidtop import takeover  # noqa: PLC0415

            # Read native state here, not the wrapper's in-progress state.
            if submodule("service").serving().get("state") == "serving":
                return
            if not takeover.serves():
                logger.info(
                    "Sync with droidtop is off: Pythia does not listen for handhelds, announce this computer "
                    "or write droidtop-agent's folder"
                )
                return
            taken = takeover.take_over()
            if taken["turned_off"]:
                logger.info("droidtop-agent start at sign-in was turned off: %s", taken["turned_off"])
            if taken["still_running"]:
                raise AgentError("The separate handheld agent is still running. Stop it before Pythia starts serving.")
            from pythia.droidtop import launch  # noqa: PLC0415

            launch.register()
            started = serve()
            if started.get("state") != "serving":
                raise AgentError(started.get("reason") or "Handheld sync did not start.")
            from pythia.droidtop import store  # noqa: PLC0415

            logger.info("Serving droidtop handhelds as %s", store.identity().get("name"))
        except AgentError as ex:
            error = str(ex) or "Handheld sync could not start."
            logger.warning("Not serving droidtop handhelds: %s", ex)
        except Exception as ex:  # keep a front end alive whatever the agent does
            error = "Handheld sync could not start. See Diagnostics for details."
            logger.exception("The droidtop agent failed to start: %s", ex)
        finally:
            _finish_start(error)

    try:
        threading.Thread(target=run, name="droidtop-agent", daemon=True).start()
    except RuntimeError:
        _finish_start("The handheld sync worker could not start. See Diagnostics for details.")
        logger.exception("Could not start the droidtop agent worker")


def events(since: int = 0, wait: float = 0.0) -> list[dict]:
    """What the service did after event ``since`` (0: the last 500), oldest
    first: ``seq``, ``ms``, ``level`` ("info", "warn"), ``kind`` ("launch",
    "arrived", "session", "library", "saves"...), ``message`` and what it is
    about (``peer``, ``device``, ``title``, ``key``...). With ``wait`` it waits
    that many seconds for an event when there is none yet, without holding
    the interpreter."""
    return submodule("service").events(since=since, wait=wait)
