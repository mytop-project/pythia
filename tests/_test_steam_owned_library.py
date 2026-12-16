"""Synthetic account-library imports through the Steam service."""

from unittest import TestCase, mock

from pythia.services.steam import SteamGame, SteamService


class SteamOwnedLibraryTest(TestCase):
    def test_missing_title_does_not_stop_importing_later_owned_games(self):
        entries = [
            {"appid": 9000001, "name": "Orbit Courier"},
            {"appid": 9000002},
            {"appid": 228980, "name": "Steamworks Common Redistributables"},
            {"appid": 9000003, "name": "Garden Signals"},
        ]
        saved = []

        def save(game):
            saved.append((game.appid, game.name))

        with (
            mock.patch("pythia.services.steam.get_active_steamid64", return_value="76561198000000000"),
            mock.patch("pythia.services.steam.get_steam_library", return_value=entries),
            mock.patch.object(SteamGame, "save", save),
            mock.patch.object(SteamService, "match_games") as match,
        ):
            SteamService().load()

        self.assertEqual(saved, [(9000001, "Orbit Courier"), (9000003, "Garden Signals")])
        match.assert_called_once_with()
