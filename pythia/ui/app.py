"""Start Pythia and select a frontend.

With no UI override, frozen installs open their bundled shared UI when present.
Source installs can point PYTHIA_NATIVE_UI at a separately built executable.
Use --ui native to require the shared UI explicitly. The desktop, bigpicture,
and web modes use the legacy frontend selector. --tray starts in the background.
"""

import logging
import os
import sys
from pathlib import Path

from pythia import settings
from pythia.database.games import rebuild_cache
from pythia.migrations import migrate
from pythia.startup import init_pythia, run_all_checks
from pythia.util.log import logger


def run(argv: list[str] | None = None) -> int:
    argv = sys.argv if argv is None else argv
    ui_hint = None
    if "--ui" in argv:
        i = argv.index("--ui")
        if i + 1 < len(argv):
            ui_hint = argv[i + 1]
    error_console = "--error-console" in argv
    name = "pythia-ui.exe" if sys.platform == "win32" else "pythia-ui"
    bundled_ui = Path(sys.executable).parent / "native-ui" / name
    frozen = getattr(sys, "frozen", False)
    executable = None
    if ui_hint in (None, "native"):
        if frozen:
            executable = bundled_ui if bundled_ui.is_file() else None
        else:
            configured_ui = os.environ.get("PYTHIA_NATIVE_UI")
            if configured_ui:
                candidate = Path(configured_ui).expanduser()
                if not candidate.is_absolute() or not candidate.is_file():
                    logger.error("PYTHIA_NATIVE_UI must point to an existing executable by absolute path.")
                    return 1
                executable = candidate
        if ui_hint == "native" and executable is None:
            if frozen:
                logger.error("This Pythia installation does not include the shared UI executable at %s.", bundled_ui)
            else:
                logger.error("Set PYTHIA_NATIVE_UI to the absolute path of the shared UI executable.")
            return 1

    background = "--tray" in argv
    if executable is not None:
        from pythia import instance

        if background:
            existing = instance.request("ping")
        else:
            existing = instance.request("show", on_line=logger.error)
        if existing is not None:
            return existing

    # Settings > Advanced > Log level (Backend.set_log_level writes the same key).
    saved_level = {"debug": logging.DEBUG, "info": logging.INFO}.get(settings.read_setting("log_level").lower())
    if saved_level is not None:
        logger.setLevel(saved_level)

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

    if executable is not None:
        from pythia.ui import native_host

        return native_host.run(executable, error_console=error_console, background=background)

    from pythia.ui import mode

    mode.launch(hint=ui_hint, error_console=error_console, tray_only=background)
    return 0


def main() -> None:
    sys.exit(run())


if __name__ == "__main__":
    main()
