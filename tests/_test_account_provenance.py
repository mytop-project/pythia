"""Synthetic credential store fixtures only: no real account files or sign-ins."""

import json
import logging
import tempfile
import unittest
import uuid
from pathlib import Path
from unittest import mock

from pythia import account_metadata, credentials


class CredentialProvenanceTest(unittest.TestCase):
    PID = "example.store"
    OWN = str(uuid.UUID("00000000-0000-0000-0000-000000000001"))
    PEER = str(uuid.UUID("00000000-0000-0000-0000-000000000002"))

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.directory = self.root / "credentials"
        for patch in (
            mock.patch.object(credentials, "datadir_path", return_value=self.root),
            mock.patch.object(credentials, "get_system_uuid", return_value=self.OWN),
        ):
            patch.start()
            self.addCleanup(patch.stop)

    def put(self, peer, record):
        self.directory.mkdir(exist_ok=True)
        (self.directory / f"{peer}.json").write_text(json.dumps(record))

    def observe(self, *fields):
        result = credentials.describe_credential_copies({self.PID: fields})[self.PID]
        self.assertNotIn("SYNTHETIC_SECRET", json.dumps(result))
        self.assertNotIn(self.OWN, json.dumps(result))
        self.assertNotIn(self.PEER, json.dumps(result))
        return result

    def test_missing_directory_is_known_absent_and_not_created(self):
        self.assertEqual(
            self.observe("api_key"),
            {
                "source": "none",
                "local_copy": False,
                "inherited_copy": False,
                "fields": {"api_key": "none"},
            },
        )
        self.assertFalse(self.directory.exists())

    def test_local_preferred_but_inherited_copy_is_not_hidden(self):
        self.put(self.OWN, {self.PID: {"api_key": "SYNTHETIC_SECRET_LOCAL"}})
        self.put(self.PEER, {self.PID: {"api_key": "SYNTHETIC_SECRET_PEER"}})
        self.assertEqual(self.observe("api_key")["source"], "local")
        self.assertTrue(self.observe("api_key")["inherited_copy"])
        self.assertEqual(credentials.get_credential(self.PID, "api_key"), "SYNTHETIC_SECRET_LOCAL")
        # Existing explicit local-copy removal does not revoke or delete the peer's file.
        credentials.clear_local_credentials(self.PID)
        self.assertEqual(self.observe("api_key")["source"], "inherited")
        self.assertFalse(self.observe("api_key")["local_copy"])
        self.assertEqual(credentials.get_credential(self.PID, "api_key"), "SYNTHETIC_SECRET_PEER")

    def test_mixed_fields_missing_optional_fields_and_no_unknown_keys_exposed(self):
        self.put(self.OWN, {self.PID: {"api_key": "SYNTHETIC_SECRET_LOCAL", "old_key": "SYNTHETIC_SECRET_OLD"}})
        self.put(self.PEER, {self.PID: {"id": "SYNTHETIC_SECRET_PEER"}})
        result = self.observe("api_key", "id", "optional")
        self.assertEqual(result["source"], "mixed")
        self.assertEqual(result["fields"], {"api_key": "local", "id": "inherited", "optional": "none"})
        self.assertNotIn("old_key", json.dumps(result))

    def test_unreadable_or_corrupt_local_is_not_claimed_absent(self):
        self.directory.mkdir()
        (self.directory / f"{self.OWN}.json").write_text("{ malformed")
        self.put(self.PEER, {self.PID: {"api_key": "SYNTHETIC_SECRET_PEER"}})
        result = self.observe("api_key")
        self.assertEqual(result["source"], "unknown")
        self.assertIsNone(result["local_copy"])
        self.assertTrue(result["inherited_copy"])

    def test_non_string_record_and_oversized_observation_are_unknown(self):
        self.put(self.OWN, {self.PID: {"api_key": 123}})
        self.assertEqual(self.observe("api_key")["source"], "unknown")
        self.put(self.OWN, {self.PID: {"api_key": "SYNTHETIC_SECRET"}})
        with mock.patch.object(credentials, "_MAX_OBSERVED_CREDENTIAL_FILE_BYTES", 8):
            self.assertEqual(self.observe("api_key")["source"], "unknown")

    def test_symbolic_file_is_not_read_by_metadata(self):
        self.directory.mkdir()
        outside = self.root / "synthetic-outside.json"
        outside.write_text(json.dumps({self.PID: {"api_key": "SYNTHETIC_SECRET"}}))
        try:
            (self.directory / f"{self.OWN}.json").symlink_to(outside)
        except OSError:
            self.skipTest("symlinks unavailable")
        self.assertIsNone(self.observe("api_key")["local_copy"])

    def test_observation_cap_is_unknown_not_false(self):
        self.put(self.PEER, {"other": {"api_key": "SYNTHETIC_SECRET"}})
        self.put(str(uuid.UUID(int=3)), {self.PID: {"api_key": "SYNTHETIC_SECRET"}})
        with mock.patch.object(credentials, "_MAX_OBSERVED_PEER_FILES", 1):
            result = self.observe("api_key")
            self.assertEqual(result["source"], "unknown")
            self.assertIsNone(result["inherited_copy"])

    def test_no_declared_fields_never_infers_provider_sign_in(self):
        self.put(self.OWN, {self.PID: {"unknown": "SYNTHETIC_SECRET"}})
        result = self.observe()
        self.assertEqual(result["source"], "unknown")
        self.assertTrue(result["local_copy"])
        self.assertEqual(result["fields"], {})


class SyntheticProvider:
    def __init__(self, pid, fields=(), browser=None):
        self.id = pid
        self.display_name = "Synthetic Store"
        self.credential_fields = fields
        self.browser_connect = browser


class AccountMetadataTest(unittest.TestCase):
    def test_provider_conflict_cannot_choose_first_or_expose_methods(self):
        a = SyntheticProvider("same", [{"key": "api_key"}])
        b = SyntheticProvider("same")
        self.assertEqual(account_metadata.account_registrations([a, b]), [("same", None)])
        self.assertIsNone(account_metadata.account_provider([a, b], "same"))
        row = account_metadata.account_row(
            "same",
            None,
            None,
            True,
            bulk_sync=True,
            provider_managed=a,
            pythia_synced=(),
        )
        self.assertTrue(row["identity_conflict"])
        self.assertFalse(row["bulk_sync"])
        self.assertIsNone(row["connected"])
        self.assertEqual(row["fields"], [])
        self.assertIsNone(row["browser"])

    def test_only_declared_field_metadata_and_bounded_browser_prompt(self):
        a = SyntheticProvider(
            "source",
            [
                {"key": "api_key", "label": "API key", "secret": True, "value": "SYNTHETIC_SECRET"},
                {"key": "duplicate"},
                {"key": "duplicate"},
                {"key": "../invalid"},
            ],
            {"paste": "Copy the code.", "url": "SYNTHETIC_SECRET", "token": "SYNTHETIC_SECRET"},
        )
        fields = account_metadata.credential_fields(a)
        self.assertEqual(fields, ({"key": "api_key", "label": "API key", "secret": True},))
        prompt = account_metadata.browser_prompt(a)
        self.assertEqual(prompt, {"paste": "Copy the code."})
        row = account_metadata.account_row(
            a.id,
            a,
            {"local_copy": False},
            True,
            bulk_sync=True,
            provider_managed=a,
            pythia_synced=(),
        )
        self.assertEqual(row["credential_storage"], "provider-managed")
        self.assertEqual(row["fields"], [])
        self.assertNotIn("SYNTHETIC_SECRET", json.dumps(row))

    def test_invalid_browser_declaration_does_not_turn_tokens_into_manual_fields(self):
        provider = SyntheticProvider("source", [{"key": "refresh_token", "secret": True}], {"url": "SYNTHETIC_SECRET"})
        row = account_metadata.account_row(
            provider.id,
            provider,
            {"local_copy": False},
            None,
            bulk_sync=True,
            provider_managed=None,
            pythia_synced=(),
        )
        self.assertEqual(row["fields"], [])
        self.assertIsNone(row["browser"])
        self.assertNotIn("SYNTHETIC_SECRET", json.dumps(row))

    def test_provider_identity_is_object_identity_not_matching_id_or_equality(self):
        host = SyntheticProvider("same")
        other = SyntheticProvider("same")
        self.assertEqual(
            account_metadata.provider_storage(other, provider_managed=host, pythia_synced=(host,)), "not-described"
        )
        self.assertEqual(
            account_metadata.provider_storage(host, provider_managed=other, pythia_synced=(host,)), "pythia-synced"
        )

    def test_sensitive_account_failure_omits_provider_exception_and_raw_arguments(self):
        log = logging.getLogger("synthetic-account-projection")
        for slot in ("finish_account_connect", "set_account_credential", "get_account_plugins"):
            with self.assertLogs(log, level="WARNING") as records:
                result = account_metadata.safe_failure(slot, log)
            self.assertEqual(result["status"], "error")
            self.assertNotIn("SYNTHETIC_SECRET", json.dumps(result))
            self.assertEqual(len(records.output), 1)
        self.assertEqual(account_metadata.SECRET_ARGUMENTS["finish_account_connect"], {1})


if __name__ == "__main__":
    unittest.main()
