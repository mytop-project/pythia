from unittest import TestCase

from pythia.util.savesync import compare_save_files


class SaveManifestComparisonTest(TestCase):
    def test_reports_one_sided_files_alongside_timestamp_differences(self):
        local = {
            "saves": {
                "files": [
                    {"file": "local.slot", "modified": 3},
                    {"file": "chapter/autosave.slot", "modified": 3},
                    {"file": "older.slot", "modified": 1},
                    {"file": "matching.slot", "modified": 2},
                ]
            }
        }
        remote = {
            "saves": {
                "files": [
                    {"file": "remote.slot", "modified": 2},
                    {"file": "chapter/autosave.slot", "modified": 2},
                    {"file": "older.slot", "modified": 2},
                    {"file": "matching.slot", "modified": 2},
                ]
            }
        }

        self.assertEqual(
            compare_save_files(local, remote),
            {
                "saves": {
                    "unsynced": ["local.slot"],
                    "newer": ["chapter/autosave.slot"],
                    "older": ["older.slot"],
                    "missing": ["remote.slot"],
                }
            },
        )
        self.assertEqual(len(remote["saves"]["files"]), 4)
        self.assertNotIn("seen", remote["saves"]["files"][1])

    def test_compares_only_locally_configured_sections(self):
        slot = {"file": "profile.dat", "modified": 1}
        local = {"saves": {"files": [slot]}, "configs": {"files": [slot]}}
        remote = {"saves": {"files": [slot]}, "screenshots": {"files": [slot]}}

        self.assertEqual(
            compare_save_files(local, remote),
            {
                "saves": {"unsynced": [], "newer": [], "older": [], "missing": []},
                "configs": {"unsynced": ["profile.dat"], "newer": [], "older": [], "missing": []},
            },
        )
