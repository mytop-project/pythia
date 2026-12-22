"""The ways each retro system can run, and the one chosen on this computer.

A way to run a system is a choice with an ``id``:

- ``libretro:<core>``: RetroArch with one core. The system's own core (droidtop-platforms' ``retroArchCore``)
  comes first, then every installed core whose ``.info`` names the system in its ``database``.
- ``standalone:<runner>``: one of Pythia's emulator runners (pythia/runners), whose platforms are mapped to
  droidtop-platforms systems (pythia.platform_systems).

A choice is ``installed`` when its program is here: on PATH, in Pythia's runner folder or as a Flatpak (and, for a
core, its ``_libretro`` library in a cores folder RetroArch reads). ``install_hint`` says what to install when it
is not. The system's ``default`` is its first installed choice, else its first choice. The person's choice for a
system is kept per computer (pythia.identity's settings); one ROM game can have its own (``emulator`` on its
variant). Nothing is installed from here.
"""

import importlib
import json
import os
import shutil
import sys
import threading
from pathlib import Path
from typing import Any

from pythia import platform_systems
from pythia.retro import systems as retro_systems
from pythia.util.log import logger

RETROARCH_FLATPAK = "org.libretro.RetroArch"
SETTING = "retro_emulators"
# Pythia's emulator runners (pythia/runners), each a standalone way to run the systems of its platforms.
STANDALONE_RUNNERS = (
    "atari800",
    "azahar",
    "cemu",
    "dolphin",
    "duckstation",
    "fsuae",
    "hatari",
    "jzintv",
    "mame",
    "mednafen",
    "mupen64plus",
    "o2em",
    "openmsx",
    "osmose",
    "pcsx2",
    "redream",
    "reicast",
    "rpcs3",
    "ryujinx",
    "shadps4",
    "snes9x",
    "vice",
    "vita3k",
    "xemu",
    "xenia",
    "yuzu",
)
# The program names a distribution or the emulator's own package installs, when not the runner's name.
PROGRAMS = {
    "azahar": ("azahar", "azahar-qt"),
    "cemu": ("cemu", "Cemu"),
    "dolphin": ("dolphin-emu",),
    "duckstation": ("duckstation-qt", "duckstation"),
    "fsuae": ("fs-uae",),
    "pcsx2": ("pcsx2-qt", "pcsx2"),
    "reicast": ("flycast",),
    "ryujinx": ("ryujinx", "Ryujinx"),
    "snes9x": ("snes9x-gtk", "snes9x"),
    "vice": ("x64sc", "x64"),
    "vita3k": ("vita3k", "Vita3K"),
}
# How each standalone emulator is given a ROM, when not as its only argument.
ARGUMENTS = {
    "cemu": ("-g", "{rom}"),
    "dolphin": ("-b", "-e", "{rom}"),
    "mame": ("-rompath", "{rom_dir}", "{rom_stem}"),
    "rpcs3": ("--no-gui", "{rom}"),
    "xemu": ("-dvd_path", "{rom}"),
}

_lock = threading.Lock()
_runners: list[dict[str, Any]] | None = None


# ---- RetroArch -------------------------------------------------------------------------------------------------


def _runner_dir() -> Path:
    from pythia import settings  # noqa: PLC0415

    return Path(settings.RUNNER_DIR)


def _config_home() -> Path:
    return Path(os.environ.get("XDG_CONFIG_HOME") or Path.home() / ".config")


def _flatpak_config() -> Path:
    return Path.home() / ".var" / "app" / RETROARCH_FLATPAK / "config" / "retroarch"


def retroarch_configs() -> list[Path]:
    """The folders RetroArch keeps its retroarch.cfg in: the native one, the Flatpak's and Pythia's own."""
    return [_config_home() / "retroarch", _flatpak_config(), _runner_dir() / "retroarch"]


def read_config(path: Path) -> dict[str, str]:
    """A retroarch.cfg's ``key = "value"`` lines; an unreadable file is none."""
    values: dict[str, str] = {}
    try:
        lines = path.read_text("utf-8", errors="replace").splitlines()
    except OSError:
        return values
    for line in lines:
        key, sep, value = line.partition("=")
        if sep and not key.strip().startswith("#"):
            values[key.strip()] = value.strip().strip('"')
    return values


def _config_dir(folder: Path, key: str, default: str) -> Path:
    value = read_config(folder / "retroarch.cfg").get(key, "default")
    if not value or value == "default":
        return folder / default
    if value.startswith(":"):
        return folder / value[1:].lstrip("/\\")
    return Path(value).expanduser()


def retroarch_system_dirs() -> list[str]:
    """RetroArch's system (BIOS) folders: each config's ``system_directory`` and Pythia's own system folder."""
    dirs = [_config_dir(folder, "system_directory", "system") for folder in retroarch_configs()]
    dirs.append(_runner_dir() / "retroarch" / "system")
    return [str(d) for d in dict.fromkeys(dirs)]


def _flatpak_installed(app_id: str | None) -> bool:
    if not app_id:
        return False
    homes = [Path.home() / ".local" / "share" / "flatpak", Path("/var/lib/flatpak")]
    return any((home / "app" / app_id).is_dir() for home in homes)


def retroarch_command() -> list[str] | None:
    """How to start RetroArch here, or None: on PATH, in Pythia's runner folder, then the Flatpak."""
    found = shutil.which("retroarch")
    if found:
        return [found]
    own = _runner_dir() / "retroarch" / "retroarch"
    if own.is_file():
        return [str(own)]
    if _flatpak_installed(RETROARCH_FLATPAK):
        return ["flatpak", "run", RETROARCH_FLATPAK]
    return None


def core_dirs() -> list[Path]:
    dirs = [_config_dir(folder, "libretro_directory", "cores") for folder in retroarch_configs()]
    dirs += [Path(p) for p in ("/usr/lib/libretro", "/usr/lib/x86_64-linux-gnu/libretro", "/usr/lib64/libretro")]
    dirs += [Path("/usr/local/lib/libretro"), Path("/app/lib/libretro")]
    return list(dict.fromkeys(dirs))


def _core_suffix() -> str:
    if sys.platform.startswith("win"):
        return ".dll"
    return ".dylib" if sys.platform == "darwin" else ".so"


def core_path(core: str) -> Path | None:
    name = f"{core}_libretro{_core_suffix()}"
    return next((d / name for d in core_dirs() if (d / name).is_file()), None)


def _info_dirs() -> list[Path]:
    dirs = [_config_dir(folder, "libretro_info_path", "info") for folder in retroarch_configs()]
    dirs += [d.parent / "info" for d in core_dirs()] + core_dirs() + [Path("/usr/share/libretro/info")]
    return list(dict.fromkeys(dirs))


def _systems_of_database(names: str, systems: platform_systems.Systems) -> list[str]:
    """A core's ``database`` (``Nintendo - Super Nintendo Entertainment System|...``) as droidtop system ids."""
    found = []
    for name in names.split("|"):
        name = name.strip()
        for candidate in (name, name.split(" - ", 1)[-1]):
            system = systems.system_of(candidate)
            if system["known"]:
                found.append(system["id"])
                break
    return list(dict.fromkeys(found))


def installed_cores(systems: platform_systems.Systems | None = None) -> list[dict[str, Any]]:
    """Every installed core: ``core``, ``name`` (its ``display_name``) and the ``systems`` its .info names."""
    systems = systems if systems is not None else platform_systems.load()
    cores: dict[str, dict[str, Any]] = {}
    suffix = f"_libretro{_core_suffix()}"
    for folder in core_dirs():
        try:
            names = sorted(p.name for p in folder.iterdir() if p.name.endswith(suffix))
        except OSError:
            continue
        for name in names:
            core = name[: -len(suffix)]
            cores.setdefault(core, {"core": core, "name": core, "systems": []})
    for core, row in cores.items():
        info = next(
            (d / f"{core}_libretro.info" for d in _info_dirs() if (d / f"{core}_libretro.info").is_file()), None
        )
        if info is not None:
            values = read_config(info)
            row["name"] = values.get("display_name") or core
            row["systems"] = _systems_of_database(values.get("database", ""), systems)
    return list(cores.values())


# ---- Pythia's standalone emulators ------------------------------------------------------------------------------


def standalone_runners(systems: platform_systems.Systems | None = None) -> list[dict[str, Any]]:
    """Pythia's emulator runners: ``runner``, ``name``, ``systems``, ``executable`` (in Pythia's runner folder) and
    ``flatpak``; read once from the runner classes, which are not set up."""
    global _runners  # noqa: PLW0603 -- read once per process
    with _lock:
        if _runners is not None:
            return _runners
    systems = systems if systems is not None else platform_systems.load()
    rows = []
    for name in STANDALONE_RUNNERS:
        try:
            cls = getattr(importlib.import_module(f"pythia.runners.{name}"), name)
        except Exception as ex:  # noqa: BLE001 -- one runner that cannot load leaves the others
            logger.debug("The %s runner is not offered: %s", name, ex)
            continue
        ids = []
        for platform in getattr(cls, "platform_dict", {}) or {}:
            found = systems.system_of(str(platform))
            if found["known"] and retro_systems.retro_system(found["id"], systems) is not None:
                ids.append(found["id"])
        if ids:
            rows.append(
                {
                    "runner": name,
                    "name": str(getattr(cls, "human_name", "") or name),
                    "systems": list(dict.fromkeys(ids)),
                    "executable": getattr(cls, "runner_executable", None),
                    "flatpak": getattr(cls, "flatpak_id", None),
                }
            )
    with _lock:
        _runners = rows
    return rows


def standalone_command(row: dict[str, Any]) -> list[str] | None:
    for program in PROGRAMS.get(row["runner"], (row["runner"],)):
        found = shutil.which(program)
        if found:
            return [found]
    if row.get("executable") and (_runner_dir() / row["executable"]).is_file():
        return [str(_runner_dir() / row["executable"])]
    if _flatpak_installed(row.get("flatpak")):
        return ["flatpak", "run", row["flatpak"]]
    return None


# ---- the choices of a system --------------------------------------------------------------------------------------


def _install_hint(name: str, flatpak: str | None) -> str:
    return f"Install {name} (Flathub: {flatpak})." if flatpak else f"Install {name} with your package manager."


def choices(system_id: str, systems: platform_systems.Systems | None = None) -> list[dict[str, Any]]:
    """The ways to run one system: ``id``, ``kind`` (libretro or standalone), ``name``, ``installed``, ``default``
    and ``install_hint`` (None when installed)."""
    systems = systems if systems is not None else platform_systems.load()
    system = retro_systems.retro_system(system_id, systems)
    if system is None:
        return []
    retroarch = retroarch_command() is not None
    rows: list[dict[str, Any]] = []
    cores = installed_cores(systems)
    names = {c["core"]: c["name"] for c in cores}
    wanted = ([system["core"]] if system.get("core") else []) + [
        c["core"] for c in cores if system["id"] in c["systems"]
    ]
    for core in dict.fromkeys(wanted):
        here = retroarch and core_path(core) is not None
        hint = None
        if not retroarch:
            hint = _install_hint("RetroArch", RETROARCH_FLATPAK)
        elif not here:
            hint = f"Install the {core} core with RetroArch's Online Updater."
        rows.append(
            {
                "id": f"libretro:{core}",
                "kind": "libretro",
                "name": f"{names.get(core, core)} (RetroArch)",
                "installed": here,
                "install_hint": hint,
            }
        )
    for row in standalone_runners(systems):
        if system["id"] in row["systems"]:
            here = standalone_command(row) is not None
            rows.append(
                {
                    "id": f"standalone:{row['runner']}",
                    "kind": "standalone",
                    "name": row["name"],
                    "installed": here,
                    "install_hint": None if here else _install_hint(row["name"], row.get("flatpak")),
                }
            )
    default = next((r for r in rows if r["installed"]), rows[0] if rows else None)
    for row in rows:
        row["default"] = row is default
    return rows


def _kept() -> dict[str, str]:
    from pythia.identity import get_setting  # noqa: PLC0415

    try:
        value = json.loads(get_setting(SETTING) or "{}")
    except ValueError:
        return {}
    return {str(k): str(v) for k, v in value.items()} if isinstance(value, dict) else {}


def system_state(system_id: str, systems: platform_systems.Systems | None = None) -> dict[str, Any] | None:
    """``id``, ``name``, ``chosen`` (a choice id or None), ``chosen_by_person``, ``ready`` and ``choices``."""
    systems = systems if systems is not None else platform_systems.load()
    system = retro_systems.retro_system(system_id, systems)
    if system is None:
        return None
    rows = choices(system["id"], systems)
    person = _kept().get(system["id"])
    chosen = next((r for r in rows if r["id"] == person), None)
    by_person = chosen is not None
    chosen = chosen or next((r for r in rows if r["default"]), None)
    return {
        "id": system["id"],
        "name": system["name"],
        "chosen": chosen["id"] if chosen else None,
        "chosen_by_person": by_person,
        "ready": bool(chosen and chosen["installed"]),
        "choices": rows,
    }


def set_choice(system_id: str, choice_id: str) -> dict[str, Any]:
    """Keeps the person's way to run a system on this computer; an empty ``choice_id`` goes back to the default."""
    from pythia.identity import set_setting  # noqa: PLC0415

    system = retro_systems.retro_system(system_id)
    if system is None:
        return {"status": "error", "message": f"{system_id} is not a retro system Pythia knows."}
    kept = _kept()
    if not choice_id:
        kept.pop(system["id"], None)
    elif choice_id not in {r["id"] for r in choices(system["id"])}:
        return {"status": "error", "message": f"{choice_id} is not a way to run {system['name']}."}
    else:
        kept[system["id"]] = choice_id
    set_setting(SETTING, json.dumps(kept, sort_keys=True))
    return {"status": "ok"}


def command(choice_id: str, rom: str) -> tuple[list[str] | None, str | None]:
    """The command that runs ``rom`` with a choice, or None and the reason it cannot run here."""
    kind, _, name = choice_id.partition(":")
    if kind == "libretro":
        base = retroarch_command()
        if base is None:
            return None, "RetroArch is not installed. " + _install_hint("RetroArch", RETROARCH_FLATPAK)
        core = core_path(name)
        if core is None:
            return None, f"The {name} core is not installed. Install it with RetroArch's Online Updater."
        return [*base, "-f", "-L", str(core), rom], None
    if kind == "standalone":
        row = next((r for r in standalone_runners() if r["runner"] == name), None)
        if row is None:
            return None, f"{name} is not an emulator Pythia knows."
        base = standalone_command(row)
        if base is None:
            return None, f"{row['name']} is not installed. " + _install_hint(row["name"], row.get("flatpak"))
        path = Path(rom)
        values = {"rom": rom, "rom_dir": str(path.parent), "rom_stem": path.stem}
        return [*base, *(arg.format(**values) for arg in ARGUMENTS.get(name, ("{rom}",)))], None
    return None, f"{choice_id} is not a way to run a game."
