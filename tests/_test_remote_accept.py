"""PC copy import boundary, with the pinned native Accepted fields."""

import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

from pythia.droidtop import remote
from pythia.droidtop.native import AgentError


class RemoteAcceptTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name).resolve()
        self.games = self.root / "games"
        self.games.mkdir()
        self.peer = "a" * 64
        self.key = "title2:demo"
        self.native = Mock()
        self.accept = self.native.accept

        def start_patch(*args, **kwargs):
            patcher = patch(*args, **kwargs)
            self.addCleanup(patcher.stop)
            return patcher.start()

        start_patch("pythia.droidtop.remote.submodule", return_value=self.native)
        self.folders = start_patch(
            "pythia.droidtop.store.library_folders", return_value={"games": [str(self.games)], "roms": []}
        )
        self.devices = start_patch("pythia.droidtop.store.devices", return_value=[{"id": self.peer, "trusted": True}])

    def receipt(self, folder=None, **changes):
        return {
            "from": self.peer,
            "key": self.key,
            "folder": str(folder or self.games / "Demo"),
            "title": "Demo",
            "version": "1",
            "at_ms": 123,
            "keep_in_step": False,
            **changes,
        }

    def call(self, peer=None):
        return remote.accept(peer or self.peer, self.key, "Demo")

    def test_exact_pc_copy_still_returns_existing_native_receipt(self):
        def receive(*args, **kwargs):
            folder = self.games / "Demo"
            folder.mkdir()
            (folder / "game.exe").write_bytes(b"synthetic")
            return self.receipt()

        self.accept.side_effect = receive
        self.assertEqual(self.call(), self.receipt())
        self.accept.assert_called_once_with(self.peer, self.key, "Demo", progress=None)

    def test_prefix_or_untrusted_peer_does_not_start_copy(self):
        with self.assertRaises(AgentError):
            self.call(peer=self.peer[:12])
        self.devices.return_value[0]["trusted"] = False
        with self.assertRaises(AgentError):
            self.call()
        self.accept.assert_not_called()

    def test_absent_first_root_does_not_fall_back(self):
        self.folders.return_value["games"].insert(0, str(self.root / "missing"))
        with self.assertRaises(AgentError):
            self.call()
        self.accept.assert_not_called()

    def test_mismatched_receipt_cannot_be_imported(self):
        (self.games / "Demo").mkdir()
        for changes in ({"from": "b" * 64}, {"key": "title2:other"}):
            with self.subTest(changes=changes):
                self.accept.return_value = {**self.receipt(), **changes}
                with self.assertRaises(remote.CopyReceiptError):
                    self.call()

    def test_outside_and_symlink_receipts_cannot_be_imported(self):
        outside = self.root / "outside"
        outside.mkdir()
        self.accept.return_value = self.receipt(outside)
        with self.assertRaises(remote.CopyReceiptError):
            self.call()
        alias = self.games / "Alias"
        alias.symlink_to(outside, target_is_directory=True)
        self.accept.return_value = self.receipt(alias)
        with self.assertRaises(remote.CopyReceiptError):
            self.call()

    def test_selected_root_replaced_during_copy_is_not_imported(self):
        def receive(*args, **kwargs):
            self.games.rename(self.root / "old-games")
            self.games.mkdir()
            (self.games / "Demo").mkdir()
            return self.receipt()

        self.accept.side_effect = receive
        with self.assertRaises(remote.CopyReceiptError):
            self.call()

    def test_settings_changed_during_copy_is_not_imported(self):
        def receive(*args, **kwargs):
            (self.games / "Demo").mkdir()
            other = self.root / "other"
            other.mkdir()
            self.folders.return_value = {"games": [str(other)], "roms": []}
            return self.receipt()

        self.accept.side_effect = receive
        with self.assertRaises(remote.CopyReceiptError):
            self.call()

    def test_existing_library_alias_still_works(self):
        alias = self.root / "library-alias"
        alias.symlink_to(self.games, target_is_directory=True)
        self.folders.return_value["games"] = [str(alias)]
        (self.games / "Demo").mkdir()
        self.accept.return_value = self.receipt(alias / "Demo")
        self.assertEqual(self.call(), self.receipt(alias / "Demo"))

    def test_root_disconnected_during_copy_is_reported_as_not_imported(self):
        def receive(*args, **kwargs):
            self.games.rename(self.root / "unmounted")
            return self.receipt()

        self.accept.side_effect = receive
        with self.assertRaises(remote.CopyReceiptError):
            self.call()
