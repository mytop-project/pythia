"""Exercise the real Pythia backend's Linux folder launch in an isolated library."""

import os
from pathlib import Path
from queue import Queue

from pythia.database.games import save_entry_and_sync_cache
from pythia.database.schema import syncdb
from pythia.identity import get_system_uuid
from pythia.ui.backend import Backend


def main() -> None:
    syncdb()
    game_dir = Path(os.environ["PYTHIA_DATA_DIR"]) / "launch-fixture"
    game_dir.mkdir()
    executable = game_dir / "Fixture.sh"
    executable.write_text("#!/bin/sh\nsleep 30\n", encoding="utf-8")
    executable.chmod(0o700)
    game_id = "launch-fixture"
    save_entry_and_sync_cache(
        {
            "game_id": game_id,
            "system_uuid": get_system_uuid(),
            "canonical_name": "Launch fixture",
            "versions": [{"version": "1", "variants": [{"id": "launch-fixture-variant", "path": str(game_dir)}]}],
        }
    )
    backend = Backend()
    answers: Queue = Queue()
    started: Queue = Queue()
    stopped: Queue = Queue()
    backend.asyncResult.connect(answers.put)
    backend.gameStarted.connect(started.put)
    backend.gameStopped.connect(stopped.put)

    assert [card["id"] for card in backend.get_games()["games"]] == [game_id]
    pending = backend.get_play_state(game_id)
    ready = answers.get(timeout=5)
    assert ready["request"] == pending["request"] and ready["primary"]["enabled"], ready

    try:
        launched = backend.play_game(game_id)
        assert launched["status"] == "ok" and launched["via"] == "folder", launched
        assert started.get(timeout=5)["game_id"] == game_id
        assert [game["game_id"] for game in backend.get_running_games()["games"]] == [game_id]
    finally:
        quit_result = backend.quit_game(game_id)
    assert quit_result["status"] == "ok", quit_result
    assert stopped.get(timeout=10)["game_id"] == game_id
    assert not backend.get_running_games()["games"]
    print("Pythia discovered, launched, tracked and stopped the Linux folder fixture.")


if __name__ == "__main__":
    main()
