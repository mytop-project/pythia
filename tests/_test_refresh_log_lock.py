"""The populated library's real backend startup must not block on its own UI log."""

import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


class RefreshLogLockTests(unittest.TestCase):
    def test_missing_platform_data_can_be_logged_during_populated_library_refresh(self):
        root = Path(__file__).resolve().parents[1]
        script = """
import os
from pathlib import Path
from pythia import platform_systems
from pythia.database.games import save_entry_and_sync_cache
from pythia.database.schema import syncdb
from pythia.identity import get_system_uuid
from pythia.ui.backend import Backend
root = Path(os.environ['PYTHIA_DATA_DIR'])
root.mkdir(parents=True, exist_ok=True)
platform_systems.PINNED = root / 'missing-platform-database.json'
syncdb()
game = root / 'fixture-game'
game.mkdir()
save_entry_and_sync_cache({
    'game_id': 'refresh-lock-fixture', 'system_uuid': get_system_uuid(),
    'canonical_name': 'Synthetic refresh',
    'versions': [{'version': '1', 'variants': [{'id': 'fixture-variant', 'path': str(game)}]}],
})
backend = Backend()
assert backend.get_games()['games'][0]['id'] == 'refresh-lock-fixture'
assert any('No droidtop-platforms data' in row['message'] for row in backend._ui_log)
print('ready', flush=True)
"""
        with tempfile.TemporaryDirectory(prefix="pythia-refresh-lock-") as tmp:
            env = {
                **os.environ,
                "HOME": tmp,
                "PYTHIA_DATA_DIR": tmp,
                "PYTHIA_DATADIR_OVERRIDE": f"{tmp}/data",
                "XDG_CONFIG_HOME": f"{tmp}/config",
                "XDG_RUNTIME_DIR": tmp,
                "PYTHONPATH": str(root),
            }
            result = subprocess.run(  # noqa: S603 - exact local Python and fixture-only script above
                [sys.executable, "-c", script],
                env=env,
                cwd=root,
                capture_output=True,
                text=True,
                timeout=20,
                check=False,
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("ready", result.stdout)
