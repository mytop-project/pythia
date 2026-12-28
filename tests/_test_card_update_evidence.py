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
        env = mock.patch.dict("os.environ", {
            "PYTHIA_DATA_DIR": temp.name,
            "PYTHIA_DATADIR_OVERRIDE": str(Path(temp.name) / "datadir"),
        })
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
            save_entry_and_sync_cache({
                "game_id": f"update-fixture-{i}",
                "system_uuid": get_system_uuid(),
                "canonical_name": f"Fixture {i}",
                "versions": [{"version": "1", "variants": [{"id": f"variant-{i}"}]}],
                "available_updates": updates,
            })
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
