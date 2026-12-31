"""Explicit authorization and no-fallback checks; separate actual native fixture."""

import hashlib
import sys
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path
from unittest import TestCase

from pythia.aniki_jobs import AnikiJobRequest
from pythia.util.aniki_driver import GuardedAnikiDriver, ResolvedTransfer
from pythia.util.aniki_transfer import ANIKI_SOURCE, AnikiExecutable, TransferError


class GuardedAnikiDriverTest(TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        stage = root / "stage"
        stage.mkdir(mode=0o700)
        self.body = b"synthetic proof"
        self.request = AnikiJobRequest(
            "source", "game", str(root / "result"), hashlib.sha256(self.body).hexdigest(), 1024, "grant"
        )
        self.resolved = ResolvedTransfer(
            self.request,
            "https://fixture.invalid/data?private=synthetic",
            stage,
            root / "missing-ca",
            AnikiExecutable(root / "missing", "0" * 64, ANIKI_SOURCE),
        )
        self.reports = []

    def no_launch(self, _request):
        self.fail("unqualified engine or changed grant must never launch")

    def test_changed_or_revoked_grant_has_no_fallback(self):
        driver = GuardedAnikiDriver(
            lambda r: replace(self.resolved, request=replace(r, authorization_ref="revoked")), self.no_launch
        )
        with self.assertRaisesRegex(TransferError, "authorization changed"):
            driver.run(self.request, "job", "attempt", lambda: False, self.reports.append)
        self.assertFalse(list(self.resolved.staging_root.iterdir()))
        self.assertEqual(self.reports, [])
        self.assertFalse(Path(self.request.target).exists())

    @unittest.skipUnless(sys.platform.startswith("linux"), "the Aniki staging seam needs Linux file locking")
    def test_revalidate_same_request_on_every_attempt_and_never_leak_resolver_error(self):
        calls = []

        def resolve(request):
            calls.append(request)
            if len(calls) > 1:
                raise ValueError(self.resolved.uri)
            return self.resolved

        driver = GuardedAnikiDriver(resolve, self.no_launch)
        with driver._slot(self.resolved, "job") as slot:
            slot.payload.write_bytes(self.body[:3])
            slot.control.write_bytes(b"native fixture")
        self.assertFalse(driver.run(self.request, "job", "attempt1", lambda: True, self.reports.append))
        with self.assertRaisesRegex(TransferError, "approved transfer is unavailable") as e:
            driver.run(self.request, "job", "attempt2", lambda: False, self.reports.append)
        self.assertNotIn(self.resolved.uri, str(e.exception))
        self.assertEqual(calls, [self.request, self.request])
        self.assertEqual(self.reports, [])
        self.assertTrue(driver._slot(self.resolved, "job").control.exists())

    @unittest.skipUnless(sys.platform.startswith("linux"), "the Aniki staging seam needs Linux file locking")
    def test_unqualified_package_fails_without_legacy_engine(self):
        driver = GuardedAnikiDriver(lambda _: self.resolved, self.no_launch)
        with self.assertRaisesRegex(TransferError, "qualified Aniki-DL package"):
            driver.run(self.request, "job", "attempt", lambda: False, self.reports.append)
        self.assertEqual(self.reports, [])
        self.assertFalse(Path(self.request.target).exists())
