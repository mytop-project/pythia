"""Start Pythia and select a frontend.

Pythia opens its bundled shared UI by default. Source installs can point
PYTHIA_NATIVE_UI at a separately built executable. The HTML test UI is
available from source with --ui web.
--tray starts in the background.
"""

import logging
import os
import sys
from pathlib import Path

from pythia import settings
from pythia.database.games import rebuild_cache
from pythia.migrations import migrate
from pythia.startup import init_pythia, run_all_checks
from pythia.ui.startup_error import bundled_frontend, report_startup_error, request_existing_window
from pythia.util.log import LOG_FILENAME, logger


def run(argv: list[str] | None = None) -> int:
    argv = sys.argv if argv is None else argv
    background = "--tray" in argv
    ui_hint = None
    for i, arg in enumerate(argv):
        if arg == "--ui":
            ui_hint = argv[i + 1] if i + 1 < len(argv) else ""
        elif arg.startswith("--ui="):
            ui_hint = arg.partition("=")[2]
        else:
            continue
        if not ui_hint or ui_hint.startswith("-"):
            report_startup_error("Specify a frontend after --ui, or start Pythia without --ui.", background=background)
            return 1
        if ui_hint not in ("native", "desktop", "bigpicture", "web"):
            report_startup_error(
                f"Unknown frontend {ui_hint!r}. Start Pythia without --ui to open the default frontend.",
                background=background,
            )
            return 1
        if ui_hint in ("desktop", "bigpicture"):
            ui_hint = None  # Old shortcuts open the current default frontend.
        break
    bundled_ui = bundled_frontend()
    frozen = getattr(sys, "frozen", False)
    # The flat distribution directory or macOS helper signals that this package included the shared UI.
    # A broken link or a file replacing the directory still indicates a damaged native installation.
    bundled_expected = os.path.lexists(bundled_ui.parent) or (
        sys.platform == "darwin" and bundled_ui.parent.name == "MacOS"
    )
    if ui_hint == "web" and frozen:
        report_startup_error(
            "This Pythia installation does not include the HTML test UI. Start Pythia without --ui.",
            background=background,
        )
        return 1
    macos_missing_bundle = frozen and sys.platform == "darwin" and not bundled_ui.is_file()
    mac_preview = macos_missing_bundle and (not bundled_expected or ui_hint == "native")
    preview_path = None
    if (not frozen or mac_preview) and ui_hint in (None, "native"):
        configured = os.environ.get("PYTHIA_NATIVE_UI")
        if configured:
            try:
                candidate = Path(configured).expanduser()
            except RuntimeError:
                candidate = Path(configured)
            if not candidate.is_absolute() or not candidate.is_file() or not os.access(candidate, os.X_OK):
                report_startup_error(
                    "PYTHIA_NATIVE_UI must point to an existing executable by absolute path.", background=background
                )
                return 1
            preview_path = str(candidate)
    native_only = ui_hint != "web"
    error_console = "--error-console" in argv
    existing = request_existing_window(
        native_only=native_only,
        web_only=ui_hint == "web",
        preview_path=preview_path,
        background=background,
        error_console=error_console,
    )
    if existing is not None:
        return existing

    executable = None
    if ui_hint in (None, "native"):
        if frozen:
            executable = bundled_ui if bundled_ui.is_file() else None
            if executable is not None and not os.access(executable, os.X_OK):
                report_startup_error(
                    f"The shared Pythia UI cannot run at {executable}. Reinstall Pythia to restore it.",
                    background=background,
                )
                return 1
        if executable is None and preview_path:
            executable = Path(preview_path)

    if executable is None and native_only:
        if frozen:
            message = f"The shared Pythia UI is missing from {bundled_ui}."
            message += (
                " Reinstall the Pythia package for your Mac."
                if macos_missing_bundle
                else " Reinstall Pythia to restore it."
            )
            if macos_missing_bundle:
                message += " For a developer preview, set PYTHIA_NATIVE_UI and launch with --ui native."
        else:
            message = "Set PYTHIA_NATIVE_UI to the absolute path of the shared UI executable."
        report_startup_error(message, background=background)
        return 1

    # Settings > Advanced > Log level (Backend.set_log_level writes the same key).
    saved_level = {"debug": logging.DEBUG, "info": logging.INFO}.get(settings.read_setting("log_level").lower())
    if saved_level is not None:
        logger.setLevel(saved_level)

    if executable is not None:
        from pythia.ui import native_host

        return native_host.run(
            executable,
            prepare=_prepare_backend,
            error_console=error_console,
            background=background,
            native_only=native_only,
            preview_path=preview_path,
        )

    try:
        _prepare_backend()
    except Exception:
        logger.exception("Could not initialize Pythia")
        report_startup_error(
            f"Pythia could not initialize its local backend. Log file: {LOG_FILENAME}",
            background=background,
        )
        return 1

    from pythia.ui import mode

    return mode.launch(error_console=error_console, tray_only=background, web_only=ui_hint == "web")


def _prepare_backend() -> None:
    logger.info("Starting Pythia %s", settings.VERSION)
    init_pythia()
    migrate()
    rebuild_cache()
    run_all_checks(async_ops=True)
    # While Pythia runs it is this computer's droidtop agent (pythia.droidtop):
    # it serves paired handhelds unless droidtop-agent already does.
    from pythia.droidtop import service

    service.start_in_background()
    # This computer as a KDE Connect device, when the person turned it on (mytop-project/tracker#645).
    from pythia.droidtop import kdeconnect  # noqa: PLC0415

    kdeconnect.start_in_background()

def main() -> None:
    sys.exit(run())


if __name__ == "__main__":
    main()
