"""Load, warmth and power profile for the Quick Menu's Performance section and the status cluster's thermometer.

CPU load comes from two reads of ``/proc/stat``, memory from ``/proc/meminfo``, warmth from the hottest thermal zone
(``/sys/class/thermal``) against its own trip points, else the hottest ``hwmon`` sensor against its critical mark,
else fixed marks. The power profile is power-profiles-daemon's (``powerprofilesctl``)."""

import re
import time
from pathlib import Path

from pythia import system

PROC = Path("/proc")
SYS_CLASS = Path("/sys/class")
# Used where a sensor gives no marks of its own, in degrees Celsius.
WARM, HOT, CRITICAL = 75, 85, 95


def _read(path: Path) -> str | None:
    try:
        return path.read_text(encoding="ascii")
    except (OSError, UnicodeDecodeError):
        return None


def _millidegrees(path: Path) -> float | None:
    text = _read(path)
    try:
        return int(text.strip()) / 1000 if text else None
    except ValueError:
        return None


def _cpu_times(proc: Path) -> tuple[int, int] | None:
    first = (_read(proc / "stat") or "").splitlines()[:1]
    if not first or not first[0].startswith("cpu "):
        return None
    values = [int(v) for v in first[0].split()[1:] if v.isdigit()]
    if len(values) < 4:
        return None
    idle = values[3] + (values[4] if len(values) > 4 else 0)
    return idle, sum(values)


def cpu_percent(proc: Path = PROC, interval: float = 0.25) -> int | None:
    before = _cpu_times(proc)
    if before is None:
        return None
    time.sleep(interval)
    after = _cpu_times(proc)
    if after is None or after[1] <= before[1]:
        return None
    busy = 1 - (after[0] - before[0]) / (after[1] - before[1])
    return round(max(0.0, min(1.0, busy)) * 100)


def memory_percent(proc: Path = PROC) -> int | None:
    fields = dict(re.findall(r"^(\w+):\s+(\d+)", _read(proc / "meminfo") or "", re.MULTILINE))
    total, available = int(fields.get("MemTotal", 0)), fields.get("MemAvailable")
    if not total or available is None:
        return None
    return round((total - int(available)) * 100 / total)


def _level(celsius: float, warm: float, hot: float, critical: float) -> str:
    if celsius >= critical:
        return "critical"
    if celsius >= hot:
        return "hot"
    if celsius >= warm:
        return "warm"
    return "normal"


def _zones(root: Path) -> list[tuple[float, str]]:
    readings = []
    for zone in sorted(root.glob("thermal_zone*")):
        celsius = _millidegrees(zone / "temp")
        if celsius is None or celsius <= 0:
            continue
        trips: dict[str, float] = {}
        for trip_type in zone.glob("trip_point_*_type"):
            kind = (_read(trip_type) or "").strip()
            mark = _millidegrees(trip_type.with_name(trip_type.name.replace("_type", "_temp")))
            if kind in ("passive", "hot", "critical") and mark and mark > 0:
                trips[kind] = min(mark, trips.get(kind, mark))
        critical = trips.get("critical", CRITICAL)
        hot = trips.get("hot", min(HOT, critical - 5))
        warm = trips.get("passive", min(WARM, hot - 5))
        readings.append((celsius, _level(celsius, warm, hot, critical)))
    return readings


def _hwmon(root: Path) -> list[tuple[float, str]]:
    readings = []
    for sensor in sorted(root.glob("hwmon*/temp*_input")):
        celsius = _millidegrees(sensor)
        if celsius is None or celsius <= 0:
            continue
        critical = _millidegrees(sensor.with_name(sensor.name.replace("_input", "_crit"))) or CRITICAL
        readings.append((celsius, _level(celsius, critical - 20, critical - 10, critical)))
    return readings


_ORDER = ["normal", "warm", "hot", "critical"]


def thermal(sys_class: Path = SYS_CLASS) -> tuple[int | None, str]:
    """The hottest reading in degrees and its level; (None, "unknown") where nothing can be read."""
    readings = _zones(sys_class / "thermal") or _hwmon(sys_class / "hwmon")
    if not readings:
        return None, "unknown"
    celsius = max(r[0] for r in readings)
    level = max((r[1] for r in readings), key=_ORDER.index)
    return round(celsius), level


def power_profiles() -> tuple[str | None, list[str]]:
    tool = system.tool("powerprofilesctl")
    if not tool:
        return None, []
    listed = system.run([tool, "list"]) or ""
    names = re.findall(r"^\s*\*?\s*([a-z][a-z-]*):\s*$", listed, re.MULTILINE)
    current = (system.run([tool, "get"]) or "").strip() or None
    return current, names


def status(proc: Path = PROC, sys_class: Path = SYS_CLASS) -> dict:
    celsius, level = thermal(sys_class)
    profile, profiles = power_profiles()
    return {
        "status": "ok",
        "cpu_percent": cpu_percent(proc),
        "memory_percent": memory_percent(proc),
        "celsius": celsius,
        "thermal": level,
        "power_profile": profile,
        "power_profiles": profiles,
    }


def set_power_profile(profile: str) -> dict:
    tool = system.tool("powerprofilesctl")
    if not tool:
        return {"status": "unavailable", "message": "Power profiles need power-profiles-daemon, which is not here."}
    if profile not in power_profiles()[1]:
        return {"status": "error", "message": "This computer has no such power profile."}
    if system.run([tool, "set", profile]) is None:
        return {"status": "error", "message": "The power profile did not change."}
    return {"status": "ok"}
