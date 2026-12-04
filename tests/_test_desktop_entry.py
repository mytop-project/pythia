"""The desktop entry a person starts Pythia from, and where it goes (share/applications; pythia.launch)."""

import configparser
import shlex
import sys
from pathlib import Path
from tempfile import TemporaryDirectory
from types import ModuleType
from unittest import TestCase, mock, skipUnless

ROOT = Path(__file__).resolve().parents[1]
APPLICATIONS = ROOT / "share" / "applications"


def entry(name, section="Desktop Entry"):
    parser = configparser.RawConfigParser()
    parser.optionxform = str
    parser.read(APPLICATIONS / name, encoding="utf-8")
    return parser[section]


class DesktopEntryTest(TestCase):
    def test_the_main_entry_starts_the_installed_command_and_takes_pythia_links(self):
        main = entry("net.pythia.Pythia.desktop")
        self.assertEqual(main["Exec"], "pythia %u")
        self.assertEqual(main["Type"], "Application")
        self.assertIn("x-scheme-handler/pythia;", main["MimeType"])
        self.assertIn("Game", main["Categories"])
        self.assertIn('pythia = "pythia.launch:main"', (ROOT / "pyproject.toml").read_text(encoding="utf-8"))

    def test_gaming_mode_action_targets_the_native_ui(self):
        name = "net.pythia.Pythia.desktop"
        self.assertIn("GamingMode", entry(name)["Actions"].split(";"))
        self.assertEqual(entry(name, "Desktop Action GamingMode")["Exec"], "pythia --ui native")

    def test_the_icon_and_wm_class_match_what_ships(self):
        for name in ("net.pythia.Pythia.desktop", "net.pythia.Pythia1.desktop"):
            icon = entry(name)["Icon"]
            self.assertTrue(list((ROOT / "share" / "icons").rglob(f"{icon}.*")), icon)
        self.assertEqual(entry("net.pythia.Pythia.desktop")["StartupWMClass"], "net.pythia.Pythia")

    def test_the_installer_entry_is_hidden_and_takes_a_file(self):
        installer = entry("net.pythia.Pythia1.desktop")
        self.assertEqual((installer["NoDisplay"], installer["Exec"]), ("true", "pythia --install %f"))


class EntryPointDispatchTest(TestCase):
    """What `pythia` does with what the desktop passes after %u: nothing opens the window; a link goes to the
    command line, which starts the game."""

    def run_main(self, *args):
        from pythia import launch

        ui_module = ModuleType("pythia.ui.app")
        cli_module = ModuleType("pythia.app")
        ui = mock.Mock()
        cli = mock.Mock()
        ui_module.main = ui
        cli_module.main = cli
        with (
            mock.patch.object(sys, "argv", ["pythia", *args]),
            mock.patch.dict(sys.modules, {ui_module.__name__: ui_module, cli_module.__name__: cli_module}),
            mock.patch("pythia.util.selfcmd.run_requested", return_value=False),
            mock.patch.object(launch, "_set_up_locale"),
            mock.patch.object(launch.multiprocessing, "freeze_support"),
            mock.patch.object(launch.multiprocessing, "set_start_method"),
        ):
            launch.main()
        return ui.called, cli.called

    def test_a_bare_launch_opens_the_window(self):
        self.assertEqual(self.run_main(), (True, False))

    def test_the_gaming_mode_action_dispatches_to_the_ui(self):
        action = entry("net.pythia.Pythia.desktop", "Desktop Action GamingMode")
        self.assertEqual(self.run_main(*shlex.split(action["Exec"])[1:]), (True, False))

    def test_the_tray_flag_dispatches_to_the_ui(self):
        self.assertEqual(self.run_main("--tray"), (True, False))

    def test_a_pythia_link_goes_to_the_command_line(self):
        self.assertEqual(self.run_main("pythia:rungameid/abc123"), (False, True))


class NativeFrontendSelectionTest(TestCase):
    @skipUnless(sys.platform.startswith("linux"), "Linux package layout")
    def test_linux_package_symlink_finds_the_frontend_next_to_the_host(self):
        from pythia.ui import startup_error

        with TemporaryDirectory() as directory:
            root = Path(directory)
            host = root / "opt" / "pythia" / "pythia"
            command = root / "usr" / "bin" / "pythia"
            frontend = host.parent / "native-ui" / "pythia-ui"
            frontend.parent.mkdir(parents=True)
            command.parent.mkdir(parents=True)
            host.touch()
            frontend.touch()
            command.symlink_to(host)
            with (
                mock.patch.object(sys, "platform", "linux"),
                mock.patch.object(sys, "executable", str(command)),
            ):
                self.assertEqual(startup_error.bundled_frontend(), frontend.resolve())

    def test_packaged_gaming_mode_action_asks_the_resident_native_window_to_show(self):
        from pythia import instance
        from pythia.ui import app

        action = entry("net.pythia.Pythia.desktop", "Desktop Action GamingMode")
        with (
            mock.patch.object(sys, "frozen", True, create=True),
            mock.patch.object(instance, "request", return_value=0) as request,
            mock.patch.object(app, "report_startup_error") as error,
        ):
            self.assertEqual(app.run(shlex.split(action["Exec"])), 0)
        request.assert_called_once_with("show_native", None, on_line=mock.ANY)
        error.assert_not_called()

    def test_an_unavailable_native_frontend_reports_a_startup_error(self):
        from pythia.ui import app

        with (
            TemporaryDirectory() as directory,
            mock.patch.object(sys, "frozen", True, create=True),
            mock.patch.object(app, "bundled_frontend", return_value=Path(directory) / "pythia-ui"),
            mock.patch.object(app, "request_existing_window", return_value=None) as existing,
            mock.patch.object(app, "report_startup_error") as error,
        ):
            self.assertEqual(app.run(["pythia", "--ui", "native"]), 1)
        self.assertTrue(existing.call_args.kwargs["native_only"])
        self.assertIn("The shared Pythia UI is missing", error.call_args.args[0])
