"""CI only (packaging/ci/package-launch.sh): run inside the installed Linux package.

``pythia --pythia-script /ci/package_launch.py --out DIR window`` opens the packaged window the way the installed
program does (the same environment, so the same display discovery), takes a screenshot once it shows what a person
would see, and fails on a crash, a missing theme or a smoke that does not finish.

``... --out DIR no-display`` checks that with no reachable display Pythia says so in words instead of starting a
window that aborts.

Data directories come from PYTHIA_DATA_DIR and PYTHIA_DATADIR_OVERRIDE, set by the caller before Pythia starts.
"""

import os
import shutil
import subprocess
import sys
import threading
import time
from pathlib import Path

OVERRIDES = (
    "PYTHIA_GAMING_THEME",
    "PYTHIA_BUNDLED_GAMING_THEME",
    "PYTHIA_BUNDLED_PORTRAIT_THEME",
    "PYTHIA_BUNDLED_UI_SOUNDS",
)
DISPLAY_SETTINGS = ("WAYLAND_DISPLAY", "DISPLAY", "XAUTHORITY", "XDG_RUNTIME_DIR")


def screenshot(environment: dict[str, str], target: Path) -> str:
    """A picture of the whole screen the window is on; returns what was used, or why none was taken."""
    if environment.get("WAYLAND_DISPLAY") and shutil.which("grim"):
        command = ["grim", str(target)]
    elif environment.get("DISPLAY") and shutil.which("import"):
        command = ["import", "-window", "root", str(target)]
    else:
        return "no screenshot tool for this display"
    result = subprocess.run(command, env=environment, capture_output=True, text=True, timeout=30, check=False)
    return f"{command[0]} status {result.returncode} {result.stderr.strip()}".strip()


def window(executable: Path, environment: dict[str, str], out: Path) -> list[str]:
    from pythia.ipc import host
    from pythia.ui.backend import Backend

    failures: list[str] = []
    for override in OVERRIDES:
        # The packaged themes and sounds must be found by the executable's own lookup.
        environment.pop(override, None)
    backend = Backend()
    server = host.start(backend)
    if server is None:
        return ["the packaged backend could not start"]
    stop = threading.Event()

    def emit() -> None:
        while not stop.wait(0.2):
            backend.gamesChanged.emit()

    threading.Thread(target=emit, daemon=True).start()
    log_path = out / "ui.log"
    shot = "window never reached the ready state"
    try:
        with open(out / "ui-stderr.log", "w", encoding="utf-8") as stderr:
            process = subprocess.Popen(
                [str(executable), "--smoke"],
                cwd=executable.parent,
                env=environment,
                stdout=subprocess.PIPE,
                stderr=stderr,
                text=True,
            )
            lines: list[str] = []
            deadline = time.monotonic() + 180
            assert process.stdout is not None
            with open(log_path, "w", encoding="utf-8") as log:
                for line in process.stdout:
                    lines.append(line.rstrip("\n"))
                    log.write(line)
                    log.flush()
                    if line.startswith("smoke: ready"):
                        shot = screenshot(environment, out / "window.png")
                    if time.monotonic() > deadline:
                        process.kill()
                        failures.append("the window did not finish its smoke within 180 seconds")
                        break
            status = process.wait(timeout=30)
    finally:
        stop.set()
        server.stop()
    (out / "screenshot.txt").write_text(shot + "\n", encoding="utf-8")
    text = "\n".join(lines)
    if status < 0:
        failures.append(f"the window was killed by signal {-status}")
    elif status != 0:
        failures.append(f"the window exited with status {status}")
    for expected, meaning in (
        ("ui: rendered library games=", "the library never drew"),
        ("ui: loaded bundled Gaming Mode theme", "the packaged Gaming Mode theme did not load"),
        ("smoke: ok", "the smoke did not finish"),
    ):
        if expected not in text:
            failures.append(f"{meaning} (no '{expected}' line)")
    return failures


def main() -> int:
    arguments = sys.argv[1:]
    if len(arguments) != 3 or arguments[0] != "--out" or arguments[2] not in ("window", "no-display"):
        print("usage: --out DIR window|no-display", file=sys.stderr)
        return 2
    out, mode = Path(arguments[1]), arguments[2]
    out.mkdir(parents=True, exist_ok=True)

    from pythia.ui import native_host
    from pythia.ui.startup_error import bundled_frontend

    display_problem = getattr(native_host, "display_problem", None)
    if display_problem is None:
        failure = "this build has no display discovery (pythia.ui.native_host.display_problem is missing)"
        (out / "result.txt").write_text(failure + "\n", encoding="utf-8")
        print(f"FAILED: {failure}", flush=True)
        return 1

    executable = bundled_frontend()
    environment = native_host._frontend_environment(executable)
    found = "\n".join(f"{name}={environment.get(name, '')}" for name in DISPLAY_SETTINGS)
    (out / "display.txt").write_text(found + "\n", encoding="utf-8")
    print(found, flush=True)
    problem = display_problem(environment)

    if mode == "no-display":
        if problem is None:
            failures = [f"a display was reported where none is reachable: {found}"]
        elif "could not find a desktop" not in problem:
            failures = [f"the no-display message changed: {problem}"]
        else:
            print(f"no-display message: {problem}", flush=True)
            failures = []
    elif problem is not None:
        failures = [f"no display was found: {problem}"]
    else:
        failures = window(executable, environment, out)

    (out / "result.txt").write_text(("ok" if not failures else "\n".join(failures)) + "\n", encoding="utf-8")
    for failure in failures:
        print(f"FAILED: {failure}", flush=True)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
