"""Sound for the Quick Menu's Audio section: the outputs, the default one's volume and mute, and changing them.

PulseAudio's ``pactl`` (also PipeWire's own pulse server) gives the outputs and the volume; PipeWire's ``wpctl``
alone gives the volume and mute only. Nothing is kept by Pythia: the desktop's sound server remembers."""

import json
import re

from pythia import system

UNAVAILABLE = "Pythia changes sound through PipeWire or PulseAudio (wpctl or pactl), which are not here."


def _status(available: bool, reason: str | None = None, via: str | None = None, **fields) -> dict:
    answer = {
        "status": "ok",
        "available": available,
        "reason": reason,
        "via": via,
        "volume": None,
        "muted": None,
        "outputs": [],
    }
    answer.update(fields)
    return answer


def _pactl_volume(text: str | None) -> int | None:
    found = re.findall(r"(\d+)%", text or "")
    return round(sum(int(v) for v in found) / len(found)) if found else None


def _pactl_outputs(pactl: str, default: str | None) -> list[dict]:
    text = system.run([pactl, "--format=json", "list", "sinks"])
    try:
        sinks = json.loads(text) if text else []
    except ValueError:
        sinks = []
    outputs = []
    for sink in sinks if isinstance(sinks, list) else []:
        name = sink.get("name") if isinstance(sink, dict) else None
        if isinstance(name, str) and name:
            label = sink.get("description") or name
            outputs.append({"id": name, "name": str(label), "default": name == default})
    return outputs


def status() -> dict:
    """What the default output plays at, and the outputs to choose from where they can be listed."""
    pactl = system.tool("pactl")
    if pactl:
        default = (system.run([pactl, "get-default-sink"]) or "").strip() or None
        volume = _pactl_volume(system.run([pactl, "get-sink-volume", "@DEFAULT_SINK@"]))
        mute = system.run([pactl, "get-sink-mute", "@DEFAULT_SINK@"])
        muted = None if mute is None else mute.strip().lower().endswith("yes")
        if volume is not None or default is not None:
            return _status(True, via="pactl", volume=volume, muted=muted, outputs=_pactl_outputs(pactl, default))
    wpctl = system.tool("wpctl")
    if wpctl:
        text = system.run([wpctl, "get-volume", "@DEFAULT_AUDIO_SINK@"])
        match = re.search(r"Volume:\s*([0-9.]+)", text or "")
        if match:
            return _status(
                True, via="wpctl", volume=round(float(match.group(1)) * 100), muted="[MUTED]" in (text or "")
            )
    if pactl or wpctl:
        return _status(False, "The sound server did not answer.")
    return _status(False, UNAVAILABLE)


def _done(output: str | None, failed: str) -> dict:
    return {"status": "ok"} if output is not None else {"status": "error", "message": failed}


def set_volume(percent: int) -> dict:
    percent = system.clamp_percent(percent)
    pactl = system.tool("pactl")
    if pactl:
        return _done(
            system.run([pactl, "set-sink-volume", "@DEFAULT_SINK@", f"{percent}%"]), "The volume did not change."
        )
    wpctl = system.tool("wpctl")
    if wpctl:
        return _done(
            system.run([wpctl, "set-volume", "@DEFAULT_AUDIO_SINK@", f"{percent / 100:.2f}"]),
            "The volume did not change.",
        )
    return {"status": "unavailable", "message": UNAVAILABLE}


def set_muted(muted: bool) -> dict:
    flag = "1" if muted else "0"
    pactl = system.tool("pactl")
    if pactl:
        return _done(system.run([pactl, "set-sink-mute", "@DEFAULT_SINK@", flag]), "Mute did not change.")
    wpctl = system.tool("wpctl")
    if wpctl:
        return _done(system.run([wpctl, "set-mute", "@DEFAULT_AUDIO_SINK@", flag]), "Mute did not change.")
    return {"status": "unavailable", "message": UNAVAILABLE}


def set_output(output_id: str) -> dict:
    pactl = system.tool("pactl")
    if not pactl:
        return {"status": "unavailable", "message": "Choosing the output needs pactl, which is not here."}
    known = [o["id"] for o in _pactl_outputs(pactl, None)]
    if output_id not in known:
        return {"status": "error", "message": "That output is not connected any more."}
    return _done(system.run([pactl, "set-default-sink", output_id]), "The output did not change.")
