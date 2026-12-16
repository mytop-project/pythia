"""Steam support packages can have the same installed flag as games."""

from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import TestCase

from pythia.util.steam.appmanifest import AppManifest, get_appmanifests, is_steam_support_app
from pythia.util.steam.vdfutils import to_vdf


class SteamSupportAppTest(TestCase):
    def test_installed_manifests_distinguish_games_from_support_packages(self):
        games = {
            "9000001": "Orbit Courier",
            "9000002": "Garden Signals",
            "9000003": "Protonauts",
            "9000004": "Repair Shop",
        }
        packages = {
            "1391110": "Soldier Runtime",
            "1628350": "Sniper Runtime",
            "9000005": "Proton Test Build",
        }
        with TemporaryDirectory() as temp:
            steamapps = Path(temp) / "steamapps"
            steamapps.mkdir()
            for appid, name in (games | packages).items():
                state = {"appid": appid, "name": name, "StateFlags": "4"}
                (steamapps / f"appmanifest_{appid}.acf").write_text(to_vdf({"AppState": state}), encoding="utf-8")

            game_ids = set()
            for filename in get_appmanifests(str(steamapps)):
                manifest = AppManifest(str(steamapps / filename))
                self.assertTrue(manifest.is_installed())
                if not is_steam_support_app(manifest.steamid, manifest.name):
                    game_ids.add(manifest.steamid)

        self.assertEqual(game_ids, set(games))

    def test_unrecognized_state_bit_does_not_hide_a_known_install_state(self):
        with TemporaryDirectory() as temp:
            path = Path(temp) / "appmanifest_9000001.acf"
            for installed_flag in (0, 4):
                with self.subTest(installed_flag=installed_flag):
                    state = {"StateFlags": str((1 << 25) | installed_flag)}
                    path.write_text(to_vdf({"AppState": state}), encoding="utf-8")

                    manifest = AppManifest(str(path))
                    self.assertEqual(manifest.is_installed(), bool(installed_flag))

    def test_account_appid_can_be_numeric(self):
        self.assertTrue(is_steam_support_app(228980, "Common files"))
        self.assertFalse(is_steam_support_app(9000001, "Orbit Courier"))
