"""Actual Pythia local.db and backend IPC; synthetic non-network worker fixture.

The native engine/confinement has separate real qualification. These tests
exercise only host identity, restart and UI API semantics, with no user data.
"""

import hashlib
import os
import sqlite3
import subprocess
import sys
import tempfile
import threading
import time
from contextlib import closing
from pathlib import Path
from unittest import TestCase, mock, skipUnless

from pythia import identity, instance
from pythia.aniki_jobs import AnikiJobError, AnikiJobRequest, AnikiJobs
from pythia.ipc import host
from pythia.ipc.client import Client
from pythia.ui import backend as backend_module
from pythia.util.aniki_transfer import AnikiTransfer
from tests.ipc_support import Place

BODY = b"synthetic host-job result"
DIGEST = hashlib.sha256(BODY).hexdigest()
URI = "https://fixture.invalid/game?opaque=not-a-real-secret"


class StagingDriverFixture:
    """No substitute network engine: only writes test bytes into the real staging seam."""

    def __init__(self, root):
        self.root = root
        root.mkdir(mode=0o700, exist_ok=True)
        self.started = threading.Event()
        self.complete = threading.Event()
        self.attempts = []
        self.reports = []

    def slot(self, request, job_id):
        return AnikiTransfer(self.root, job_id, URI, Path(request.target), request.sha256, max_bytes=request.max_bytes)

    def run(self, request, job_id, attempt_id, should_stop, report_transfer):
        self.attempts.append((job_id, attempt_id))
        self.reports.append(report_transfer)
        with self.slot(request, job_id) as slot:
            slot.payload.write_bytes(BODY[:3])
            slot.control.write_bytes(b"synthetic control placeholder")
            report_transfer(True)
            self.started.set()
            while not should_stop():
                if self.complete.wait(0.01):
                    slot.payload.write_bytes(BODY)
                    slot.control.unlink()
                    slot.publish_verified()
                    return True
            return False

    def discard(self, request, job_id):
        with self.slot(request, job_id) as slot:
            slot.discard_partial()


@skipUnless(sys.platform.startswith("linux"), "Linux-only Aniki host authority")
class DurableHostJobsTest(TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="pythia-aniki-host-")
        self.addCleanup(self.temp.cleanup)
        self.path = Path(self.temp.name)
        env = mock.patch.dict(
            os.environ, {"PYTHIA_DATA_DIR": self.temp.name, "PYTHIA_DATADIR_OVERRIDE": str(self.path / "dd")}
        )
        env.start()
        self.addCleanup(env.stop)
        identity.set_setting("existing_test_setting", "keep")
        self.request = AnikiJobRequest(
            "fixture-source",
            "game1",
            str(self.path / "game.bin"),
            DIGEST,
            1024,
            "opaque-id",
        )

    def make_backend(self, store, driver):
        # Real Backend and declared IPC surface, substitute only unrelated OS/game watchers.
        with (
            mock.patch.object(backend_module.Backend, "refresh_games"),
            mock.patch.object(backend_module.Backend, "_follow_agent_events"),
            mock.patch.object(backend_module.Backend, "_scan_library_folders_loop"),
            mock.patch.object(backend_module.running.TRACKER, "subscribe"),
            mock.patch.object(backend_module.running_external, "watch"),
        ):
            backend = backend_module.Backend(aniki_jobs=store, aniki_driver=driver)
        self.addCleanup(backend_module.logger.removeHandler, backend._log_handler)
        return backend

    def backend(self, store, driver):
        backend = self.make_backend(store, driver)
        place = Place()
        self.addCleanup(place.cleanup)
        server = host.start(backend, where=place.where)
        self.assertIsNotNone(server)
        self.addCleanup(server.stop)
        client = Client(instance.channel_key(), place.where, timeout=5)
        self.addCleanup(client.close)
        return backend, server, client

    def row(self, client, job_id):
        answer = client.call("get_jobs")
        self.assertEqual(answer["status"], "ok")
        return next((j for j in answer["jobs"] if j["id"] == job_id), None)

    def wait_row(self, client, job_id, predicate):
        deadline = time.monotonic() + 5
        while time.monotonic() < deadline:
            row = self.row(client, job_id)
            if row and predicate(row):
                return row
            time.sleep(0.02)
        self.fail("Host job transition did not settle")

    def test_stop_reopen_retry_same_job_and_explicit_discard(self):
        store = AnikiJobs()
        self.addCleanup(store.close)
        driver = StagingDriverFixture(self.path / "stage")
        backend, server, client = self.backend(store, driver)
        job_id = backend._admit_aniki_job(self.request)
        self.assertTrue(driver.started.wait(3))
        self.assertEqual(backend._admit_aniki_job(self.request), job_id)
        self.assertEqual(len(client.call("get_jobs")["jobs"]), 1)
        running = self.row(client, job_id)
        self.assertEqual(running["state"], "running")
        self.assertNotIn("attempt_id", running)
        self.assertTrue(running["transfer_active"])
        self.assertNotIn("transfer_bytes_done", running)
        driver.reports[0](True, 3, len(BODY))
        self.assertEqual(self.row(client, job_id)["transfer_bytes_done"], 3)
        self.assertNotIn("transfer_bytes_per_second", self.row(client, job_id))
        driver.reports[0](True, 3, len(BODY), 0)
        self.assertEqual(self.row(client, job_id)["transfer_bytes_per_second"], 0)
        driver.reports[0](True, 3, len(BODY), 2048)
        self.assertEqual(self.row(client, job_id)["transfer_bytes_per_second"], 2048)
        for bad in (True, "5", -1, 2**63):
            driver.reports[0](True, 3, len(BODY), bad)
            self.assertNotIn("transfer_bytes_per_second", self.row(client, job_id))
            driver.reports[0](True, 3, len(BODY), 2048)
        driver.reports[0](True, 3, len(BODY))
        self.assertNotIn("transfer_bytes_per_second", self.row(client, job_id))
        driver.reports[0](True, 3, len(BODY), 2048)
        driver.reports[0](True, len(BODY) + 1, len(BODY), 2048)
        self.assertNotIn("transfer_bytes_done", self.row(client, job_id))
        self.assertNotIn("transfer_bytes_per_second", self.row(client, job_id))
        self.assertEqual(client.call("discard_job", [job_id])["status"], "unavailable")
        self.assertEqual(client.call("cancel_job", [job_id])["status"], "ok")
        stopped = self.wait_row(client, job_id, lambda j: j["cancelled"])
        self.assertFalse(stopped["transfer_active"])
        driver.reports[0](True, 1, 2, 9)
        self.assertFalse(self.row(client, job_id)["transfer_active"])
        self.assertNotIn("transfer_bytes_per_second", self.row(client, job_id))
        partial = driver.slot(self.request, job_id).payload
        self.assertTrue(partial.is_file())
        self.assertEqual(client.call("clear_selected_finished_jobs", [[job_id]])["cleared"], 0)
        self.assertTrue(self.row(client, job_id)["retryable"])
        first_attempt = driver.attempts[0][1]
        client.close()
        if server is not None:
            server.stop()
        store.close()
        # Reconstruct the actual host backend and SQLite connection from disk.
        reopened = AnikiJobs()
        self.addCleanup(reopened.close)
        second_driver = StagingDriverFixture(self.path / "stage")
        _, _, second_client = self.backend(reopened, second_driver)
        self.assertEqual(self.row(second_client, job_id)["id"], job_id)
        answer = second_client.call("retry_job", [job_id])
        self.assertEqual((answer["status"], answer["job"]), ("ok", job_id))
        self.assertTrue(second_driver.started.wait(3))
        self.assertNotEqual(second_driver.attempts[0][1], first_attempt)
        # Retry starts without the prior attempt's rate; only this attempt's callback may report.
        self.assertNotIn("transfer_bytes_per_second", self.row(second_client, job_id))
        second_driver.reports[0](True, 3, len(BODY), 11)
        self.assertEqual(self.row(second_client, job_id)["transfer_bytes_per_second"], 11)
        self.assertEqual(len(second_client.call("get_jobs")["jobs"]), 1)
        self.assertEqual(second_client.call("cancel_job", [job_id])["status"], "ok")
        self.wait_row(second_client, job_id, lambda j: j["cancelled"])
        self.assertEqual(second_client.call("discard_job", [job_id])["status"], "ok")
        self.assertFalse(partial.exists())
        self.assertEqual(second_client.call("clear_selected_finished_jobs", [[job_id]])["cleared"], 1)
        self.assertIsNone(self.row(second_client, job_id))
        self.assertIsNone(reopened.get(job_id))
        self.assertEqual(identity.get_setting("existing_test_setting"), "keep")

    def test_late_rate_from_prior_attempt_cannot_replace_active_retry(self):
        store = AnikiJobs()
        self.addCleanup(store.close)
        driver = StagingDriverFixture(self.path / "stage")
        backend, _, client = self.backend(store, driver)
        job_id = backend._admit_aniki_job(self.request)
        self.assertTrue(driver.started.wait(3))
        old = driver.reports[0]
        old(True, 3, len(BODY), 100)
        self.assertEqual(self.row(client, job_id)["transfer_bytes_per_second"], 100)
        self.assertEqual(client.call("cancel_job", [job_id])["status"], "ok")
        self.wait_row(client, job_id, lambda j: j["cancelled"])
        driver.started.clear()
        self.assertEqual(client.call("retry_job", [job_id])["status"], "ok")
        self.assertTrue(driver.started.wait(3))
        try:
            self.assertEqual(len(driver.reports), 2)
            driver.reports[1](True, 5, len(BODY), 200)
            old(True, 3, len(BODY), 999)
            row = self.row(client, job_id)
            self.assertEqual((row["transfer_bytes_done"], row["transfer_bytes_per_second"]), (5, 200))
        finally:
            self.assertEqual(client.call("cancel_job", [job_id])["status"], "ok")
            self.wait_row(client, job_id, lambda j: j["cancelled"])

    def test_process_exit_recovers_interrupted_row_and_ignores_stale_attempt(self):
        # Simulate a process ending without a worker outcome, not a mocked SQLite connection.
        code = """from pythia.aniki_jobs import AnikiJobs, AnikiJobRequest
import sys
s=AnikiJobs(); j,_=s.admit(AnikiJobRequest('fixture-source','game1',sys.argv[1],sys.argv[2],1024,'opaque-id'))
r=s.begin(j); print(j, r.attempt_id, flush=True)
"""
        result = subprocess.run(
            [sys.executable, "-c", code, self.request.target, DIGEST],
            check=True,
            capture_output=True,
            text=True,
        )
        job_id, old_attempt = result.stdout.strip().split()
        store = AnikiJobs()
        self.addCleanup(store.close)
        self.assertEqual(store.get(job_id).state, "interrupted")
        self.assertFalse(store.finish(job_id, old_attempt, "done"))
        with self.assertRaises(AnikiJobError):
            AnikiJobs()  # a second host cannot take recovery/attempt authority
        with self.assertRaises(AnikiJobError):
            store.admit(AnikiJobRequest("different-source", "game1", self.request.target, DIGEST, 1024, "opaque-id"))
        self.assertEqual(store.admit(self.request), (job_id, False))
        driver = StagingDriverFixture(self.path / "stage")
        _, _, client = self.backend(store, driver)
        self.assertEqual(self.row(client, job_id)["state"], "failed")
        self.assertEqual(client.call("retry_job", [job_id])["job"], job_id)
        self.assertTrue(driver.started.wait(3))
        self.assertFalse(store.finish(job_id, old_attempt, "done"))
        driver.complete.set()
        self.wait_row(client, job_id, lambda j: j["state"] == "done" and not j["cancelled"])
        self.assertEqual(Path(self.request.target).read_bytes(), BODY)
        self.assertEqual(client.call("discard_job", [job_id])["status"], "unavailable")
        self.assertEqual(client.call("clear_selected_finished_jobs", [[job_id]])["cleared"], 1)
        self.assertEqual(Path(self.request.target).read_bytes(), BODY)
        self.assertEqual(identity.get_setting("existing_test_setting"), "keep")
        with closing(sqlite3.connect(self.path / "local.db")) as conn:
            self.assertEqual(conn.execute("select count(*) from aniki_host_jobs").fetchone()[0], 0)

    def test_default_host_does_not_enable_or_create_aniki_rows(self):
        backend, _, client = self.backend(None, None)
        with self.assertRaises(AnikiJobError):
            backend._admit_aniki_job(self.request)
        self.assertEqual(client.call("discard_job", ["missing"])["status"], "unavailable")
        # Ordinary host jobs still use exactly the existing API and in-memory row behavior.
        job_id = backend._job_start("scan", "Existing scan")
        backend._job_finish(job_id, "Finished")
        self.assertEqual(client.call("clear_finished_jobs")["cleared"], 1)
        with closing(sqlite3.connect(self.path / "local.db")) as conn:
            self.assertIsNone(conn.execute("SELECT name FROM sqlite_master WHERE name='aniki_host_jobs'").fetchone())


class DurableHostJobsDirectTest(DurableHostJobsTest):
    """Real Backend methods without transport; distinct from the Unix IPC test."""

    def backend(self, store, driver):
        backend = self.make_backend(store, driver)

        class DirectCalls:
            def call(self, name, args=None):
                return getattr(backend, name)(*(args or []))

            def close(self):
                pass

        return backend, None, DirectCalls()
