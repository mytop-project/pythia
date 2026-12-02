"""Start the HTML test frontend and own its PySide6 import boundary."""

import sys


def _become_the_running_pythia(app, tray_only: bool) -> bool:
    """This process becomes the one running Pythia (pythia.instance): it answers requests (show, quit, the
    droidtop commands), puts its icon in the tray and keeps running there when its window closes (docs/SPEC.md,
    decision 12). False when another Pythia already owns the instance."""
    import os  # noqa: PLC0415

    from pythia import instance  # noqa: PLC0415
    from pythia.droidtop import commands  # noqa: PLC0415
    from pythia.ui import tray  # noqa: PLC0415
    from pythia.util import datapath  # noqa: PLC0415

    on_qt = tray.MainThread()

    def show(_args, _say):
        on_qt.run.emit(lambda: tray.show_windows(app))
        return 0

    def quit_app(_args, say):
        say("Pythia is quitting.")
        on_qt.run.emit(app.quit)
        return 0

    def check_web(_args, _say):
        return 0

    running = instance.Instance(
        {
            "show": show,
            "show_web": show,
            "check_web_frontend": check_web,
            "quit": quit_app,
            **commands.HANDLERS,
        }
    )
    if not running.start():
        return False
    app.aboutToQuit.connect(running.stop)
    icon = tray.install(app, os.path.join(datapath.get(), "media", "logo.png"))
    # Kept for the app's life: the icon, the channel and the hop onto the Qt thread.
    app.setProperty("pythiaRunning", True)
    app._pythia_keep = (on_qt, running, icon)  # noqa: SLF001
    if tray_only and icon is not None:
        from PySide6.QtCore import QTimer  # noqa: PLC0415

        QTimer.singleShot(0, lambda: tray.hide_windows(app))
    return True


def launch(error_console: bool = False, tray_only: bool = False, web_only: bool = False) -> int:
    from pythia.ui.startup_error import report_startup_error, request_existing_window

    try:
        from PySide6.QtWidgets import QApplication, QFileDialog

        from pythia.ui.webview.app import run
    except ImportError:
        report_startup_error(
            "The HTML test UI needs PySide6 with Qt WebEngine and Qt WebChannel. "
            'For a source install, install the optional dependencies with pip install ".[legacy-qt]", '
            "or set PYTHIA_NATIVE_UI and launch with --ui native.",
            background=tray_only,
        )
        return 1

    app = QApplication.instance() or QApplication(sys.argv)
    if not _become_the_running_pythia(app, tray_only):
        result = request_existing_window(web_only=web_only, background=tray_only)
        if result is None:
            report_startup_error(
                "Pythia could not reach the other instance. Try opening it again.", background=tray_only
            )
            return 1
        return result

    from pythia.pad import PadReader
    from pythia.ui.backend import Backend

    def choose_path(title: str, directory: bool) -> str:
        if directory:
            return QFileDialog.getExistingDirectory(None, title)
        path, _ = QFileDialog.getOpenFileName(None, title)
        return path

    backend = Backend(error_console=error_console, on_quit=app.quit, choose_path=choose_path, pad_reader=PadReader)
    from pythia.ui.tray import MainThread

    clipboard = app.clipboard()
    if clipboard is not None:
        desktop_dispatch = MainThread()
        backend.attach_desktop_events(
            clipboard.text, clipboard.setText, clipboard.dataChanged.connect, app.beep, desktop_dispatch.run.emit
        )
    # The same slots, for a second front end in another process (docs/SPEC.md, decision 15).
    from pythia.ipc import qt as ipc

    ipc.attach(app, backend)

    return run(app, backend)
