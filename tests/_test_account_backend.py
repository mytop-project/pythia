"""Exercise the actual IPC-declared account methods with synthetic storage.

Backend.__init__ starts unrelated watchers; the tested methods need only
the account lock and async event state, so no running app or user data is used.
"""

import json
import os
import tempfile
import threading
import unittest
from pathlib import Path
from unittest import mock


class AccountBackendTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.path = Path(temp.name)
        env = mock.patch.dict(
            os.environ,
            {
                "PYTHIA_DATA_DIR": str(self.path),
                "PYTHIA_DATADIR_OVERRIDE": str(self.path / "shared"),
            },
        )
        env.start()
        self.addCleanup(env.stop)
        from pythia import credentials
        from pythia.plugins import library
        from pythia.ui.backend import Backend

        self.credentials = credentials
        self.library = library
        self.backend = Backend.__new__(Backend)
        self.backend._lock = threading.Lock()
        self.backend._syncing_accounts = set()
        self.backend._async_requests = 0

    def account(self, plugin):
        return next(row for row in self.backend.get_account_plugins() if row["id"] == plugin.id)

    def test_real_registered_store_projection_and_local_removal_preserve_peer_copy(self):
        steam = self.library.steam_plugin
        self.credentials.set_credential(steam.id, "api_key", "SYNTHETIC_SECRET_LOCAL")
        peer = self.path / "shared" / "credentials" / "00000000-0000-0000-0000-000000000099.json"
        peer.write_text(json.dumps({steam.id: {"api_key": "SYNTHETIC_SECRET_PEER"}}))
        row = self.account(steam)
        self.assertTrue(row["connected"])
        self.assertEqual(row["credential_storage"], "pythia-synced")
        self.assertEqual(row["credential_copies"]["source"], "local")
        self.assertTrue(row["credential_copies"]["inherited_copy"])
        self.assertNotIn("SYNTHETIC_SECRET", json.dumps(row))
        result = self.backend.clear_local_account_credentials(steam.id)
        self.assertEqual(result["status"], "ok")
        self.assertIn("Synced copies or provider sessions may still exist", result["message"])
        row = self.account(steam)
        self.assertTrue(row["connected"])
        self.assertEqual(row["credential_copies"]["source"], "inherited")
        self.assertFalse(row["has_local_credentials"])
        self.assertTrue(peer.exists())
        self.assertNotIn("SYNTHETIC_SECRET", json.dumps(row))

    def test_epic_provider_managed_session_is_not_a_pythia_local_copy(self):
        epic = self.library.egs_plugin
        path = self.path / "legendary" / "user.json"
        path.parent.mkdir()
        path.write_text("{}")  # a synthetic presence marker, not a usable login
        row = self.account(epic)
        self.assertEqual(row["credential_storage"], "provider-managed")
        self.assertTrue(row["connected"])
        self.assertFalse(row["has_local_credentials"])
        self.assertEqual(row["credential_copies"]["source"], "unknown")

    def test_conflicting_identity_refuses_existing_account_actions_and_arbitrary_key(self):
        steam = self.library.steam_plugin
        from types import SimpleNamespace

        duplicate = SimpleNamespace(id=steam.id, credential_fields=[], browser_connect=None)
        with mock.patch("pythia.plugins.registry.all_plugins", return_value=[steam, duplicate]):
            row = self.account(steam)
            self.assertTrue(row["identity_conflict"])
            self.assertEqual(self.backend.clear_local_account_credentials(steam.id)["status"], "error")
            self.assertEqual(
                self.backend.set_account_credential(steam.id, "api_key", "SYNTHETIC_SECRET")["status"], "error"
            )
        answer = self.backend.set_account_credential(steam.id, "not-declared", "SYNTHETIC_SECRET")
        self.assertEqual(answer["status"], "error")
        self.assertIsNone(self.credentials.get_credential(steam.id, "not-declared"))

    def test_sync_actions_refuse_ambiguous_and_replaced_installed_identity(self):
        from types import SimpleNamespace

        from pythia import onboarding

        steam = self.library.steam_plugin
        duplicate = SimpleNamespace(id=steam.id, credential_fields=[], browser_connect=None)
        with mock.patch("pythia.plugins.registry.all_plugins", return_value=[steam, duplicate]):
            self.assertEqual(self.backend.sync_account(steam.id)["status"], "error")
            self.backend._start_account_sync = mock.Mock()
            arrived = threading.Event()
            results = []
            self.backend.asyncResult.connect(lambda result: (results.append(result), arrived.set()))
            pending = self.backend.sync_all_accounts()
            self.assertEqual(pending["status"], "pending")
            self.assertTrue(arrived.wait(3))
            self.assertIn(steam.id, results[0]["failed"])
            self.backend._start_account_sync.assert_not_called()

        self.backend._job_finish = mock.Mock()
        self.backend.refresh_games = mock.Mock()
        with (
            mock.patch("pythia.plugins.registry.all_plugins", return_value=[duplicate]),
            mock.patch.object(onboarding, "sync_owned") as work,
        ):
            self.backend._sync_account_worker(steam.id, "synthetic-job", steam)
        work.assert_not_called()
        self.assertFalse(self.backend._job_finish.call_args.args[2])
        self.assertIn("source changed", self.backend._job_finish.call_args.args[1])

    def test_cross_category_collision_blocks_account_and_feature_without_losing_unique_providers(self):
        from pythia.plugins import EnginePlugin, engine
        from pythia.plugins.registry import get_enabled_plugin_ids

        steam = self.library.steam_plugin
        gog = self.library.gog_plugin
        conflicting_engine = EnginePlugin()
        conflicting_engine.id = steam.id
        conflicting_engine.display_name = "Synthetic conflicting engine"
        registered = [steam, conflicting_engine, gog]
        self.credentials.set_credential(steam.id, "api_key", "SYNTHETIC_SECRET")
        with (
            mock.patch("pythia.plugins.registry.all_plugins", return_value=registered),
            mock.patch("pythia.plugins.registry.discover_external", return_value=[conflicting_engine]),
            mock.patch("pythia.plugins.registry.discover_folder_plugins", return_value=[]),
            mock.patch.object(steam, "is_connected") as connected,
            mock.patch.object(steam, "set_credential") as write,
            mock.patch.object(conflicting_engine, "detect") as detect,
        ):
            self.assertIsNone(get_enabled_plugin_ids())
            inventory = self.backend.get_all_plugins()
            conflict = [r for r in inventory if r["id"] == steam.id]
            self.assertEqual(len(conflict), 2)
            self.assertTrue(all(r["identity_conflict"] and not r["enabled"] for r in conflict))
            self.assertTrue(next(r for r in inventory if r["id"] == gog.id)["enabled"])
            self.assertEqual(self.library.enabled_plugins(), [gog])
            self.assertEqual(engine.enabled_plugins(), [])
            self.assertEqual(engine.identify_all(self.path), [])
            arrived = threading.Event()
            results = []
            self.backend.asyncResult.connect(lambda result: (results.append(result), arrived.set()))
            with mock.patch.object(conflicting_engine, "capabilities") as capabilities:
                self.assertEqual(self.backend.get_capabilities("engine")["status"], "pending")
                self.assertTrue(arrived.wait(3))
                item = results[-1]["plugins"][0]
                self.assertFalse(item["enabled"])
                self.assertIn("ambiguous", item["state"]["unknown"])
                capabilities.assert_not_called()
            row = self.account(steam)
            self.assertTrue(row["identity_conflict"])
            self.assertIsNone(row["connected"])
            self.assertIsNone(row["credential_copies"])
            self.assertEqual(row["fields"], [])
            self.assertEqual(self.backend.set_account_credential(steam.id, "api_key", "new")["status"], "error")
            self.assertEqual(self.backend.clear_local_account_credentials(steam.id)["status"], "error")
            self.assertEqual(self.backend.sync_account(steam.id)["status"], "error")
            self.assertFalse(self.account(gog)["identity_conflict"])
            connected.assert_not_called()
            write.assert_not_called()
            detect.assert_not_called()
        self.assertEqual(self.credentials.get_credential(steam.id, "api_key"), "SYNTHETIC_SECRET")

    def test_disabled_source_keeps_account_management_but_rejects_sync_ipc(self):
        from pythia.plugins.registry import set_enabled_plugin_ids

        steam = self.library.steam_plugin
        gog = self.library.gog_plugin
        self.credentials.set_credential(steam.id, "api_key", "SYNTHETIC_SECRET_LOCAL")
        set_enabled_plugin_ids([gog.id])
        self.assertFalse(self.account(steam)["bulk_sync"])
        self.assertTrue(self.account(steam)["has_local_credentials"])
        with mock.patch.object(self.backend, "_start_account_sync") as dispatch:
            self.assertEqual(self.backend.sync_account(steam.id)["status"], "error")
            dispatch.assert_not_called()
        # Account management remains available independently of library sync enablement.
        self.assertEqual(self.backend.clear_local_account_credentials(steam.id)["status"], "ok")
        self.assertFalse(self.account(steam)["has_local_credentials"])

    def test_queued_sync_rechecks_source_enablement_before_provider_work(self):
        from pythia import onboarding
        from pythia.plugins.registry import set_enabled_plugin_ids

        steam = self.library.steam_plugin
        gog = self.library.gog_plugin
        self.credentials.set_credential(steam.id, "api_key", "SYNTHETIC_SECRET_LOCAL")
        self.backend._job_start = mock.Mock(return_value="synthetic-job")
        self.backend._job_finish = mock.Mock()
        self.backend._cancel_flag = mock.Mock(return_value=lambda: False)
        self.backend.refresh_games = mock.Mock()
        set_enabled_plugin_ids([steam.id, gog.id])
        self.assertTrue(self.account(steam)["bulk_sync"])
        # Leave the actual worker queued while the source is turned off.
        with mock.patch("pythia.ui.backend.threading.Thread") as thread:
            accepted = self.backend.sync_account(steam.id)
            self.assertEqual(accepted["status"], "ok")
            self.assertFalse(accepted["already_syncing"])
            self.assertIn(steam.id, self.backend._syncing_accounts)
            work = thread.call_args.kwargs["target"]
            args = thread.call_args.kwargs["args"]
        set_enabled_plugin_ids([gog.id])
        self.assertFalse(self.account(steam)["bulk_sync"])
        with mock.patch.object(onboarding, "sync_owned", return_value={"status": "ok"}) as provider_work:
            work(*args)
            provider_work.assert_not_called()
        self.assertNotIn(steam.id, self.backend._syncing_accounts)
        self.assertFalse(self.backend._job_finish.call_args.args[2])
        self.assertIn("disabled", self.backend._job_finish.call_args.args[1].lower())

        # Re-enabling the source permits its same exact provider on a fresh request.
        set_enabled_plugin_ids([steam.id, gog.id])
        with mock.patch("pythia.ui.backend.threading.Thread") as thread:
            self.assertEqual(self.backend.sync_account(steam.id)["status"], "ok")
            work = thread.call_args.kwargs["target"]
            args = thread.call_args.kwargs["args"]
        with mock.patch.object(onboarding, "sync_owned", return_value={"status": "ok", "linked": 1}) as provider_work:
            work(*args)
            provider_work.assert_called_once()
            self.assertIs(provider_work.call_args.args[0], steam)
        self.assertNotIn(steam.id, self.backend._syncing_accounts)
        self.assertTrue(self.backend._job_finish.call_args.args[2])

    def test_secret_error_is_not_written_to_sync_or_async_backend_reply(self):
        steam = self.library.steam_plugin
        gog = self.library.gog_plugin
        from pythia.util.log import logger

        with (
            mock.patch.object(steam, "set_credential", side_effect=RuntimeError("SYNTHETIC_SECRET")),
            self.assertLogs(logger, "WARNING") as logs,
        ):
            result = self.backend.set_account_credential(steam.id, "api_key", "SYNTHETIC_SECRET")
        self.assertEqual(result["status"], "error")
        self.assertNotIn("SYNTHETIC_SECRET", json.dumps(result))
        self.assertNotIn("SYNTHETIC_SECRET", "\n".join(logs.output))

        arrived = threading.Event()
        results = []
        self.backend.asyncResult.connect(lambda result: (results.append(result), arrived.set()))
        with (
            mock.patch.object(gog, "connect_with", side_effect=RuntimeError("SYNTHETIC_SECRET")),
            self.assertLogs(logger, "WARNING") as logs,
        ):
            pending = self.backend.finish_account_connect(gog.id, "SYNTHETIC_SECRET")
            self.assertEqual(pending["status"], "pending")
            self.assertTrue(arrived.wait(3), "no actual async account reply")
        self.assertEqual(results[0]["status"], "error")
        self.assertNotIn("SYNTHETIC_SECRET", json.dumps(results[0]))
        self.assertNotIn("SYNTHETIC_SECRET", "\n".join(logs.output))


if __name__ == "__main__":
    unittest.main()
