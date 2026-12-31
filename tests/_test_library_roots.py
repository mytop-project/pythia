"""Library folders that go away and come back (pythia.library_roots, scanning.scan_library).

Each test has its own Pythia data folder (datadir and cache), a synthetic library
folder of small fake games on disk, and moves, renames or empties it the way an
unplugged drive or a dropped share does. The real scan, the command line's game
list and the backend's folder rows are checked; no person's library is read.
"""

import json
import os
import shutil
import subprocess
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest import mock

from pythia import datadir, library_roots, scanning, settings
from pythia.database import games as games_db
from pythia.database import schema
from pythia.identity import get_system_uuid


def _game(root: Path, folder: str, exe: str, filler: bytes) -> Path:
    path = root / folder
    path.mkdir(parents=True)
    (path / exe).write_bytes(b"MZ" + filler * 40)
    (path / "data").mkdir()
    (path / "data" / "level1.pak").write_bytes(filler * 90)
    return path


class LibraryRootsTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tmp = Path(tmp.name)
        self.data = self.tmp / "data"
        self.config = self.tmp / "config"
        for patch in (
            mock.patch.dict(
                os.environ, {"PYTHIA_DATA_DIR": str(self.data), "XDG_CONFIG_HOME": str(self.config)}, clear=False
            ),
            mock.patch.object(settings, "DB_PATH", str(self.data / "cache.db")),
        ):
            patch.start()
            self.addCleanup(patch.stop)
        os.environ.pop("PYTHIA_DATADIR_OVERRIDE", None)
        self.data.mkdir()
        schema.syncdb()
        self.drive = self.tmp / "drive"
        self.root = self.drive / "Games"
        self.away = self.tmp / "away"
        _game(self.root, "Space Tactics", "Space Tactics.exe", b"space")
        _game(self.root, "Moon Farm-1.2", "Moon Farm.exe", b"moon")

    def entries(self) -> dict[str, dict]:
        return {e["canonical_name"]: e for e in datadir.list_all_entries()}

    @staticmethod
    def variants(entry: dict) -> list[dict]:
        return [v for group in entry["versions"] for v in group["variants"]]

    def first_scan(self) -> dict[str, dict]:
        results = scanning.scan_library(self.root)
        self.assertEqual(sorted(r["status"] for r in results), ["ok", "ok"], results)
        found = self.entries()
        # What the person and play recorded on the game: it must outlive the drive being away.
        moon = found["Moon Farm"]
        variant = self.variants(moon)[0]
        variant["playtime"] = 5.5
        variant["launch"] = {"exe": "Moon Farm.exe", "via": "wine"}
        moon["notes"] = "Finished the spring harvest"
        games_db.save_entry_and_sync_cache(moon)
        return self.entries()

    def unplug(self):
        self.root.rename(self.away)

    def plug_back(self):
        self.away.rename(self.root)

    def test_root_that_is_gone_is_unavailable_and_nothing_changes(self):
        before = self.first_scan()
        self.unplug()
        with self.assertRaisesRegex(library_roots.RootUnavailable, "not on this computer now"):
            scanning.scan_library(self.root)
        self.assertEqual(self.entries(), before)
        self.plug_back()
        results = scanning.scan_library(self.root)
        self.assertEqual(sorted(r["status"] for r in results), ["ok", "ok"])
        after = self.entries()
        self.assertEqual(sorted(after), ["Moon Farm", "Space Tactics"])
        self.assertEqual(after["Moon Farm"]["game_id"], before["Moon Farm"]["game_id"])
        self.assertEqual(after["Moon Farm"]["notes"], "Finished the spring harvest")
        self.assertEqual(self.variants(after["Moon Farm"])[0]["playtime"], 5.5)

    def test_empty_mount_point_is_unavailable_not_every_game_deleted(self):
        before = self.first_scan()
        self.unplug()
        self.root.mkdir()  # What an unmounted drive or share leaves behind.
        with self.assertRaisesRegex(library_roots.RootUnavailable, "2 game folders are recorded there"):
            scanning.scan_library(self.root)
        self.assertEqual(self.entries(), before)
        self.assertFalse(library_roots.is_available(self.root, 2))
        # An empty folder with nothing recorded in it is just an empty library folder.
        self.assertTrue(library_roots.is_available(self.root, 0))
        self.root.rmdir()
        self.plug_back()
        self.assertEqual(sorted(r["status"] for r in scanning.scan_library(self.root)), ["ok", "ok"])

    @unittest.skipIf(os.name != "posix" or os.geteuid() == 0, "permissions do not bind root")
    def test_unreadable_root_is_unavailable(self):
        self.first_scan()
        self.root.chmod(0)
        self.addCleanup(self.root.chmod, 0o755)
        with self.assertRaisesRegex(library_roots.RootUnavailable, "cannot be read now"):
            scanning.scan_library(self.root)

    def test_folder_renamed_while_away_keeps_its_game(self):
        before = self.first_scan()
        self.unplug()
        (self.away / "Moon Farm-1.2").rename(self.away / "Moon Farm-1.3")
        self.plug_back()
        results = scanning.scan_library(self.root)
        moved = [r for r in results if r.get("moved_from")]
        self.assertEqual(len(moved), 1, results)
        self.assertEqual(moved[0]["moved_from"], str((self.root / "Moon Farm-1.2").resolve()))
        self.assertFalse(moved[0]["candidates"]["suggested"], "a found-again folder is not sent to Review")
        self.assertNotIn("missing", [r["status"] for r in results])
        after = self.entries()
        self.assertEqual(sorted(after), ["Moon Farm", "Space Tactics"])
        moon = after["Moon Farm"]
        self.assertEqual(moon["game_id"], before["Moon Farm"]["game_id"])
        [variant] = self.variants(moon)
        self.assertEqual(variant["id"], self.variants(before["Moon Farm"])[0]["id"])
        self.assertEqual(variant["path"], str((self.root / "Moon Farm-1.3").resolve()))
        self.assertEqual(variant["playtime"], 5.5)
        self.assertEqual(variant["launch"], {"exe": "Moon Farm.exe", "via": "wine"})
        self.assertEqual([g["version"] for g in moon["versions"]], ["1.3"])
        self.assertIn("folder_moved", [e["type"] for e in moon["timeline_events"]])
        # A second scan changes nothing.
        scanning.scan_library(self.root)
        self.assertEqual(len(self.variants(self.entries()["Moon Farm"])), 1)
        self.assertEqual(len(self.entries()), 2)

    def test_command_line_lists_the_recovered_library_once(self):
        self.first_scan()
        self.unplug()
        (self.away / "Moon Farm-1.2").rename(self.away / "Moon Farm (old drive)")
        self.plug_back()
        scanning.scan_library(self.root)
        env = dict(os.environ, PYTHIA_DATA_DIR=str(self.data), XDG_CONFIG_HOME=str(self.config), HOME=str(self.tmp))
        checkout = Path(__file__).resolve().parents[1]
        done = subprocess.run(  # noqa: S603 -- this checkout's own program
            [sys.executable, "-m", "pythia", "--list-games", "--json"],
            cwd=checkout,
            env=env,
            capture_output=True,
            text=True,
            timeout=120,
            check=True,
        )
        listed = json.loads(done.stdout)
        self.assertEqual(sorted(g["name"] for g in listed), ["Moon Farm", "Space Tactics"])
        moon = next(g for g in listed if g["name"] == "Moon Farm")
        self.assertEqual(moon["directory"], str((self.root / "Moon Farm (old drive)").resolve()))
        self.assertEqual(moon["playtimeSeconds"], 5.5 * 3600)

    def test_deleted_folder_is_reported_missing_and_kept(self):
        before = self.first_scan()
        shutil.rmtree(self.root / "Space Tactics")
        results = scanning.scan_library(self.root)
        missing = [r for r in results if r["status"] == "missing"]
        self.assertEqual([r["game_id"] for r in missing], [before["Space Tactics"]["game_id"]])
        self.assertEqual(self.entries()["Space Tactics"], before["Space Tactics"])

    def test_changed_game_is_not_taken_for_a_rename(self):
        before = self.first_scan()
        self.unplug()
        (self.away / "Moon Farm-1.2").rename(self.away / "Moon Farm-2.0")
        (self.away / "Moon Farm-2.0" / "data" / "level2.pak").write_bytes(b"new content")
        self.plug_back()
        results = scanning.scan_library(self.root)
        self.assertFalse([r for r in results if r.get("moved_from")])
        self.assertIn(before["Moon Farm"]["game_id"], [r["game_id"] for r in results if r["status"] == "missing"])
        old = next(e for e in datadir.list_all_entries() if e["game_id"] == before["Moon Farm"]["game_id"])
        self.assertEqual(self.variants(old)[0]["path"], str((self.root / "Moon Farm-1.2").resolve()))

    def test_identical_copies_are_left_alone(self):
        _game(self.root, "Moon Farm copy", "Moon Farm.exe", b"moon")
        shutil.copystat(self.root / "Moon Farm-1.2" / "Moon Farm.exe", self.root / "Moon Farm copy" / "Moon Farm.exe")
        for name in ("Moon Farm-1.2", "Moon Farm copy"):
            os.utime(self.root / name / "Moon Farm.exe", (1_700_000_000, 1_700_000_000))
            os.utime(self.root / name / "data" / "level1.pak", (1_700_000_000, 1_700_000_000))
        scanning.scan_library(self.root)
        recorded = library_roots.own_variants_under(self.root.resolve(), datadir.list_all_entries(), get_system_uuid())
        signatures = {v["path"]: v["content_signature"] for _, v in recorded if "Moon" in v["path"]}
        self.assertEqual(len(set(signatures.values())), 1, signatures)
        shutil.rmtree(self.root / "Moon Farm copy")
        (self.root / "Moon Farm-1.2").rename(self.root / "Moon Farm renamed")
        results = scanning.scan_library(self.root)
        self.assertFalse([r for r in results if r.get("moved_from")], "which copy moved cannot be known")

    def test_signature_reads_two_levels_and_ignores_links(self):
        folder = self.root / "Space Tactics"
        first = library_roots.content_signature(folder)
        self.assertTrue(first)
        try:
            (folder / "link.exe").symlink_to(folder / "Space Tactics.exe")
        except OSError:
            pass  # Windows without the right to make links: the rest still holds.
        deep = folder / "data" / "deeper"
        deep.mkdir()
        (deep / "ignored.bin").write_bytes(b"x")
        self.assertEqual(library_roots.content_signature(folder), first)
        (folder / "data" / "level1.pak").write_bytes(b"changed")
        self.assertNotEqual(library_roots.content_signature(folder), first)
        empty = self.tmp / "empty"
        empty.mkdir()
        self.assertIsNone(library_roots.content_signature(empty))
        self.assertIsNone(library_roots.content_signature(self.tmp / "nowhere"))

    def test_backend_folder_rows_report_an_empty_mount_point_as_not_present(self):
        from pythia.ui.backend import Backend  # noqa: PLC0415

        self.first_scan()
        owner = types.SimpleNamespace(_library_entries_here=lambda: datadir.list_all_entries())
        self.assertTrue(Backend._library_folder_present(owner, str(self.root), "games"))
        self.unplug()
        self.assertFalse(Backend._library_folder_present(owner, str(self.root), "games"))
        self.root.mkdir()
        self.assertFalse(Backend._library_folder_present(owner, str(self.root), "games"))
        self.assertTrue(Backend._library_folder_present(owner, str(self.root), "roms"))
