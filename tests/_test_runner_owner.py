"""Real Linux processes, with synthetic programs and an isolated tracker."""

import sys
import tempfile
import threading
import time
import unittest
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
