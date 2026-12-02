"""A real installed folder game, started and ended through the real Backend: Play starts its program, the running
list and the started and stopped events follow the real process, and the last played time is kept. POSIX only (the
game is a shell script); the Steam and Windows routes are covered by their own tests."""

import os
import tempfile
import time
from pathlib import Path
from unittest import TestCase, mock, skipIf, skipUnless

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")

try:
    from PySide6.QtGui import QGuiApplication

    HAVE_QT = True
except ImportError:  # pragma: no cover
    HAVE_QT = False


def wait_for(app, done, seconds=30):
    deadline = time.monotonic() + seconds
    while not done() and time.monotonic() < deadline:
        app.processEvents()
        time.sleep(0.005)
    return done()


@skipIf(os.name == "nt", "the game is a shell script")
@skipUnless(HAVE_QT, "PySide6 is not installed")
class FolderGameLifecycleTest(TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = tempfile.TemporaryDirectory(prefix="pythia-lifecycle-", ignore_cleanup_errors=True)
        cls.env = mock.patch.dict(
            os.environ,
            {"PYTHIA_DATA_DIR": cls.data.name, "PYTHIA_DATADIR_OVERRIDE": os.path.join(cls.data.name, "dd")},
        )
        cls.env.start()
        cls.app = QGuiApplication.instance() or QGuiApplication([])
        from pythia.database.schema import syncdb
        from pythia.ui.backend import Backend

        syncdb()

        cls.backend = Backend()

    @classmethod
    def tearDownClass(cls):
        cls.env.stop()
        cls.data.cleanup()

    def test_play_starts_the_installed_program_and_quit_ends_it(self):
        from pythia import datadir
        from pythia.identity import get_system_uuid

        folder = Path(self.data.name) / "Games" / "Tiny Game"
        folder.mkdir(parents=True)
        program = folder / "tiny.sh"
        marker = folder / "started"
        program.write_text(f"#!/bin/sh\necho $$ > '{marker}'\nexec sleep 60\n")
        program.chmod(0o755)
        datadir.save_entry(
            {
                "system_uuid": get_system_uuid(),
                "game_id": "tiny",
                "canonical_name": "Tiny Game",
                "platform_ids": [],
                "versions": [{"version": "1.0", "variants": [{"id": "tiny0001", "path": str(folder)}]}],
            }
        )
        self.backend.refresh_games()
        started: list = []
        stopped: list = []
        self.backend.gameStarted.connect(started.append)
        self.backend.gameStopped.connect(stopped.append)

        self.assertEqual(self.backend.play_game("tiny"), {"status": "ok", "via": "folder"})
        self.assertTrue(wait_for(self.app, lambda: bool(started) and marker.exists()))
        self.assertEqual((started[0]["game_id"], started[0]["via"]), ("tiny", "folder"))
        pid = int(marker.read_text())
        self.assertEqual(started[0]["pid"], pid)
        listed = self.backend.get_running_games()["games"]
        self.assertEqual([(g["game_id"], g["quittable"]) for g in listed], [("tiny", True)])
        card = next(c for c in self.backend._cards if c["id"] == "tiny")
        self.assertEqual((card["playcount"], card["installed"]), (1, True))
        self.assertIsNotNone(card["last_played"])

        self.assertEqual(self.backend.quit_game("tiny")["asked"], True)
        self.assertTrue(wait_for(self.app, lambda: bool(stopped)))
        self.assertEqual(stopped[0]["game_id"], "tiny")
        self.assertEqual(self.backend.get_running_games()["games"], [])
        with self.assertRaises(ProcessLookupError):
            os.kill(pid, 0)
