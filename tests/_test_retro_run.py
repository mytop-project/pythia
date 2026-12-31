"""Running retro games (pythia.retro; tracker #1002, Design B): BIOS status, the ways each system can run and the
one chosen, and Play for a ROM game. Temp folders, a systems list of the test's own and mocked programs: nothing
is installed, downloaded or started."""

import json
import os
import shutil
import tempfile
from pathlib import Path
from unittest import TestCase, mock

from pythia import datadir, platform_systems, play, running, settings
from pythia.database import schema
from pythia.identity import get_system_uuid, set_setting
from pythia.retro import bios, emulators
from pythia.util.test_config import setup_test_environment

setup_test_environment()

SYSTEMS = platform_systems.Systems(
    [
        {
            "id": "snes",
            "name": "Nintendo SNES",
            "aliases": ["Super Nintendo Entertainment System"],
            "extensions": ["sfc", "zip"],
            "retroArchCore": "snes9x",
        },
        {"id": "arcade", "name": "Arcade", "extensions": ["zip"]},
        {"id": "pc", "name": "PC", "extensions": ["exe"]},
    ]
)
SNES9X = {"runner": "snes9x", "name": "Snes9x", "systems": ["snes"], "executable": None, "flatpak": "com.snes9x.Snes9x"}
MAME = {"runner": "mame", "name": "MAME", "systems": ["arcade"], "executable": None, "flatpak": None}


def md5(data: bytes) -> str:
    import hashlib  # noqa: PLC0415

    return hashlib.md5(data).hexdigest()  # noqa: S324


class BiosTest(TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root, True)
        self.system = self.root / "retroarch" / "system"
        patch = mock.patch.object(emulators, "retroarch_system_dirs", lambda: [str(self.system)])
        patch.start()
        self.addCleanup(patch.stop)
        self.database = {
            "psx": {
                "name": "PlayStation",
                "files": [
                    {"file": "bios/scph5501.bin", "md5": [md5(b"good")]},
                    {"file": "bios/scph7001.bin", "md5": [md5(b"good")]},
                    {"file": "bios/scph1001.bin", "md5": [md5(b"good")]},
                ],
            },
            "dreamcast": {"name": "Dreamcast", "files": [{"file": "bios/dc/dc_boot.bin", "md5": []}]},
        }

    def write(self, folder: Path, rel: str, data: bytes) -> None:
        (folder / rel).parent.mkdir(parents=True, exist_ok=True)
        (folder / rel).write_bytes(data)

    def test_each_file_says_whether_it_is_here_and_matches(self):
        self.write(self.system, "scph5501.bin", b"good")
        self.write(self.system, "scph7001.bin", b"bad")
        self.write(self.system, "dc/dc_boot.bin", b"anything")
        answer = bios.status("", database=self.database)
        systems = {s["id"]: s for s in answer["systems"]}
        psx = systems["psx"]
        self.assertEqual([f["state"] for f in psx["files"]], ["ok", "wrong_checksum", "missing"])
        self.assertEqual((psx["needed"], psx["present"], psx["matched"], psx["ready"]), (3, 2, 1, False))
        self.assertEqual(psx["files"][0]["found"], str(self.system / "scph5501.bin"))
        self.assertIsNone(psx["files"][2]["found"])
        dreamcast = systems["dreamcast"]
        self.assertEqual(dreamcast["files"][0]["state"], "unchecked")
        self.assertTrue(dreamcast["ready"])
        self.assertEqual(answer["search_dirs"], [{"path": str(self.system), "present": True}])

    def test_the_bios_folder_beside_a_rom_root_is_looked_in(self):
        roms = self.root / "Emulation" / "roms"
        roms.mkdir(parents=True)
        self.write(self.root / "Emulation" / "bios", "scph1001.bin", b"good")
        answer = bios.status("psx", rom_roots=[str(roms)], database=self.database)
        self.assertEqual([f["state"] for f in answer["systems"][0]["files"]], ["missing", "missing", "ok"])
        self.assertEqual(answer["search_dirs"][1], {"path": str(self.root / "Emulation" / "bios"), "present": True})

    def test_a_system_the_registry_does_not_list_needs_nothing(self):
        with mock.patch.object(platform_systems, "load", lambda path=None: SYSTEMS):
            (row,) = bios.status("snes", database=self.database)["systems"]
        self.assertEqual((row["name"], row["needed"], row["ready"], row["files"]), ("Nintendo SNES", 0, True, []))

    def test_the_registry_is_read_and_bad_data_is_none(self):
        path = self.root / "bios-database.json"
        path.write_text(json.dumps({"systems": self.database}))
        self.assertEqual(set(bios.load_database(path)), {"psx", "dreamcast"})
        path.write_text("{not json")
        self.assertEqual(bios.load_database(path), {})
        self.assertEqual(bios.load_database(self.root / "missing.json"), {})


class EmulatorCase(TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root, True)
        self.cores = self.root / "cores"
        self.cores.mkdir()
        self.retroarch = ["/usr/bin/retroarch"]
        for patch in (
            mock.patch.object(platform_systems, "load", lambda path=None: SYSTEMS),
            mock.patch.object(emulators, "retroarch_command", lambda: self.retroarch),
            mock.patch.object(emulators, "core_dirs", lambda: [self.cores]),
            mock.patch.object(emulators, "retroarch_configs", lambda: [self.root / "config"]),
            mock.patch.object(emulators, "standalone_runners", lambda systems=None: [SNES9X, MAME]),
            mock.patch.object(emulators.shutil, "which", lambda name: "/usr/bin/mame" if name == "mame" else None),
            mock.patch.object(emulators, "_flatpak_installed", lambda app_id: False),
        ):
            patch.start()
            self.addCleanup(patch.stop)
        self.addCleanup(set_setting, emulators.SETTING, "{}")
        set_setting(emulators.SETTING, "{}")

    def core(self, name: str, database: str = "") -> None:
        (self.cores / f"{name}_libretro{emulators._core_suffix()}").write_bytes(b"core")
        if database:
            info = f'display_name = "{name.upper()}"\ndatabase = "{database}"\n'
            (self.cores / f"{name}_libretro.info").write_text(info)


class EmulatorsTest(EmulatorCase):
    def test_a_system_offers_its_core_then_installed_cores_then_standalone_emulators(self):
        self.core("bsnes", "Nintendo - Super Nintendo Entertainment System|Nintendo - Satellaview")
        rows = emulators.choices("snes")
        self.assertEqual([r["id"] for r in rows], ["libretro:snes9x", "libretro:bsnes", "standalone:snes9x"])
        self.assertEqual([r["installed"] for r in rows], [False, True, False])
        self.assertEqual([r["default"] for r in rows], [False, True, False])
        self.assertEqual(rows[1]["name"], "BSNES (RetroArch)")
        self.assertIn("Online Updater", rows[0]["install_hint"])
        self.assertIn("com.snes9x.Snes9x", rows[2]["install_hint"])
        self.assertIsNone(rows[1]["install_hint"])

    def test_without_retroarch_its_cores_say_to_install_it(self):
        self.retroarch = None
        self.core("snes9x")
        (row, _standalone) = emulators.choices("snes")
        self.assertFalse(row["installed"])
        self.assertIn("org.libretro.RetroArch", row["install_hint"])

    def test_the_choice_is_kept_per_system_and_an_empty_one_goes_back_to_the_default(self):
        self.core("snes9x")
        state = emulators.system_state("snes")
        self.assertEqual((state["chosen"], state["chosen_by_person"], state["ready"]), ("libretro:snes9x", False, True))
        self.assertEqual(emulators.set_choice("snes", "standalone:snes9x"), {"status": "ok"})
        state = emulators.system_state("snes")
        self.assertEqual(
            (state["chosen"], state["chosen_by_person"], state["ready"]), ("standalone:snes9x", True, False)
        )
        self.assertEqual(emulators.set_choice("snes", "libretro:nope")["status"], "error")
        self.assertEqual(emulators.set_choice("pc", "libretro:snes9x")["status"], "error")
        emulators.set_choice("snes", "")
        self.assertFalse(emulators.system_state("snes")["chosen_by_person"])
        self.assertIsNone(emulators.system_state("pc"))

    def test_the_command_of_each_kind(self):
        self.core("snes9x")
        core = str(self.cores / f"snes9x_libretro{emulators._core_suffix()}")
        rom = str(self.root / "Chrono.sfc")
        self.assertEqual(
            emulators.command("libretro:snes9x", rom), (["/usr/bin/retroarch", "-f", "-L", core, rom], None)
        )
        command, reason = emulators.command("libretro:bsnes", rom)
        self.assertIsNone(command)
        self.assertIn("bsnes", reason)
        arcade = str(self.root / "arcade" / "pacman.zip")
        expected = ["/usr/bin/mame", "-rompath", str(self.root / "arcade"), "pacman"]
        self.assertEqual(emulators.command("standalone:mame", arcade), (expected, None))
        self.assertIsNone(emulators.command("standalone:snes9x", rom)[0])
        self.assertIsNone(emulators.command("nothing", rom)[0])

    def test_a_config_s_system_directory_is_read(self):
        config = self.root / "config"
        config.mkdir()
        (config / "retroarch.cfg").write_text('system_directory = "~/bios"\n# a comment\n')
        with mock.patch.object(emulators, "_runner_dir", lambda: self.root / "runners"):
            dirs = emulators.retroarch_system_dirs()
        self.assertEqual(dirs, [str(Path("~/bios").expanduser()), str(self.root / "runners" / "retroarch" / "system")])


class StandaloneRunnersTest(TestCase):
    def test_pythia_s_runners_are_mapped_to_systems(self):
        try:
            import pythia.runners.snes9x  # noqa: F401, PLC0415
        except Exception as ex:  # noqa: BLE001 -- the runner modules need what this platform may lack
            self.skipTest(f"The runner modules do not load here: {ex}")
        with (
            mock.patch.object(platform_systems, "load", lambda path=None: SYSTEMS),
            mock.patch.object(emulators, "_runners", None),
        ):
            rows = {r["runner"]: r for r in emulators.standalone_runners()}
        self.assertEqual(rows["snes9x"]["systems"], ["snes"])
        self.assertEqual(rows["snes9x"]["flatpak"], "com.snes9x.Snes9x")


class PlayRomTest(EmulatorCase):
    def setUp(self):
        super().setUp()
        patch = mock.patch.dict(os.environ, {"PYTHIA_DATADIR_OVERRIDE": str(self.root / "datadir")})
        patch.start()
        self.addCleanup(patch.stop)
        if os.path.exists(settings.DB_PATH):
            os.remove(settings.DB_PATH)
        schema.syncdb()
        self.me = get_system_uuid()
        self.rom = self.root / "ROMs" / "snes" / "Chrono.sfc"
        self.rom.parent.mkdir(parents=True)
        self.rom.write_bytes(b"rom")
        variant = {"id": "v1", "kind": "rom", "system": "snes", "path": str(self.rom), "platforms": ["Nintendo SNES"]}
        entry = {
            "system_uuid": self.me,
            "game_id": "rom1",
            "canonical_name": "Chrono Trigger",
            "versions": [{"version": "", "variants": [variant]}],
        }
        datadir.save_entry(entry)
        self.core("snes9x")

    def test_a_rom_game_plays_with_its_system_s_emulator(self):
        state = play.state("rom1")
        primary = state["primary"]
        self.assertEqual(
            (primary["via"], primary["enabled"], primary["emulator"]), ("emulator", True, "libretro:snes9x")
        )
        self.assertEqual((primary["system"], primary["folder"]), ("snes", str(self.rom)))
        proc = mock.Mock(pid=4242)
        with (
            mock.patch("subprocess.Popen", return_value=proc) as popen,
            mock.patch.object(running.TRACKER, "track") as track,
        ):
            result = play.play("rom1", expected_via="emulator")
        self.assertEqual(result, {"status": "ok", "via": "emulator"})
        self.assertEqual(popen.call_args.args[0][-1], str(self.rom))
        track.assert_called_once_with("rom1", proc, "emulator")
        (entry,) = [e for e in datadir.list_all_entries() if e["game_id"] == "rom1"]
        self.assertEqual(entry["versions"][0]["variants"][0]["playcount"], 1)

    def test_a_rom_game_can_have_its_own_emulator(self):
        choices = play.launch_choices("rom1")
        self.assertEqual((choices["vias"], choices["system"], choices["chose"]), (["emulator"], "snes", False))
        self.assertEqual([c["id"] for c in choices["emulators"]], ["libretro:snes9x", "standalone:snes9x"])
        self.assertEqual(play.set_launch("rom1", "standalone:snes9x", "emulator", str(self.rom)), {"status": "ok"})
        primary = play.state("rom1")["primary"]
        self.assertEqual((primary["emulator"], primary["enabled"]), ("standalone:snes9x", False))
        self.assertIn("Snes9x", primary["reason"])
        self.assertEqual(play.set_launch("rom1", "libretro:nope", "emulator")["status"], "error")
        self.assertEqual(play.set_launch("rom1", "", "emulator"), {"status": "ok"})
        self.assertEqual(play.state("rom1")["primary"]["emulator"], "libretro:snes9x")

    def test_rom_compatibility_and_launch_through_live_ipc(self):
        import time

        from pythia import instance
        from pythia.ipc import host
        from pythia.ipc.client import Client
        from pythia.ui.backend import Backend
        from tests.ipc_support import Place

        if os.name != "posix":
            self.skipTest("Synthetic POSIX process fixture")
        executable = self.root / "emulator-fixture"
        executable.write_text("#!/bin/sh\nexec /usr/bin/sleep 30\n")
        executable.chmod(0o700)
        self.retroarch = [str(executable)]
        self.addCleanup(running.TRACKER.quit, "rom1")
        place = Place()
        self.addCleanup(place.cleanup)
        server = host.start(Backend(), where=place.where)
        self.assertIsNotNone(server)
        try:
            with Client(instance.channel_key(), where=place.where) as client:
                choices = client.call("get_launch_choices", ["rom1"])
                self.assertEqual(choices["status"], "ok")
                self.assertEqual(
                    (choices["system"], choices["folder"], choices["emulator"]),
                    ("snes", str(self.rom), "libretro:snes9x"),
                )
                self.assertEqual(
                    [(c["id"], c["installed"]) for c in choices["emulators"]],
                    [("libretro:snes9x", True), ("standalone:snes9x", False)],
                )
                self.assertTrue(choices["emulators"][1]["install_hint"])
                refused = client.call("set_launch", ["rom1", "libretro:snes9x", "emulator", str(self.rom) + ".old"])
                self.assertEqual(refused["code"], "launch_folder_changed")
                self.assertEqual(
                    client.call("set_launch", ["rom1", "unknown", "emulator", str(self.rom)])["status"], "error"
                )
                self.assertEqual(
                    client.call("set_launch", ["rom1", "libretro:snes9x", "emulator", str(self.rom)])["status"], "ok"
                )
                self.assertTrue(client.call("get_launch_choices", ["rom1"])["chose"])
                result = client.call("play_game", ["rom1", "play", "emulator", ""])
                self.assertEqual((result["status"], result["via"]), ("ok", "emulator"))
                self.assertNotIn("url", result)
                self.assertNotIn("install", result)
                games = client.call("get_running_games")["games"]
                game = next(g for g in games if g["game_id"] == "rom1")
                self.assertEqual(game["via"], "emulator")
                self.assertGreater(game["pid"], 0)
                self.assertTrue(game["quittable"])
                self.assertTrue(client.call("quit_game", ["rom1"])["asked"])
                until = time.monotonic() + 5
                while running.TRACKER.is_running("rom1") and time.monotonic() < until:
                    time.sleep(0.05)
                self.assertFalse(running.TRACKER.is_running("rom1"))
                self.assertEqual(client.call("set_launch", ["rom1", "", "emulator", str(self.rom)])["status"], "ok")
                self.assertFalse(client.call("get_launch_choices", ["rom1"])["chose"])
        finally:
            server.stop()

    def test_a_missing_rom_cannot_play(self):
        self.rom.unlink()
        primary = play.state("rom1")["primary"]
        self.assertFalse(primary["enabled"])
        self.assertEqual(primary["reason"], play.NO_ROM)
        self.assertIsNone(play.folder_variant(next(e for e in datadir.list_all_entries() if e["game_id"] == "rom1")))
