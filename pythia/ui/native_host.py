"""Run the Python backend and the shared Compose frontend without Qt."""

import os
import shutil
import subprocess
import sys
import threading
import time
from collections.abc import Callable
from contextlib import suppress
from pathlib import Path

from pythia import instance, settings
from pythia.droidtop import commands
from pythia.ipc import host
from pythia.ui.backend import Backend
from pythia.ui.startup_error import desktop_process_environment, report_startup_error, request_existing_window
from pythia.util.log import LOG_FILENAME, logger


def _frontend_environment() -> dict[str, str]:
    environment = desktop_process_environment()
    if sys.platform.startswith("linux"):
        environment.setdefault("SDL_APP_ID", "net.pythia.Pythia")
    return environment


def _log_frontend_errors(child: subprocess.Popen) -> None:
    if child.stderr is None:
        return
    with child.stderr as errors:
        for line in iter(lambda: errors.readline(4096), b""):
            message = line.decode("utf-8", errors="replace").strip()
            if message:
                logger.warning("Shared UI: %s", message)


def _choose_path(title: str, folder: bool) -> str:
    environment = _frontend_environment()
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
    if sys.platform == "darwin":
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
        command = ["/usr/bin/osascript", "-e", script, "--", title]
        return _run_picker([command], environment)

    picker_commands = []
    if zenity := shutil.which("zenity", path=environment.get("PATH")):
        picker_commands.append([zenity, "--file-selection", f"--title={title}", *(["--directory"] if folder else [])])
    if kdialog := shutil.which("kdialog", path=environment.get("PATH")):
        mode = "--getexistingdirectory" if folder else "--getopenfilename"
        picker_commands.append([kdialog, f"--title={title}", mode, str(Path.home())])
    if not picker_commands:
        raise RuntimeError("No desktop file picker is installed. Enter the path directly.")
    desktop = environment.get("XDG_CURRENT_DESKTOP", "").lower().split(":")
    if "kde" in desktop:
        picker_commands.reverse()
    return _run_picker(picker_commands, environment)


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
    prepare: Callable[[], None],
    error_console: bool = False,
    background: bool = False,
    native_only: bool = False,
    preview_path: str | None = None,
) -> int:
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

    def after_startup(handler):
        def handle(args, say):
            return handler(args, say) if wait_for_backend(say) else 1

        return handle

    def report_frontend_exit(status: int) -> None:
        reason = f"signal {-status}" if status < 0 and os.name == "posix" else f"status {status}"
        report_startup_error(
            f"The shared Pythia UI exited unexpectedly ({reason}). Log file: {LOG_FILENAME}",
            background=False,
        )

    def show(args, say):
        nonlocal frontend, frontend_log
        if not wait_for_backend(say):
            return 1
        previous_failure = None
        requested_diagnostics = args.get("error_console") is True
        with lock:
            if stop.is_set():
                say(f"The shared Pythia UI backend is stopping or could not start. Log file: {LOG_FILENAME}")
                return 1
            if frontend is not None:
                previous_status = frontend.poll()
                if previous_status is None:
                    if requested_diagnostics:
                        # The frontend may not be subscribed yet. Its startup config also carries the request.
                        backend._set_frontend_error_console(True)
                    backend.showWindowRequested.emit(requested_diagnostics)
                    return 0
                if previous_status:
                    previous_failure = previous_status
            frontend = None
            frontend_log = None
            backend._set_frontend_error_console(error_console or requested_diagnostics)
            command = [str(executable)]
            if (
                error_console
                or requested_diagnostics
                or settings.sio.read_bool_setting("error_console", False)
            ):
                command.append("--error-console")
            try:
                frontend = subprocess.Popen(
                    command, cwd=executable.parent, env=_frontend_environment(), stderr=subprocess.PIPE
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
        startup_finished.set()
        return 0

    def check_frontend(args, say):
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

    try:
        running = instance.Instance(
            {
                "show": show,
                "show_native": show,
                "show_native_preview": show_preview,
                "check_native_frontend": check_frontend,
                "quit": quit_app,
                **{name: after_startup(handler) for name, handler in commands.HANDLERS.items()},
            }
        )
        listening = running.start()
    except (OSError, RuntimeError):
        logger.exception("Could not start the Pythia command listener")
        report_startup_error(
            f"Could not start Pythia’s command listener. Log file: {LOG_FILENAME}",
            background=background,
        )
        return 1
    if not listening:
        result = request_existing_window(
            native_only=native_only,
            preview_path=preview_path,
            background=background,
            error_console=error_console,
        )
        if result is not None:
            return result
        report_startup_error(
            f"Could not contact the running Pythia. Quit it and try again. Log file: {LOG_FILENAME}",
            background=background,
        )
        return 1

    server = None
    try:
        if stop.is_set():
            return 0
        try:
            prepare()
            if stop.is_set():
                return 0
            backend = Backend(error_console=error_console, on_quit=stop.set, choose_path=_choose_path)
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
        failed_to_show = not background and show({}, startup_errors.append) != 0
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
                if background:
                    frontend = None
                    frontend_log = None
                else:
                    stop.set()
            if exited_log is not None:
                exited_log.join(timeout=0.5)
            if result != 0:
                report_frontend_exit(result)
            if not background:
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
                try:
                    child.terminate()
                except ProcessLookupError:
                    pass
                except OSError:
                    logger.exception("Could not terminate the shared Pythia UI")
                try:
                    child.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    try:
                        child.kill()
                    except ProcessLookupError:
                        pass
                    except OSError:
                        logger.exception("Could not kill the shared Pythia UI")
                    try:
                        child.wait(timeout=5)
                    except subprocess.TimeoutExpired:
                        logger.error("The shared Pythia UI is still running after shutdown")
        finally:
            if child_log is not None:
                child_log.join(timeout=0.5)
            try:
                if server is not None:
                    server.stop()
            finally:
                running.stop()
