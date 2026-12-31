"""Local console profile admission; does not touch real emulator or saves."""

import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from pythia.droidtop import saves


class ConsoleSaveProfileTest(unittest.TestCase):
    @unittest.skipUnless(sys.platform == "linux", "the battery save profile is native Linux only")
    def test_only_explicit_native_mgba_config_and_root(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d).resolve()
            cfg = path / "retroarch.cfg"
            cfg.write_text("fixture")
            root = path / "battery"
            root.mkdir()
            with (
                patch("pythia.retro.emulators.system_state", return_value={"chosen": "libretro:mgba", "ready": True}),
                patch("pythia.retro.emulators.retroarch_command", return_value=["/usr/bin/retroarch"]),
                patch("pythia.retro.emulators.retroarch_configs", return_value=[path]),
                patch("shutil.which", return_value="/usr/bin/retroarch"),
                patch("pythia.droidtop.saves.submodule") as native,
            ):
                native.return_value.configure_gba_profile.return_value = {
                    "name": "<base>/Demo.srm",
                    "max_bytes": 1048576,
                }
                with self.assertRaises(ValueError):
                    saves.configure_gba_profile("rom:gba/demo", str(cfg), str(root), False)
                with self.assertRaises(ValueError):
                    saves.configure_gba_profile("rom:snes/demo", str(cfg), str(root), True)
                with self.assertRaises(ValueError):
                    saves.configure_gba_profile("rom:gba/demo", str(path / "other.cfg"), str(root), True)
                native.assert_not_called()
                self.assertEqual(
                    saves.configure_gba_profile("rom:gba/demo", str(cfg), str(root), True)["name"], "<base>/Demo.srm"
                )
                native.return_value.configure_gba_profile.assert_called_once_with(
                    "rom:gba/demo", str(cfg), str(root), True
                )

    def test_other_platforms_are_refused(self):
        with patch("sys.platform", "win32"), patch("pythia.droidtop.saves.submodule") as native:
            with self.assertRaisesRegex(ValueError, "native Linux GBA only"):
                saves.configure_gba_profile("rom:gba/demo", "retroarch.cfg", "battery", True)
            native.assert_not_called()

    def test_flatpak_or_alternative_player_is_not_guessed(self):
        with (
            patch("pythia.retro.emulators.system_state", return_value={"chosen": "standalone:mgba", "ready": True}),
            patch(
                "pythia.retro.emulators.retroarch_command", return_value=["flatpak", "run", "org.libretro.RetroArch"]
            ),
            patch("shutil.which", return_value=None),
            patch("pythia.droidtop.saves.submodule") as native,
        ):
            with self.assertRaises(ValueError):
                saves.configure_gba_profile("rom:gba/demo", "/fixture/config", "/fixture/save", True)
            native.assert_not_called()


if __name__ == "__main__":
    unittest.main()
