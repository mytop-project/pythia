"""Screen brightness for the Quick Menu's Display section: each backlight ``/sys/class/backlight`` lists, as a
percentage, and setting it through ``brightnessctl`` or logind's SetBrightness (both work without root). Pythia
never writes to ``/sys`` itself."""

from pathlib import Path
from typing import Any

from pythia import system

SYS_BACKLIGHT = Path("/sys/class/backlight")
NO_BACKLIGHT = "This computer has no screen brightness Pythia can change (no backlight is listed)."


def _read_int(path: Path) -> int | None:
    try:
        return int(path.read_text(encoding="ascii").strip())
    except (OSError, ValueError):
        return None


def _backlights(root: Path) -> list[dict[str, Any]]:
    found: list[dict[str, Any]] = []
    try:
        entries = sorted(root.iterdir())
    except OSError:
        return found
    for entry in entries:
        level, top = _read_int(entry / "brightness"), _read_int(entry / "max_brightness")
        if level is None or not top:
            continue
        kind = (entry / "type").read_text(encoding="ascii").strip() if (entry / "type").is_file() else ""
        found.append(
            {"id": entry.name, "name": entry.name, "brightness": round(level * 100 / top), "_max": top, "_type": kind}
        )
    # A firmware or platform backlight drives the panel itself; a raw one is the last choice (the kernel's own order).
    found.sort(key=lambda b: {"firmware": 0, "platform": 1}.get(b["_type"], 2))
    return found


def status(root: Path = SYS_BACKLIGHT) -> dict:
    lights = _backlights(root)
    if not lights:
        return {"status": "ok", "available": False, "reason": NO_BACKLIGHT, "backlights": []}
    shown = [{k: v for k, v in light.items() if not k.startswith("_")} for light in lights]
    return {"status": "ok", "available": True, "reason": None, "backlights": shown}


def set_brightness(percent: int, backlight_id: str = "", root: Path = SYS_BACKLIGHT) -> dict:
    lights = _backlights(root)
    light = (
        next((b for b in lights if b["id"] == backlight_id), None) if backlight_id else (lights[0] if lights else None)
    )
    if light is None:
        return {"status": "unavailable", "message": NO_BACKLIGHT}
    # Never all the way dark: a screen at 0 can leave the person unable to see to turn it back up.
    percent = max(1, system.clamp_percent(percent))
    brightnessctl = system.tool("brightnessctl")
    if (
        brightnessctl
        and system.run([brightnessctl, "--class=backlight", f"--device={light['id']}", "set", f"{percent}%"])
        is not None
    ):
        return {"status": "ok"}
    busctl = system.tool("busctl")
    if busctl:
        raw = max(1, round(light["_max"] * percent / 100))
        args = [
            busctl,
            "call",
            "org.freedesktop.login1",
            "/org/freedesktop/login1/session/auto",
            "org.freedesktop.login1.Session",
            "SetBrightness",
            "ssu",
            "backlight",
            light["id"],
            str(raw),
        ]
        if system.run(args) is not None:
            return {"status": "ok"}
        return {"status": "error", "message": "The desktop did not change the brightness."}
    return {
        "status": "unavailable",
        "message": "Changing brightness needs brightnessctl or logind, which are not here.",
    }
