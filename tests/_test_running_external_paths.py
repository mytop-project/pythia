"""Which process is a game of a folder, with the paths the operating systems give (pythia.running_external)."""

from unittest import TestCase, mock

from pythia import running_external as external


class WindowsPathsTest(TestCase):
    def inside(self, text, folder):
        with mock.patch.object(external.os, "name", "nt"):
            return external._inside(text, folder)

    def test_a_library_folder_with_forward_slashes_matches_the_process_list(self):
        self.assertTrue(self.inside("C:\\Games\\Tiny\\tiny.exe", "C:/Games/Tiny"))
        self.assertTrue(self.inside("c:\\games\\tiny\\bin\\tiny.exe", "C:/Games/Tiny/"))

    def test_a_folder_that_only_starts_the_same_is_not_inside(self):
        self.assertFalse(self.inside("C:\\Games\\Tiny Two\\tiny.exe", "C:/Games/Tiny"))
        self.assertFalse(self.inside("C:\\Games\\Tiny", "C:/Games/Tiny"))


class WinePathsTest(TestCase):
    folders = ["/home/me/Games/Tiny Game"]

    def test_wine_names_the_game_by_a_z_drive_path(self):
        args = ["Z:\\home\\me\\Games\\Tiny Game\\tiny.exe"]
        self.assertTrue(external._is_game_process("/usr/lib/wine/wine64-preloader", args, self.folders))

    def test_the_unix_path_wine_was_started_with_still_matches(self):
        args = ["/home/me/Games/Tiny Game/tiny.exe"]
        self.assertTrue(external._is_game_process("/usr/bin/wine", args, self.folders))

    def test_another_drive_or_another_folder_is_not_the_game(self):
        for arg in ("C:\\home\\me\\Games\\Tiny Game\\tiny.exe", "Z:\\home\\me\\Games\\Other\\o.exe"):
            self.assertFalse(external._is_game_process("/usr/bin/wine", [arg], self.folders), arg)

    def test_only_wine_reads_its_arguments(self):
        args = ["Z:\\home\\me\\Games\\Tiny Game\\tiny.exe"]
        self.assertFalse(external._is_game_process("/usr/bin/gedit", args, self.folders))


class ObserverShutdownTest(TestCase):
    def test_stopped_observer_discards_a_scan_that_finishes_after_shutdown(self):
        tracker = mock.Mock()
        observer = external.Observer(lambda: [], "this-system", tracker, steam=set, process_list=lambda: [])

        def finish_scan(*args, **kwargs):
            observer.stop()
            return {"old-game": {"via": "steam"}}

        with mock.patch.object(external, "detect", side_effect=finish_scan):
            observer.poll()
        tracker.set_external.assert_not_called()
