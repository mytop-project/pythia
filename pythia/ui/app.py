"""Start Pythia and select a frontend.

With no UI override, frozen installs open their bundled shared UI when present.
Source installs can point PYTHIA_NATIVE_UI at a separately built executable.
Use --ui native to require the shared UI explicitly. Use --ui web to open the HTML test UI.
--tray starts in the background.
"""

import logging
import os
import sys
from importlib.util import find_spec
from pathlib import Path

from pythia import settings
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
    bundled_expected = bundled_ui.parent.is_dir() or (sys.platform == "darwin" and bundled_ui.parent.name == "MacOS")
    legacy_available = not frozen or find_spec("pythia.ui.mode") is not None
    if ui_hint == "web" and not legacy_available:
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
            candidate = Path(configured).expanduser()
            if not candidate.is_absolute() or not candidate.is_file() or not os.access(candidate, os.X_OK):
                report_startup_error(
                    "PYTHIA_NATIVE_UI must point to an existing executable by absolute path.", background=background
                )
                return 1
            preview_path = str(candidate)
    # In a real Lavender session Pythia is Gaming Mode, not the legacy
    # desktop test window. Bare and old desktop shortcuts must use the
    # same socket-aware native operation as its Gaming Mode shortcut.
    lavender = sys.platform.startswith("linux") and os.environ.get("LAVENDER_SESSION") == "1"
    native_only = (
        ui_hint == "native"
        or (lavender and ui_hint != "web")
        or preview_path is not None
        or (ui_hint is None and frozen and (bundled_expected or not legacy_available))
    )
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
            if bundled_expected or not legacy_available:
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

    logger.info("Starting Pythia %s", settings.VERSION)
    try:
        from pythia.database.games import rebuild_cache  # noqa: PLC0415
        from pythia.migrations import migrate  # noqa: PLC0415
        from pythia.startup import init_pythia, run_all_checks  # noqa: PLC0415

        init_pythia()
        migrate()
        rebuild_cache()
        run_all_checks(async_ops=True)
    except Exception:
        logger.exception("Could not initialize Pythia")
        report_startup_error(
            f"Pythia could not initialize its local backend. Log file: {LOG_FILENAME}",
            background=background,
        )
        return 1
    # While Pythia runs it is this computer's droidtop agent (pythia.droidtop):
    # it serves paired handhelds unless droidtop-agent already does.
    from pythia.droidtop import service

    service.start_in_background()
    # This computer as a KDE Connect device, when the person turned it on (mytop-project/tracker#645).
    from pythia.droidtop import kdeconnect  # noqa: PLC0415

    kdeconnect.start_in_background()

    if executable is not None:
        from pythia.ui import native_host

        return native_host.run(
            executable,
            error_console=error_console,
            background=background,
            native_only=native_only,
            preview_path=preview_path,
        )

    from pythia.ui import mode

    return mode.launch(error_console=error_console, tray_only=background, web_only=ui_hint == "web")


def main() -> None:
    sys.exit(run())


if __name__ == "__main__":
    main()
