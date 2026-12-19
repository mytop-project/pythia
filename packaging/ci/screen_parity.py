"""CI only (.github/workflows/screen-parity.yml, tracker issue #1003, second check): compare the Gaming Mode screens
Pythia offers with the ones OniiDroid offers, and fail on every OniiDroid screen Pythia lacks unless the owner has
decided Pythia goes without it.

    python3 packaging/ci/screen_parity.py ONIIDROID_INVENTORY.json OUT_DIR

ONIIDROID_INVENTORY.json is OniiDroid's own screen list, written by its Gaming Mode screen walk
(mytop-project/oniidroid .github/workflows/gaming-screen-walk.yml) from its navigation and Settings catalog.

Pythia's list is read from its source, from the same declarations the window uses:
- the Gaming Mode sections Pythia hands the shared frame (`sections = listOf(...)` in PythiaGamingHost.kt);
- its Settings categories: none while Settings is Pythia's own flat page (PythiaGamingSettings), because the shared
  host contract carries one page of rows and no categories (tracker #1002, O3). If Pythia starts drawing the shared
  Settings catalog, this script stops and says so, because then only the running window can list the categories.
Reading source is the interim. The design's end state is `pythia-ui --list-screens`, which belongs with the screens.

Quick Menu and Search are listed but not compared yet: both exist in Pythia in some form (#1002, section 3), and
whether they match needs the running window, not the source.

Allowed differences live in packaging/ci/screen-parity-allowed.json: each entry names an OniiDroid screen id, the
owner's decision that Pythia goes without it (a DECISIONS id or tracker issue) and the reason. It starts empty.
"""

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "ui-native" / "src"
HOST = UI / "desktopNativeMain" / "kotlin" / "dev" / "mytop" / "pythia" / "ui" / "PythiaGamingHost.kt"
SETTINGS = UI / "desktopNativeMain" / "kotlin" / "dev" / "mytop" / "pythia" / "ui" / "PythiaGamingSettings.kt"
ALLOWED = Path(__file__).resolve().parent / "screen-parity-allowed.json"
NOT_COMPARED = {"quick-menu", "search"}
# The ids OniiDroid's walk gives each shared section (GamingScreenWalkTest: GAMES is "retro-games", the rest are
# the enum name in lower case with dashes).
SECTION_IDS = {"GAMES": "retro-games"}


def section_id(name: str) -> str:
    return SECTION_IDS.get(name, name.lower().replace("_", "-"))


def pythia_screens() -> tuple[dict[str, str], list[str]]:
    """Pythia's screens, id to where it was read; and notes on what could not be read."""
    notes: list[str] = []
    host = HOST.read_text(encoding="utf-8")
    match = re.search(r"sections\s*=\s*listOf\(([^)]*)\)", host)
    if match is None:
        raise SystemExit(f"Could not find the sections Pythia hands Gaming Mode in {HOST.relative_to(ROOT)}")
    names = re.findall(r"GamingSection\.([A-Z_]+)", match.group(1))
    if not names:
        raise SystemExit(f"The sections list in {HOST.relative_to(ROOT)} names no GamingSection")
    screens = {section_id(name): f"PythiaGamingHost.kt sections ({name})" for name in names}

    sources = "\n".join(path.read_text(encoding="utf-8") for path in UI.rglob("*.kt"))
    if re.search(r"\bSettingsCatalogView\s*\(|\bCatalogNavigator\s*\(", sources):
        raise SystemExit(
            "Pythia now draws the shared Settings catalog, so its categories can only be listed by the running "
            "window. Add `pythia-ui --list-screens` and read that here instead of the source."
        )
    if "settings" in screens:
        pages = len(re.findall(r"\bGamingSettingsPage\(", SETTINGS.read_text(encoding="utf-8")))
        notes.append(
            f"Settings is Pythia's own page (PythiaGamingSettings, {pages} page), with no categories, so it offers "
            "none of OniiDroid's Settings categories."
        )
    for screen in NOT_COMPARED:
        screens.setdefault(screen, "not compared yet")
    return screens, notes


def main() -> int:
    if len(sys.argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    inventory_path, out = Path(sys.argv[1]), Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)
    oniidroid = json.loads(inventory_path.read_text(encoding="utf-8"))
    allowed = {entry["id"]: entry for entry in json.loads(ALLOWED.read_text(encoding="utf-8"))}
    for entry in allowed.values():
        if not entry.get("decision") or not entry.get("reason"):
            raise SystemExit(f"Allowed difference {entry.get('id')} needs the owner's decision and a reason")
    pythia, notes = pythia_screens()

    rows, missing = [], []
    for screen in oniidroid:
        screen_id, label = screen["id"], screen.get("label", screen["id"])
        if screen_id in NOT_COMPARED:
            result = "not compared yet"
        elif screen_id in pythia:
            result = "present"
        elif screen_id in allowed:
            result = f"allowed ({allowed[screen_id]['decision']})"
        else:
            result = "MISSING"
            missing.append(screen_id)
        rows.append({"id": screen_id, "label": label, "result": result})
    known = {screen["id"] for screen in oniidroid}
    if any(screen_id.startswith("settings/") for screen_id in known):
        # OniiDroid lists Settings by its categories; Pythia's Settings section is the same place.
        known.add("settings")
    extra = sorted(set(pythia) - known - NOT_COMPARED)

    report = {"oniidroid": len(oniidroid), "missing": missing, "pythia_only": extra, "rows": rows, "notes": notes}
    (out / "parity.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    lines = [
        f"### Gaming Mode screens: Pythia against OniiDroid ({len(missing)} missing of {len(oniidroid)})",
        "",
        "| OniiDroid screen | Label | Pythia |",
        "|---|---|---|",
        *(f"| {row['id']} | {row['label']} | {row['result']} |" for row in rows),
        "",
    ]
    if extra:
        lines.append(f"Pythia only: {', '.join(extra)}.")
    lines.extend(notes)
    lines.append("Pythia's list is read from its source (sections and Settings); see packaging/ci/screen_parity.py.")
    summary = "\n".join(lines) + "\n"
    (out / "summary.md").write_text(summary, encoding="utf-8")
    print(summary)
    return 1 if missing else 0


if __name__ == "__main__":
    sys.exit(main())
