"""Run the Python backend and the shared Compose frontend without Qt."""

import os
import shutil
import stat
import subprocess
import sys
import threading
import time
from contextlib import suppress
from pathlib import Path

from pythia import instance
from pythia.droidtop import commands
from pythia.ipc import host
from pythia.ui.backend import Backend
from pythia.ui.startup_error import report_startup_error, request_existing_window, wayland_socket_identity
from pythia.util.desktop_open import desktop_process_environment
from pythia.util.log import LOG_FILENAME, logger


def _runtime_directories(environment: dict[str, str], uid: int, host_root: Path) -> list[Path]:
    """Where a desktop session keeps its sockets: this process's own, then the host's seen from inside a container."""
    directories = []
    for candidate in (
        environment.get("XDG_RUNTIME_DIR"),
        f"/run/user/{uid}",
        # A distrobox or toolbox mounts the host's /run here; its own /run/user/<uid> is empty.
        str(host_root / "run" / "user" / str(uid)),
    ):
        if candidate and Path(candidate) not in directories and Path(candidate).is_dir():
            directories.append(Path(candidate))
    return directories


def _is_socket(path: Path) -> bool:
    try:
        return stat.S_ISSOCK(path.stat().st_mode)
    except OSError:
        return False


def find_host_display(
    environment: dict[str, str], uid: int | None = None, host_root: Path = Path("/run/host")
) -> list[str]:
    """Point the window at the desktop's display when the environment does not reach it.

    Inside a container the desktop's Wayland socket and X authority live under the host's runtime directory, and
    nothing in the container's environment names them. This keeps a working setting, otherwise looks for the
    desktop's socket and X authority, and changes `environment` only where it finds one. Returns what it set, for
    the log.
    """
    if uid is None:
        uid = os.getuid() if hasattr(os, "getuid") else 0
    directories = _runtime_directories(environment, uid, host_root)
    found: list[str] = []

    wayland = environment.get("WAYLAND_DISPLAY", "")
    if wayland.startswith("/"):
        wayland_candidates = [Path(wayland)]
    else:
        wayland_candidates = [directory / wayland for directory in directories] if wayland else []
    if not any(_is_socket(candidate) for candidate in wayland_candidates):
        for directory in directories:
            sockets = sorted(
                path for path in directory.glob("wayland-*") if not path.name.endswith(".lock") and _is_socket(path)
            )
            if sockets:
                environment["WAYLAND_DISPLAY"] = str(sockets[0])
                found.append(f"WAYLAND_DISPLAY={sockets[0]}")
                break
    elif wayland and not wayland.startswith("/"):
        # Written relative to a directory the window's own environment does not name; say where it is.
        socket = next(candidate for candidate in wayland_candidates if _is_socket(candidate))
        if environment.get("XDG_RUNTIME_DIR") != str(socket.parent):
            environment["WAYLAND_DISPLAY"] = str(socket)
            found.append(f"WAYLAND_DISPLAY={socket}")

    authority = environment.get("XAUTHORITY")
    if environment.get("DISPLAY") and not (authority and Path(authority).is_file()):
        candidates = [path for directory in directories for path in sorted(directory.glob("xauth_*")) if path.is_file()]
        candidates.append(Path.home() / ".Xauthority")
        authority_file = next((path for path in candidates if path.is_file()), None)
        if authority_file is not None:
            environment["XAUTHORITY"] = str(authority_file)
            found.append(f"XAUTHORITY={authority_file}")
    return found


def display_problem(environment: dict[str, str]) -> str | None:
    """Why no window can open, in words that say what to set; None when a display is named or found."""
    if environment.get("WAYLAND_DISPLAY") or environment.get("DISPLAY"):
        return None
    return (
        "Pythia could not find a desktop to draw its window on: no Wayland socket or X display is reachable from "
        "here. Start Pythia from a desktop session, or set WAYLAND_DISPLAY (for a container, the path to the host's "
        "socket under /run/host/run/user/<your id>/) or DISPLAY."
    )


def _frontend_environment(executable: Path | None = None) -> dict[str, str]:
    environment = desktop_process_environment()
    lavender = sys.platform.startswith("linux") and environment.get("LAVENDER_SESSION") == "1"
    if lavender:
        # The foreground and its picker are ordinary clients of the same
        # Lavender compositor. Do not inherit the shell's private Wayland
        # connection or fall back to an unrelated X display.
        environment.pop("WAYLAND_SOCKET", None)
        environment.pop("DISPLAY", None)
    if executable is not None:
        if sys.platform.startswith("linux"):
            # Plasma matches the native window to the installed desktop entry.
            environment["SDL_APP_ID"] = "net.pythia.Pythia"
            # SDL's libdecor loads the system GTK3 plugin, which clashes with the libpng the window bundles and
            # crashes it on Wayland desktops with GTK3 installed. SDL then draws its own window decorations.
            environment.setdefault("SDL_VIDEO_WAYLAND_ALLOW_LIBDECOR", "0")
            if not lavender:
                for setting in find_host_display(environment):
                    logger.info("Using the desktop's display: %s", setting)
        source_assets = Path(__file__).resolve().parents[2] / "ui-native/vendor/mytop-ui/gaming-ui/src/main/assets"
        directories = (executable.parent / "themes", source_assets / "themes")
        for variable, theme in (
            ("PYTHIA_BUNDLED_GAMING_THEME", "decaffe-es-de"),
            ("PYTHIA_BUNDLED_PORTRAIT_THEME", "slate-es-de"),
        ):
            if environment.get(variable):
                continue
            for directory in directories:
                candidate = directory / theme / "theme.xml"
                if candidate.is_file():
                    environment[variable] = str(candidate.resolve())
                    break
        if not environment.get("PYTHIA_BUNDLED_UI_SOUNDS"):
            for directory in (executable.parent / "ui-sounds", source_assets / "ui-sounds"):
                if (directory / "move.wav").is_file():
                    environment["PYTHIA_BUNDLED_UI_SOUNDS"] = str(directory.resolve())
                    break
    return environment


def _log_frontend_errors(child: subprocess.Popen) -> None:
    if child.stderr is None:
        return
    with child.stderr as errors:
        for line in iter(lambda: errors.readline(4096), b""):
            message = line.decode("utf-8", errors="replace").strip()
            if message:
                logger.warning("Shared UI: %s", message)


def _choose_path(title: str, folder: bool, *, session_socket: str | None = None) -> str:
    environment = _frontend_environment()
    if sys.platform.startswith("linux") and environment.get("LAVENDER_SESSION") == "1":
        current = wayland_socket_identity(environment)
        if current is None or (session_socket is not None and current != session_socket):
            raise RuntimeError("Pythia's current desktop has ended. Reopen it before choosing a file or folder.")
    if sys.platform == "win32":
        windows = Path(os.environ.get("SystemRoot", r"C:\Windows"))
        powershell = windows / "System32" / "WindowsPowerShell" / "v1.0" / "powershell.exe"
        environment["PYTHIA_PICKER_TITLE"] = title
        dialog = (
            "$d = New-Object System.Windows.Forms.FolderBrowserDialog; "
            "$d.Description = $env:PYTHIA_PICKER_TITLE; $d.ShowNewFolderButton = $false; "
            "if ($d.ShowDialog() -eq 'OK') { [Console]::WriteLine($d.SelectedPath) }"
            if folder
            else "$d = New-Object System.Windows.Forms.OpenFileDialog; $d.Title = $env:PYTHIA_PICKER_TITLE; "
            "if ($d.ShowDialog() -eq 'OK') { [Console]::WriteLine($d.FileName) }"
        )
        command = [
            str(powershell),
            "-NoProfile",
            "-NonInteractive",
            "-STA",
            "-Command",
            "$ErrorActionPreference = 'Stop'; [Console]::OutputEncoding = [Text.Encoding]::UTF8; "
            "Add-Type -AssemblyName System.Windows.Forms; " + dialog,
        ]
        return _run_picker([command], environment)
    elif sys.platform == "darwin":
        picker = "choose folder" if folder else "choose file"
        script = (
            "on run argv\n"
            "  try\n"
            f"    set picked to {picker} with prompt (item 1 of argv)\n"
            "    return POSIX path of picked\n"
            "  on error number -128\n"
            '    return ""\n'
            "  end try\n"
            "end run"
        )
        return _run_picker([["/usr/bin/osascript", "-e", script, "--", title]], environment)
    else:
        commands = []
        if zenity := shutil.which("zenity", path=environment.get("PATH")):
            commands.append([zenity, "--file-selection", f"--title={title}", *(["--directory"] if folder else [])])
        if kdialog := shutil.which("kdialog", path=environment.get("PATH")):
            commands.append(
                [
                    kdialog,
                    f"--title={title}",
                    "--getexistingdirectory" if folder else "--getopenfilename",
                    str(Path.home()),
                ]
            )
        if not commands:
            raise RuntimeError("No desktop file picker is installed. Enter the path directly.")
        return _run_picker(commands, environment)


def _run_picker(commands: list[list[str]], environment: dict[str, str]) -> str:
    deadline = time.monotonic() + 115
    for command in commands:
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise RuntimeError("The file picker timed out. Choose Browse again or enter the path directly.")
        try:
            completed = subprocess.run(
                command,
                env=environment,
                capture_output=True,
                encoding="utf-8",
                errors="replace",
                timeout=remaining,
                creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
            )
        except subprocess.TimeoutExpired:
            raise RuntimeError("The file picker timed out. Choose Browse again or enter the path directly.") from None
        except OSError:
            logger.exception("Could not start the desktop file picker")
            continue
        if completed.returncode == 0:
            return completed.stdout.rstrip("\r\n").removeprefix("\ufeff")
        if sys.platform.startswith("linux") and completed.returncode == 1 and not completed.stderr.strip():
            return ""
        logger.warning("Desktop file picker %s exited with status %s", Path(command[0]).name, completed.returncode)
    raise RuntimeError("The desktop file picker could not open. Enter the path directly.")


def run(
    executable: Path,
    *,
    error_console: bool = False,
    background: bool = False,
    native_only: bool = False,
    preview_path: str | None = None,
) -> int:
    keep_resident = background
    lavender = sys.platform.startswith("linux") and os.environ.get("LAVENDER_SESSION") == "1"
    resident_socket = (
        wayland_socket_identity(_frontend_environment(executable)) if sys.platform.startswith("linux") else None
    )
    if lavender and resident_socket is None:
        report_startup_error("Lavender's current Wayland display is not available.", background=background)
        return 1
    stop = threading.Event()
    startup_finished = threading.Event()
    lock = threading.Lock()
    frontend: subprocess.Popen | None = None
    frontend_log: threading.Thread | None = None

    def wait_for_backend(say) -> bool:
        if not startup_finished.wait(instance.START_TIMEOUT):
            say(f"The shared Pythia UI backend is still starting. Try again. Log file: {LOG_FILENAME}")
            return False
        if stop.is_set():
            say(f"The shared Pythia UI backend is stopping or could not start. Log file: {LOG_FILENAME}")
            return False
        return True

    def report_frontend_exit(status: int) -> None:
        reason = f"signal {-status}" if status < 0 and os.name == "posix" else f"status {status}"
        report_startup_error(
            f"The shared Pythia UI exited unexpectedly ({reason}). Log file: {LOG_FILENAME}",
            background=False,
        )

    def same_display(args, environment, say):
        if not lavender and "display_socket" not in args:
            return True
        if (
            resident_socket is not None
            and args.get("display_socket") == resident_socket
            and wayland_socket_identity(environment) == resident_socket
        ):
            return True
        say("Pythia is running in another desktop session, or its display has ended. Quit it before opening here.")
        return False

    def show(args, say):
        nonlocal frontend, frontend_log, keep_resident
        if not wait_for_backend(say):
            return 1
        previous_failure = None
        with lock:
            if stop.is_set():
                say(f"The shared Pythia UI backend is stopping or could not start. Log file: {LOG_FILENAME}")
                return 1
            frontend_environment = _frontend_environment(executable)
            if not same_display(args, frontend_environment, say):
                return 1
            if frontend is not None:
                previous_status = frontend.poll()
                if previous_status is None:
                    backend.frontendActivationRequested.emit()
                    return 0
                if previous_status == 0:
                    # A new show request may arrive before the monitor sees
                    # the preceding window close normally.
                    keep_resident = True
                else:
                    previous_failure = previous_status
            frontend = None
            frontend_log = None
            if sys.platform.startswith("linux") and (problem := display_problem(frontend_environment)):
                say(f"{problem}\nLog file: {LOG_FILENAME}")
                return 1
            command = [str(executable)]
            if error_console or args.get("error_console") is True:
                command.append("--error-console")
            try:
                frontend = subprocess.Popen(
                    command, cwd=executable.parent, env=frontend_environment, stderr=subprocess.PIPE
                )
            except OSError as error:
                logger.exception("Could not start the shared UI at %s", executable)
                reason = error.strerror or str(error)
                recovery = ""
                if preview_path is not None:
                    recovery = "\nCheck the executable and its companion libraries at PYTHIA_NATIVE_UI."
                elif getattr(sys, "frozen", False):
                    recovery = "\nReinstall Pythia if the shared UI files are damaged or missing."
                say(f"Could not start the shared UI at {executable}: {reason}{recovery}\nLog file: {LOG_FILENAME}")
                return 1
            reader = threading.Thread(target=_log_frontend_errors, args=(frontend,), name="pythia-ui-log", daemon=True)
            try:
                reader.start()
            except RuntimeError:
                logger.exception("Could not start the shared UI log reader")
                with suppress(OSError):
                    frontend.kill()
                if frontend.stderr is not None:
                    frontend.stderr.close()
                try:
                    frontend.wait(timeout=1)
                except subprocess.TimeoutExpired:
                    logger.error("The shared Pythia UI did not exit after its log reader failed")
                else:
                    frontend = None
                say(f"Could not start the shared UI log reader. Log file: {LOG_FILENAME}")
                return 1
            frontend_log = reader
        if previous_failure is not None:
            threading.Thread(target=report_frontend_exit, args=(previous_failure,), daemon=True).start()
        return 0

    def quit_app(_args, _say):
        stop.set()
        return 0

    def check_frontend(args, say):
        if not same_display(args, _frontend_environment(executable), say):
            return 1
        if "path" not in args:
            return 0 if wait_for_backend(say) else 1
        requested = args["path"]
        if isinstance(requested, str):
            candidate = Path(requested)
            if candidate.is_absolute():
                # A developer preview may be reached through a symlink.
                with suppress(OSError, ValueError):
                    if candidate.samefile(executable):
                        return 0 if wait_for_backend(say) else 1
        say("Pythia is running with a different frontend. Quit it before starting the requested preview.")
        return 1

    def show_preview(args, say):
        if "path" not in args:
            say("Specify the frontend path to open a preview.")
            return 1
        return check_frontend(args, say) or show(args, say)

    def native_session(args, say):
        if not isinstance(args.get("show"), bool) or not isinstance(args.get("display_socket"), str):
            say("Specify the current desktop and whether to open its window.")
            return 1
        checked = check_frontend(args, say)
        return checked or (show(args, say) if args["show"] else 0)

    running = instance.Instance(
        {
            "show": show,
            "show_native": show,
            "show_native_preview": show_preview,
            "check_native_frontend": check_frontend,
            "native_session": native_session,
            "quit": quit_app,
            **commands.HANDLERS,
        }
    )
    if not running.start():
        result = request_existing_window(
            native_only=native_only,
            preview_path=preview_path,
            background=background,
            error_console=error_console,
        )
        return result if result is not None else 1

    server = None
    try:
        if stop.is_set():
            return 0
        try:

            def choose_path(title: str, folder: bool) -> str:
                return _choose_path(title, folder, session_socket=resident_socket if lavender else None)

            backend = Backend(error_console=error_console, on_quit=stop.set, choose_path=choose_path)
            server = host.start(backend)
        except Exception:
            logger.exception("Could not initialize the shared Pythia UI backend")
            report_startup_error(
                f"Could not initialize the shared UI backend. Log file: {LOG_FILENAME}",
                background=background,
            )
            return 1
        if stop.is_set():
            return 0
        if server is None:
            report_startup_error(
                f"Could not start the shared UI backend channel. Log file: {LOG_FILENAME}",
                background=background,
            )
            return 1
        startup_finished.set()
        startup_errors: list[str] = []
        first_show = {"display_socket": resident_socket} if lavender else {}
        failed_to_show = not background and show(first_show, startup_errors.append) != 0
        for message in startup_errors:
            report_startup_error(message, background=False)
        if failed_to_show:
            return 0 if stop.is_set() else 1
        while not stop.wait(0.2):
            with lock:
                result = frontend.poll() if frontend is not None else None
                if result is None:
                    continue
                exited_log = frontend_log
                # Closing the native window is not Quit Pythia: keep this
                # person's backend and agent available for later requests.
                # A first foreground crash still reports its failure and exits.
                keep_resident = keep_resident or result == 0
                if keep_resident:
                    frontend = None
                    frontend_log = None
                else:
                    stop.set()
            if exited_log is not None:
                exited_log.join(timeout=0.5)
            if result != 0:
                report_frontend_exit(result)
            if not keep_resident:
                return 128 - result if result < 0 and os.name == "posix" else result
        return 0
    finally:
        stop.set()
        startup_finished.set()
        with lock:
            child = frontend
            child_log = frontend_log
        try:
            if child is not None and child.poll() is None:
                with suppress(ProcessLookupError):
                    child.terminate()
                try:
                    child.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    with suppress(ProcessLookupError):
                        child.kill()
                    try:
                        child.wait(timeout=5)
                    except subprocess.TimeoutExpired:
                        logger.error("The shared Pythia UI did not exit after being killed")
        finally:
            if child_log is not None:
                child_log.join(timeout=0.5)
            try:
                if server is not None:
                    server.stop()
            finally:
                running.stop()
