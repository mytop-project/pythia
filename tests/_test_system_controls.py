"""The machine's controls for the Quick Menu (pythia.system; tracker #1002, step 6c): sound through pactl or wpctl,
backlight brightness, load, warmth and power profiles. Programs are mocked and /proc and /sys are temp folders of
the test's own: nothing on the machine running the tests is read or changed."""

import json
import tempfile
from pathlib import Path
from unittest import TestCase, mock

from pythia import system
from pythia.ipc import results
from pythia.system import audio, display, performance


class FakeTools:
    """Stands in for system.tool and system.run: the tools present and what each command prints."""

    def __init__(self, present: set[str], answers: dict[tuple[str, ...], str | None]):
        self.present = present
        self.answers = answers
        self.calls: list[list[str]] = []

    def tool(self, name: str) -> str | None:
        return f"/usr/bin/{name}" if name in self.present else None

    def run(self, args: list[str]) -> str | None:
        self.calls.append(args)
        key = (Path(args[0]).name, *args[1:])
        return self.answers.get(key)

    def __enter__(self):
        self._patches = [mock.patch.object(system, "tool", self.tool), mock.patch.object(system, "run", self.run)]
        for patch in self._patches:
            patch.start()
        return self

    def __exit__(self, *exc):
        for patch in self._patches:
            patch.stop()


SINKS = json.dumps(
    [
        {"name": "alsa_output.speakers", "description": "Speakers"},
        {"name": "alsa_output.hdmi", "description": "HDMI"},
    ]
)


class AudioTests(TestCase):
    def pactl(self, extra: dict | None = None):
        answers: dict[tuple[str, ...], str | None] = {
            ("pactl", "get-default-sink"): "alsa_output.hdmi\n",
            (
                "pactl",
                "get-sink-volume",
                "@DEFAULT_SINK@",
            ): "Volume: front-left: 29491 /  45% / -20 dB,   front-right: 29491 /  47% / -20 dB\n",
            ("pactl", "get-sink-mute", "@DEFAULT_SINK@"): "Mute: yes\n",
            ("pactl", "--format=json", "list", "sinks"): SINKS,
        }
        answers.update(extra or {})
        return FakeTools({"pactl"}, answers)

    def test_pactl_reads_outputs_volume_and_mute(self):
        with self.pactl():
            answer = audio.status()
        self.assertEqual(answer["via"], "pactl")
        self.assertEqual(answer["volume"], 46)
        self.assertTrue(answer["muted"])
        self.assertEqual([o["id"] for o in answer["outputs"] if o["default"]], ["alsa_output.hdmi"])
        self.assertEqual(results.answer_problems(answer, results.GetAudioStatusResult), [])

    def test_wpctl_alone_gives_volume_and_mute_without_outputs(self):
        tools = FakeTools({"wpctl"}, {("wpctl", "get-volume", "@DEFAULT_AUDIO_SINK@"): "Volume: 0.30 [MUTED]\n"})
        with tools:
            answer = audio.status()
        self.assertEqual(
            (answer["available"], answer["volume"], answer["muted"], answer["outputs"]), (True, 30, True, [])
        )

    def test_no_sound_tools_says_why(self):
        with FakeTools(set(), {}):
            answer = audio.status()
        self.assertFalse(answer["available"])
        self.assertEqual(answer["reason"], audio.UNAVAILABLE)
        self.assertEqual(audio.set_volume(50)["status"], "unavailable")

    def test_volume_is_kept_between_0_and_100(self):
        with self.pactl({("pactl", "set-sink-volume", "@DEFAULT_SINK@", "100%"): ""}) as tools:
            self.assertEqual(audio.set_volume(140)["status"], "ok")
        self.assertIn(["/usr/bin/pactl", "set-sink-volume", "@DEFAULT_SINK@", "100%"], tools.calls)

    def test_wpctl_volume_is_a_fraction(self):
        tools = FakeTools({"wpctl"}, {("wpctl", "set-volume", "@DEFAULT_AUDIO_SINK@", "0.25"): ""})
        with tools:
            self.assertEqual(audio.set_volume(25)["status"], "ok")

    def test_mute_and_a_failed_command(self):
        with self.pactl({("pactl", "set-sink-mute", "@DEFAULT_SINK@", "0"): ""}):
            self.assertEqual(audio.set_muted(False)["status"], "ok")
            self.assertEqual(audio.set_muted(True)["status"], "error")

    def test_output_must_be_one_listed(self):
        with self.pactl({("pactl", "set-default-sink", "alsa_output.speakers"): ""}):
            self.assertEqual(audio.set_output("alsa_output.speakers")["status"], "ok")
            self.assertEqual(audio.set_output("bluez_output.gone")["status"], "error")


def backlight(root: Path, name: str, level: int, top: int, kind: str = "raw") -> None:
    folder = root / name
    folder.mkdir(parents=True)
    (folder / "brightness").write_text(f"{level}\n")
    (folder / "max_brightness").write_text(f"{top}\n")
    (folder / "type").write_text(f"{kind}\n")


class DisplayTests(TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    def test_firmware_backlight_first_as_a_percentage(self):
        backlight(self.root, "acpi_video0", 5, 10, "firmware")
        backlight(self.root, "amdgpu_bl0", 128, 255)
        answer = display.status(self.root)
        self.assertEqual(
            [(b["id"], b["brightness"]) for b in answer["backlights"]], [("acpi_video0", 50), ("amdgpu_bl0", 50)]
        )
        self.assertEqual(results.answer_problems(answer, results.GetDisplayStatusResult), [])

    def test_no_backlight(self):
        answer = display.status(self.root / "missing")
        self.assertFalse(answer["available"])
        self.assertEqual(display.set_brightness(50, root=self.root)["status"], "unavailable")

    def test_brightnessctl_then_logind_and_never_dark(self):
        backlight(self.root, "intel_backlight", 100, 1000)
        ctl = ("brightnessctl", "--class=backlight", "--device=intel_backlight", "set", "1%")
        with FakeTools({"brightnessctl"}, {ctl: ""}):
            self.assertEqual(display.set_brightness(0, root=self.root)["status"], "ok")
        logind = (
            "busctl",
            "call",
            "org.freedesktop.login1",
            "/org/freedesktop/login1/session/auto",
            "org.freedesktop.login1.Session",
            "SetBrightness",
            "ssu",
            "backlight",
            "intel_backlight",
            "400",
        )
        with FakeTools({"busctl"}, {logind: ""}):
            self.assertEqual(display.set_brightness(40, root=self.root)["status"], "ok")
        with FakeTools(set(), {}):
            self.assertEqual(display.set_brightness(40, root=self.root)["status"], "unavailable")


class PerformanceTests(TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        (self.root / "proc").mkdir()
        (self.root / "sys").mkdir()

    def tearDown(self):
        self.tmp.cleanup()

    def zone(self, name: str, millidegrees: int, trips: dict[str, int]) -> None:
        folder = self.root / "sys" / "thermal" / name
        folder.mkdir(parents=True)
        (folder / "temp").write_text(f"{millidegrees}\n")
        for index, (kind, mark) in enumerate(trips.items()):
            (folder / f"trip_point_{index}_type").write_text(f"{kind}\n")
            (folder / f"trip_point_{index}_temp").write_text(f"{mark}\n")

    def test_thermal_level_from_trip_points(self):
        self.zone("thermal_zone0", 50000, {"passive": 70000, "critical": 100000})
        self.zone("thermal_zone1", 88000, {"passive": 80000, "hot": 90000, "critical": 105000})
        self.assertEqual(performance.thermal(self.root / "sys"), (88, "warm"))

    def test_thermal_without_trips_uses_fixed_marks_and_hwmon(self):
        self.zone("thermal_zone0", 96000, {})
        self.assertEqual(performance.thermal(self.root / "sys")[1], "critical")
        other = self.root / "other"
        sensor = other / "hwmon" / "hwmon0"
        sensor.mkdir(parents=True)
        (sensor / "temp1_input").write_text("91000\n")
        (sensor / "temp1_crit").write_text("100000\n")
        self.assertEqual(performance.thermal(other), (91, "hot"))
        self.assertEqual(performance.thermal(self.root / "nothing"), (None, "unknown"))

    def test_memory_and_cpu(self):
        proc = self.root / "proc"
        (proc / "meminfo").write_text(
            "MemTotal:       16000000 kB\nMemFree:         1000000 kB\nMemAvailable:    4000000 kB\n"
        )
        self.assertEqual(performance.memory_percent(proc), 75)
        reads = iter(["cpu  100 0 100 800 0 0 0 0 0 0\n", "cpu  150 0 150 900 0 0 0 0 0 0\n"])
        with mock.patch.object(performance, "_read", lambda path: next(reads) if path.name == "stat" else None):
            self.assertEqual(performance.cpu_percent(proc, interval=0), 50)

    def test_power_profiles(self):
        listed = (
            "  performance:\n    CpuDriver:\tintel_pstate\n\n"
            "* balanced:\n    CpuDriver:\tintel_pstate\n\n  power-saver:\n"
        )
        answers = {("powerprofilesctl", "list"): listed, ("powerprofilesctl", "get"): "balanced\n"}
        with FakeTools({"powerprofilesctl"}, {**answers, ("powerprofilesctl", "set", "power-saver"): ""}):
            self.assertEqual(performance.power_profiles(), ("balanced", ["performance", "balanced", "power-saver"]))
            self.assertEqual(performance.set_power_profile("power-saver")["status"], "ok")
            self.assertEqual(performance.set_power_profile("turbo")["status"], "error")
        with FakeTools(set(), {}):
            self.assertEqual(performance.set_power_profile("balanced")["status"], "unavailable")

    def test_status_matches_its_schema_type(self):
        with FakeTools(set(), {}):
            answer = performance.status(self.root / "proc", self.root / "sys")
        self.assertEqual(answer["thermal"], "unknown")
        self.assertEqual(results.answer_problems(answer, results.GetPerformanceStatusResult), [])
