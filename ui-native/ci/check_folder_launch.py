"""Exercise the real Pythia backend's Linux folder launch in an isolated library."""

import os
import subprocess
import sys
from pathlib import Path
from time import monotonic, sleep

from pythia import instance
from pythia.ipc import host, transport
from pythia.ipc.client import Client

from pythia.database.games import save_entry_and_sync_cache
from pythia.database.schema import syncdb
from pythia.identity import get_system_uuid
from pythia.ui.backend import Backend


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
            check_launch(client, game_id)
        if len(sys.argv) > 1:
            try:
                subprocess.run([sys.argv[1], "--probe-launch", game_id], check=True, timeout=45)
            finally:
                backend.quit_game(game_id)
    finally:
        server.stop()
    print("Pythia refreshed, launched, tracked and stopped the Linux folder fixture over its backend channel.")


def check_launch(client: Client, game_id: str) -> None:
    games = client.call("get_games")
    assert [card["id"] for card in games["games"]] == [game_id], games
    ready = client.call("get_play_state", [game_id])
    assert ready["status"] == "ok" and ready["primary"]["enabled"], ready

    try:
        launched = client.call("play_game", [game_id])
        assert launched["status"] == "ok" and launched["via"] == "folder", launched
        running = client.call("get_running_games")
        assert [game["game_id"] for game in running["games"]] == [game_id], running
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
            return
        sleep(0.1)
    raise AssertionError("The launched game did not clear from the running list and publish both lifecycle events.")


if __name__ == "__main__":
    main()
