"""The desktop entry a person starts Pythia from, and where it goes (share/applications; pythia.launch)."""

import configparser
import sys
from pathlib import Path
from unittest import TestCase, mock

ROOT = Path(__file__).resolve().parents[1]
APPLICATIONS = ROOT / "share" / "applications"


def entry(name):
    parser = configparser.RawConfigParser()
    parser.optionxform = str
    parser.read(APPLICATIONS / name, encoding="utf-8")
    return parser["Desktop Entry"]


class DesktopEntryTest(TestCase):
    def test_the_main_entry_starts_the_installed_command_and_takes_pythia_links(self):
        main = entry("net.pythia.Pythia.desktop")
        self.assertEqual(main["Exec"], "pythia %u")
        self.assertEqual(main["Type"], "Application")
        self.assertIn("x-scheme-handler/pythia;", main["MimeType"])
        self.assertIn("Game", main["Categories"])
        self.assertIn('pythia = "pythia.launch:main"', (ROOT / "pyproject.toml").read_text(encoding="utf-8"))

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

        with (
            mock.patch.object(sys, "argv", ["pythia", *args]),
            mock.patch("pythia.util.selfcmd.run_requested", return_value=False),
            mock.patch("pythia.ui.app.main") as ui,
            mock.patch("pythia.app.main") as cli,
            mock.patch.object(launch, "_set_up_locale"),
            mock.patch.object(launch.multiprocessing, "freeze_support"),
            mock.patch.object(launch.multiprocessing, "set_start_method"),
        ):
            launch.main()
        return ui.called, cli.called

    def test_a_bare_launch_opens_the_window(self):
        self.assertEqual(self.run_main(), (True, False))

    def test_the_ui_and_tray_flags_open_the_window(self):
        self.assertEqual(self.run_main("--tray"), (True, False))
        self.assertEqual(self.run_main("--ui", "native"), (True, False))

    def test_a_pythia_link_goes_to_the_command_line(self):
        self.assertEqual(self.run_main("pythia:rungameid/abc123"), (False, True))
