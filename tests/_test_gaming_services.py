"""The interfaces a gaming front end reads and drives Pythia through (pythia.gaming_services; tracker#920)."""

import os
import tempfile
import time
from unittest import TestCase, mock, skipUnless

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")

try:
    from PySide6.QtGui import QGuiApplication

    HAVE_QT = True
except ImportError:  # pragma: no cover
    HAVE_QT = False

from pythia import gaming_services as gs


class PythiaAnswersEveryInterfaceTest(TestCase):
    def test_each_default_is_its_interface(self):
        services = gs.GamingServices()
        self.assertIsInstance(services.library, gs.LibraryCatalog)
        self.assertIsInstance(services.launcher, gs.GameLauncher)
        self.assertIsInstance(services.themes, gs.ThemeStore)
        self.assertIsInstance(services.shell, gs.ShellSettings)

    def test_the_pad_reader_is_a_pad_source(self):
        from pythia.pad import PadReader

        self.assertIsInstance(PadReader(lambda action: None), gs.PadSource)

    def test_a_missing_method_is_not_the_interface(self):
        class NoQuit:
            def play(self, game_id, entries):
                return {}

        self.assertNotIsInstance(NoQuit(), gs.GameLauncher)

    def test_the_library_answers_as_gaming_api_does(self):
        records = [{"game_id": "g1", "entries": [{"game_id": "g1", "system_uuid": "me", "canonical_name": "Tiny"}]}]
        from pythia import gaming_api

        library = gs.PythiaLibrary()
        cards = library.cards(records, "me")
        self.assertEqual(cards, gaming_api.cards(records, "me"))
        self.assertEqual(library.version(cards), gaming_api.version(cards))
        self.assertEqual(library.systems(cards), gaming_api.systems(cards))

    def test_the_launcher_starts_through_play_and_ends_through_the_tracker(self):
        from pythia import play, running

        launcher = gs.PythiaLauncher()
        with mock.patch.object(play, "play", return_value={"status": "ok", "via": "steam"}) as started:
            self.assertEqual(launcher.play("g1", [{"x": 1}]), {"status": "ok", "via": "steam"})
        started.assert_called_once_with("g1", [{"x": 1}])
        with (
            mock.patch.object(running.TRACKER, "quit", return_value=False) as quit_,
            mock.patch.object(running.TRACKER, "why_not", return_value="Steam's to end"),
        ):
            self.assertFalse(launcher.quit("g1"))
            self.assertEqual(launcher.why_not_quit("g1"), "Steam's to end")
        quit_.assert_called_once_with("g1")


class PaletteThemesTest(TestCase):
    def test_it_lists_pythias_palettes_and_no_es_de_theme(self):
        themes = gs.PaletteThemes().themes()
        self.assertEqual([t["name"] for t in themes], ["ink", "parchment", "cobalt"])
        self.assertEqual({t["kind"] for t in themes}, {"palette"})

    def test_selecting_stores_a_known_palette_and_refuses_an_unknown_one(self):
        from pythia.ui import theme

        store = gs.PaletteThemes()
        with mock.patch.object(theme, "set_palette_name") as kept:
            self.assertTrue(store.select("parchment"))
            self.assertFalse(store.select("neon"))
        kept.assert_called_once_with("parchment")


def settled(app, backend, slot, *args, seconds=30):
    """The answer of a slot that returns pending, once asyncResult tells it."""
    box = []
    backend.asyncResult.connect(box.append)
    pending = slot(*args)
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline and not any(b["request"] == pending["request"] for b in box):
        app.processEvents()
        time.sleep(0.005)
    return next(b for b in box if b["request"] == pending["request"])


class FakeLauncher:
    def __init__(self):
        self.calls = []
        self.callbacks = []

    def state(self, game_id, entries):
        self.calls.append(("state", game_id))
        return {"status": "ok", "primary": {"action": "play", "enabled": True, "via": "fake"}}

    def play(self, game_id, entries):
        self.calls.append(("play", game_id))
        return {"status": "ok", "via": "fake"}

    def choices(self, game_id):
        self.calls.append(("choices", game_id))
        return {"status": "ok", "candidates": []}

    def set_choice(self, game_id, exe, via):
        self.calls.append(("set_choice", game_id, exe, via))
        return {"status": "ok"}

    def running(self):
        return [{"game_id": "g1", "via": "fake", "started_at": 1, "pid": 7, "quittable": True}]

    def is_running(self, game_id):
        return game_id == "g1"

    def quit(self, game_id):
        self.calls.append(("quit", game_id))
        return game_id == "g1"

    def why_not_quit(self, game_id):
        return "Not started here."

    def subscribe(self, callback):
        self.callbacks.append(callback)


class FakeShell:
    def __init__(self):
        self.kept = []

    def device(self):
        return {"handheld": True, "device": "GPD G1618-04"}

    def start_in(self):
        return "last"

    def set_start_in(self, value):
        self.kept.append(("start_in", value))

    def remember(self, shell):
        self.kept.append(("remember", shell))

    def initial_shell(self, device=None):
        return "handheld"


@skipUnless(HAVE_QT, "PySide6 is not installed")
class BackendThroughTheInterfacesTest(TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = tempfile.TemporaryDirectory(prefix="pythia-services-", ignore_cleanup_errors=True)
        cls.env = mock.patch.dict(
            os.environ,
            {"PYTHIA_DATA_DIR": cls.data.name, "PYTHIA_DATADIR_OVERRIDE": os.path.join(cls.data.name, "dd")},
        )
        cls.env.start()
        cls.app = QGuiApplication.instance() or QGuiApplication([])
        from pythia.ui.backend import Backend

        cls.launcher = FakeLauncher()
        cls.shell = FakeShell()
        cls.backend = Backend(services=gs.GamingServices(launcher=cls.launcher, shell=cls.shell))

    @classmethod
    def tearDownClass(cls):
        cls.env.stop()
        cls.data.cleanup()

    def setUp(self):
        self.launcher.calls.clear()
        self.shell.kept.clear()

    def test_the_backend_listens_to_the_launcher_for_running_games(self):
        self.assertEqual(self.launcher.callbacks, [self.backend._on_running_game])

    def test_play_and_the_play_state_go_through_the_launcher(self):
        asked = settled(self.app, self.backend, self.backend.get_play_state, "g1")
        self.assertEqual(asked["primary"]["via"], "fake")
        self.assertEqual(self.backend.play_game("g1"), {"status": "ok", "via": "fake"})
        self.assertEqual([c[0] for c in self.launcher.calls], ["state", "play"])

    def test_a_steam_start_opens_steams_link_through_the_launcher_route(self):
        from pythia.util import desktop_open

        steam = {"status": "ok", "via": "steam", "url": "steam://rungameid/620"}
        with (
            mock.patch.object(self.launcher, "play", return_value=steam),
            mock.patch.object(desktop_open, "open_launcher", return_value=True) as opened,
        ):
            self.assertEqual(self.backend.play_game("g1"), steam)
        opened.assert_called_once_with("steam://rungameid/620")
        with (
            mock.patch.object(self.launcher, "play", return_value=steam),
            mock.patch.object(desktop_open, "open_launcher", return_value=False),
        ):
            self.assertEqual(self.backend.play_game("g1")["message"], "Steam did not open. Is it installed?")

    def test_launch_choices_and_the_running_list_go_through_it_too(self):
        self.assertEqual(settled(self.app, self.backend, self.backend.get_launch_choices, "g1")["status"], "ok")
        self.assertEqual(self.backend.set_launch("g1", "a.exe", "wine"), {"status": "ok"})
        self.assertIn(("set_choice", "g1", "a.exe", "wine"), self.launcher.calls)
        self.assertEqual(self.backend.get_running_games()["games"][0]["game_id"], "g1")
        self.assertEqual(self.backend.quit_game("g1")["asked"], True)
        self.assertEqual(self.backend.quit_game("g2")["message"], "Not started here.")

    def test_start_in_goes_through_the_shell_settings(self):
        device = {"handheld": True, "device": "GPD G1618-04"}
        self.assertEqual(
            self.backend.get_start(), {"status": "ok", "start_in": "last", "shell": "handheld", "device": device}
        )
        self.backend.set_start_in("desktop")
        self.backend.remember_shell("handheld")
        self.assertEqual(self.shell.kept, [("start_in", "desktop"), ("remember", "handheld")])

    def test_the_pad_is_read_through_a_pad_source_and_its_problem_is_told(self):
        class Source:
            problem = None
            started = 0

            def __init__(self, send):
                self.send = send

            def start(self):
                Source.started += 1
                return True

            def pads(self):
                return [{"name": "Xbox Controller"}]

        class Broken(Source):
            problem = "Controllers are not read: not built"

        backend = self.backend
        for source, available in ((Source, True), (Broken, False)):
            with (
                mock.patch.object(backend, "_pad_reader", source),
                mock.patch.object(backend, "_pad", None),
            ):
                first = backend.start_pad()
                backend.start_pad()
            self.assertEqual(
                (first["available"], first["reason"], first["pads"]),
                (available, source.problem, [{"name": "Xbox Controller"}]),
            )
        self.assertEqual(Source.started, 2)  # once per source, not once per call
