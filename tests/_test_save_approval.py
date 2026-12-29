"""The local-only PC checked-sync approval contract, on disposable files."""
import hashlib
import json
import os
import tempfile
from pathlib import Path
from unittest import TestCase, mock

from pythia.droidtop import save_approval as approved
from pythia.droidtop import paired_preflight


class ScopeTest(TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.fixture = Path(temp.name).resolve()
        self.root = self.fixture / "copied-game"
        self.root.mkdir()
        (self.root / "saves").mkdir()
        self.save = self.root / "saves" / "slot.dat"
        self.save.write_bytes(b"synthetic save")
        self.peer = "a" * 64
        self.key = "gog:123"
        self.receipt = {"key": self.key, "from": self.peer, "folder": str(self.root),
                        "version": "1", "at_ms": 123, "keep_in_step": True}
        self.trust = {self.peer}
        self.names = ("<base>/saves/slot.dat",)
        self.store = approved.ApprovalStore(self.fixture / "approvals")

    def register(self, *, confirmed=True, receipts=None, trusted=None, peer=None, key=None, root=None, names=None):
        return self.store.register(
            [self.receipt] if receipts is None else receipts,
            self.trust if trusted is None else trusted,
            self.peer if peer is None else peer,
            self.key if key is None else key,
            str(self.root) if root is None else root,
            self.names if names is None else names,
            confirmed=confirmed,
        )

    def prepare(self, approval_id, receipts=None, trusted=None):
        return self.store.prepare(approval_id, [self.receipt] if receipts is None else receipts,
                                  self.trust if trusted is None else trusted)

    def test_explicit_confirmation_does_not_create_unapproved_state(self):
        for value in (False, None, "yes", 1):
            with self.subTest(confirmed=value), self.assertRaises(ValueError):
                self.register(confirmed=value)
        self.assertFalse(self.store.directory.exists())

    def test_exact_peer_game_root_and_names_persist_without_save_writes(self):
        one = self.register()
        reopened = approved.ApprovalStore(self.store.directory)
        request = reopened.prepare(one, [self.receipt], self.trust)
        self.assertEqual((request.peer, request.key, request.root), (self.peer, self.key, str(self.root)))
        self.assertEqual(request.expected_names, self.names)
        self.assertEqual(request.root_inode, self.root.stat().st_ino)
        self.assertEqual((request.version, request.accepted_at_ms), ("1", 123))
        self.assertFalse(request.baseline_path.exists())
        self.assertFalse(request.archive_dir.exists())
        self.assertFalse((self.root / "saves" / "empty.dat").exists())
        self.assertEqual(self.save.read_bytes(), b"synthetic save")
        self.assertIsNone(getattr(request, "ready", None))
        self.assertEqual(paired_preflight.reason([self.receipt], {self.key}, {str(self.root)}, str(self.root)),
                         paired_preflight.NOT_READY)

    def test_reapproval_never_reuses_baseline_or_identity(self):
        first, second = self.register(), self.register()
        self.assertNotEqual(first, second)
        self.assertNotEqual(self.prepare(first).baseline_path, self.prepare(second).baseline_path)

    def test_wrong_peer_key_root_and_unmanaged_refused(self):
        other = self.fixture / "unrelated"
        other.mkdir()
        for kwargs in (
            {"peer": "b"*64}, {"trusted": set()}, {"key": "gog:124"}, {"root": str(other)},
            {"receipts": [{**self.receipt, "keep_in_step": False}]},
            {"receipts": [self.receipt, {**self.receipt, "from": "b"*64}]},
        ):
            with self.subTest(kwargs=kwargs), self.assertRaises(ValueError):
                self.register(**kwargs)

    def test_traversal_glob_folders_other_tokens_and_invalid_files_refused(self):
        for names in (
            (), ("<home>/file.sav",), ("<base>/../outside",), ("<base>/saves/*",),
            ("<base>/saves/slot?.dat",), ("<base>/saves",), ("<base>/missing/new.dat",),
            ("<base>/saves/slot.dat", "<base>/saves/SLOT.dat"), ("<base>/saves/hidden.dtpart",),
            ("<base>//slot.dat",), ("<base>/saves/../slot.dat",),
            ("<base>/saves/drive:C",), ("<base>/saves/a\\b",),
        ):
            with self.subTest(names=names), self.assertRaises((ValueError, OSError)):
                self.register(names=names)

    def test_root_replacement_and_new_receipt_invalidates_old_scope(self):
        one = self.register()
        for row in ({**self.receipt, "version": "2"}, {**self.receipt, "at_ms": 124},
                    {**self.receipt, "keep_in_step": False}):
            with self.assertRaises(ValueError):
                self.prepare(one, receipts=[row])
        self.root.rename(self.fixture / "old")
        self.root.mkdir()
        (self.root / "saves").mkdir()
        with self.assertRaises(ValueError):
            self.prepare(one)

    def test_symlink_replaced_parent_or_save_refused(self):
        one = self.register()
        outside = self.fixture / "outside"
        outside.mkdir()
        (outside / "slot.dat").write_bytes(b"outside")
        (self.root / "saves").rename(self.root / "previous")
        try:
            (self.root / "saves").symlink_to(outside, target_is_directory=True)
        except OSError:
            self.skipTest("symlinks unavailable")
        with self.assertRaises(ValueError):
            self.prepare(one)
        self.assertEqual((outside / "slot.dat").read_bytes(), b"outside")

    def test_existing_symlink_save_refused(self):
        outside = self.fixture / "untouched"
        outside.write_bytes(b"outside")
        self.save.rename(self.root / "saves" / "original.dat")
        try:
            self.save.symlink_to(outside)
        except OSError:
            self.skipTest("symlinks unavailable")
        with self.assertRaises(ValueError):
            self.register()

    def test_hardlink_and_linked_metadata_parent_refused(self):
        outside = self.fixture / "unrelated.dat"
        outside.write_bytes(b"unrelated")
        self.save.rename(self.root / "saves" / "original.dat")
        try:
            os.link(outside, self.save)
        except OSError:
            self.skipTest("hardlinks unavailable")
        with self.assertRaises(ValueError):
            self.register()
        self.assertEqual(outside.read_bytes(), b"unrelated")
        redirect = self.fixture / "redirect"
        redirect.mkdir()
        alias = self.fixture / "alias"
        try:
            alias.symlink_to(redirect, target_is_directory=True)
        except OSError:
            self.skipTest("symlinks unavailable")
        self.store = approved.ApprovalStore(alias / "approvals")
        with self.assertRaises(ValueError):
            self.register(names=("<base>/saves/original.dat",))
        self.assertFalse((redirect / "approvals").exists())

    def test_revocation_and_unpair_prevent_future_preparation(self):
        one = self.register()
        with self.assertRaises(ValueError):
            self.prepare(one, trusted=set())
        self.store.revoke(one)
        self.assertTrue((self.store.directory / f"{one}.json").exists())
        with self.assertRaises(ValueError):
            self.prepare(one)

    def test_modified_scope_cannot_reuse_previous_baseline_identity(self):
        one = self.register()
        path = self.store.directory / f"{one}.json"
        data = json.loads(path.read_text())
        data["scope"]["names"] = ["<base>/saves/other.dat"]
        path.write_text(json.dumps(data))
        with self.assertRaises(ValueError):
            self.prepare(one)

    def test_private_ledger_and_baseline_symlink_refused(self):
        one = self.register()
        request = self.prepare(one)
        try:
            request.baseline_path.symlink_to(self.save)
        except OSError:
            self.skipTest("symlinks unavailable")
        with self.assertRaises(ValueError):
            self.prepare(one)
        self.assertEqual(self.save.read_bytes(), b"synthetic save")

    def test_local_entrypoint_requires_real_current_trust_result(self):
        # Only the native local trust read is injected; persisted registration
        # and subsequent preparation are the actual production calls.
        with mock.patch.object(approved, "_local_inputs", return_value=(self.store, [self.receipt], self.trust)):
            one = approved.register_local(self.peer, self.key, str(self.root), self.names, confirmed=True)
            self.assertEqual(approved.prepare_local(one).peer, self.peer)
        with mock.patch.object(approved, "_local_inputs", return_value=(self.store, [self.receipt], set())):
            with self.assertRaises(ValueError):
                approved.prepare_local(one)

    def test_multi_file_scope_is_not_authority_for_single_file_wire(self):
        with self.assertRaises(ValueError):
            self.register(names=(self.names[0], "<base>/saves/empty.dat"))
        self.assertFalse(self.store.directory.exists())

    def test_replaced_existing_parent_invalidates_scope_even_when_path_and_mount_match(self):
        one = self.register()
        root_inode = self.root.stat().st_ino
        previous_parent = self.root / "saves-before"
        (self.root / "saves").rename(previous_parent)
        (self.root / "saves").mkdir()
        self.save.write_bytes(b"unrelated new file")
        self.assertEqual(self.root.stat().st_ino, root_inode)
        self.assertNotEqual(self.save.parent.stat().st_ino, previous_parent.stat().st_ino)
        with self.assertRaises(ValueError):
            self.prepare(one)
        self.assertEqual(self.save.read_bytes(), b"unrelated new file")
        self.assertEqual((previous_parent / "slot.dat").read_bytes(), b"synthetic save")

    def test_missing_file_is_allowed_under_exact_approved_parent(self):
        request = self.prepare(self.register(names=("<base>/saves/new.dat",)))
        self.assertEqual(request.expected_names, ("<base>/saves/new.dat",))
        self.assertEqual(request.parent_inode, (self.root / "saves").stat().st_ino)
        self.assertEqual(request.parent_device, (self.root / "saves").stat().st_dev)
        self.assertFalse((self.root / "saves/new.dat").exists())


    def test_older_approval_requires_reapproval_not_readiness(self):
        # Actual schema-one persisted form had no parent identity and
        # permitted multiple filenames. Its old baseline must remain idle.
        current = self.prepare(self.register())
        scope = {
            "peer": current.peer,
            "key": current.key,
            "root": current.root,
            "root_device": current.root_device,
            "root_inode": current.root_inode,
            "version": current.version,
            "accepted_at_ms": current.accepted_at_ms,
            "names": [current.expected_names[0], "<base>/saves/empty.dat"],
        }
        nonce = "a" * 32
        old_id = hashlib.sha256(json.dumps({"schema": 1, "nonce": nonce, "scope": scope},
                                          sort_keys=True, separators=(",", ":")).encode()).hexdigest()
        path = self.store.directory / f"{old_id}.json"
        self.store._write(path, {"schema": 1, "active": True, "approval_id": old_id,
                                 "nonce": nonce, "scope": scope}, create=True)
        with self.assertRaisesRegex(ValueError, "approve one exact save file again"):
            self.prepare(old_id)
        self.store.revoke(old_id)
        self.assertFalse(json.loads(path.read_text())["active"])
