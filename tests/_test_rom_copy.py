"""Native Accepted receipt boundary; uses only disposable synthetic ROM files."""

import tempfile
import unittest
from pathlib import Path

# Standalone helper has no runtime or account dependencies.
from pythia.droidtop.rom_copy import destination, received_file, system_id


class RomCopyTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name).resolve()
        self.console = self.root / "roms" / "snes"
        self.console.mkdir(parents=True)
        self.peer = "a" * 64
        self.key = "rom:snes/demo"
        self.folders = {"games": [], "roms": [str(self.console.parent)]}
        self.wrapper = self.console / "Demo"
        self.wrapper.mkdir()
        self.rom = self.wrapper / "Demo.sfc"
        self.rom.write_bytes(b"native-receipt synthetic fixture")
        self.receipt = {"from": self.peer, "key": self.key, "folder": str(self.wrapper)}

    def test_rom_only_setup_uses_the_approved_console(self):
        self.assertEqual(destination(self.key, self.folders), self.console)
        self.assertEqual(received_file(self.receipt, self.peer, self.key, self.console, ["sfc"]), self.rom)

    def test_missing_first_root_does_not_fall_back_or_create(self):
        absent = self.root / "absent"
        with self.assertRaises(ValueError):
            destination(self.key, {"games": [str(self.root)], "roms": [str(absent), str(self.console.parent)]})
        self.assertFalse(absent.exists())

    def test_never_accept_wrong_peer_or_key(self):
        for changed in ({"from": "b" * 64}, {"key": "rom:snes/another"}):
            with self.assertRaises(ValueError):
                received_file({**self.receipt, **changed}, self.peer, self.key, self.console, ["sfc"])

    def test_outside_folder_and_extra_file_refused(self):
        other = self.root / "elsewhere"
        other.mkdir()
        with self.assertRaises(ValueError):
            received_file({**self.receipt, "folder": str(other)}, self.peer, self.key, self.console, ["sfc"])
        (self.wrapper / "unrelated.sfc").write_bytes(b"other fixture")
        with self.assertRaises(ValueError):
            received_file(self.receipt, self.peer, self.key, self.console, ["sfc"])

    def test_descriptor_is_not_a_transferable_single_file(self):
        self.rom.rename(self.wrapper / "Demo.cue")
        with self.assertRaises(ValueError):
            received_file(self.receipt, self.peer, self.key, self.console, ["cue"])

    def test_symlink_in_copy_or_root_refused(self):
        self.rom.unlink()
        outside = self.root / "outside.sfc"
        outside.write_bytes(b"unrelated fixture")
        try:
            self.rom.symlink_to(outside)
        except OSError:
            self.skipTest("symlinks unavailable")
        with self.assertRaises(ValueError):
            received_file(self.receipt, self.peer, self.key, self.console, ["sfc"])
        alias = self.root / "alias"
        alias.symlink_to(self.console.parent, target_is_directory=True)
        with self.assertRaises(ValueError):
            destination(self.key, {"roms": [str(alias)]})

    def test_invalid_console_keys_rejected(self):
        for key in ("title2:demo", "rom:../demo", "rom:snes/", "rom:/demo", "rom:SNES/demo"):
            with self.subTest(key=key), self.assertRaises(ValueError):
                system_id(key)

    def test_import_records_only_the_receipt_file_and_is_idempotent(self):
        from unittest.mock import patch

        from pythia import datadir, settings
        from pythia.database import games, schema
        from pythia.retro import library

        sibling = self.console / "Unrelated.sfc"
        sibling.write_bytes(b"unrelated")
        system = {"id": "snes", "name": "Nintendo SNES", "extensions": ["sfc"]}
        staged = received_file(self.receipt, self.peer, self.key, self.console, ["sfc"])
        with (
            patch.dict(
                "os.environ",
                {"PYTHIA_DATA_DIR": str(self.root / "data"), "PYTHIA_DATADIR_OVERRIDE": str(self.root / "records")},
            ),
            patch.object(settings, "DB_PATH", str(self.root / "cache.db")),
        ):
            schema.syncdb()
            first = library.import_copied_rom(staged, system, self.console)
            second = library.import_copied_rom(staged, system, self.console)
            self.assertTrue(first["created"])
            self.assertFalse(second["created"])
            self.assertEqual(first["game_id"], second["game_id"])
            (entry,) = datadir.list_all_entries()
            (variant,) = library.rom_variants(entry)
            self.assertEqual(variant["path"], str(self.rom))
            self.assertEqual(variant["kind"], "rom")
            self.assertEqual(variant["system"], "snes")
            self.assertEqual(len(games.get_games_by_ids([first["game_id"]])), 1)
            self.assertEqual(sibling.read_bytes(), b"unrelated")
