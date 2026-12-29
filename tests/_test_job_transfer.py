"""Actual job report semantics and downloader callbacks, with offline synthetic bytes."""

import hashlib
import io
import shutil
import threading
import unittest
from pathlib import Path
from unittest import mock

from pythia import job_transfer, updater


class Response(io.BytesIO):
    def __init__(self, data, *, known=True):
        super().__init__(data)
        self.headers = {"Content-Length": str(len(data))} if known else {}


class JobTransferTest(unittest.TestCase):
    def test_only_measured_nonnegative_bounded_bytes_are_reported(self):
        for invalid in ((True, 10), (1, False), (-1, 10), (11, 10), (1, 0), (0, 2**63), (None, 10)):
            self.assertIsNone(job_transfer.known_bytes(*invalid))
        self.assertEqual(job_transfer.known_bytes(0, 10), (0, 10))
        self.assertEqual(job_transfer.known_bytes(10, 10), (10, 10))

    def test_unknown_report_does_not_keep_a_stale_aggregate_or_change_any_operation(self):
        job = {"id": "synthetic", "state": "running", "retryable": True}
        self.assertTrue(job_transfer.set_transfer_report(job, True, 20, 40))
        self.assertEqual(job["transfer_bytes_done"], 20)
        self.assertTrue(job_transfer.set_transfer_report(job, True, 41, 40))
        self.assertTrue(job["transfer_active"])
        self.assertNotIn("transfer_bytes_done", job)
        self.assertTrue(job_transfer.set_transfer_report(job, False))
        self.assertFalse(job["transfer_active"])
        self.assertEqual(job["state"], "running")
        self.assertTrue(job["retryable"])

    def test_rate_is_exact_nonnegative_and_only_with_known_active_bytes(self):
        for invalid in (True, False, "5", -1, 2**63, 1.5, None):
            self.assertIsNone(job_transfer.known_rate(invalid))
        self.assertEqual(job_transfer.known_rate(0), 0)
        self.assertEqual(job_transfer.known_rate(2**63 - 1), 2**63 - 1)
        job = {"id": "synthetic", "state": "running"}
        self.assertTrue(job_transfer.set_transfer_report(job, True, 20, 40, 7))
        self.assertEqual(job["transfer_bytes_per_second"], 7)
        # A rate-only change is a visible update; zero is a valid measurement.
        self.assertTrue(job_transfer.set_transfer_report(job, True, 20, 40, 0))
        self.assertEqual(job["transfer_bytes_per_second"], 0)
        self.assertFalse(job_transfer.set_transfer_report(job, True, 20, 40, 0))
        for bad in (True, "5", -1, 2**63, None):
            job_transfer.set_transfer_report(job, True, 20, 40, 9)
            self.assertTrue(job_transfer.set_transfer_report(job, True, 20, 40, bad))
            self.assertNotIn("transfer_bytes_per_second", job)
            self.assertEqual(job["transfer_bytes_done"], 20)
        # Unknown bytes, or a stop, clear any previous rate.
        job_transfer.set_transfer_report(job, True, 20, 40, 9)
        self.assertTrue(job_transfer.set_transfer_report(job, True, 41, 40, 9))
        self.assertNotIn("transfer_bytes_per_second", job)
        job_transfer.set_transfer_report(job, True, 20, 40, 9)
        self.assertTrue(job_transfer.set_transfer_report(job, True))
        self.assertNotIn("transfer_bytes_per_second", job)
        job_transfer.set_transfer_report(job, True, 20, 40, 9)
        self.assertTrue(job_transfer.set_transfer_report(job, False, 20, 40, 9))
        self.assertNotIn("transfer_bytes_per_second", job)

    def test_actual_job_adapter_rate_only_update_emits_and_stop_clears(self):
        from pythia.ui.backend import Backend

        backend = Backend.__new__(Backend)
        backend._lock = threading.Lock()
        backend._jobs = [{"id": "running", "state": "running"}]
        changes = []
        backend.jobsChanged.connect(changes.append)
        backend._job_transfer("running", True, 3, 10, 5)
        backend._job_transfer("running", True, 3, 10, 6)
        self.assertEqual(backend.get_jobs()["jobs"][0]["transfer_bytes_per_second"], 6)
        backend._job_transfer("running", True, 3, 10, 6)
        backend._job_transfer("running", False)
        self.assertNotIn("transfer_bytes_per_second", backend.get_jobs()["jobs"][0])
        self.assertEqual(len(changes), 3)

    def test_actual_job_adapter_ignores_finished_job_and_clears_old_progress_on_stage_change(self):
        from pythia.ui.backend import Backend

        backend = Backend.__new__(Backend)
        backend._lock = threading.Lock()
        backend._jobs = [
            {"id": "running", "state": "running", "progress_percent": 30},
            {"id": "finished", "state": "done"},
        ]
        changes = []
        backend.jobsChanged.connect(changes.append)
        backend._job_transfer("finished", True, 9, 10)
        self.assertNotIn("transfer_active", backend._jobs[1])
        backend._job_transfer("running", True, 3, 10)
        self.assertEqual(backend.get_jobs()["jobs"][0]["transfer_bytes_total"], 10)
        backend._job_transfer("running", False)
        self.assertNotIn("progress_percent", backend._jobs[0])
        self.assertNotIn("transfer_bytes_total", backend._jobs[0])
        self.assertEqual(len(changes), 2)

    def test_actual_checked_update_download_reports_bytes_without_installing(self):
        data = b"synthetic installer bytes"
        asset = {
            "name": updater.INSTALLER_NAMES["linux-deb"],
            "sha256": hashlib.sha256(data).hexdigest(),
            "size": len(data),
        }
        details = {"versionName": "0.5.23-dev.181", "assets": {"linux-deb": asset}}
        bytes_seen = []
        fractions = []
        with (
            mock.patch.object(updater, "asset_kind", return_value="linux-deb"),
            mock.patch.object(updater.urllib.request, "urlopen", return_value=Response(data)),
        ):
            path = Path(
                updater.download(
                    details, progress=fractions.append, bytes_progress=lambda d, t: bytes_seen.append((d, t))
                )
            )
        self.addCleanup(shutil.rmtree, path.parent)
        self.assertEqual(path.read_bytes(), data)
        self.assertEqual(bytes_seen, [(len(data), len(data))])
        self.assertEqual(fractions, [1.0])

    def test_actual_update_unknown_total_remains_unknown_and_no_percentage_is_fabricated(self):
        data = b"synthetic unchecked size"
        asset = {
            "name": updater.INSTALLER_NAMES["linux-deb"],
            "sha256": hashlib.sha256(data).hexdigest(),
        }
        details = {"versionName": "0.5.23-dev.181", "assets": {"linux-deb": asset}}
        bytes_seen = []
        fractions = []
        with (
            mock.patch.object(updater, "asset_kind", return_value="linux-deb"),
            mock.patch.object(updater.urllib.request, "urlopen", return_value=Response(data, known=False)),
        ):
            path = Path(
                updater.download(
                    details, progress=fractions.append, bytes_progress=lambda d, t: bytes_seen.append((d, t))
                )
            )
        self.addCleanup(shutil.rmtree, path.parent)
        self.assertEqual(path.read_bytes(), data)
        self.assertEqual(bytes_seen, [(len(data), 0)])
        self.assertEqual(fractions, [])
        self.assertIsNone(job_transfer.known_bytes(*bytes_seen[0]))


if __name__ == "__main__":
    unittest.main()
