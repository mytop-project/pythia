"""Synthetic fixtures for the EA App installed-game scan."""

import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from pythia.services.ea_app import EAAppGames


class TestEAAppGames(unittest.TestCase):
    def test_scan_continues_after_unusable_manifests(self):
        with tempfile.TemporaryDirectory() as prefix:
            scanner = EAAppGames(prefix)
            manifests = {
                "MissingManifest": None,
                "MalformedManifest": "<installer><contentIDs>",
                "UnknownEncoding": '<?xml version="1.0" encoding="fixture-unknown"?><installer/>',
                "MissingContentIDs": "<installer/>",
                "BlankContentID": "<installer><contentIDs><contentID/></contentIDs></installer>",
                "InstalledGame": (
                    "<installer><contentIDs><contentID/><contentID> FIXTURE-BASE </contentID>"
                    "<contentID>FIXTURE-EXTRA</contentID></contentIDs></installer>"
                ),
            }
            for folder, xml in manifests.items():
                installer = Path(scanner.ea_games_path, folder, "__Installer")
                installer.mkdir(parents=True)
                if xml is not None:
                    (installer / "installerdata.xml").write_text(xml, encoding="utf-8")

            # Keep the valid install last regardless of filesystem iteration order.
            with patch.object(scanner, "iter_installed_games", return_value=iter(manifests)):
                self.assertEqual(scanner.get_installed_games_content_ids(), [["FIXTURE-BASE", "FIXTURE-EXTRA"]])
