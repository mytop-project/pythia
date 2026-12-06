"""CI only: the frozen Python host serves the bundled native window with no Qt."""

import importlib.util
import os
import struct
import subprocess
import sys
import tempfile
import threading
import time
from multiprocessing.connection import Client
from pathlib import Path


def pcm16_frames(data: bytes) -> int:
    """Frames in a 16-bit PCM WAV, 0 when it is not one. The frozen host has no ``wave`` module."""
    if data[:4] != b"RIFF" or data[8:12] != b"WAVE":
        return 0
    position, bits, channels, size = 12, 0, 0, 0
    while position + 8 <= len(data):
        name, length = data[position : position + 4], struct.unpack_from("<I", data, position + 4)[0]
        body = position + 8
        if name == b"fmt " and length >= 16:
            audio_format, channels, _rate, _bytes_per_second, _align, bits = struct.unpack_from("<HHIIHH", data, body)
            if audio_format != 1:
                return 0
        elif name == b"data":
            size = length
            break
        position = body + length + (length & 1)
    return size // (channels * 2) if bits == 16 and channels else 0


def require_packaged_themes(executable: Path, environment: dict[str, str]) -> None:
    """Probe the packaged files directly so a checkout or user override cannot satisfy this check."""
    png = b"\x89PNG\r\n\x1a\n"
    assets = {
        "decaffe-es-de": (
            ("assets/images/background.png", png),
            ("assets/fonts/bold.ttf", b"\x00\x01\x00\x00"),
        ),
        "slate-es-de": (
            ("core/images/background.png", png),
            ("core/fonts/Exo2-RegularCondensed.otf", b"OTTO"),
        ),
    }
    for directory, resources in assets.items():
        theme_dir = executable.parent / "themes" / directory
        theme = theme_dir / "theme.xml"
        assert theme.is_file(), f"Missing packaged Gaming Mode theme: {theme}"
        for name, signature in resources:
            resource = theme_dir / name
            assert resource.is_file(), f"Missing packaged Gaming Mode theme asset: {resource}"
            with resource.open("rb") as data:
                assert data.read(len(signature)) == signature, f"Invalid packaged Gaming Mode theme asset: {resource}"
        subprocess.run(
            [str(executable), "--probe-theme", str(theme)],
            cwd=executable.parent,
            env=environment,
            check=True,
            timeout=30,
        )


def require_packaged_ui_sounds(executable: Path) -> None:
    """Validate the installed cues without letting a source checkout supply them."""
    directory = executable.parent / "ui-sounds"
    roles = (
        "back",
        "bump",
        "confirm",
        "favorite",
        "launch",
        "modal_hide",
        "modal_show",
        "move",
        "page_in",
        "page_out",
        "panel_close",
        "panel_open",
        "slider",
        "system",
        "tab",
        "toast",
        "toggle_off",
        "toggle_on",
    )
    for role in roles:
        cue = directory / f"{role}.wav"
        assert cue.is_file(), f"Missing packaged Gaming Mode sound: {cue}"
        assert pcm16_frames(cue.read_bytes()) > 0, f"Invalid PCM cue: {cue}"


def check_window(executable: Path) -> None:
    from pythia.ipc import host
    from pythia.ui.backend import Backend
    from pythia.ui.native_host import _frontend_environment

    environment = _frontend_environment(executable)
    check_themes = os.environ.get("PYTHIA_REQUIRE_PACKAGED_THEMES") == "1"
    if check_themes:
        # Exercise the native executable's own lookup in the installed layout.
        for override in (
            "PYTHIA_GAMING_THEME",
            "PYTHIA_BUNDLED_GAMING_THEME",
            "PYTHIA_BUNDLED_PORTRAIT_THEME",
            "PYTHIA_BUNDLED_UI_SOUNDS",
        ):
            environment.pop(override, None)
        require_packaged_themes(executable, environment)
        require_packaged_ui_sounds(executable)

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
            env=environment,
            capture_output=True,
            text=True,
            timeout=150,
            check=False,
        )
        print(completed.stdout, flush=True)
        print(completed.stderr, file=sys.stderr, flush=True)
        assert completed.returncode == 0, completed.returncode
        assert "ui: rendered library games=" in completed.stdout
        if check_themes:
            assert "ui: loaded bundled Gaming Mode theme" in completed.stdout
        assert "smoke: ok" in completed.stdout
    finally:
        stop.set()
        worker.join(timeout=5)
        server.stop()


def main() -> None:
    from pythia.ui.startup_error import bundled_frontend

    launcher = Path(sys.executable)
    executable = bundled_frontend()
    # A packaged Linux command can be a symlink in /usr/bin. Scan its actual
    # installation tree while launching through the same command as the caller.
    root = executable.parent.parent if sys.platform.startswith("linux") else launcher.parent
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

        if sys.platform == "win32":
            launcher = root / "Pythia.exe"
        with tempfile.TemporaryFile(mode="w+") as log:
            launcher_env = os.environ.copy()
            launcher_env.pop("PYTHIA_NATIVE_UI", None)
            application = subprocess.Popen([str(launcher)], env=launcher_env, stdout=log, stderr=log)
            try:
                deadline = time.monotonic() + 120
                while time.monotonic() < deadline:
                    assert application.poll() is None, "installed native launcher exited during startup"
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
                if sys.platform.startswith("linux"):
                    # The installed desktop action must reuse the live native host.
                    subprocess.run(
                        [str(launcher), "--ui", "native"],
                        env=launcher_env,
                        stdout=log,
                        stderr=log,
                        check=True,
                        timeout=30,
                    )
                assert application.poll() is None, "installed native launcher exited before quit"
                # Keep connection and authentication exceptions visible in CI. The ordinary
                # CLI treats both as "no running instance" and attempts to start one.
                with Client(instance.address(), authkey=bytes.fromhex(key.read_text("ascii").strip())) as channel:
                    channel.send({"op": "quit", "args": {}})
                    assert channel.poll(15), "installed command channel did not reply to quit"
                    assert channel.recv() == {"done": 0}, "installed host rejected quit"
                assert application.wait(timeout=15) == 0, "installed native launcher failed"
            finally:
                if application.poll() is None:
                    application.terminate()
                    application.wait(timeout=15)
                log.seek(0)
                print(log.read(), flush=True)
    print("qt-free installed bundle: ok", flush=True)


if __name__ == "__main__":
    main()
