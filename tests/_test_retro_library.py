"""Retro games in the library (pythia.retro; tracker #1002, Design B): ES-DE's system folders and their ROMs,
gamelist.xml as a scan source, ROMs recorded as library records, and the retro flag on a card. Temp folders and a
systems list of the test's own; no network, no display, no droidtop agent module."""

import os
import shutil
import tempfile
from pathlib import Path
from unittest import TestCase, mock

from pythia import covers, datadir, gaming_api, platform_systems, scanning, settings
from pythia.database import schema
from pythia.identity import get_system_uuid
from pythia.retro import esde, gamelist, library
from pythia.retro import systems as retro_systems
from pythia.util.test_config import setup_test_environment

setup_test_environment()

SYSTEMS = platform_systems.Systems(
    [
        {"id": "snes", "name": "Nintendo SNES", "extensions": ["sfc", "smc", "zip"], "retroArchCore": "snes9x"},
        {"id": "psx", "name": "Sony PlayStation", "extensions": ["cue", "bin", "m3u", "chd"], "retroArchCore": "x"},
        {"id": "dreamcast", "name": "Sega Dreamcast", "extensions": ["gdi", "cdi", "chd"], "retroArchCore": "flycast"},
        {"id": "ps3", "name": "Sony PlayStation 3", "extensions": ["ps3", "iso"]},
        {"id": "pc", "name": "PC", "aliases": ["Linux"], "extensions": ["exe", "zip"]},
        {"id": "windows", "name": "Microsoft Windows", "extensions": ["desktop"]},
        {"id": "steam", "name": "Valve Steam", "extensions": ["desktop"], "ownedBy": "store"},
    ]
)


def make(root: Path, files: dict) -> None:
    for rel, data in files.items():
        path = root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(data) if isinstance(data, str) else path.write_bytes(data)


class RetroCase(TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root, True)
        self.home = self.root / "home"
        for patch in (
            mock.patch.object(platform_systems, "load", lambda path=None: SYSTEMS),
            mock.patch.object(esde, "esde_homes", lambda: [self.home / "ES-DE"]),
            mock.patch.object(esde, "default_root", lambda: self.home / "ES-DE" / "ROMs"),
        ):
            patch.start()
            self.addCleanup(patch.stop)


class SystemsTest(RetroCase):
    def test_a_game_is_retro_on_a_known_console_and_never_beside_a_pc_system(self):
        self.assertTrue(retro_systems.is_retro(["snes"]))
        self.assertTrue(retro_systems.is_retro(["snes", "made-up"]))
        self.assertFalse(retro_systems.is_retro(["snes", "pc"]))
        self.assertFalse(retro_systems.is_retro(["steam"]))
        self.assertFalse(retro_systems.is_retro(["made-up"]))
        self.assertFalse(retro_systems.is_retro([]))

    def test_the_retro_systems_leave_out_the_pc_launchers_and_stores(self):
        ids = {s["id"] for s in retro_systems.retro_systems()}
        self.assertEqual(ids, {"snes", "psx", "dreamcast", "ps3"})
        self.assertIsNotNone(retro_systems.retro_system("SNES"))
        self.assertIsNone(retro_systems.retro_system("windows"))


class SystemFoldersTest(RetroCase):
    def test_system_folders_are_found_from_the_root_its_parent_or_themselves(self):
        roms = self.root / "ES-DE" / "ROMs"
        make(roms, {"snes/Chrono Trigger (USA).sfc": b"x", "psx/readme.txt": "no game", "media/snes/a.sfc": b"x"})
        expected = [{"id": "snes", "name": "Nintendo SNES", "path": str(roms / "snes")}]
        self.assertEqual(esde.system_folders(roms), expected)
        self.assertEqual(esde.system_folders(self.root / "ES-DE"), expected)
        self.assertEqual(esde.system_folders(roms / "snes"), expected)
        self.assertEqual(esde.system_folders(self.root / "missing"), [])

    def test_roms_are_listed_the_way_es_de_lists_them(self):
        folder = self.root / "psx"
        make(
            folder,
            {
                "Game (Disc 1).cue": 'FILE "Game (Disc 1).bin" BINARY\n',
                "Game (Disc 1).bin": b"x",
                "Game (Disc 2).cue": 'FILE "Game (Disc 2).bin" BINARY\n',
                "Game (Disc 2).bin": b"x",
                "Game.m3u": "Game (Disc 1).cue\nGame (Disc 2).cue\n",
                "Other/Other.chd": b"x",
                "Skipped/noload.txt": "",
                "Skipped/Hidden.chd": b"x",
                "images/Cover.chd": b"x",
                ".hidden.chd": b"x",
                "notes.txt": "text",
            },
        )
        found = [p.relative_to(folder).as_posix() for p in esde.list_roms(folder, ["cue", "bin", "m3u", "chd"])]
        self.assertEqual(found, ["Game.m3u", "Other/Other.chd"])

    def test_a_gdi_hides_its_tracks_and_a_folder_named_like_a_rom_is_one(self):
        make(
            self.root / "dc",
            {"Crazy.gdi": '3\n1 0 4 2352 track01.bin 0\n2 600 0 2352 "track 02.raw" 0\n', "track01.bin": b"x"},
        )
        self.assertEqual([p.name for p in esde.list_roms(self.root / "dc", ["gdi", "bin"])], ["Crazy.gdi"])
        make(self.root / "ps3", {"Demon.ps3/PS3_GAME/USRDIR/EBOOT.BIN": b"x"})
        self.assertEqual([p.name for p in esde.list_roms(self.root / "ps3", ["ps3", "bin"])], ["Demon.ps3"])

    def test_a_rom_title_drops_its_tags(self):
        self.assertEqual(esde.rom_title(Path("Chrono Trigger (USA) [!].sfc")), "Chrono Trigger")
        self.assertEqual(esde.rom_title(Path("(Prototype).sfc")), "(Prototype)")


GAMELIST = """<?xml version="1.0"?>
<gameList>
  <game>
    <path>./Chrono Trigger (USA).sfc</path>
    <name>Chrono Trigger</name>
    <desc>Time travel.</desc>
    <image>./images/chrono.png</image>
    <rating>0.9</rating>
    <releasedate>19950311T000000</releasedate>
    <developer>Square</developer>
    <genre>RPG</genre>
    <players>1</players>
    <favorite>true</favorite>
    <playcount>3</playcount>
    <lastplayed>20240101T120000</lastplayed>
  </game>
  <game><path>./Secret.sfc</path><hidden>true</hidden></game>
</gameList>
"""


class GamelistTest(RetroCase):
    def test_a_good_gamelist_is_read(self):
        games = gamelist.parse_text(GAMELIST)
        self.assertEqual([g["path"] for g in games], ["./Chrono Trigger (USA).sfc", "./Secret.sfc"])
        self.assertEqual(games[0]["developer"], "Square")

    def test_a_bad_gamelist_is_read_as_far_as_it_goes(self):
        mended = "<gameList><game><path>./A&B.sfc</path><name>A & B\x01</name></game></gameList>"
        self.assertEqual(gamelist.parse_text(mended), [{"path": "./A&B.sfc", "name": "A & B"}])
        broken = "<gameList><game><path>./One.sfc</path><name>One &amp; Two</name></game><game><path>./Two"
        self.assertEqual(gamelist.parse_text(broken), [{"path": "./One.sfc", "name": "One & Two"}])
        self.assertEqual(gamelist.parse_text("not xml at all"), [])
        self.assertEqual(gamelist.parse(self.root / "missing.xml"), [])

    def test_metadata_reads_the_values_and_the_media_that_exist(self):
        folder = self.root / "snes"
        make(folder, {"images/chrono.png": b"png"})
        meta = gamelist.metadata(gamelist.parse_text(GAMELIST)[0], folder)
        self.assertEqual(meta["year"], 1995)
        self.assertEqual(meta["rating"], 0.9)
        self.assertTrue(meta["favorite"])
        self.assertFalse(meta["hidden"])
        self.assertEqual(meta["playcount"], 3)
        self.assertEqual(meta["lastplayed"], 1704110400)
        self.assertEqual(meta["media"], {"cover": str((folder / "images/chrono.png").resolve())})

    def test_es_de_s_own_gamelist_and_downloaded_media_are_found(self):
        folder = self.root / "ROMs" / "snes"
        make(folder, {"Chrono Trigger (USA).sfc": b"x"})
        es_de = self.home / "ES-DE"
        make(
            es_de,
            {
                "gamelists/snes/gamelist.xml": GAMELIST,
                "downloaded_media/snes/covers/Chrono Trigger (USA).jpg": b"jpg",
                "downloaded_media/snes/videos/Chrono Trigger (USA).mp4": b"mp4",
            },
        )
        games = gamelist.read_for_system(folder, "snes")
        self.assertEqual(games[str((folder / "Chrono Trigger (USA).sfc").resolve())]["name"], "Chrono Trigger")
        media = gamelist.downloaded_media(folder, "snes", folder / "Chrono Trigger (USA).sfc")
        self.assertEqual(set(media), {"cover", "video"})


class LibraryCase(RetroCase):
    def setUp(self):
        super().setUp()
        patch = mock.patch.dict(os.environ, {"PYTHIA_DATADIR_OVERRIDE": str(self.root / "datadir")})
        patch.start()
        self.addCleanup(patch.stop)
        if os.path.exists(settings.DB_PATH):
            os.remove(settings.DB_PATH)
        schema.syncdb()
        self.me = get_system_uuid()
        self.roms = self.root / "ROMs"
        make(
            self.roms,
            {
                "snes/Chrono Trigger (USA).sfc": b"x",
                "snes/Secret.sfc": b"x",
                "snes/Plain Game (Europe).smc": b"x",
                "snes/gamelist.xml": GAMELIST,
                "snes/images/chrono.png": b"png",
            },
        )

    def own(self):
        return [e for e in datadir.list_all_entries() if e["system_uuid"] == self.me]

    def game(self, entry):
        return {"game_id": entry["game_id"], "entries": [entry], "cover": covers.cover_url([entry])}


class RecordTest(LibraryCase):
    def test_roms_become_library_records_with_their_gamelist_values(self):
        results = library.import_root(self.roms)
        self.assertEqual(
            sorted((r["status"], Path(r["game_path"]).name) for r in results),
            [("ok", "Chrono Trigger (USA).sfc"), ("ok", "Plain Game (Europe).smc"), ("skipped", "Secret.sfc")],
        )
        entries = {e["canonical_name"]: e for e in self.own()}
        self.assertEqual(set(entries), {"Chrono Trigger", "Plain Game"})
        chrono = entries["Chrono Trigger"]
        self.assertEqual(
            (chrono["description"], chrono["developer"], chrono["genre"]), ("Time travel.", "Square", "RPG")
        )
        (variant,) = library.rom_variants(chrono)
        self.assertEqual((variant["kind"], variant["system"], variant["platforms"]), ("rom", "snes", ["Nintendo SNES"]))
        self.assertEqual((variant["year"], variant["playcount"]), (1995, 3))
        self.assertEqual(variant["source"], {"kind": "rom", "extra": {"system": "snes"}})
        self.assertTrue(variant["media"]["cover"].endswith("chrono.png"))

    def test_native_library_rescan_uses_real_folder_jobs_and_rom_import(self):
        from pythia import droidtop, instance, scanning
        from pythia.droidtop import store
        from pythia.ipc import host
        from pythia.ipc.client import Client
        from pythia.ui.backend import Backend
        from tests.ipc_support import Place

        games = self.root / "Games"
        games.mkdir()
        folders = {"games": [str(games), str(self.root / "missing")], "roms": [str(self.roms)]}
        backend = Backend()
        place = Place()
        self.addCleanup(place.cleanup)
        server = host.start(backend, where=place.where)
        self.assertIsNotNone(server)
        try:
            with (
                mock.patch.object(droidtop, "available", return_value=True),
                mock.patch.object(store, "library_folders", return_value=folders),
                Client(instance.channel_key(), where=place.where) as client,
            ):
                self.assertEqual(client.call("get_games")["games"], [])
                result = client.call("rescan_library")
                self.assertEqual(
                    (result["status"], result["scanned"], result["failed"], result["missing"]), ("ok", 2, 0, 1)
                )
                cards = client.call("get_games")["games"]
                self.assertEqual({c["title"] for c in cards}, {"Chrono Trigger", "Plain Game"})
                self.assertTrue(all(c["retro"] for c in cards))
                self.assertEqual(len([j for j in client.call("get_jobs")["jobs"] if j["kind"] == "scan"]), 2)

                backend._library_scan_running.acquire()
                try:
                    busy = client.call("rescan_library")
                    self.assertEqual(busy["status"], "unavailable")
                    self.assertIn("already running", busy["message"])
                finally:
                    backend._library_scan_running.release()
                self.assertEqual(len([j for j in client.call("get_jobs")["jobs"] if j["kind"] == "scan"]), 2)

                with mock.patch.object(scanning, "scan_library", side_effect=OSError("fixture failure")):
                    failed = client.call("rescan_library")
                self.assertEqual(
                    (failed["status"], failed["scanned"], failed["failed"], failed["missing"]), ("error", 1, 1, 1)
                )
                self.assertEqual(
                    {c["title"] for c in client.call("get_games")["games"]}, {"Chrono Trigger", "Plain Game"}
                )
                self.assertTrue(any(j["state"] == "failed" for j in client.call("get_jobs")["jobs"]))

                preview = {"path": str(games / "new fixture")}
                scan_result = [{"status": "ok", "game_id": "synthetic", "candidates": {"suggested": [1]}}]
                with (
                    mock.patch.object(store, "library_folders", return_value={"games": [str(games)], "roms": []}),
                    mock.patch.object(scanning, "scan_library", return_value=scan_result),
                    mock.patch.object(scanning, "decision_for", return_value=preview),
                    mock.patch.object(backend, "_queue_decision") as review,
                    mock.patch.object(backend, "refresh_games", side_effect=OSError("refresh fixture failure")),
                ):
                    unrefreshed = client.call("rescan_library")
                    self.assertEqual((unrefreshed["status"], unrefreshed["failed"]), ("error", 1))
                    review.assert_called_once_with(preview)

                with mock.patch.object(store, "library_folders", return_value={"games": [], "roms": []}):
                    empty = client.call("rescan_library")
                self.assertEqual(empty["status"], "unavailable")
                self.assertEqual(empty["scanned"], 0)

            with mock.patch.object(droidtop, "available", return_value=False):
                with Client(instance.channel_key(), where=place.where) as client:
                    self.assertEqual(client.call("rescan_library")["status"], "unavailable")
        finally:
            server.stop()

    def test_a_rescan_adds_nothing_twice_and_keeps_a_name_the_person_gave(self):
        library.import_root(self.roms)
        entry = next(e for e in self.own() if e["canonical_name"] == "Plain Game")
        entry["canonical_name"] = "My Name"
        datadir.add_timeline_event(entry, "renamed", "Plain Game -> My Name")
        datadir.save_entry(entry)
        library.import_root(self.roms)
        self.assertEqual(sorted(e["canonical_name"] for e in self.own()), ["Chrono Trigger", "My Name"])

    def test_a_rom_card_is_retro_and_shows_its_own_cover(self):
        library.import_root(self.roms)
        chrono = next(e for e in self.own() if e["canonical_name"] == "Chrono Trigger")
        card = gaming_api.card(self.game(chrono), self.me)
        self.assertTrue(card["retro"])
        self.assertEqual(card["systems"], ["snes"])
        self.assertEqual(card["art"], ["cover"])
        path, _reason = gaming_api.art_path([chrono], "cover")
        self.assertEqual(path.name, "chrono.png")

    def test_a_pc_game_card_is_not_retro(self):
        entry = {
            "system_uuid": self.me,
            "game_id": "pc1",
            "canonical_name": "Folder Game",
            "versions": [{"version": "1", "variants": [{"id": "v", "path": "/g", "platform": "Linux"}]}],
        }
        self.assertFalse(gaming_api.card({"game_id": "pc1", "entries": [entry]}, self.me)["retro"])

    def test_a_scan_of_the_rom_root_records_roms_and_onboards_no_system_folder(self):
        results = scanning.scan_library(self.roms)
        self.assertTrue(results)
        self.assertTrue(all(r.get("rom") or r["status"] == "skipped" for r in results), results)
        self.assertFalse(any(e for e in self.own() if not library.rom_variants(e)))

    def test_the_rom_roots_are_the_configured_folders_else_es_de_s_default_when_it_exists(self):
        self.assertEqual(library.rom_roots([]), [])
        make(self.home / "ES-DE" / "ROMs", {"snes/A.sfc": b"x"})
        self.assertEqual(library.rom_roots([]), [{"path": str(self.home / "ES-DE" / "ROMs"), "default": True}])
        self.assertEqual(library.rom_roots([str(self.roms)]), [{"path": str(self.roms), "default": False}])
        found = library.rom_folders([str(self.roms)])
        self.assertEqual(found["folders"][0]["systems"][0]["roms"], 3)
        self.assertTrue(found["folders"][0]["present"])
