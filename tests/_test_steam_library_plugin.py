"""Steam's built-in ownership import and manager launch with disposable responses."""

import json
import urllib.error
from unittest import TestCase, mock

from pythia.plugins.library import steam
from pythia.util import desktop_open


class SteamLibraryPluginTest(TestCase):
    def list_owned(self, response):
        with (
            mock.patch.object(steam, "get_api_key", return_value="fixture-key"),
            mock.patch.object(steam, "get_steamid64", return_value="76561198000000000"),
            mock.patch.object(steam.urllib.request, "urlopen") as request,
        ):
            request.return_value.__enter__.return_value.read.return_value = json.dumps(response).encode()
            return steam.SteamPlugin().list_owned()

    def test_offline_refusal_is_not_success_and_does_not_expose_key(self):
        with (
            mock.patch.object(steam, "get_api_key", return_value="fixture-key"),
            mock.patch.object(steam, "get_steamid64", return_value="76561198000000000"),
            mock.patch.object(
                steam.urllib.request, "urlopen", side_effect=urllib.error.URLError("API URL key=fixture-key")
            ),
            self.assertRaisesRegex(RuntimeError, "Could not read your Steam library") as error,
        ):
            steam.SteamPlugin().list_owned()
        self.assertNotIn("fixture-key", str(error.exception))
        self.assertTrue(error.exception.__suppress_context__)

    def test_library_not_disclosed_is_not_a_successful_empty_sync(self):
        for response in ({}, {"response": {}}, {"response": {"game_count": 2}}, {"response": []}):
            with self.subTest(response=response), self.assertRaisesRegex(RuntimeError, "did not return an owned-game"):
                self.list_owned(response)

    def test_explicit_empty_library_is_a_successful_empty_sync(self):
        self.assertEqual(self.list_owned({"response": {"game_count": 0}}), [])
        self.assertEqual(self.list_owned({"response": {"game_count": 0, "games": []}}), [])

    def test_valid_library_keeps_store_identity(self):
        self.assertEqual(
            self.list_owned({"response": {"game_count": 1, "games": [{"appid": 620, "name": "Fixture game"}]}}),
            [
                {
                    "kind": "steam",
                    "name": "Fixture game",
                    "version_label": None,
                    "platforms": [],
                    "external_id": 620,
                    "extra": {"steam_appid": "620"},
                }
            ],
        )

    def test_bad_game_id_is_not_a_successful_partial_sync(self):
        for appid in (None, "0", "620/../../", True):
            with self.subTest(appid=appid), self.assertRaisesRegex(RuntimeError, "invalid game"):
                self.list_owned({"response": {"game_count": 1, "games": [{"appid": appid}]}})

    def test_manager_reports_desktop_handler_failure(self):
        with (
            mock.patch.object(desktop_open.sys, "platform", "linux"),
            mock.patch.object(desktop_open.subprocess, "run") as opener,
        ):
            opener.return_value.returncode = 3
            self.assertFalse(steam.SteamPlugin().open({"extra": {"steam_appid": "620"}}, None))
            opener.assert_called_once_with(
                ["xdg-open", "steam://rungameid/620"], env=mock.ANY, check=False, timeout=15
            )
            opener.return_value.returncode = 0
            self.assertTrue(steam.SteamPlugin().open({"extra": {"steam_appid": "0620"}}, None))

    def test_manager_rejects_non_app_id_without_opening_uri(self):
        with mock.patch.object(desktop_open, "open_store_uri") as opener:
            for appid in (None, "0", "rungameid/620", "620//args"):
                self.assertFalse(steam.SteamPlugin().open({"extra": {"steam_appid": appid}}, None))
        opener.assert_not_called()
