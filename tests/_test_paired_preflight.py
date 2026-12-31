"""Exercise paired-copy admission with real synthetic ledgers and library records.

No save files, real user paths, network or game launches.
"""

import json
import tempfile
from pathlib import Path
from unittest import TestCase, mock

from pythia import datadir, play
from pythia.droidtop import launch
from pythia.droidtop import paired_preflight as preflight
from pythia.identity import get_system_uuid


class PairedPreflightTest(TestCase):
    def setUp(self):
        fixture = tempfile.TemporaryDirectory()
        self.addCleanup(fixture.cleanup)
        self.root = Path(fixture.name).resolve()
        self.folder = self.root / "copied"
        self.folder.mkdir()
        self.other = self.root / "other"
        self.other.mkdir()
        self.ledgers = self.root / "accepted-local.json", self.root / "accepted-agent.json"
        patch = mock.patch.dict(
            "os.environ",
            {
                "PYTHIA_DATA_DIR": str(self.root / "data"),
                "PYTHIA_DATADIR_OVERRIDE": str(self.root / "records"),
            },
        )
        patch.start()
        self.addCleanup(patch.stop)
        patch = mock.patch.object(preflight, "ledger_paths", return_value=self.ledgers)
        patch.start()
        self.addCleanup(patch.stop)
        self.record = {
            "key": "steam:480",
            "title": "Synthetic",
            "from": "a" * 64,
            "folder": str(self.folder),
            "version": "1",
            "at_ms": 123,
            "keep_in_step": True,
        }
        self.entry = {
            "system_uuid": get_system_uuid(),
            "game_id": "fixture-id",
            "canonical_name": "Synthetic",
            "platform_ids": [{"platform": "steam", "id": "480"}],
            "versions": [{"version": "1", "variants": [{"kind": "base", "path": str(self.folder)}]}],
        }

    def write(self, *rows, ledger=0):
        self.ledgers[ledger].write_text(json.dumps(list(rows)), encoding="utf-8")

    def test_unmanaged_and_absent_ledger_preserve_steam_handoff(self):
        with mock.patch.object(play, "_steam_here", return_value=True):
            for rows in (None, [{**self.record, "keep_in_step": False}]):
                if rows is not None:
                    self.write(*rows)
                result = play.play("fixture-id", [self.entry])
                self.assertEqual(result["url"], "steam://rungameid/480")

    def test_opted_in_native_record_blocks_actual_play_state_and_handoff(self):
        self.write(self.record, ledger=1)
        with mock.patch.object(play, "_steam_here", return_value=True):
            state = play.state("fixture-id", [self.entry])
            self.assertFalse(state["primary"]["enabled"])
            self.assertEqual(state["primary"]["reason"], preflight.NOT_READY)
            result = play.play("fixture-id", [self.entry])
            self.assertEqual(result["status"], "error")
            self.assertNotIn("url", result)

    def test_same_receipt_both_lanes_deduplicated_but_never_ready(self):
        self.write(self.record, ledger=0)
        self.write(self.record, ledger=1)
        self.assertEqual(len(preflight.read_receipts(self.ledgers)), 1)
        self.assertEqual(preflight.check([self.entry], str(self.folder)), preflight.NOT_READY)

    def test_old_disabled_lane_cannot_downgrade_managed_other_lane(self):
        self.write({**self.record, "keep_in_step": False}, ledger=0)
        self.write(self.record, ledger=1)
        self.assertEqual(preflight.check([self.entry], str(self.folder)), preflight.INVALID_RECEIPT)

    def test_stale_root_and_key_mismatch_never_fall_through(self):
        self.write(self.record)
        self.assertEqual(preflight.check([self.entry], str(self.other)), preflight.INVALID_RECEIPT)
        renamed = {**self.entry, "platform_ids": [{"platform": "gog", "id": "123"}]}
        self.assertEqual(preflight.check([renamed], str(self.folder)), preflight.INVALID_RECEIPT)
        self.folder.rmdir()  # only the empty fixture directory
        self.assertEqual(preflight.check([self.entry], str(self.folder)), preflight.INVALID_RECEIPT)

    def test_wrong_peer_and_duplicate_receipts_are_ambiguous(self):
        self.write(self.record)
        self.write({**self.record, "from": "b" * 64}, ledger=1)
        self.assertEqual(preflight.check([self.entry], str(self.folder)), preflight.INVALID_RECEIPT)

    def test_receipt_title_is_not_a_lookup_wildcard(self):
        self.write({**self.record, "key": "title2:unrelated", "folder": str(self.other)})
        self.assertIsNone(preflight.check([self.entry], str(self.folder)))

    def test_invalid_ledger_does_not_erase_managed_state(self):
        self.ledgers[0].write_text("{bad", encoding="utf-8")
        self.assertEqual(preflight.check([self.entry], str(self.folder)), preflight.INVALID_RECEIPT)

    def test_actual_runner_admission_reads_exact_local_game_record(self):
        self.write(self.record)
        datadir.save_entry(self.entry)
        self.assertEqual(preflight.check_game_id("fixture-id", str(self.folder)), preflight.NOT_READY)

    def test_delegated_game_launch_and_missing_local_entry_do_not_fallback(self):
        key = "gog:123"
        entry = {**self.entry, "platform_ids": [{"platform": "gog", "id": "123"}]}
        self.write({**self.record, "key": key})
        # With no library record, the callback must not return None (which
        # would permit the agent's generic native launcher to choose a game).
        result = launch.launch_for_handheld(key, "Any title")
        self.assertEqual(result["result"], "failed")
        datadir.save_entry(entry)
        result = launch.launch_for_handheld(key, "Any title")
        self.assertEqual(result, {"result": "failed", "message": preflight.NOT_READY})

    def test_symlinked_selected_folder_is_not_a_real_admission(self):
        alias = self.root / "alias"
        try:
            alias.symlink_to(self.folder, target_is_directory=True)
        except OSError:
            self.skipTest("symlinks unavailable")
        self.write(self.record)
        self.assertEqual(preflight.check([self.entry], str(alias)), preflight.INVALID_RECEIPT)
