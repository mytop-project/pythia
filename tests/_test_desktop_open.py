"""Opening a store launcher's link (pythia.util.desktop_open; the Steam launch route)."""

import subprocess
from unittest import TestCase, mock

from pythia.util import desktop_open


class OpenLauncherTest(TestCase):
    def test_open_web_still_takes_only_web_links(self):
        with mock.patch.object(desktop_open.webbrowser, "open", return_value=True) as opened:
            self.assertFalse(desktop_open.open_web("steam://rungameid/620"))
            self.assertTrue(desktop_open.open_web("https://store.steampowered.com/app/620/"))
        opened.assert_called_once_with("https://store.steampowered.com/app/620/")

    def test_the_launcher_links_pythia_builds_are_handed_to_the_desktop(self):
        from pythia import play

        links = ["steam://rungameid/620", "steam://install/620"]
        links += [link.format(id="1") for _name, link in play.INSTALL_LINKS.values()]
        for link in links:
            with (
                mock.patch.object(desktop_open.sys, "platform", "linux"),
                mock.patch.object(desktop_open.subprocess, "run") as run,
            ):
                run.return_value.returncode = 0
                self.assertTrue(desktop_open.open_store_uri(link), link)
            run.assert_called_once_with(["xdg-open", link], env=mock.ANY, check=False, timeout=15)

    def test_macos_uses_open_and_windows_uses_the_shell(self):
        with (
            mock.patch.object(desktop_open.sys, "platform", "darwin"),
            mock.patch.object(desktop_open.subprocess, "run") as run,
        ):
            run.return_value.returncode = 0
            self.assertTrue(desktop_open.open_store_uri("steam://rungameid/620"))
        run.assert_called_once_with(["open", "steam://rungameid/620"], env=mock.ANY, check=False, timeout=15)
        with (
            mock.patch.object(desktop_open.sys, "platform", "win32"),
            mock.patch.object(desktop_open.os, "startfile", create=True) as start,
        ):
            self.assertTrue(desktop_open.open_store_uri("steam://rungameid/620"))
        start.assert_called_once_with("steam://rungameid/620")

    def test_frozen_linux_opener_uses_the_host_library_path(self):
        with (
            mock.patch.object(desktop_open.sys, "platform", "linux"),
            mock.patch.object(desktop_open.sys, "frozen", True, create=True),
            mock.patch.dict(
                desktop_open.os.environ,
                {
                    "LD_LIBRARY_PATH": "/bundle/lib",
                    "LD_LIBRARY_PATH_ORIG": "/host/lib",
                },
                clear=True,
            ),
            mock.patch.object(desktop_open.subprocess, "run") as run,
        ):
            run.return_value.returncode = 0
            self.assertTrue(desktop_open.open_store_uri("steam://rungameid/620"))
        self.assertEqual(run.call_args.kwargs["env"], {"LD_LIBRARY_PATH": "/host/lib"})

    def test_no_handler_or_a_hung_opener_is_false_not_an_error(self):
        for failure in (OSError("no xdg-open"), subprocess.TimeoutExpired("xdg-open", 15)):
            with (
                mock.patch.object(desktop_open.sys, "platform", "linux"),
                mock.patch.object(desktop_open.subprocess, "run", side_effect=failure),
            ):
                self.assertFalse(desktop_open.open_store_uri("steam://rungameid/620"))
        with (
            mock.patch.object(desktop_open.sys, "platform", "linux"),
            mock.patch.object(desktop_open.subprocess, "run") as run,
        ):
            run.return_value.returncode = 3
            self.assertFalse(desktop_open.open_store_uri("steam://rungameid/620"))
