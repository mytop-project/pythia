"""Local plugin discovery and multipart source links are installation scoped."""

import tempfile
from pathlib import Path
from unittest import TestCase, mock

from pythia import onboarding, store_installs, store_links
from pythia.plugins import LibraryPlugin


class SourceTest(TestCase):
    def test_enabled_provider_can_discover_two_parts_of_one_thread(self):
        with tempfile.TemporaryDirectory() as tmp:
            first, second = Path(tmp) / "one", Path(tmp) / "two"
            first.mkdir()
            second.mkdir()

            class Provider(LibraryPlugin):
                id = "example.source"
                display_name = "Example"

                def discover_installed(self):
                    return [
                        {
                            "path": first,
                            "name": "Being a DIK",
                            "part": "Season 1",
                            "source_link": {"platform": "f95", "id": "123"},
                        },
                        {
                            "path": second,
                            "name": "Being a DIK",
                            "part": "Season 2",
                            "source_link": {"platform": "f95", "id": "123"},
                        },
                    ]

            class Broken(LibraryPlugin):
                id = "broken"

                def discover_installed(self):
                    raise RuntimeError("provider failure")

            with (
                mock.patch("pythia.plugins.library.enabled_plugins", return_value=[Broken(), Provider()]),
                mock.patch.object(store_installs, "submodule") as native,
                mock.patch("pythia.droidtop.store.library_folders", return_value={"games": [], "roms": []}),
            ):
                native.return_value.scan_with.return_value = {"games": []}
                games = store_installs.find()
            self.assertEqual(len(games), 2)
            self.assertNotEqual(games[0]["key"], games[1]["key"])
            self.assertEqual([g["discovery"]["part"] for g in games], ["Season 1", "Season 2"])
            self.assertEqual(games[0]["discovery"]["source_link"], games[1]["discovery"]["source_link"])

    def test_named_seasons_join_one_game_without_collapsing_variants(self):
        with tempfile.TemporaryDirectory() as tmp:
            entries = []
            for season in (1, 2, 3):
                folder = Path(tmp) / f"Being a DIK Season {season}"
                folder.mkdir()
                (folder / "game.dat").write_bytes(b"fixture")

                def save(entry):
                    entries[:] = [entry]
                    return "entry.json"

                with (
                    mock.patch.object(onboarding, "get_system_uuid", return_value="me"),
                    mock.patch.object(onboarding.datadir, "list_all_entries", side_effect=lambda: entries),
                    mock.patch.object(onboarding.games_db, "save_entry_and_sync_cache", side_effect=save),
                ):
                    result = onboarding.onboard(
                        folder,
                        discovery={
                            "source_link": {"platform": "f95", "id": "123"},
                            "version_label": f"0.{season}",
                        },
                    )
                self.assertEqual(result["status"], "ok", result)
            variants = [v for group in entries[0]["versions"] for v in group["variants"]]
            self.assertEqual(len(variants), 3)
            self.assertEqual({v["part"] for v in variants}, {"Season 1", "Season 2", "Season 3"})
            self.assertEqual({v["platform_ids"][0]["id"] for v in variants}, {"123"})
            self.assertEqual({g["version"] for g in entries[0]["versions"]}, {"0.1", "0.2", "0.3"})

    def test_provider_part_labels_work_for_opaque_folders(self):
        with tempfile.TemporaryDirectory() as tmp:
            entries = []
            for number in (1, 2):
                folder = Path(tmp) / f"opaque-{number}"
                folder.mkdir()
                (folder / "game.dat").write_bytes(b"fixture")

                def save(entry):
                    entries[:] = [entry]
                    return "entry.json"

                with (
                    mock.patch.object(onboarding, "get_system_uuid", return_value="me"),
                    mock.patch.object(onboarding.datadir, "list_all_entries", side_effect=lambda: entries),
                    mock.patch.object(onboarding.games_db, "save_entry_and_sync_cache", side_effect=save),
                ):
                    result = onboarding.onboard(folder, discovery={"name": "A game", "part": f"Season {number}"})
                self.assertEqual(result["status"], "ok", result)
            variants = [v for g in entries[0]["versions"] for v in g["variants"]]
            self.assertEqual({v["part"] for v in variants}, {"Season 1", "Season 2"})

    def test_manual_link_parser_is_provided_by_enabled_plugin(self):
        class Provider(LibraryPlugin):
            def parse_source_link(self, text):
                if text == "https://example.test/game/42":
                    return {"platform": "example", "id": "42"}
                return None

        with mock.patch("pythia.plugins.library.enabled_plugins", return_value=[Provider()]):
            self.assertEqual(store_links.parse("https://example.test/game/42"), {"platform": "example", "id": "42"})
            with self.assertRaises(store_links.LinkError):
                store_links.parse("https://example.test/game/43")

    def test_sources_screen_inventory_includes_enabled_local_only_provider(self):
        from pythia.ui.backend import Backend

        class LocalSource(LibraryPlugin):
            id = "example.local"
            display_name = "Local source"

            def discover_installed(self):
                return []

        source = LocalSource()
        with (
            mock.patch("pythia.plugins.registry.all_plugins", return_value=[source]),
            mock.patch("pythia.plugins.registry.discover_external", return_value=[source]),
            mock.patch("pythia.plugins.registry.discover_folder_plugins", return_value=[]),
            mock.patch("pythia.plugins.registry.filter_enabled", return_value=[source]),
        ):
            row = Backend.__new__(Backend).get_all_plugins()[0]
        self.assertEqual(row["categories"], ["library"])
        self.assertTrue(row["enabled"])
        self.assertEqual(row["source_capabilities"], {"local_discovery": True, "account": False})

    def test_structural_plugin_scans_only_configured_game_roots(self):
        with tempfile.TemporaryDirectory() as tmp:
            root, roms = Path(tmp) / "games", Path(tmp) / "roms"
            game, rom = root / "Title", roms / "Not a game"
            game.mkdir(parents=True)
            rom.mkdir(parents=True)

            class Structural(LibraryPlugin):
                id = "example.structural"
                display_name = "Structural"

                def is_root(self, path):
                    return path.name in ("Title", "Not a game")

                def match(self, path):
                    return {"kind": "example"} if self.is_root(path) else None

            source = Structural()
            with (
                mock.patch(
                    "pythia.droidtop.store.library_folders", return_value={"games": [str(root)], "roms": [str(roms)]}
                ),
                mock.patch("pythia.plugins.library.enabled_plugins", return_value=[source]),
            ):
                found = store_installs._configured_installs()
            self.assertEqual([row["folder"] for row in found], [str(game.resolve())])
            self.assertEqual(found[0]["store"], "Structural")

    def test_generic_catchall_does_not_mask_external_source(self):
        from pythia.plugins import library

        class External(LibraryPlugin):
            id = "example.external"

            def match(self, path):
                return {"kind": "example"}

        with mock.patch.object(library, "enabled_plugins", return_value=[library.generic_plugin, External()]):
            with tempfile.TemporaryDirectory() as tmp:
                (Path(tmp) / "game.dat").write_bytes(b"fixture")
                self.assertEqual(library.identify(Path(tmp))["kind"], "example")
