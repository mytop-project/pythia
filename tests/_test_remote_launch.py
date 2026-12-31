"""Starting a game for a paired handheld: one visible state from request to running or failed, and a repeated
request after a lost connection reconnects to the game instead of being refused (pythia.droidtop.launch).

A synthetic paired host: the library is one synthetic runner game, the agent's launcher callback is called as the
agent calls it, and the game is a real Linux process tree under the supervisor. The pairing and the "Let it start
games here" consent are the agent's and are not touched.
"""

import sys
import tempfile
import threading
import time
import unittest
from pathlib import Path
from unittest import mock

from pythia import running
from pythia.droidtop import launch

ENTRY = {
    "game_id": "exact",
    "system_uuid": "here",
    "canonical_name": "Moon Farm",
    "versions": [{"variants": [{"runner": "linux"}]}],
}


def _wait_for(predicate, seconds=5.0):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if predicate():
            return True
        time.sleep(0.02)
    return predicate()


@unittest.skipUnless(sys.platform == "linux", "Linux subreaper")
class RemoteLaunchTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.tracker = running.Tracker()
        self.remote = launch.RemoteLaunches(tracker_of=lambda: self.tracker, settle_seconds=0.6)
        self.command = ["/bin/sh", "-c", "exit 0"]
        for patch in (
            mock.patch.object(launch.datadir, "list_all_entries", return_value=[ENTRY]),
            mock.patch.object(launch, "keys_of", return_value=["key"]),
            mock.patch.object(launch, "get_system_uuid", return_value="here"),
            mock.patch("pythia.game.Game"),
            mock.patch.object(running, "TRACKER", self.tracker),
            mock.patch.object(launch, "REMOTE", self.remote),
            mock.patch.object(launch.selfcmd, "module_command", side_effect=lambda *a, **k: list(self.command)),
        ):
            patch.start()
            self.addCleanup(patch.stop)
        self.addCleanup(lambda: [self.tracker.quit(g["game_id"]) for g in self.tracker.games()])

    def state(self):
        return {s["game_id"]: s for s in self.remote.states()}.get("exact", {})

    def test_a_game_that_ends_at_once_is_a_failed_start_not_a_stream_of_nothing(self):
        self.command = ["/bin/sh", "-c", "echo missing library >&2; exit 2"]
        answer = launch.launch_for_handheld("key")
        self.assertEqual(answer["result"], "failed")
        self.assertEqual(answer["message"], "Moon Farm stopped right after starting (exit code 2).")
        self.assertEqual(self.state()["state"], "failed")
        self.assertEqual(self.state()["message"], answer["message"])

    def test_a_game_that_stays_up_is_running_then_ended(self):
        stop = self.folder / "stop"
        self.command = ["/bin/sh", "-c", f"while [ ! -e {stop} ]; do sleep .05; done; exit 0"]
        started_at = time.monotonic()
        answer = launch.launch_for_handheld("key")
        self.assertEqual(answer, {"result": "started"})
        self.assertGreaterEqual(time.monotonic() - started_at, 0.5, "the answer waits to see the game stay up")
        self.assertEqual(self.state()["state"], "running")
        stop.touch()
        self.assertTrue(_wait_for(lambda: self.state().get("state") == "ended"))
        self.assertEqual(self.state()["exit_code"], 0)

    def test_a_repeated_request_after_a_lost_connection_reconnects(self):
        stop = self.folder / "stop"
        self.command = ["/bin/sh", "-c", f"while [ ! -e {stop} ]; do sleep .05; done"]
        self.assertEqual(launch.launch_for_handheld("key")["result"], "started")
        [first] = self.tracker.games()
        with mock.patch.object(launch, "RunnerOwner", side_effect=AssertionError("started twice")) as owner:
            again = launch.launch_for_handheld("key")
        self.assertEqual(again, {"result": "started"})
        owner.assert_not_called()
        self.assertEqual([g["pid"] for g in self.tracker.games()], [first["pid"]])
        stop.touch()
        self.assertTrue(_wait_for(lambda: self.state().get("state") == "ended"))
        # Once it has ended, a new request starts it again.
        self.command = ["/bin/sh", "-c", "exit 4"]
        self.assertEqual(launch.launch_for_handheld("key")["result"], "failed")

    def test_a_game_started_at_the_desk_is_not_taken_over(self):
        stop = self.folder / "stop"
        desk = launch.RunnerOwner(
            "exact", "folder", ["/bin/sh", "-c", f"while [ ! -e {stop} ]; do sleep .05; done"], start_new_session=True
        )
        self.tracker.track("exact", desk, "folder")
        answer = launch.launch_for_handheld("key")
        self.assertEqual(answer["result"], "failed")
        self.assertIn("already starting or running", answer["message"])
        self.assertEqual(self.state()["state"], "failed")
        stop.touch()

    def test_a_refused_request_leaves_no_state(self):
        with mock.patch("pythia.droidtop.paired_preflight.check", return_value="Sync its saves first."):
            answer = launch.launch_for_handheld("key")
        self.assertEqual(answer, {"result": "failed", "message": "Sync its saves first."})
        self.assertEqual(self.remote.states(), [])

    def test_a_launchers_hand_off_is_not_waited_on(self):
        plugin = mock.Mock(display_name="A launcher")
        plugin.is_available.return_value = True
        plugin.open.return_value = True
        entry = dict(ENTRY, versions=[{"variants": [{"path": "/nowhere"}]}])
        with (
            mock.patch.object(launch.datadir, "list_all_entries", return_value=[entry]),
            mock.patch("pythia.plugins.manager.find_for_game", return_value=[(plugin, {})]),
        ):
            started_at = time.monotonic()
            answer = launch.launch_for_handheld("key")
        self.assertEqual(answer, {"result": "started"})
        self.assertLess(time.monotonic() - started_at, 0.5)
        self.assertEqual(self.state()["state"], "handed over")

    def test_states_from_several_threads_stay_consistent(self):
        self.command = ["/bin/sh", "-c", "exit 3"]
        answers = []
        threads = [threading.Thread(target=lambda: answers.append(launch.launch_for_handheld("key"))) for _ in range(3)]
        for thread in threads:
            thread.start()
        for thread in threads:
            thread.join(10)
        self.assertEqual(len(answers), 3)
        self.assertTrue(all(a["result"] == "failed" for a in answers), answers)
        self.assertEqual(self.state()["state"], "failed")
