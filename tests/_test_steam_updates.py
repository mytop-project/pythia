"""Local Steam update tracking via real disposable manifest files."""

from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import TestCase, mock

from pythia.plugins.library import steam_updates
from pythia.util.steam.vdfutils import to_vdf


class SteamUpdatesTest(TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.apps = self.root / "steamapps"
        self.folder = self.apps / "common" / "Demo"
        self.folder.mkdir(parents=True)
        self.acf = self.apps / "appmanifest_620.acf"
        self.other = {"source": "f95checker", "version": "2"}
        self.entry = {
            "game_id": "fixture",
            "system_uuid": "me",
            "canonical_name": "Demo",
            "platform_ids": [{"platform": "steam", "id": "620"}],
            "versions": [{"version": "100", "variants": [{"path": str(self.folder)}]}],
            "available_updates": [self.other],
        }
        self.entries = [self.entry]
        self.saved = []
        self.folders = [str(self.apps)]

    def manifest(self, flags="6", target="101", build="100", path=None, **values):
        state = {
            "appid": "620",
            "name": "Demo",
            "installdir": "Demo",
            "StateFlags": flags,
            "buildid": build,
            "TargetBuildID": target,
            **values,
        }
        (path or self.acf).write_text(to_vdf({"AppState": state}))

    def run_check(self, should_cancel=None):
        with (
            mock.patch("pythia.datadir.list_all_entries", return_value=self.entries),
            mock.patch("pythia.identity.get_system_uuid", return_value="me"),
            mock.patch("pythia.database.games.save_entry_and_sync_cache", side_effect=self.saved.append),
            mock.patch.object(steam_updates, "get_steamapps_dirs", return_value=self.folders),
        ):
            return steam_updates.run_update_check(should_cancel=should_cancel)

    def test_pending_update_is_native_evidence_not_installed_build(self):
        self.manifest()
        result = self.run_check()
        self.assertEqual((result["checked"], result["updated"], result["errors"]), (1, 1, []))
        self.assertEqual(self.entry["available_updates"][0], self.other)
        update = self.entry["available_updates"][1]
        self.assertEqual(
            (update["version"], update["source"], update["evidence"], update["appid"]),
            ("101", "steam", "local_manifest", "620"),
        )
        timestamp = update["detected_at"]
        self.saved.clear()
        self.run_check()
        self.assertEqual(self.entry["available_updates"][1]["detected_at"], timestamp)
        self.assertEqual(self.saved, [])

    def test_unknown_target_is_not_invented(self):
        self.manifest(target="0")
        self.assertEqual(self.run_check()["updated"], 1)
        self.assertIsNone(self.entry["available_updates"][-1]["version"])

    def test_settled_install_clears_only_steam_evidence(self):
        self.manifest()
        self.run_check()
        self.manifest(flags="68", build="101", target="0")
        result = self.run_check()
        self.assertEqual((result["checked"], result["updated"]), (1, 0))
        self.assertEqual(self.entry["available_updates"], [self.other])

    def test_missing_or_unsettled_manifest_keeps_previous_update(self):
        self.manifest()
        self.run_check()
        previous = list(self.entry["available_updates"])
        for flags in ("", "0", "-1", "1024", "32772"):
            self.manifest(flags=flags)
            result = self.run_check()
            self.assertEqual((result["checked"], result["updated"], len(result["errors"])), (0, 0, 1))
            self.assertEqual(self.entry["available_updates"], previous)
        self.acf.unlink()
        self.assertEqual(len(self.run_check()["errors"]), 1)
        self.assertEqual(self.entry["available_updates"], previous)

    def test_wrong_app_id_or_install_folder_is_not_evidence(self):
        self.manifest(appid="619")
        self.assertEqual(len(self.run_check()["errors"]), 1)
        self.manifest(installdir="Other")
        self.assertEqual(len(self.run_check()["errors"]), 1)
        self.assertEqual(self.entry["available_updates"], [self.other])

    def test_duplicate_manifests_are_ambiguous_but_aliases_are_not(self):
        self.manifest()
        alias = self.root / "alias"
        alias.symlink_to(self.apps, target_is_directory=True)
        self.folders.append(str(alias))
        self.assertEqual(self.run_check()["updated"], 1)
        other = self.root / "other" / "steamapps"
        (other / "common" / "Demo").mkdir(parents=True)
        self.manifest(path=other / self.acf.name)
        self.entry["versions"][0]["variants"].append({"path": str(other / "common" / "Demo")})
        self.folders.append(str(other))
        self.assertEqual(len(self.run_check()["errors"]), 1)

    def test_owned_remote_or_cancelled_does_not_check_or_write(self):
        self.manifest()
        self.assertTrue(self.run_check(should_cancel=lambda: True)["cancelled"])
        self.entry["versions"] = []
        self.assertEqual(self.run_check()["checked"], 0)
        self.entry["system_uuid"] = "not-me"
        self.assertEqual(self.run_check()["checked"], 0)
        self.assertEqual(self.saved, [])

    def test_ambiguous_game_id_does_not_use_title(self):
        self.manifest()
        self.entry["platform_ids"].append({"platform": "steam", "id": "621"})
        result = self.run_check()
        self.assertEqual(len(result["errors"]), 1)
        self.assertEqual(self.saved, [])

    def test_real_host_job_updates_persisted_local_library(self):
        from pythia import datadir, settings
        from pythia.database.games import save_entry_and_sync_cache
        from pythia.database.schema import syncdb
        from pythia.identity import get_system_uuid
        from pythia.ui.backend import Backend

        self.manifest()
        with (
            mock.patch.dict(
                "os.environ",
                {"PYTHIA_DATA_DIR": str(self.root / "data"), "PYTHIA_DATADIR_OVERRIDE": str(self.root / "records")},
            ),
            mock.patch.object(settings, "DB_PATH", str(self.root / "cache.db")),
            mock.patch.object(steam_updates, "get_steamapps_dirs", return_value=self.folders),
        ):
            syncdb()
            self.entry["system_uuid"] = get_system_uuid()
            self.entry["versions"][0]["variants"][0]["id"] = "fixture-install"
            save_entry_and_sync_cache(self.entry)
            backend = Backend()
            job = backend._job_start("updates", "Check for updates", cancellable=True)
            backend._run_update_check(job)
            row = next(row for row in backend.get_jobs()["jobs"] if row["id"] == job)
            self.assertEqual(row["state"], "done")
            self.assertIn("1 checked, 1 with an update", row["summary"])
            entry = datadir.list_all_entries()[0]
            self.assertEqual([u["source"] for u in entry["available_updates"]], ["f95checker", "steam"])
            self.assertEqual(entry["available_updates"][1]["version"], "101")
            self.acf.unlink()
            failed_job = backend._job_start("updates", "Check for updates", cancellable=True)
            backend._run_update_check(failed_job)
            row = next(row for row in backend.get_jobs()["jobs"] if row["id"] == failed_job)
            self.assertEqual(row["state"], "failed")
            self.assertEqual(datadir.list_all_entries()[0]["available_updates"], entry["available_updates"])

    def test_native_registry_disables_check_and_review_without_erasing_reports(self):
        from pythia import datadir, settings
        from pythia.database.games import save_entry_and_sync_cache
        from pythia.database.schema import syncdb
        from pythia.identity import get_system_uuid
        from pythia.plugins.library import f95_plugin, f95_updates, steam_plugin
        from pythia.ui.backend import Backend

        self.manifest()
        with (
            mock.patch.dict(
                "os.environ",
                {"PYTHIA_DATA_DIR": str(self.root / "data"), "PYTHIA_DATADIR_OVERRIDE": str(self.root / "records")},
            ),
            mock.patch.object(settings, "DB_PATH", str(self.root / "cache.db")),
            mock.patch.object(steam_updates, "get_steamapps_dirs", return_value=self.folders),
            mock.patch.object(
                f95_updates,
                "run_update_check",
                return_value={"checked": 0, "updated": 0, "errors": [], "cancelled": False},
            ) as f95,
            mock.patch("pythia.plugins.registry.get_enabled_plugin_ids", return_value=[steam_plugin.id]) as enabled,
        ):
            syncdb()
            self.entry["system_uuid"] = get_system_uuid()
            self.entry["versions"][0]["variants"][0]["id"] = "fixture-install"
            save_entry_and_sync_cache(self.entry)
            backend = Backend()
            job = backend._job_start("updates", "Check for updates", cancellable=True)
            backend._run_update_check(job)
            f95.assert_not_called()
            before = datadir.list_all_entries()[0]["available_updates"]
            self.assertEqual(before[-1]["source"], "steam")
            self.assertIn("steam_pending_update", backend.get_games()["games"][0])
            enabled.return_value = [f95_plugin.id]
            with (
                mock.patch.object(steam_updates, "run_update_check") as steam,
                mock.patch.object(steam_updates, "review_update") as review,
            ):
                job = backend._job_start("updates", "Check for updates", cancellable=True)
                backend._run_update_check(job)
                steam.assert_not_called()
                f95.assert_called_once()
                self.assertNotIn("steam_pending_update", backend.get_games()["games"][0])
                self.assertTrue(backend.get_games()["games"][0]["has_update"])
                self.assertNotEqual(backend.apply_update("fixture", "101", "steam", "620")["status"], "ok")
                review.assert_not_called()
            self.assertEqual(datadir.list_all_entries()[0]["available_updates"], before)
            enabled.return_value = [steam_plugin.id]
            backend.refresh_games()
            self.assertIn("steam_pending_update", backend.get_games()["games"][0])

    def review(self, version="101", opened=True, **identity):
        from pythia.util import desktop_open

        with (
            mock.patch("pythia.datadir.list_all_entries", return_value=self.entries),
            mock.patch("pythia.identity.get_system_uuid", return_value="me"),
            mock.patch.object(steam_updates, "get_steamapps_dirs", return_value=self.folders),
            mock.patch.object(desktop_open, "_open_desktop_target", return_value=opened) as opener,
        ):
            result = steam_updates.review_update("fixture", version, **identity)
        return result, opener

    def test_review_hands_exact_app_to_steam_without_changing_rows(self):
        self.manifest()
        self.run_check()
        previous = list(self.entry["available_updates"])
        result, opener = self.review()
        opener.assert_called_once_with("steam://nav/games/details/620")
        self.assertEqual((result["status"], result["via"], result["appid"]), ("ok", "steam", "620"))
        self.assertIn("not started or verified", result["message"])
        self.assertEqual(self.entry["available_updates"], previous)
        result, opener = self.review(opened=False)
        opener.assert_called_once()
        self.assertEqual(result["status"], "error")

    def test_review_rejects_current_state_change_before_handoff(self):
        self.manifest()
        self.run_check()
        for flags, target in (("4", "0"), ("6", "102")):
            self.manifest(flags=flags, target=target)
            result, opener = self.review()
            self.assertEqual(result["status"], "error")
            opener.assert_not_called()
        self.acf.unlink()
        result, opener = self.review()
        self.assertEqual(result["status"], "error")
        opener.assert_not_called()

    def test_review_unknown_target_still_opens_only_exact_app(self):
        self.manifest(target="0")
        self.run_check()
        result, opener = self.review(version="")
        self.assertEqual(result["status"], "ok")
        opener.assert_called_once_with("steam://nav/games/details/620")

    def test_review_refuses_wrong_source_same_version_or_identity(self):
        self.manifest()
        self.run_check()
        result, opener = self.review(version="2")
        self.assertIsNone(result)
        opener.assert_not_called()
        self.entry["available_updates"][0]["version"] = "101"
        result, opener = self.review()
        self.assertEqual(result["status"], "error")
        opener.assert_not_called()
        self.entry["available_updates"][-1]["appid"] = "620/../../"
        self.entry["available_updates"].pop(0)
        result, opener = self.review()
        self.assertEqual(result["status"], "error")
        opener.assert_not_called()
        self.entry["system_uuid"] = "another-system"
        result, opener = self.review()
        self.assertEqual(result["status"], "error")
        opener.assert_not_called()

    def test_review_exact_provider_identity_allows_same_version_and_refuses_wrong_record(self):
        self.manifest()
        self.run_check()
        self.entry["available_updates"][0]["version"] = "101"
        previous = list(self.entry["available_updates"])
        result, opener = self.review()
        self.assertEqual(result["status"], "error")
        opener.assert_not_called()
        result, opener = self.review(source="steam", source_record="620")
        opener.assert_called_once_with("steam://nav/games/details/620")
        self.assertEqual((result["status"], result["via"], result["appid"]), ("ok", "steam", "620"))
        self.assertEqual(self.entry["available_updates"], previous)
        for identity in (
            {"source": "steam", "source_record": "621"},
            {"source": "steam", "source_record": "620/../"},
            {"source": "steam"},
            {"source_record": "620"},
        ):
            result, opener = self.review(**identity)
            self.assertEqual(result["status"], "error")
            opener.assert_not_called()
        result, opener = self.review(source="f95checker", source_record="620")
        self.assertIsNone(result)
        opener.assert_not_called()

    def test_existing_ipc_action_returns_handoff_not_a_download(self):
        from pythia import datadir, instance, settings
        from pythia.database.games import save_entry_and_sync_cache
        from pythia.database.schema import syncdb
        from pythia.identity import get_system_uuid
        from pythia.ipc import host
        from pythia.ipc.client import Client
        from pythia.ui.backend import Backend
        from pythia.util import desktop_open
        from tests.ipc_support import Place

        self.manifest()
        self.other["version"] = "101"
        with (
            mock.patch.dict(
                "os.environ",
                {"PYTHIA_DATA_DIR": str(self.root / "data"), "PYTHIA_DATADIR_OVERRIDE": str(self.root / "records")},
            ),
            mock.patch.object(settings, "DB_PATH", str(self.root / "cache.db")),
            mock.patch.object(steam_updates, "get_steamapps_dirs", return_value=self.folders),
            mock.patch.object(desktop_open, "_open_desktop_target", return_value=True) as opener,
        ):
            syncdb()
            self.entry["system_uuid"] = get_system_uuid()
            self.entry["versions"][0]["variants"][0]["id"] = "fixture-install"
            save_entry_and_sync_cache(self.entry)
            backend = Backend()
            job = backend._job_start("updates", "Check for updates", cancellable=True)
            backend._run_update_check(job)
            before = datadir.list_all_entries()[0]["available_updates"]
            place = Place()
            self.addCleanup(place.cleanup)
            server = host.start(backend, where=place.where)
            self.assertIsNotNone(server)
            try:
                with Client(instance.channel_key(), where=place.where) as client:
                    cards = client.call("get_games")
                    self.assertEqual(cards["status"], "ok")
                    card = next(card for card in cards["games"] if card["id"] == "fixture")
                    self.assertEqual(card["steam_pending_update"], {"appid": "620", "version": "101"})
                    detail = client.call("get_game_detail", ["fixture"])
                    self.assertEqual(detail["fields"]["steam_pending_update"], card["steam_pending_update"])
                    self.assertEqual(client.call("apply_update", ["fixture", "101"])["status"], "error")
                    self.assertEqual(client.call("apply_update", ["fixture", "101", "steam", "621"])["status"], "error")
                    opener.assert_not_called()
                    result = client.call(
                        "apply_update",
                        {"game_id": "fixture", "version": "101", "source": "steam", "source_record": "620"},
                    )
                    self.assertEqual((result["status"], result["via"], result["appid"]), ("ok", "steam", "620"))
                    self.assertIn("not started or verified", result["message"])
                opener.assert_called_once_with("steam://nav/games/details/620")
                self.assertEqual(datadir.list_all_entries()[0]["available_updates"], before)
                self.assertEqual([row["kind"] for row in backend.get_jobs()["jobs"]], ["updates"])
            finally:
                server.stop()
