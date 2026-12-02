"""The Gaming home and game page, driven from pythia.gaming_services over a fixture library (tracker#920 step 3):
what a front end reads for the home (cards, systems, one version), for a page (detail, Play state, art) and the
typed empty and error answers. The records are fixtures of this test; the product code holds none."""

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

ME = "11111111-1111-4111-8111-111111111111"
OTHER = "22222222-2222-4222-8222-222222222222"


def record(game_id, name, system=ME, installed=True, platform="Linux", steam=None, played=None, count=0):
    variant = {"id": game_id[:8], "platform": platform, "playcount": count, "lastplayed": played}
    if installed:
        variant["path"] = f"/games/{name}"
    entry = {
        "game_id": game_id,
        "system_uuid": system,
        "canonical_name": name,
        "platform_ids": [{"platform": "steam", "id": steam}] if steam else [],
        "versions": [{"version": "1.0", "variants": [variant]}],
    }
    return {"game_id": game_id, "entries": [entry], "cover": None, "favourite": False}


class GamingHomeTest(TestCase):
    library = gs.PythiaLibrary()

    def test_the_home_reads_cards_systems_and_one_version(self):
        records = [
            record("g1", "Portal 2", steam="620", played="2026-11-30T10:00:00Z", count=3),
            record("g2", "Tiny Game"),
            record("g3", "Remote Only", system=OTHER),
        ]
        cards = self.library.cards(records, ME)
        self.assertEqual({c["id"]: c["installed"] for c in cards}, {"g1": True, "g2": True, "g3": False})
        self.assertEqual(next(c for c in cards if c["id"] == "g1")["playcount"], 3)
        systems = self.library.systems(cards)
        self.assertEqual(sum(s["count"] for s in systems), 3)
        self.assertEqual(self.library.version(cards), self.library.version(self.library.cards(records, ME)))
        self.assertNotEqual(self.library.version(cards), self.library.version(self.library.cards(records[:2], ME)))

    def test_an_empty_library_is_empty_not_invented(self):
        cards = self.library.cards([], ME)
        self.assertEqual((cards, self.library.systems(cards)), ([], []))

    def test_a_page_says_what_pythia_does_not_record(self):
        page = self.library.detail(record("g1", "Portal 2", steam="620"), ME)
        self.assertEqual(set(page["missing"]), {"genre", "developer", "publisher", "description", "rating"})
        self.assertTrue(all(v["status"] == "unavailable" for v in page["missing"].values()))

    def test_art_that_is_not_on_disk_is_unavailable_with_a_reason(self):
        art = self.library.art(record("g2", "Tiny Game")["entries"], "cover")
        self.assertEqual(art["status"], "unavailable")
        self.assertTrue(art["message"])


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


class FixtureLauncher:
    """A launcher with nothing installed: every answer is the typed refusal a front end must draw."""

    def state(self, game_id, entries):
        return {"status": "error", "message": f"No game {game_id} in the library"}

    def play(self, game_id, entries):
        return self.state(game_id, entries)

    choices = set_choice = running = is_running = quit = why_not_quit = subscribe = lambda *a, **k: None


@skipUnless(HAVE_QT, "PySide6 is not installed")
class BackendHomeAndPageTest(TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = tempfile.TemporaryDirectory(prefix="pythia-fixture-", ignore_cleanup_errors=True)
        cls.env = mock.patch.dict(
            os.environ,
            {"PYTHIA_DATA_DIR": cls.data.name, "PYTHIA_DATADIR_OVERRIDE": os.path.join(cls.data.name, "dd")},
        )
        cls.env.start()
        cls.app = QGuiApplication.instance() or QGuiApplication([])
        from pythia.ui.backend import Backend

        cls.backend = Backend(services=gs.GamingServices(launcher=FixtureLauncher()))

    @classmethod
    def tearDownClass(cls):
        cls.env.stop()
        cls.data.cleanup()

    def test_an_empty_library_answers_ok_with_no_games_and_no_systems(self):
        games = self.backend.get_games("")
        self.assertEqual((games["status"], games["games"], games["unchanged"]), ("ok", [], False))
        systems = self.backend.get_game_systems()
        self.assertEqual((systems["status"], systems["systems"]), ("ok", []))
        self.assertEqual(self.backend.get_games(games["version"])["unchanged"], True)

    def test_a_game_that_is_not_in_the_library_is_a_typed_error(self):
        art = settled(self.app, self.backend, self.backend.get_game_art, "nope", "cover")
        for answer in (self.backend.get_game_detail("nope"), art):
            self.assertEqual(answer["status"], "error", answer)
            self.assertEqual(answer.get("code"), "no-such-game")

    def test_a_play_that_cannot_start_is_the_launchers_typed_refusal(self):
        self.assertEqual(self.backend.play_game("nope")["status"], "error")
        self.assertEqual(self.backend.play_game("nope")["message"], "No game nope in the library")
