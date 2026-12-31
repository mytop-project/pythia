"""Real Linux processes, with synthetic programs and an isolated tracker."""

import subprocess
import sys
import tempfile
import threading
import time
import unittest
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from unittest import mock

from pythia import folder_launch, running
from pythia.droidtop import launch


@unittest.skipUnless(sys.platform == "linux", "Linux subreaper")
class RunnerTest(unittest.TestCase):
    def setUp(self):
        root = tempfile.TemporaryDirectory()
        self.addCleanup(root.cleanup)
        self.root = Path(root.name)
        self.exe = self.root / "Game.sh"
        self.tracker = running.Tracker()
        self.stopped = threading.Event()
        self.events = []

        def record(kind, info):
            self.events.append((kind, info))
            if kind == "stopped":
                self.stopped.set()

        self.tracker.subscribe(record)

    def start(self, script):
        self.exe.write_text("#!/bin/sh\n" + script)
        return folder_launch.start(str(self.root), {"via": "native", "exe": self.exe.name}, "exact")

    def test_double_fork_and_new_session(self):
        proc = self.start("setsid sh -c '(sleep .5; echo final > save) &' >/dev/null 2>&1 & exit 7")
        with self.assertRaises(ValueError):
            self.tracker.track("other", proc, "folder")
        self.tracker.track("exact", proc, "folder")
        self.assertFalse(self.stopped.wait(0.1))
        self.assertTrue(self.tracker.is_running("exact"))
        self.assertTrue(self.stopped.wait(4))
        self.assertEqual((self.root / "save").read_text().strip(), "final")
        self.assertEqual(self.events[-1][1]["exit_code"], 7)
        self.assertEqual(self.events[-1][1]["game_id"], "exact")

    def test_quit_request_is_not_acknowledgement(self):
        proc = self.start("trap '' TERM; touch ready; sleep .6")
        self.tracker.track("exact", proc, "folder")
        for _ in range(100):
            if (self.root / "ready").exists():
                break
            time.sleep(0.01)
        self.assertTrue((self.root / "ready").exists())
        self.assertTrue(self.tracker.quit("exact"))
        self.assertFalse(self.stopped.wait(0.1))
        self.assertTrue(self.stopped.wait(4))

    def test_loss_is_unknown(self):
        proc = self.start("sleep .25")
        proc.kill()
        proc.wait(timeout=2)
        self.assertTrue(proc.running_or_unknown())
        self.assertFalse(proc.confirmed)

    def test_failed_exec(self):
        with self.assertRaises(RuntimeError):
            folder_launch.start(str(self.root), {"via": "native", "exe": "missing"}, "exact")

    def test_handheld_runner(self):
        entry = {
            "game_id": "exact",
            "system_uuid": "here",
            "canonical_name": "Test",
            "versions": [{"variants": [{"runner": "linux"}]}],
        }
        with (
            mock.patch.object(launch.datadir, "list_all_entries", return_value=[entry]) as entries,
            mock.patch.object(launch, "keys_of", return_value=["key"]),
            mock.patch.object(launch, "get_system_uuid", return_value="here"),
            mock.patch("pythia.game.Game"),
            mock.patch.object(running, "TRACKER", self.tracker),
            # The game outlives this shorter settle, so the handheld is told it started.
            mock.patch.object(launch, "REMOTE", launch.RemoteLaunches(lambda: self.tracker, settle_seconds=0.1)),
            mock.patch.object(
                launch.selfcmd, "module_command", return_value=["/bin/sh", "-c", "sleep .5 & exit 9"]
            ) as cmd,
        ):
            entries.return_value = [entry, dict(entry, game_id="other")]
            self.assertEqual(launch.launch_for_handheld("key")["result"], "failed")
            cmd.assert_not_called()
            entries.return_value = [entry]
            self.assertEqual(launch.launch_for_handheld("key")["result"], "started")
            cmd.assert_called_once_with("pythia.launch", "pythia:rungameid/exact")
            self.assertFalse(self.stopped.wait(0.1))
            self.assertTrue(self.stopped.wait(4))
            self.assertEqual(self.events[-1][1]["exit_code"], 9)

    def test_delegated_runner_respects_pending_folder_and_running_game(self):
        # A paired handset must not bypass the same game admission used by
        # the desktop folder path while its launch has no process yet.
        with (
            mock.patch("pythia.game.Game"),
            mock.patch.object(running, "TRACKER", self.tracker),
            mock.patch.object(launch, "RunnerOwner") as owner,
        ):
            with self.tracker.reserve_folder_start("exact") as admitted:
                self.assertTrue(admitted)
                self.assertEqual(launch._run_in_pythia("exact", "Test")["result"], "failed")
                owner.assert_not_called()
            child = self.start("sleep .5")
            self.tracker.track("exact", child, "folder")
            self.assertEqual(launch._run_in_pythia("exact", "Test")["result"], "failed")
            owner.assert_not_called()
            self.assertTrue(self.stopped.wait(4))

    def test_runner_spawn_failure_releases_admission(self):
        with (
            mock.patch("pythia.game.Game"),
            mock.patch.object(running, "TRACKER", self.tracker),
            mock.patch.object(launch, "RunnerOwner", side_effect=RuntimeError("failed")),
        ):
            self.assertEqual(launch._run_in_pythia("exact", "Test")["result"], "failed")
            with self.tracker.reserve_folder_start("exact") as admitted:
                self.assertTrue(admitted)

    def test_reservation_reaps_an_exited_process_before_the_next_background_poll(self):
        # A real child remains alive until stdin closes. Disable only the background
        # poll so the test proves reservation itself observes the completed process.
        child = subprocess.Popen([sys.executable, "-c", "import sys; sys.stdin.read()"], stdin=subprocess.PIPE)
        try:
            with mock.patch.object(self.tracker, "_watch", return_value=None):
                self.tracker.track("exact", child, "folder")
                with self.tracker.reserve_folder_start("exact") as admitted:
                    self.assertFalse(admitted)
                child.communicate(timeout=5)
                self.assertEqual(child.returncode, 0)
                self.assertFalse(self.stopped.is_set())
                with self.tracker.reserve_folder_start("exact") as admitted:
                    self.assertTrue(admitted)
                    self.assertTrue(self.stopped.is_set())
                    self.assertEqual(self.events[-1][1]["exit_code"], 0)
                    with self.tracker.reserve_folder_start("exact") as duplicate:
                        self.assertFalse(duplicate)
        finally:
            if child.poll() is None:
                child.terminate()
                child.wait(timeout=5)

    def test_known_external_game_cannot_start_again(self):
        self.tracker.set_external(
            {
                "exact": {"via": "steam", "pid": None, "quittable": False},
            }
        )
        with self.tracker.reserve_folder_start("exact") as admitted:
            self.assertFalse(admitted)
        self.tracker.set_external({})
        with self.tracker.reserve_folder_start("exact") as admitted:
            self.assertTrue(admitted)

    def test_pending_runner_excludes_folder_and_second_runner_until_tracked(self):
        started, release = threading.Event(), threading.Event()
        real_owner = launch.RunnerOwner

        def spawn(*args, **kwargs):
            started.set()
            self.assertTrue(release.wait(5))
            return real_owner(*args, **kwargs)

        with (
            mock.patch("pythia.game.Game"),
            mock.patch.object(running, "TRACKER", self.tracker),
            mock.patch.object(launch, "RunnerOwner", side_effect=spawn) as owner,
            mock.patch.object(launch.selfcmd, "module_command", return_value=["/bin/sh", "-c", "sleep .5 & exit 9"]),
            ThreadPoolExecutor(max_workers=1) as pool,
        ):
            launch_request = pool.submit(launch._run_in_pythia, "exact", "Test")
            try:
                self.assertTrue(started.wait(5))
                self.assertFalse(self.tracker.is_running("exact"))
                with self.tracker.reserve_folder_start("exact") as admitted:
                    self.assertFalse(admitted)
                self.assertEqual(launch._run_in_pythia("exact", "Test")["result"], "failed")
                self.assertEqual(owner.call_count, 1)
            finally:
                release.set()
            self.assertEqual(launch_request.result(timeout=5)["result"], "started")
            self.assertTrue(self.stopped.wait(4))
            self.assertEqual(self.events[-1][1]["exit_code"], 9)
