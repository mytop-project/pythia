"""Pythia's entry point: the `pythia` command of an installed package, and
what bin/pythia runs once it has set up the search path (source tree, or the
meson and Debian layouts).

A bare `pythia` opens the desktop UI or shows the one already running
(pythia.instance). `--ui` selects a frontend and `--tray` starts in the
background, as at sign-in. `--quit` stops the running instance.
The droidtop commands are requests to that running Pythia, which they start when
none runs; the other flags (list, install, export, exec...) are the command line.
"""

import gettext
import locale
import multiprocessing
import os
import sys


def _set_up_locale() -> None:
    try:
        locale.setlocale(locale.LC_ALL, "")
    except locale.Error as ex:
        sys.stderr.write("Unsupported locale setting: %s\n" % ex)

    try:
        # optional_settings exists only in a meson build
        from pythia import optional_settings  # type: ignore[attr-defined]  # noqa: PLC0415
    except ImportError:
        return
    try:
        locale.bindtextdomain("pythia", optional_settings.LOCALE_DIR)
        gettext.bindtextdomain("pythia", optional_settings.LOCALE_DIR)
        locale.textdomain("pythia")
        gettext.textdomain("pythia")
    except Exception as ex:  # noqa: BLE001 -- translations are optional; say why they are off
        sys.stderr.write(
            "Couldn't bind gettext domain, translations won't work.\n"
            "LOCALE_DIR: %s\nError: %s\n" % (optional_settings.LOCALE_DIR, ex)
        )


def _console_streams() -> None:
    """A standalone build with no console (the Windows program the Start menu opens) has no standard
    streams; what Pythia writes there would raise. They go nowhere instead; the log file still has it."""
    for name in ("stdout", "stderr"):
        if getattr(sys, name) is None:
            setattr(sys, name, open(os.devnull, "w", encoding="utf-8"))  # noqa: SIM115 (for the process's life)


def main() -> None:
    _console_streams()
    # A standalone build is one program: the copies of itself it starts come back here (pythia.util.selfcmd).
    multiprocessing.freeze_support()
    from pythia.util import selfcmd  # noqa: PLC0415

    if selfcmd.run_requested(sys.argv):
        return
    if sys.argv[1:] == ["--quit"]:
        from pythia import instance  # noqa: PLC0415

        result = instance.request("quit", on_line=lambda line: print(line, file=sys.stderr))
        if result is None:
            sys.stderr.write("Pythia is not running.\n")
            return
        sys.exit(result)
    # Python 3.14 makes 'forkserver' the default; Pythia's subprocess handling
    # expects fork. Windows has no fork at all.
    if hasattr(os, "fork"):
        multiprocessing.set_start_method("fork", force=True)
    _set_up_locale()

    if len(sys.argv) == 1 or any(
        arg in ("--ui", "--tray", "--error-console") or arg.startswith("--ui=") for arg in sys.argv[1:]
    ):
        try:
            from pythia.ui.app import main as ui_main  # noqa: PLC0415
        except ImportError as ex:
            from pythia.ui.startup_error import report_startup_error  # noqa: PLC0415

            report_startup_error(
                f"Pythia could not load the desktop launcher ({ex}).",
                background="--tray" in sys.argv[1:],
            )
            sys.exit(1)
        else:
            ui_main()
            return

    from pythia.app import main as cli_main  # noqa: PLC0415

    cli_main()


if __name__ == "__main__":
    main()
