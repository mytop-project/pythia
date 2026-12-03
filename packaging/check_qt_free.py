"""CI only: the frozen Python host serves the bundled native window with no Qt."""

import importlib.util
import os
import subprocess
import sys
import tempfile
import threading
import time
from multiprocessing.connection import Client
from pathlib import Path


def check_window(executable: Path) -> None:
    from pythia.ipc import host
    from pythia.ui.backend import Backend
    from pythia.ui.native_host import _frontend_environment

    backend = Backend()
    server = host.start(backend)
    assert server is not None, "frozen backend could not start"
    stop = threading.Event()

    def emit() -> None:
        while not stop.wait(0.2):
            backend.gamesChanged.emit()

    worker = threading.Thread(target=emit, daemon=True)
    worker.start()
    try:
        completed = subprocess.run(
            [str(executable), "--smoke"],
            cwd=executable.parent,
            env=_frontend_environment(),
            capture_output=True,
            text=True,
            timeout=150,
            check=False,
        )
        print(completed.stdout, flush=True)
        print(completed.stderr, file=sys.stderr, flush=True)
        assert completed.returncode == 0, completed.returncode
        assert "ui: rendered library games=" in completed.stdout
        assert "smoke: ok" in completed.stdout
    finally:
        stop.set()
        worker.join(timeout=5)
        server.stop()


def main() -> None:
    from pythia.ui.startup_error import bundled_frontend

    root = Path(sys.executable).resolve().parent
    executable = bundled_frontend()
    assert executable.is_file() and os.access(executable, os.X_OK), f"Missing or non-executable shared UI: {executable}"
    if sys.argv[1:] == ["--window-only"]:
        check_window(executable)
        return
    excluded_modules = (
        "PySide6",
        "PyQt6",
        "PyQt5",
        "pythia.ipc.qt",
        "pythia.pad",
        "pythia.ui.bigpicture",
        "pythia.ui.desktop",
        "pythia.ui.mode",
        "pythia.ui.tray",
        "pythia.ui.webview",
    )
    for module in excluded_modules:
        assert importlib.util.find_spec(module) is None, f"{module} is importable in the frozen host"
    # macOS bundles put linked frameworks and resources beside MacOS, not inside it.
    mac_bundle = sys.platform == "darwin" and root.name == "MacOS" and root.parent.name == "Contents"
    package = root.parent if mac_bundle else root
    forbidden = [
        path
        for path in package.rglob("*")
        if (
            (path.is_file() and ("pyside" in path.name.lower() or path.name.lower().startswith(("qt6", "libqt6"))))
            or (path.is_dir() and path.name.lower().startswith("qt") and path.suffix.lower() == ".framework")
        )
    ]
    assert not forbidden, forbidden
    with tempfile.TemporaryDirectory(prefix="pythia-native-bundle-") as data:
        os.environ["PYTHIA_DATA_DIR"] = data
        os.environ["PYTHIA_DATADIR_OVERRIDE"] = str(Path(data) / "datadir")
        # Run the standalone backend in a separate process. Windows can retain
        # a pipe while its accept thread is blocked, even after Server.stop().
        subprocess.run(
            [sys.executable, "--pythia-script", __file__, "--window-only"],
            check=True,
            timeout=180,
        )
        os.environ["PYTHIA_DATA_DIR"] = str(Path(data) / "launcher")
        os.environ["PYTHIA_DATADIR_OVERRIDE"] = str(Path(data) / "launcher" / "datadir")
        # Exercise the no-argument entry point used by the installed shortcuts.
        from pythia import instance
        from pythia.ui.native_host import _frontend_environment

        launcher = root / "Pythia.exe" if sys.platform == "win32" else Path(sys.executable)
        with tempfile.TemporaryFile(mode="w+") as log:
            launcher_env = os.environ.copy()
            launcher_env.pop("PYTHIA_NATIVE_UI", None)
            applications = []
            try:
                for _ in range(2):
                    applications.append(subprocess.Popen([str(launcher)], env=launcher_env, stdout=log, stderr=log))
                deadline = time.monotonic() + 120
                while time.monotonic() < deadline:
                    assert any(app.poll() is None for app in applications), "both installed launchers exited during startup"
                    if instance.request("check_native_frontend", {"path": str(executable)}) != 0:
                        time.sleep(0.5)
                        continue
                    probe = subprocess.run(
                        [str(executable), "--probe"],
                        cwd=executable.parent,
                        env=_frontend_environment(),
                        capture_output=True,
                        text=True,
                        timeout=15,
                        check=False,
                    )
                    if probe.returncode == 0:
                        assert '"server":"pythia"' in probe.stdout, probe.stdout
                        break
                    time.sleep(0.5)
                else:
                    raise AssertionError("installed native launcher did not serve authenticated IPC")
                key = instance.key_path()
                assert key.is_file(), "installed launcher did not create its command-channel key"
                deadline = time.monotonic() + 15
                while all(app.poll() is None for app in applications) and time.monotonic() < deadline:
                    time.sleep(0.1)
                owners = [app for app in applications if app.poll() is None]
                assert len(owners) == 1, "two simultaneous launches did not leave exactly one native host"
                assert all(app.returncode == 0 for app in applications if app is not owners[0]), "the second launch did not reach the owner"
                # Keep connection and authentication exceptions visible in CI. The ordinary
                # CLI treats both as "no running instance" and attempts to start one.
                with Client(instance.address(), authkey=bytes.fromhex(key.read_text("ascii").strip())) as channel:
                    channel.send({"op": "quit", "args": {}})
                    assert channel.poll(15), "installed command channel did not reply to quit"
                    assert channel.recv() == {"done": 0}, "installed host rejected quit"
                assert owners[0].wait(timeout=15) == 0, "installed native launcher failed"
            finally:
                for app in applications:
                    if app.poll() is None:
                        app.terminate()
                        app.wait(timeout=15)
                log.seek(0)
                print(log.read(), flush=True)
    print("qt-free installed bundle: ok", flush=True)


if __name__ == "__main__":
    main()
