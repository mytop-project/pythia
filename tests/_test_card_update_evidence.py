"""Actual library card projection through the isolated local IPC backend."""

import tempfile
from pathlib import Path
from unittest import TestCase, mock

from pythia import instance, settings
from pythia.database.games import save_entry_and_sync_cache
from pythia.database.schema import syncdb
from pythia.identity import get_system_uuid
from pythia.ipc import host
from pythia.ipc.client import Client
from pythia.ui.backend import Backend
from tests.ipc_support import Place


class UpdateEvidenceTest(TestCase):
    def test_real_card_results(self):
        temp = tempfile.TemporaryDirectory(prefix="pythia-card-update-")
        self.addCleanup(temp.cleanup)
        env = mock.patch.dict(
            "os.environ",
            {
                "PYTHIA_DATA_DIR": temp.name,
                "PYTHIA_DATADIR_OVERRIDE": str(Path(temp.name) / "datadir"),
            },
        )
        env.start()
        self.addCleanup(env.stop)
        db = mock.patch.object(settings, "DB_PATH", str(Path(temp.name) / "cache.db"))
        db.start()
        self.addCleanup(db.stop)
        place = Place()
        self.addCleanup(place.cleanup)
        syncdb()
        cases = [
            ([{"version": "2"}], "2"),
            ([{"version": "2"}, {"version": "2"}], "2"),
            ([{"version": "2"}, {"version": "3"}], None),
            ([{"version": "2"}, {}], None),
            ([{"version": 2}], None),
            ([], None),
        ]
        for i, (updates, _) in enumerate(cases):
            save_entry_and_sync_cache(
                {
                    "game_id": f"update-fixture-{i}",
                    "system_uuid": get_system_uuid(),
                    "canonical_name": f"Fixture {i}",
                    "versions": [{"version": "1", "variants": [{"id": f"variant-{i}"}]}],
                    "available_updates": updates,
                }
            )
        address = place.where
        backend = Backend()
        server = host.start(backend, where=address)
        self.assertIsNotNone(server)
        try:
            with Client(instance.channel_key(), where=address) as client:
                result = client.call("get_games")
                self.assertEqual(result["status"], "ok")
                cards = {card["id"]: card for card in result["games"]}
                for i, (updates, expected) in enumerate(cases):
                    with self.subTest(updates=updates):
                        card = cards[f"update-fixture-{i}"]
                        self.assertEqual(card["has_update"], bool(updates))
                        self.assertEqual(card.get("available_update"), expected)
        finally:
            server.stop()


class SteamCardEvidenceTest(TestCase):
    def setUp(self):
        self.entry = {
            "system_uuid": "local",
            "canonical_name": "Fixture",
            "platform_ids": [{"platform": "steam", "id": 620}],
            "versions": [{"version": "100", "variants": [{"path": "/fixture/game"}]}],
            "available_updates": [
                {"source": "steam", "platform": "steam", "appid": "620", "version": None, "evidence": "local_manifest"}
            ],
        }

    def card(self, *others):
        from pythia.gaming_api import card

        return card({"game_id": "fixture", "entries": [self.entry, *others]}, "local")

    def test_unknown_target_is_explicit_local_steam_evidence(self):
        remote = {**self.entry, "system_uuid": "remote"}
        self.assertEqual(self.card(remote)["steam_pending_update"], {"appid": "620", "version": None})

    def test_other_sources_do_not_omit_native_exact_unique_version(self):
        self.entry["available_updates"][0]["version"] = "101"
        self.entry["available_updates"].append({"source": "f95checker", "version": "2"})
        self.assertEqual(self.card()["steam_pending_update"], {"appid": "620", "version": "101"})

    def test_same_version_other_source_is_actionable_but_duplicate_native_evidence_is_not(self):
        self.entry["available_updates"].append({"source": "f95checker", "version": None})
        self.assertEqual(self.card()["steam_pending_update"], {"appid": "620", "version": None})
        self.entry["available_updates"].pop()
        self.entry["available_updates"].append(dict(self.entry["available_updates"][0]))
        self.assertNotIn("steam_pending_update", self.card())
        self.entry["available_updates"].pop()
        self.entry["available_updates"][0]["evidence"] = "remote_guess"
        self.assertNotIn("steam_pending_update", self.card())
        self.assertTrue(self.card()["has_update"])

    def test_remote_only_duplicate_local_or_missing_install_is_not_actionable(self):
        self.assertNotIn("steam_pending_update", self.card(dict(self.entry)))
        self.entry["versions"] = []
        self.assertNotIn("steam_pending_update", self.card())
        self.entry["system_uuid"] = "remote"
        self.assertNotIn("steam_pending_update", self.card())

    def test_wrong_app_identity_and_non_build_target_are_not_actionable(self):
        self.entry["available_updates"][0]["appid"] = "621"
        self.assertNotIn("steam_pending_update", self.card())
        self.entry["available_updates"][0]["appid"] = "620"
        self.entry["available_updates"][0]["version"] = "not a build"
        self.assertNotIn("steam_pending_update", self.card())
