"""The game page's primary slot (pythia.play; UX review A12 and the owner's
decisions 1 and 2 in docs/SPEC.md)."""

import os
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from queue import Queue
from tempfile import TemporaryDirectory
from threading import Event, Lock
from unittest import TestCase, mock, skipIf

from pythia import folder_launch, play, running, running_external
from pythia.database import games as games_db
from pythia.ui.backend import Backend
from pythia.util import desktop_open


def entry(system="me", path="/games/Tiny", runner=None, ids=(), updates=()):
    return {
        "system_uuid": system,
        "game_id": "g1",
        "canonical_name": "Tiny Game",
        "platform_ids": [{"platform": p, "id": i} for p, i in ids],
        "available_updates": list(updates),
        "versions": [{"version": "1.0", "variants": [{"path": path, "runner": runner}]}],
    }


class StateTest(TestCase):
    def state(self, entries, steam_here=False, refused=None):
        with (
            mock.patch.object(play.datadir, "list_all_entries", return_value=entries),
            mock.patch.object(play, "get_system_uuid", return_value="me"),
            mock.patch.object(play, "_steam_here", return_value=steam_here),
            mock.patch.object(play, "_runner_check", return_value=refused),
        ):
            return play.state("g1")

    def test_not_installed_here_is_install_disabled_with_its_reason(self):
        s = self.state([entry(system="other")])
        self.assertEqual((s["primary"]["action"], s["primary"]["enabled"]), ("install", False))
        self.assertEqual(s["primary"]["reason"], play.NO_INSTALL)

    def test_steam_comes_first_when_steam_is_here(self):
        s = self.state([entry(runner="wine", ids=[("steam", "620")])], steam_here=True)
        self.assertEqual(
            (s["primary"]["action"], s["primary"]["enabled"], s["primary"]["via"]), ("play", True, "steam")
        )
        self.assertEqual(s["store_url"], "https://store.steampowered.com/app/620/")
        self.assertNotIn("choose", s["primary"])

    def test_without_steam_a_runner_plays_when_lutris_allows_it(self):
        s = self.state([entry(runner="wine", ids=[("steam", "620")])], steam_here=False)
        self.assertEqual((s["primary"]["enabled"], s["primary"]["via"]), (True, "runner"))
        refused = self.state([entry(runner="wine")], refused="Missing runner")
        self.assertEqual((refused["primary"]["enabled"], refused["primary"]["reason"]), (False, "Missing runner"))

    def test_available_folder_with_no_program_explains_what_to_do(self):
        with TemporaryDirectory() as folder:
            s = self.state([entry(path=folder)])
        self.assertEqual((s["primary"]["action"], s["primary"]["enabled"]), ("play", False))
        self.assertEqual(s["primary"]["reason"], "Pythia found no program to start in its folder. Choose how it runs.")
        self.assertIs(s["primary"]["choose"], True)

    def test_missing_folder_has_a_distinct_reason(self):
        with TemporaryDirectory() as folder:
            s = self.state([entry(path=str(Path(folder) / "missing"))])
        self.assertEqual((s["primary"]["action"], s["primary"]["enabled"]), ("play", False))
        self.assertEqual(s["primary"]["reason"], play.NO_AVAILABLE_FOLDER)

    def test_an_update_is_never_hidden_and_never_takes_the_slot(self):
        s = self.state([entry(runner="wine", ids=[("f95", "123")], updates=[{"version": "1.1"}])])
        self.assertEqual(s["primary"]["action"], "play")
        self.assertEqual(s["update"], {"available": True, "version": "1.1", "enabled": False, "reason": play.NO_UPDATE})
        self.assertEqual(s["store_url"], "https://f95zone.to/threads/123/")


class PlayTest(TestCase):
    def test_steam_starts_by_its_link_and_a_runner_by_pythias_own_process(self):
        steam = {"status": "ok", "primary": {"action": "play", "enabled": True, "via": "steam", "appid": "620"}}
        runner = {"status": "ok", "primary": {"action": "play", "enabled": True, "via": "runner"}}
        entries = [entry(runner="wine", ids=[("steam", "620")])]
        with mock.patch.object(play, "_entries", return_value=entries):
            with mock.patch.object(play, "state", return_value=steam):
                self.assertEqual(play.play("g1")["url"], "steam://rungameid/620")
            with (
                mock.patch.object(play, "state", return_value=runner),
                mock.patch("pythia.droidtop.launch._run_in_pythia", return_value={"result": "started"}) as run,
            ):
                self.assertEqual(play.play("g1"), {"status": "ok", "via": "runner"})
            run.assert_called_once_with("g1", "Tiny Game")

    def test_a_merged_game_launches_the_local_steam_app(self):
        entries = [entry(system="other", ids=[("steam", "440")]), entry(ids=[("steam", "620")])]
        with (
            mock.patch.object(play, "get_system_uuid", return_value="me"),
            mock.patch.object(play, "_steam_here", return_value=True),
        ):
            self.assertEqual(play.play("g1", entries)["url"], "steam://rungameid/620")

    def test_invalid_steam_app_ids_do_not_offer_a_launcher_action(self):
        entries = [entry(path=None, ids=[("steam", "620/extra"), ("steam", "１２３"), ("steam", "000")])]
        with mock.patch.object(play, "get_system_uuid", return_value="me"):
            self.assertFalse(play.state("g1", entries)["primary"]["enabled"])

    def test_linux_backend_passes_steam_launch_to_the_desktop_handler(self):
        backend = Backend.__new__(Backend)
        backend._lock = Lock()
        backend._launching_games = set()
        backend._steam_launch_until = {}
        backend._answer_later = mock.Mock(side_effect=lambda _slot, call: call())
        backend._record = mock.Mock()
        backend._entries_of = mock.Mock()
        backend._entries_of.return_value = [entry(ids=[("steam", "620")])]
        tracker = running.Tracker()
        with (
            mock.patch.object(running, "TRACKER", tracker),
            mock.patch.object(play, "get_system_uuid", return_value="me"),
            mock.patch.object(play, "_steam_here", return_value=True),
            mock.patch.object(play, "record_steam_activity", return_value=False) as record_activity,
            mock.patch.object(desktop_open.sys, "platform", "linux"),
            mock.patch.object(desktop_open.subprocess, "run") as run,
        ):
            run.return_value.returncode = 0
            result = Backend.play_game(backend, "g1")
            self.assertEqual((result["status"], result["via"]), ("ok", "steam"))
            run.assert_called_once_with(["xdg-open", "steam://rungameid/620"], env=mock.ANY, check=False, timeout=15)

            self.assertEqual(tracker.games(), [], "A successful handoff is not evidence the game is running.")
            record_activity.assert_not_called()
            alias_state = Backend.get_play_state(backend, "steam-alias")["primary"]
            self.assertTrue(alias_state["starting"])
            self.assertFalse(alias_state["enabled"])
            alias = Backend.play_game(backend, "steam-alias")
            self.assertEqual(alias["status"], "error")
            self.assertIn("still starting", alias["message"])
            run.assert_called_once()

            library = [{"game_id": "g1", "entries": backend._entries_of.return_value}]
            tracker.subscribe(backend._on_running_game)
            tracker.set_external(running_external.detect(library, "me", {"620"}, []))
            record_activity.assert_called_once_with("g1", "steam://rungameid/620")
            self.assertEqual(
                [(game["game_id"], game["via"], game["quittable"]) for game in tracker.games()],
                [("g1", "steam", False)],
            )

            blocked = Backend.play_game(backend, "g1")
            self.assertEqual(blocked["status"], "error")
            self.assertIn("already running", blocked["message"])
            run.assert_called_once()

            tracker.set_external({})
            run.return_value.returncode = 3
            result = Backend.play_game(backend, "g1")
            self.assertEqual(result["status"], "error")
            self.assertIn("set to open its game links", result["message"])

            def handoff_then_fail(*_args, **_kwargs):
                tracker.set_external(running_external.detect(library, "me", {"620"}, []))
                return mock.Mock(returncode=3)

            run.side_effect = handoff_then_fail
            retried = Backend.play_game(backend, "g1")
            self.assertEqual((retried["status"], retried["via"]), ("ok", "steam"))
            self.assertEqual(backend._steam_launch_until, {})

    def test_runner_exit_refreshes_activity_after_delivering_stop(self):
        backend = Backend.__new__(Backend)
        events = mock.Mock()
        backend.gameStarted.connect(events.started)
        backend.gameStopped.connect(events.stopped)
        backend.refresh_games = events.refresh
        running_game = {"game_id": "g1", "via": "runner", "exit_code": 0}

        backend._on_running_game("started", running_game)
        backend._on_running_game("stopped", running_game)

        self.assertEqual(
            events.mock_calls,
            [
                mock.call.started(running_game),
                mock.call.stopped(running_game),
                mock.call.refresh(),
            ],
        )

    def test_second_launch_is_rejected_while_first_worker_is_handed_off(self):
        backend = Backend.__new__(Backend)
        backend._lock = Lock()
        backend._launching_games = set()
        backend._steam_launch_until = {}
        backend._async_requests = 0
        settled = Queue()
        backend.asyncResult.connect(settled.put)
        started = Event()
        release = Event()

        def handoff(_game_id, _expected_action, _expected_via, _expected_appid):
            started.set()
            if not release.wait(5):
                raise TimeoutError("The test did not release the first launch worker.")
            return {"status": "ok"}

        backend._play_game = mock.Mock(side_effect=handoff)
        backend._entries_of = mock.Mock(return_value=[])
        first = backend.play_game("g1")
        try:
            self.assertEqual(first["status"], "pending")
            self.assertTrue(started.wait(5))
            with mock.patch.object(
                play,
                "state",
                return_value={
                    "status": "ok",
                    "primary": {"action": "play", "via": "folder", "enabled": True},
                },
            ):
                pending_state = backend.get_play_state("g1")
                self.assertEqual(pending_state["status"], "pending")
                starting_state = settled.get(timeout=5)
            self.assertEqual(starting_state["request"], pending_state["request"])
            self.assertTrue(starting_state["primary"]["starting"])
            self.assertFalse(starting_state["primary"]["enabled"])

            second = backend.play_game("g1")
            self.assertEqual(second["status"], "pending")
            rejection = settled.get(timeout=5)
            self.assertEqual(rejection["request"], second["request"])
            self.assertEqual(rejection["status"], "error")
            self.assertIn("already in progress", rejection["message"])
        finally:
            release.set()

        self.assertEqual(settled.get(timeout=5), {"status": "ok", "request": first["request"]})
        backend._play_game.assert_called_once_with("g1", "", "", "")
        self.assertEqual(backend._launching_games, set())

    def test_folder_start_reserves_game_until_tracked_and_releases_on_failure(self):
        own = entry()
        variant = own["versions"][0]["variants"][0]
        launch = {"exe": "game.sh", "via": "native"}
        tracker = running.Tracker()
        entered, release = Event(), Event()
        children = []

        def start(*args):
            child = subprocess.Popen([sys.executable, "-c", "import sys; sys.stdin.read()"], stdin=subprocess.PIPE)
            children.append(child)
            if not entered.is_set():
                entered.set()
                self.assertTrue(release.wait(5))
            return child

        def request():
            return play._play_folder("g1", "Tiny Game", variant["path"], launch)

        with (
            mock.patch.object(play, "_own", return_value=own),
            mock.patch.object(play, "launch_of", return_value=(variant, launch)),
            mock.patch.object(folder_launch, "start", side_effect=OSError("spawn failed")) as spawn,
            mock.patch.object(games_db, "save_entry_and_sync_cache") as save,
            mock.patch.object(running, "TRACKER", tracker),
            ThreadPoolExecutor(max_workers=1) as pool,
        ):
            self.assertIn("spawn failed", request()["message"])
            spawn.side_effect = start
            first = pool.submit(request)
            try:
                self.assertTrue(entered.wait(5))
                self.assertFalse(tracker.is_running("g1"))
                self.assertEqual(request()["status"], "error")
                release.set()
                self.assertEqual(first.result(timeout=5)["status"], "ok")
                self.assertTrue(tracker.is_tracked("g1"))
                self.assertEqual(request()["status"], "error")
                self.assertEqual(len(children), 1)
                save.assert_called_once()
            finally:
                release.set()
                for child in children:
                    child.communicate(timeout=5)

    def test_folder_launch_stays_successful_when_activity_cannot_be_saved(self):
        own = entry()
        variant = own["versions"][0]["variants"][0]
        proc = mock.Mock()
        with (
            mock.patch.object(play, "_own", return_value=own),
            mock.patch.object(play, "launch_of", return_value=(variant, {"exe": "game.sh", "via": "native"})),
            mock.patch.object(folder_launch, "start", return_value=proc),
            mock.patch.object(games_db, "save_entry_and_sync_cache", side_effect=OSError("read-only")),
            mock.patch.object(running, "TRACKER") as tracker,
        ):
            result = play._play_folder("g1", "Tiny Game", variant["path"], {"exe": "game.sh", "via": "native"})

        self.assertEqual((result["status"], result["via"]), ("ok", "folder"))
        self.assertIn("Activity", result["activity_warning"])
        tracker.track.assert_called_once_with("g1", proc, "folder")

    def test_folder_launch_refuses_a_program_changed_since_readiness(self):
        own = entry()
        variant = own["versions"][0]["variants"][0]
        state = {
            "status": "ok",
            "primary": {
                "action": "play",
                "enabled": True,
                "via": "folder",
                "folder": variant["path"],
                "launch": {"exe": "game.sh", "via": "native"},
            },
        }
        with (
            mock.patch.object(play, "state", return_value=state),
            mock.patch.object(play, "_own", return_value=own),
            mock.patch.object(play, "launch_of", return_value=(variant, {"exe": "other.sh", "via": "native"})),
            mock.patch.object(folder_launch, "start") as start,
        ):
            result = play.play("g1", [own])
        self.assertEqual((result["status"], result["code"]), ("error", "game_launch_target_changed"))
        start.assert_not_called()

    def test_store_launcher_rejects_other_schemes(self):
        with mock.patch.object(desktop_open, "_open_desktop_target") as launch:
            self.assertFalse(desktop_open.open_store_uri("https://store.steampowered.com/app/620"))
            self.assertFalse(desktop_open.open_store_uri("file:///tmp/game"))
            self.assertFalse(desktop_open.open_store_uri("steam:///620"))
            launch.assert_not_called()

    def test_a_disabled_slot_does_not_start_anything(self):
        off = {"status": "ok", "primary": {"action": "install", "enabled": False, "reason": play.NO_INSTALL}}
        with mock.patch.object(play, "state", return_value=off):
            self.assertEqual(play.play("g1"), {"status": "error", "message": play.NO_INSTALL})


class InstallTest(TestCase):
    """Install hands the game to its store's own installer (mytop-project/tracker#630)."""

    def entries(self, ids=(), owned=()):
        e = entry(ids=ids)
        e["versions"] = []
        e["ownership"] = [{"platform": p} for p in owned]
        return [e]

    def test_the_store_it_is_owned_on_installs_it(self):
        with mock.patch("sys.platform", "win32"):
            self._owned_store()

    def _owned_store(self):
        primary = play.install_state(self.entries(ids=[("steam", "440"), ("gog", "1207658924")], owned=["gog"]))
        self.assertEqual((primary["enabled"], primary["via"]), (True, "gog"))
        self.assertEqual(primary["url"], "goggalaxy://openGameView/1207658924")
        primary = play.install_state(self.entries(ids=[("egs", "Fortnite")]))
        self.assertEqual(primary["url"], "com.epicgames.launcher://apps/Fortnite?action=install&silent=false")

    def test_without_a_store_it_stays_disabled_with_why(self):
        primary = play.install_state(self.entries(ids=[("f95", "1")]))
        self.assertEqual((primary["enabled"], primary["reason"]), (False, play.NO_INSTALL))

    def test_install_answers_the_stores_link(self):
        entries = self.entries(ids=[("steam", "440")])
        with (
            mock.patch.object(play.datadir, "list_all_entries", return_value=entries),
            mock.patch.object(play, "get_system_uuid", return_value="me"),
        ):
            self.assertEqual(
                play.play("g1"), {"status": "ok", "via": "steam", "url": "steam://install/440", "install": True}
            )

    def test_on_linux_gog_and_epic_say_what_works_instead(self):
        with mock.patch("sys.platform", "linux"):
            primary = play.install_state(self.entries(ids=[("gog", "1"), ("egs", "Fortnite")], owned=["gog"]))
            self.assertEqual((primary["enabled"], primary["reason"]), (False, play.NO_INSTALL_LINUX))
            primary = play.install_state(self.entries(ids=[("gog", "1"), ("steam", "440")], owned=["gog"]))
            self.assertEqual((primary["enabled"], primary["via"]), (True, "steam"))


REGISTRY = """"Registry"
{
\t"HKCU"
\t{
\t\t"Software"
\t\t{
\t\t\t"Valve"
\t\t\t{
\t\t\t\t"Steam"
\t\t\t\t{
\t\t\t\t\t"RunningAppID"\t\t"620"
\t\t\t\t\t"Apps"
\t\t\t\t\t{
\t\t\t\t\t\t"620"
\t\t\t\t\t\t{
\t\t\t\t\t\t\t"Running"\t\t"1"
\t\t\t\t\t\t}
\t\t\t\t\t\t"730"
\t\t\t\t\t\t{
\t\t\t\t\t\t\t"Running"\t\t"0"
\t\t\t\t\t\t}
\t\t\t\t\t\t"440"
\t\t\t\t\t\t{
\t\t\t\t\t\t\t"Running"\t\t"1"
\t\t\t\t\t\t}
\t\t\t\t\t}
\t\t\t\t}
\t\t\t}
\t\t}
\t}
}
"""


class SteamRunningTest(TestCase):
    def test_observer_keeps_steam_running_across_one_empty_sample(self):
        library = [{"game_id": "g1", "entries": [entry(ids=[("steam", "620")])]}]
        tracker = running.Tracker()
        observed = []
        tracker.subscribe(lambda kind, _info: observed.append(kind))
        steam = mock.Mock(side_effect=[{"620"}, set(), {"620"}, set(), set()])
        observer = running_external.Observer(lambda: library, "me", tracker, steam=steam, process_list=list)

        for _ in range(4):
            observer.poll()
            self.assertTrue(tracker.is_running("g1"))
            self.assertEqual(observed, ["started"])

        observer.poll()
        self.assertFalse(tracker.is_running("g1"))
        self.assertEqual(observed, ["started", "stopped"])

    def test_running_game_detection_matches_the_local_steam_launch_id(self):
        entries = [entry(system="other", ids=[("steam", "440")]), entry(ids=[("steam", "000620")])]
        library = [{"game_id": "g1", "entries": entries}]
        self.assertEqual(running_external.detect(library, "me", {"440"}, []), {})
        running = running_external.detect(library, "me", {"620"}, [])
        self.assertEqual((running["g1"]["via"], running["g1"]["quittable"]), ("steam", False))

    @skipIf(
        sys.platform == "win32",
        "The Flatpak Steam folders are a Linux layout; Windows picks its Steam folders at import",
    )
    def test_flatpak_steam_install_supports_play_and_running_detection(self):
        with (
            TemporaryDirectory() as folder,
            mock.patch.dict(os.environ, {"HOME": folder}),
            mock.patch.object(running_external.sys, "platform", "linux"),
        ):
            steam = Path(folder) / ".var/app/com.valvesoftware.Steam/.local/share/Steam"
            (steam / "steamapps").mkdir(parents=True)
            with mock.patch.object(play, "get_system_uuid", return_value="me"):
                state = play.state("g1", [entry(ids=[("steam", "620")])])
                self.assertEqual(
                    (state["primary"]["action"], state["primary"]["enabled"], state["primary"]["via"]),
                    ("play", True, "steam"),
                )
            registry = steam / "registry.vdf"
            registry.write_text(REGISTRY.replace('"440"', '"00440"'), encoding="utf-8")
            self.assertEqual(running_external.steam_running_apps(), {"620", "440"})
            registry.write_text("", encoding="utf-8")
            self.assertEqual(running_external.steam_running_apps(), set())
