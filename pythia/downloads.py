"""
launch_and_watch(command, watch_dir): launches an external downloader/tool (f95checker,
a browser, whatever) as its own normal window and passively watches a folder for new
files afterward, rather than requiring the tool to report back to Pythia directly.
Pythia never moves, extracts, or otherwise touches what shows up here -- `on_new_file`
just gets a path; deciding what to do with it (e.g. handing it to onboarding) is the
caller's job. watch(watch_dir) is the same folder poll without launching anything
(2026-10-14: the web UI's "Watch a folder" with no program to run).

StdoutWatcher is defined as an interface for line-based progress/completion parsing
but ships with no concrete implementation -- f95checker's actual CLI output format
needs to be inspected before writing real parsing rules for it (see the Milestone 2
plan's Deferred section). The folder-watch path already covers browser-driven
downloads regardless of which tool is doing the downloading.
"""

import subprocess
import threading
import time
from pathlib import Path
from typing import Callable, Optional

DEFAULT_POLL_INTERVAL = 3.0
_PARTIAL_SUFFIXES = (".crdownload", ".part", ".partial", ".download")


class StdoutWatcher:
    """Interface for a line-based progress/completion parser fed each stdout line of
    a launched process. No concrete implementation ships yet -- see module docstring."""

    def on_line(self, line: str):
        raise NotImplementedError


def _snapshot(watch_dir: Path) -> set[str]:
    paths = list(watch_dir.iterdir())
    # Some browsers create both a placeholder and a partial file beside it.
    # Ignore the placeholder until the browser removes the partial file.
    incomplete = {
        path.name[:-len(suffix)]
        for path in paths
        if (suffix := path.suffix.lower()) in _PARTIAL_SUFFIXES
    }
    return {
        path.name
        for path in paths
        if path.name not in incomplete and path.suffix.lower() not in _PARTIAL_SUFFIXES and path.is_file()
    }


def _poll(
    watch_dir: Path, seen: set[str] | None, on_new_file, poll_interval: float, stop_event, proc=None, stop_when_process_exits=True,
    on_read_error=None,
):
    """The folder poll both entry points share: report files not in `seen` (the
    listing taken before anything was launched), until `stop_event` is set (or the
    launched process exits). Without a pre-launch listing, the first readable
    snapshot establishes the baseline."""
    read_failed = False
    while stop_event is None or not stop_event.is_set():
        # Take the final snapshot after observing exit so it includes files
        # the downloader finished writing just before it exited.
        process_exited = proc is not None and stop_when_process_exits and proc.poll() is not None
        try:
            current = _snapshot(watch_dir)
        except OSError as error:
            if process_exited and (stop_event is None or not stop_event.is_set()):
                raise OSError("The program exited before Pythia could read the download folder.") from error
            # A temporary read failure doesn't make everything new next time.
            current = seen
            if not read_failed and on_read_error is not None:
                on_read_error(True)
            read_failed = True
        else:
            if read_failed and on_read_error is not None:
                on_read_error(False)
            read_failed = False
        if current is not None and seen is not None:
            for name in sorted(current - seen):
                if stop_event is not None and stop_event.is_set():
                    return
                on_new_file(watch_dir / name)
        seen = current

        if process_exited:
            break
        if stop_event is None:
            time.sleep(poll_interval)
        elif stop_event.wait(poll_interval):
            break


def watch(
    watch_dir: Path,
    on_new_file: Callable[[Path], None],
    poll_interval: float = DEFAULT_POLL_INTERVAL,
    stop_event: Optional[threading.Event] = None,
    on_read_error: Callable[[bool], None] | None = None,
) -> None:
    """Poll `watch_dir` (in the calling thread) for files that appear from now on,
    calling `on_new_file(path)` for each, until `stop_event` is set."""
    watch_dir = Path(watch_dir)
    _poll(watch_dir, None, on_new_file, poll_interval, stop_event, on_read_error=on_read_error)


def launch_and_watch(
    command,
    watch_dir: Path,
    on_new_file: Callable[[Path], None],
    stdout_watcher: Optional[StdoutWatcher] = None,
    poll_interval: float = DEFAULT_POLL_INTERVAL,
    stop_when_process_exits: bool = True,
    stop_event: Optional[threading.Event] = None,
    on_read_error: Callable[[bool], None] | None = None,
    *,
    create_folder: bool = True,
) -> subprocess.Popen | None:
    """
    Launch `command` as its own process/window, then poll `watch_dir` (in the calling
    thread -- run this on a background thread yourself, same pattern as onboarding/
    scanning) for files that appear after launch, calling `on_new_file(path)` for each
    new one. Returns the process handle once watching stops, either because the
    process exited (if stop_when_process_exits) or `stop_event` was set.
    Returns None if the watch was stopped before starting the program.
    """
    watch_dir = Path(watch_dir)
    if create_folder:
        watch_dir.mkdir(parents=True, exist_ok=True)
    seen = _snapshot(watch_dir)
    if stop_event is not None and stop_event.is_set():
        return None

    stdout_pipe = subprocess.PIPE if stdout_watcher else None
    proc = subprocess.Popen(command, stdout=stdout_pipe, stderr=subprocess.STDOUT, text=True)

    if stdout_watcher:

        def _read_stdout():
            for line in proc.stdout:
                stdout_watcher.on_line(line.rstrip("\n"))

        threading.Thread(target=_read_stdout, daemon=True).start()

    _poll(watch_dir, seen, on_new_file, poll_interval, stop_event, proc, stop_when_process_exits, on_read_error)
    return proc


def downloader_watching(watcher: dict | None, plugin_id: str) -> str | None:
    """The folder `plugin_id` is watching: the watch's folder when that
    downloader started it, else None. A watch started for no downloader, or
    for another, is not this one's (mytop-project/tracker#538 retest D4: every
    downloader said Watching)."""
    if not watcher or watcher.get("plugin") != plugin_id:
        return None
    return watcher.get("folder")
