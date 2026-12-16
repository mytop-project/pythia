"""Exercise library refresh and launch over an isolated Pythia backend channel."""

import io
import json
import os
import shutil
import subprocess
import sys
from pathlib import Path
from tempfile import TemporaryDirectory
from threading import Event
from time import monotonic, sleep
from types import SimpleNamespace
from unittest.mock import patch

# The backend caches its data paths when it is imported.
if __name__ == "__main__":
    fixture_directory = os.environ.get("PYTHIA_DATA_DIR")
    if not fixture_directory:
        sys.exit("PYTHIA_DATA_DIR must name a throwaway directory.")
    fixture_path = Path(fixture_directory).resolve()
    fixture_path.mkdir(parents=True, exist_ok=True)
    os.environ.setdefault("PYTHIA_DATADIR_OVERRIDE", str(fixture_path / "datadir"))

from pythia import instance  # noqa: E402
from pythia.database.games import save_entry_and_sync_cache  # noqa: E402
from pythia.database.schema import syncdb  # noqa: E402
from pythia.identity import get_system_uuid  # noqa: E402
from pythia.ipc import host, transport  # noqa: E402
from pythia.ipc.client import Client  # noqa: E402
from pythia.ipc.results import GetLaunchChoicesResult, GetPlayStateResult, PlayGameResult, answer_problems  # noqa: E402
from pythia.ui.backend import Backend  # noqa: E402


def folder_fixture() -> dict:
    syncdb()
    game_dir = Path(os.environ["PYTHIA_DATA_DIR"]) / "launch-fixture"
    game_dir.mkdir()
    executable = game_dir / "Fixture.sh"
    executable.write_text("#!/bin/sh\nsleep 30\n", encoding="utf-8")
    executable.chmod(0o700)
    game_id = "launch-fixture"
    return {
        "game_id": game_id,
        "system_uuid": get_system_uuid(),
        "canonical_name": "Launch fixture",
        "versions": [{"version": "1", "variants": [{"id": "launch-fixture-variant", "path": str(game_dir)}]}],
    }


def main() -> None:
    if sys.argv[1:2] == ["--steam-fixture"]:
        if len(sys.argv) > 3:
            sys.exit("Usage: check_folder_launch.py --steam-fixture [native-ui]")
        check_steam_fixture(sys.argv[2] if len(sys.argv) == 3 else None)
        return
    library_only = sys.argv[1:] == ["--library-only"]
    record = folder_fixture()
    if sys.argv[1:] == ["--seed-only"]:
        save_entry_and_sync_cache(record)
        return
    game_id = record["game_id"]
    address = transport.address()
    backend = Backend()
    server = host.start(backend, where=address)
    assert server is not None, "Pythia did not start its backend channel"
    try:
        with Client(instance.channel_key(), where=address) as client:
            assert client.hello["status"] == "ok", client.hello
            initial = client.call("get_games")
            assert initial["status"] == "ok" and initial["games"] == [], initial
            save_entry_and_sync_cache(record)
            cached = client.call("get_games")
            assert cached["status"] == "ok" and cached["games"] == [], cached
            refreshed = client.call("reload_games")
            assert refreshed["status"] == "ok" and [card["id"] for card in refreshed["games"]] == [game_id], refreshed
            assert refreshed["version"] != initial["version"], refreshed
            stale = client.call("get_games", [initial["version"]])
            assert stale["status"] == "ok" and stale["unchanged"] is False, stale
            assert stale["version"] == refreshed["version"] and stale["games"] == refreshed["games"], stale
            check_rename(client, game_id, refreshed["version"])
            if library_only:
                print("Pythia verified offline library refresh and versioned reads over IPC.")
                return
            check_screensaver_preferences(client)
            check_theme_catalog(client)
            check_collection_management(client, game_id)
            check_run_with(client, game_id)
            check_launch(client, game_id)
            for exit_code in (0, 7):
                check_immediate_exit(client, game_id, exit_code)
            check_external_launch(client, game_id)
        if len(sys.argv) > 1:
            try:
                subprocess.run([sys.argv[1], "--probe-launch", game_id], check=True, timeout=45)
            finally:
                backend.quit_game(game_id)
    finally:
        server.stop()
    print("Pythia verified library refresh, folder launch, and internal and external game lifecycle over IPC.")


def check_rename(client: Client, game_id: str, previous_version: str) -> None:
    title = "Renamed launch fixture"
    empty = client.call("rename_game", [game_id, "   "])
    assert empty["status"] == "error", empty
    renamed = client.call("rename_game", [game_id, f" {title} "])
    assert renamed["status"] == "ok", renamed

    library = client.call("get_games", [previous_version])
    assert library["status"] == "ok" and library["version"] != previous_version, library
    assert library["unchanged"] is False, library
    assert [(card["id"], card["title"]) for card in library["games"]] == [(game_id, title)], library
    current = client.call("get_games", [library["version"]])
    assert current["status"] == "ok" and current["unchanged"] is True and current["games"] == [], current
    assert current["version"] == library["version"], current

    detail = client.call("get_game_detail", [game_id])
    assert detail["status"] == "ok" and detail["fields"]["title"] == title, detail
    assert any(event["type"] == "renamed" for event in detail["fields"]["timeline_events"]), detail


def check_screensaver_preferences(client: Client) -> None:
    from pythia import settings
    from pythia.util.settings import SettingsIO

    path = str(Path(os.environ["PYTHIA_DATA_DIR"]) / "screensaver-test.conf")
    config = SettingsIO(path)
    expected = {"content": "SCREENSHOTS", "dim": True, "show_name": False}
    with patch.multiple(settings, sio=config, read_setting=config.read_setting, write_setting=config.write_setting):
        defaults = client.call("get_ui_config")
        assert defaults["status"] == "ok" and defaults["gaming_screensaver"] == "OFF", defaults
        delay = client.call("set_gaming_screensaver", ["AFTER_5"])
        assert delay["status"] == "ok", delay
        appearance = client.call("set_gaming_screensaver_look", ["SCREENSHOTS", True, False])
        assert appearance["status"] == "ok", appearance

        invalid_delay = client.call("set_gaming_screensaver", ["AFTER_99"])
        invalid_appearance = client.call("set_gaming_screensaver_look", ["UNKNOWN", False, True])
        assert invalid_delay["status"] == "error", invalid_delay
        assert invalid_appearance["status"] == "error", invalid_appearance

        loaded = client.call("get_ui_config")
        assert loaded["status"] == "ok" and loaded["gaming_screensaver"] == "AFTER_5", loaded
        assert json.loads(loaded["gaming_screensaver_look"]) == expected, loaded
        disk = SettingsIO(path)
        assert disk.read_setting("gaming_screensaver") == "AFTER_5"
        assert json.loads(disk.read_setting("gaming_screensaver_look")) == expected


def check_theme_catalog(client: Client) -> None:
    from pythia import gaming_theme_catalog

    catalog = {
        "themes": [
            {
                "name": "Catalog fixture",
                "reponame": "fixture",
                "url": "https://example.org/theme.git",
                "screenshots": [{"image": "fixture.jpg"}],
            }
        ]
    }
    payload = json.dumps(catalog).encode("utf-8")
    image = b"\xff\xd8\xfffixture"

    def open_catalog_asset(url, **_kwargs):
        assert url.endswith(("/themes.json", "/fixture.jpg")), url
        return io.BytesIO(image if url.endswith("/fixture.jpg") else payload)

    def clone_theme(command, **_kwargs):
        checkout = Path(command[-1])
        checkout.mkdir()
        (checkout / "theme.xml").write_text("<theme/>", encoding="utf-8")

    with (
        patch.object(gaming_theme_catalog, "urlopen", side_effect=open_catalog_asset) as request,
        patch.object(gaming_theme_catalog.subprocess, "run", side_effect=clone_theme),
    ):
        listed = client.call("get_gaming_theme_catalog")
        assert listed["status"] == "ok" and listed["themes"][0]["installed_path"] is None, listed
        preview = client.call("get_gaming_theme_preview", ["fixture"])
        assert preview["status"] == "ok" and Path(preview["path"]).read_bytes() == image, preview
        cached = client.call("get_gaming_theme_preview", ["fixture"])
        assert cached["status"] == "ok" and cached["path"] == preview["path"], cached
        assert client.call("get_gaming_theme_preview", ["missing"])["status"] == "unavailable"
        installed = client.call("install_gaming_theme", ["fixture"])
        assert installed["status"] == "ok" and Path(installed["path"]).is_file(), installed
        listed_again = client.call("get_gaming_theme_catalog")
        assert listed_again["themes"][0]["installed_path"] == installed["path"], listed_again
        assert request.call_count == 2, request.call_args_list

    saved = client.call("set_gaming_theme_file", [installed["path"]])
    assert saved["status"] == "ok", saved
    assert client.call("get_ui_config")["gaming_theme_file"] == installed["path"]
    cleared = client.call("set_gaming_theme_file", [""])
    assert cleared["status"] == "ok" and client.call("get_ui_config")["gaming_theme_file"] == "", cleared


def check_collection_management(client: Client, game_id: str) -> None:
    empty = client.call("create_collection", ["Empty collection"])
    assert empty["status"] == "ok" and empty["collection"]["game_ids"] == [], empty
    created = client.call("create_collection_with_game", ["Launch collection", game_id])
    assert created["status"] == "ok" and created["collection"]["game_ids"] == [game_id], created
    collection_id = created["collection"]["id"]

    refused = client.call("rename_collection", [collection_id, "empty collection"])
    assert refused["status"] == "error" and refused["code"] == "name-taken", refused
    renamed = client.call("rename_collection", [collection_id, "Renamed collection"])
    assert renamed["status"] == "ok" and renamed["collection"]["name"] == "Renamed collection", renamed

    listed = client.call("get_collections")
    assert listed["status"] == "ok", listed
    edited = next(collection for collection in listed["collections"] if collection["id"] == collection_id)
    assert edited["name"] == "Renamed collection" and edited["game_ids"] == [game_id], edited
    for identifier in (collection_id, empty["collection"]["id"]):
        deleted = client.call("delete_collection", [identifier])
        assert deleted["status"] == "ok" and deleted["deleted"], deleted

    listed = client.call("get_collections")
    assert listed["status"] == "ok" and listed["collections"] == [], listed
    games = client.call("get_games")
    assert games["status"] == "ok" and [card["id"] for card in games["games"]] == [game_id], games


def check_run_with(client: Client, game_id: str) -> None:
    program = {"exe": "Fixture.sh", "via": "native"}
    original = client.call("get_launch_choices", [game_id])
    assert original["status"] == "ok" and not original["chose"], original
    assert not (problems := answer_problems(original, GetLaunchChoicesResult)), problems
    assert "native" in original["vias"] and any(
        candidate["exe"] == program["exe"] and candidate["kind"] == "linux" for candidate in original["candidates"]
    ), original

    selection = {"game_id": game_id, **program, "expected_folder": original["folder"]}
    stale = client.call("set_launch", {**selection, "expected_folder": original["folder"] + "-stale"})
    assert stale["status"] == "error" and stale["code"] == "launch_folder_changed", stale
    unchanged = client.call("get_launch_choices", [game_id])
    assert unchanged["status"] == "ok" and not unchanged["chose"] and unchanged["current"] == original["current"], (
        unchanged
    )

    saved = client.call("set_launch", selection)
    assert saved["status"] == "ok", saved
    try:
        selected = client.call("get_launch_choices", [game_id])
        assert selected["status"] == "ok" and selected["chose"] and selected["current"] == program, selected
        assert not (problems := answer_problems(selected, GetLaunchChoicesResult)), problems
        state = client.call("get_play_state", [game_id])
        assert state["status"] == "ok" and state["primary"]["launch"] == program, state
        assert not (problems := answer_problems(state, GetPlayStateResult)), problems
    finally:
        automatic = client.call("set_launch", [game_id, "", "native", original["folder"]])
        assert automatic["status"] == "ok", automatic

    reset = client.call("get_launch_choices", [game_id])
    assert reset["status"] == "ok" and not reset["chose"], reset
    assert reset["current"] == original["current"], reset


def check_launch(client: Client, game_id: str) -> None:
    games = client.call("get_games")
    assert [card["id"] for card in games["games"]] == [game_id], games
    detail_before = client.call("get_game_detail", [game_id])
    assert detail_before["status"] == "ok", detail_before
    ready = client.call("get_play_state", [game_id])
    assert ready["status"] == "ok" and ready["primary"]["enabled"], ready
    stale_install = client.call("play_game", [game_id, "install"])
    assert stale_install["status"] == "error" and stale_install["code"] == "game_action_changed", stale_install
    assert not client.call("get_running_games")["games"], stale_install

    try:
        launched = client.call("play_game", [game_id, "play"])
        assert launched["status"] == "ok" and launched["via"] == "folder", launched
        assert not (problems := answer_problems(launched, PlayGameResult)), problems
        running = client.call("get_running_games")
        assert [game["game_id"] for game in running["games"]] == [game_id], running
        playing = client.call("get_play_state", [game_id])
        assert playing["status"] == "ok" and not playing["primary"]["enabled"], playing
        assert playing["primary"]["running"] is True, playing
        duplicate = client.call("play_game", [game_id])
        assert duplicate["status"] == "error" and "already running" in duplicate["message"], duplicate
    finally:
        quit_result = client.call("quit_game", [game_id])
    assert quit_result["status"] == "ok", quit_result

    deadline = monotonic() + 10
    while monotonic() < deadline:
        running = client.call("get_running_games")
        assert running["status"] == "ok", running
        events = {
            event["event"]
            for event in client.events
            if event["event"] in {"gameStarted", "gameStopped"} and event["args"][0]["game_id"] == game_id
        }
        if not running["games"] and events == {"gameStarted", "gameStopped"}:
            ready_again = client.call("get_play_state", [game_id])
            assert ready_again["status"] == "ok" and ready_again["primary"]["enabled"], ready_again
            detail_after = client.call("get_game_detail", [game_id])
            assert detail_after["status"] == "ok", detail_after
            activity = detail_after["fields"]
            assert activity["playcount"] == detail_before["fields"]["playcount"] + 1, activity
            assert activity["last_played"] and activity["last_played"] >= (
                detail_before["fields"]["last_played"] or 0
            ), activity
            refreshed = client.call("get_games", [games["version"]])
            assert refreshed["status"] == "ok" and refreshed["unchanged"] is False, refreshed
            assert refreshed["games"][0]["last_played"] == activity["last_played"], refreshed
            return
        sleep(0.1)
    raise AssertionError("The launched game did not clear from the running list and publish both lifecycle events.")


def check_immediate_exit(client: Client, game_id: str, exit_code: int) -> None:
    executable = Path(os.environ["PYTHIA_DATA_DIR"]) / game_id / "Fixture.sh"
    original = executable.read_bytes()
    first_event = len(client.events)
    try:
        executable.write_text(f"#!/bin/sh\nexit {exit_code}\n", encoding="utf-8")
        launched = client.call("play_game", [game_id])
        assert launched["status"] == "ok" and launched["via"] == "folder", launched
        deadline = monotonic() + 12
        while monotonic() < deadline:
            state = client.call("get_play_state", [game_id])
            assert state["status"] == "ok", state
            events = [
                event
                for event in client.events[first_event:]
                if event["event"] in {"gameStarted", "gameStopped"} and event["args"][0]["game_id"] == game_id
            ]
            if any(event["event"] == "gameStopped" for event in events):
                assert [event["event"] for event in events] == ["gameStarted", "gameStopped"], events
                started, stopped = (event["args"][0] for event in events)
                assert started["via"] == stopped["via"] == "folder", events
                assert started["pid"] is not None and started["pid"] == stopped["pid"], events
                assert started["started_at"] is not None and started["started_at"] == stopped["started_at"], events
                assert stopped["exit_code"] == exit_code, events
                primary = state["primary"]
                if primary["enabled"]:
                    assert primary["action"] == "play", primary
                    return
            sleep(0.1)
        raise AssertionError(
            f"Folder game exiting with code {exit_code} did not publish its stop event and restore Play."
        )
    finally:
        executable.write_bytes(original)


def check_external_launch(client: Client, game_id: str) -> None:
    sleep_binary = shutil.which("sleep")
    assert sleep_binary is not None, "The Linux fixture needs sleep"
    # Use a native executable in the installed folder so /proc reports its real location.
    executable = Path(os.environ["PYTHIA_DATA_DIR"]) / game_id / "ExternalFixture"
    shutil.copy2(sleep_binary, executable)
    try:
        for quit_from_backend in (False, True):
            first_event = len(client.events)
            with subprocess.Popen([executable, "45"], start_new_session=True) as game:
                try:
                    await_external_state(client, game_id, game.pid, "gameStarted", first_event)
                    first_event = len(client.events)
                    if quit_from_backend:
                        answer = client.call("quit_game", [game_id])
                        assert answer["status"] == "ok" and answer["asked"], answer
                    else:
                        game.terminate()
                    assert game.wait(timeout=5) < 0, "The fixture should exit in response to a signal"
                    await_external_state(client, game_id, game.pid, "gameStopped", first_event)
                finally:
                    if game.poll() is None:
                        game.kill()
                        game.wait(timeout=5)
    finally:
        executable.unlink()


def await_external_state(client: Client, game_id: str, pid: int, event_name: str, first_event: int) -> None:
    deadline = monotonic() + 12
    while monotonic() < deadline:
        answer = client.call("get_running_games")
        assert answer["status"] == "ok", answer
        game = next((item for item in answer["games"] if item["game_id"] == game_id), None)
        observed = any(
            event["event"] == event_name and event["args"][0]["game_id"] == game_id
            for event in client.events[first_event:]
        )
        if observed:
            if event_name == "gameStopped" and game is None:
                return
            if event_name == "gameStarted" and game is not None:
                assert (game["via"], game["pid"], game["quittable"]) == ("process", pid, True), game
                return
        sleep(0.1)
    raise AssertionError(f"Did not observe {event_name} and the matching process state for {game_id}.")


def check_steam_fixture(native_ui: str | None = None) -> None:
    """Mock only the Steam environment and desktop handoff, keeping the observer and IPC live."""
    from pythia import droidtop, running_external, store_installs
    from pythia.util import desktop_open
    from pythia.util.steam import config
    from pythia.util.steam.vdfutils import to_vdf

    syncdb()
    game_id = "steam-fixture"
    steam = Path(os.environ["PYTHIA_DATA_DIR"]) / game_id
    apps = steam / "steamapps"
    apps.mkdir(parents=True)
    registry = steam / "registry.vdf"
    registry.write_text("", encoding="utf-8")
    empty_registry = steam / "empty-registry.vdf"
    empty_registry.touch()
    running_state = to_vdf({"Registry": {"HKCU": {"Software": {"Valve": {"Steam": {"RunningAppID": "620"}}}}}})
    scanner_release = Event()
    sample_empty = Event()
    sampled_empty = Event()
    next_sample = Event()

    def registry_files():
        if sample_empty.is_set():
            sample_empty.clear()
            sampled_empty.set()
            return [empty_registry]
        if sampled_empty.is_set():
            next_sample.set()
        return [registry]

    def scan_installs(**_):
        assert scanner_release.wait(10), "The fixture did not release the store scan."
        return {
            "games": [
                {
                    "base": str(apps),
                    "game": {
                        "key": "steam:000620",
                        "title": "Steam IPC fixture",
                        "install": {"installed": True, "launcher": "steam"},
                    },
                }
            ]
        }

    scanner = SimpleNamespace(scan_with=scan_installs)
    address = transport.address()
    with (
        patch.object(config, "STEAM_DATA_DIRS", (str(steam),)),
        patch.object(droidtop, "available", return_value=True),
        patch.object(store_installs, "submodule", return_value=scanner),
        patch.object(running_external, "_steam_registry_files", side_effect=registry_files),
        patch.object(desktop_open, "open_store_uri", side_effect=[False, True]) as handoff,
    ):
        server = host.start(Backend(), where=address)
        assert server is not None, "Pythia did not start its backend channel"
        try:
            with Client(instance.channel_key(), where=address) as client:
                save_entry_and_sync_cache(
                    {
                        "game_id": game_id,
                        "system_uuid": get_system_uuid(),
                        "canonical_name": "Steam IPC fixture",
                        "ownership": [{"platform": "steam"}],
                        "versions": [
                            {
                                "version": "1",
                                "variants": [
                                    {
                                        "id": "steam-variant",
                                        "path": str(apps),
                                        # Simulate a provider total of 150 minutes without local play history.
                                        "playtime": 2.5,
                                        "detected_at": "2026-12-01T00:00:00Z",
                                    }
                                ],
                            }
                        ],
                    }
                )
                refreshed = client.call("reload_games")
                assert [card["id"] for card in refreshed["games"]] == [game_id], refreshed
                assert not refreshed["games"][0]["stores"], refreshed
                scan = client.call("start_store_scan")
                assert scan["status"] == "ok", scan
                job_id = scan["job"]
                try:
                    jobs = client.call("get_jobs")
                    assert jobs["status"] == "ok", jobs
                    running_job = next((job for job in jobs["jobs"] if job["id"] == job_id), None)
                    assert running_job is not None and running_job["state"] == "running", jobs
                    assert isinstance(running_job["log"], list), running_job
                finally:
                    scanner_release.set()
                await_store_scan(client, job_id)
                # The native library refreshes using the version of its currently displayed cards.
                linked = client.call("get_games", {"since_version": refreshed["version"]})
                assert linked["status"] == "ok" and linked["unchanged"] is False, linked
                assert linked["version"] != refreshed["version"], linked
                assert [(card["id"], card["stores"]) for card in linked["games"]] == [(game_id, ["steam"])], linked
                linked_card = linked["games"][0]
                assert linked_card["playtime_hours"] == 2.5 and linked_card["added"], linked_card
                assert linked_card["last_played"] is None and linked_card["playcount"] == 0, linked_card
                detail = client.call("get_game_detail", {"game_id": game_id})
                assert detail["status"] == "ok" and detail["fields"]["ownership"] == ["steam"], detail
                cached = client.call("get_games", {"since_version": linked["version"]})
                assert cached["status"] == "ok" and cached["unchanged"] is True, cached
                assert cached["version"] == linked["version"] and cached["games"] == [], cached
                ready = client.call("get_play_state", [game_id])
                assert ready["primary"]["appid"] == "620" and ready["primary"]["enabled"], ready
                play_request = {
                    "game_id": game_id,
                    "expected_action": "play",
                    "expected_via": "steam",
                    "expected_appid": "620",
                }
                for target in (
                    {"game_id": game_id, "expected_action": "play", "expected_via": "folder"},
                    {**play_request, "expected_appid": "440"},
                ):
                    stale = client.call("play_game", target)
                    assert stale["status"] == "error" and stale["code"] == "game_launch_target_changed", stale
                incomplete = client.call("play_game", {"game_id": game_id, "expected_appid": "440"})
                assert incomplete["status"] == "error" and incomplete["code"] == "bad_args", incomplete
                handoff.assert_not_called()
                refused = client.call("play_game", [game_id])
                assert refused["status"] == "error" and "Steam did not open" in refused["message"], refused
                assert refused["code"] == "store_handoff_failed", refused
                assert client.call("get_running_games")["games"] == []

                # A failed desktop handoff must release the per-game request guard.
                launched = client.call("play_game", play_request)
                assert launched["via"] == "steam" and launched["url"] == "steam://rungameid/620", launched
                starting = client.call("get_play_state", [game_id])["primary"]
                assert starting["starting"] is True and starting["enabled"] is False, starting
                duplicate = client.call("play_game", [game_id])
                assert duplicate["status"] == "error" and "Steam is still starting" in duplicate["message"], duplicate
                assert [call.args for call in handoff.call_args_list] == [("steam://rungameid/620",)] * 2
                assert client.call("get_running_games")["games"] == []
                starting_card = client.call("get_games")["games"][0]
                assert starting_card["last_played"] is None and starting_card["playcount"] == 0, starting_card

                registry.write_text(running_state, encoding="utf-8")
                await_steam_state(client, game_id, running=True)
                await_steam_activity(client, game_id, linked["version"])
                active = client.call("get_play_state", [game_id])["primary"]
                assert active["enabled"] is False and not active.get("starting"), active
                refused = client.call("play_game", [game_id])
                assert refused["status"] == "error" and "already running" in refused["message"], refused
                assert handoff.call_count == 2
                quit_reply = client.call("quit_game", [game_id])
                assert quit_reply["status"] == "unavailable" and "Steam" in quit_reply["message"], quit_reply
                assert [item["game_id"] for item in client.call("get_running_games")["games"]] == [game_id]

                first_new_event = len(client.events)
                sample_empty.set()
                assert next_sample.wait(12), "The observer did not complete the one empty registry sample."
                active = client.call("get_play_state", [game_id])["primary"]
                assert active["running"] and not active["enabled"], active
                assert not any(
                    event["event"] == "gameStopped" and event["args"][0]["game_id"] == game_id
                    for event in client.events[first_new_event:]
                ), client.events[first_new_event:]

                registry.write_text("", encoding="utf-8")
                await_steam_state(client, game_id, running=False)
                ready_again = client.call("get_play_state", [game_id])["primary"]
                assert ready_again["enabled"] and not ready_again.get("starting"), ready_again
                returned = client.call("get_games")["games"][0]
                assert returned["id"] == game_id and returned["playcount"] == 1, returned
                assert returned["last_played"] > 0 and returned["playtime_hours"] == 2.5, returned

                if native_ui is not None:

                    def start_from_native(uri: str) -> bool:
                        assert uri == "steam://rungameid/620", uri
                        registry.write_text(running_state, encoding="utf-8")
                        return True

                    handoff.side_effect = start_from_native
                    first_new_event = len(client.events)
                    with TemporaryDirectory(prefix="pythia-steam-probe-") as logs:
                        output = Path(logs) / "stdout.log"
                        with (
                            output.open("wb") as log,
                            subprocess.Popen(
                                ["stdbuf", "-oL", native_ui, "--probe-launch", game_id, "--steam-until-exit"],
                                stdout=log,
                            ) as probe,
                        ):
                            try:
                                await_steam_state(client, game_id, running=True, from_event=first_new_event)
                                wait_for_probe_start(probe, output)
                                registry.write_text("", encoding="utf-8")
                                assert probe.wait(timeout=15) == 0, output.read_text(encoding="utf-8")
                                assert (
                                    f"Steam app 620 for game {game_id} exited and Play is available"
                                    in output.read_text(encoding="utf-8")
                                )
                            finally:
                                registry.write_text("", encoding="utf-8")
                                if probe.poll() is None:
                                    probe.kill()
                                    probe.wait(timeout=5)
                    assert handoff.call_count == 3
                    await_steam_state(client, game_id, running=False, from_event=first_new_event)

                handoff.reset_mock(side_effect=True)
                handoff.return_value = True
                check_steam_install(client)
                assert [call.args for call in handoff.call_args_list] == [("steam://install/440",)] * 2
        finally:
            running_external.stop()
            server.stop()
    print("Pythia verified Steam play, start/stop and separate installation handoffs over its backend channel.")


def wait_for_probe_start(probe: subprocess.Popen, output: Path) -> None:
    deadline = monotonic() + 15
    while monotonic() < deadline and probe.poll() is None:
        if "Exit the game to finish the check." in output.read_text(encoding="utf-8"):
            return
        sleep(0.1)
    raise AssertionError(f"Steam probe did not acknowledge game start: {output.read_text(encoding='utf-8')}")


def check_steam_install(client: Client) -> None:
    game_id = "steam-install-fixture"
    save_entry_and_sync_cache(
        {
            "game_id": game_id,
            "system_uuid": get_system_uuid(),
            "canonical_name": "Uninstalled Steam IPC fixture",
            "platform_ids": [{"platform": "steam", "id": "440"}],
            "ownership": [{"platform": "steam"}],
            "versions": [],
        }
    )
    assert client.call("reload_games")["status"] == "ok"
    stale_play = client.call("play_game", [game_id, "play"])
    assert stale_play["status"] == "error" and stale_play["code"] == "game_action_changed", stale_play
    install_request = {
        "game_id": game_id,
        "expected_action": "install",
        "expected_via": "steam",
        "expected_appid": "440",
    }
    stale_install = client.call("play_game", {**install_request, "expected_appid": "620"})
    assert stale_install["status"] == "error" and stale_install["code"] == "game_launch_target_changed", stale_install
    # Installation neither enters the start guard nor creates a running record.
    for _ in range(2):
        state = client.call("get_play_state", [game_id])
        assert state["status"] == "ok", state
        primary = state["primary"]
        assert primary["action"] == "install" and primary["enabled"] and not primary.get("starting"), primary
        assert primary["appid"] == install_request["expected_appid"], primary
        install = client.call("play_game", install_request)
        assert install["status"] == "ok" and install["install"] is True and install["via"] == "steam", install
        assert not (problems := answer_problems(install, PlayGameResult)), problems
        running = client.call("get_running_games")
        assert running["status"] == "ok" and not running["games"], running


def await_store_scan(client: Client, job_id: str) -> None:
    deadline = monotonic() + 12
    while monotonic() < deadline:
        answer = client.call("get_jobs")
        assert answer["status"] == "ok", answer
        job = next((item for item in answer["jobs"] if item["id"] == job_id), None)
        if job is not None and job["state"] != "running":
            assert job["state"] == "done" and "1 existing store links updated" in job["summary"], job
            assert isinstance(job["log"], list), job
            return
        sleep(0.1)
    raise AssertionError(f"Store scan job {job_id} did not finish.")


def await_steam_activity(client: Client, game_id: str, before_version: str) -> None:
    deadline = monotonic() + 12
    while monotonic() < deadline:
        answer = client.call("get_games", {"since_version": before_version})
        assert answer["status"] == "ok", answer
        if not answer["unchanged"]:
            card = next(card for card in answer["games"] if card["id"] == game_id)
            assert card["playcount"] == 1 and card["last_played"] > 0, card
            return
        sleep(0.1)
    raise AssertionError(f"Steam start did not update the displayed Activity for {game_id}.")


def await_steam_state(client: Client, game_id: str, *, running: bool, from_event: int = 0) -> None:
    event_name = "gameStarted" if running else "gameStopped"
    deadline = monotonic() + 12
    while monotonic() < deadline:
        answer = client.call("get_running_games")
        assert answer["status"] == "ok", answer
        games = [game for game in answer["games"] if game["game_id"] == game_id]
        observed = any(
            event["event"] == event_name and event["args"][0]["game_id"] == game_id
            for event in client.events[from_event:]
        )
        if observed and bool(games) == running:
            if running:
                assert len(games) == 1 and games[0]["via"] == "steam" and not games[0]["quittable"], games
            return
        sleep(0.1)
    raise AssertionError(f"Did not observe {event_name} and the corresponding Steam running state for {game_id}.")


if __name__ == "__main__":
    main()
