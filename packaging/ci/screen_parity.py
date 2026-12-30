"""CI only (.github/workflows/screen-parity.yml, tracker issue #1003, second check): compare the Gaming Mode screens
Pythia offers with the ones OniiDroid offers, and fail on every OniiDroid screen Pythia lacks unless the owner has
decided Pythia goes without it.

    python3 packaging/ci/screen_parity.py ONIIDROID_INVENTORY.json OUT_DIR

ONIIDROID_INVENTORY.json is OniiDroid's own screen list, written by its Gaming Mode screen walk
(mytop-project/oniidroid .github/workflows/gaming-screen-walk.yml) from its navigation and Settings catalog.

Pythia's list is read from its source, from the same declarations the window uses:
- the Gaming Mode sections Pythia hands the shared frame (`sections = listOf(...)` in PythiaGamingHost.kt);
- its Settings categories: the rows of the Settings root catalog (`pythiaSettingsCatalog` in PythiaSettingsCatalog.kt,
  each a `NestedScreenItem("<id>", ...)`), which the shared renderer draws as Settings' categories (tracker #1002,
  Design A step A5). Their ids are OniiDroid's category ids where the meaning is the same, so each reads as
  `settings/<id>`.
Nested routes are included only when the actual host call and shared renderer edges are present at the pinned shared
UI source. Reading source is the interim; it is not a native screen walk. The design's end state is
`pythia-ui --list-screens`, which belongs with the screens.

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
SETTINGS = UI / "desktopNativeMain" / "kotlin" / "dev" / "mytop" / "pythia" / "ui" / "PythiaSettingsCatalog.kt"
ALLOWED = Path(__file__).resolve().parent / "screen-parity-allowed.json"
NOT_COMPARED = {"quick-menu", "search"}
# The ids OniiDroid's walk gives each shared section (GamingScreenWalkTest: GAMES is "retro-games", the rest are
# the enum name in lower case with dashes).
SECTION_IDS = {"GAMES": "retro-games"}
HOST_UI = HOST.parent
SHARED_UI = ROOT / "ui-native/vendor/mytop-ui/components/src/commonMain/kotlin/dev/droidtop"
SHARED_ROUTE_FILES = {
    "shell": "shell/gamepad/GamingModeShell.kt",
    "pc": "shell/gamepad/GamingPcGamesScreen.kt",
    "shelves": "shell/gamepad/PcOverviewShelves.kt",
    "detail": "shell/gamepad/GamingGameScreen.kt",
    "quick": "shell/gamepad/GamingShellQuickMenu.kt",
    "feature": "library/settings/PluginFeatureCard.kt",
}
HOST_ROUTE_FILES = {
    "front": "PythiaFrontDoor.kt",
    "host": "PythiaGamingHost.kt",
    "details": "PythiaSharedDetails.kt",
    "panels": "PythiaQuickPanels.kt",
    "quick": "PythiaQuickMenu.kt",
    "plugins": "PythiaPluginCatalogs.kt",
    "fallback": "LibraryScreen.kt",
    "settings": "PythiaSettingsCatalog.kt",
    "accounts": "PythiaSettingsLibrary.kt",
}


def nested_screens(host: dict[str, str], shared: dict[str, str]) -> dict[str, str]:
    """Recognize actual linked source routes; absence of any required edge leaves the screen missing."""

    def has(files: dict[str, str], name: str, *patterns: str) -> bool:
        return all(re.search(pattern, files.get(name, ""), re.S) for pattern in patterns)

    result = {}
    front = has(host, "front", r"pythiaGamingHost\(", r"GamingShellContent\(")
    if front and has(shared, "shell", r"section == GamingSection.PC_GAMES\)\s*\{\s*GamingPcGamesScreen\("):
        if has(
            shared, "pc", r"GamingGridTab.entries.map \{ gamingGridGames\(", r"GamepadAction.R -> showTab\("
        ) and has(shared, "shelves", r'ALL\("All games"\)', r"GamingGridTab.ALL -> true"):
            result["pc-games-all"] = "shared GamingPcGamesScreen / GamingGridTab.ALL"

    detail = (
        front
        and has(host, "host", r"details = PythiaSharedDetails\(")
        and has(shared, "shell", r"if \(openGame != null\) \{\s*GamingGameScreen\(")
        and has(
            shared,
            "detail",
            r"details\?\.actions\(entry.id\)",
            r"val opens = action.menu",
            r"pageMenu = PageMenu\(next.title",
        )
        and has(
            host,
            "details",
            r'GamingGameAction\(if \(primary\?\.via == "emulator"\) "Emulator compatibility" '
            r'else "Engine compatibility", menu = suspend \{ engineMenu\(',
        )
    )
    if detail and has(
        host,
        "details",
        r"val report = connection.call \{ getPlatformStatus\(id\) \}",
        r'title = "Engine compatibility"',
    ):
        result["game-compatibility-pc"] = "PythiaSharedDetails.engineMenu / shared game action menu"
    if detail and has(
        host,
        "details",
        r"if \(rom != null\) return emulatorMenu\(id, rom\)",
        r"fun emulatorMenu\(",
        r'title = "Emulator compatibility"',
    ):
        result["game-compatibility-rom"] = "PythiaSharedDetails.emulatorMenu / shared game action menu"

    quick = (
        front
        and has(host, "host", r"quickPanels = PythiaQuickPanels\(connection, settingsState\)")
        and has(shared, "shell", r"if \(quickOpen\) \{\s*GamingShellQuickMenu\(")
        and has(shared, "quick", r"host.quickPanels\?\.catalogPanel\(section\)", r"CatalogNavigator\(root = catalog,")
        and has(host, "fallback", r"PythiaQuickPanels\(connection, quickSettings, walk\)", r"panels = quickPanels,")
        and has(host, "quick", r"panels.catalogPanel\(section\)", r"CatalogNavigator\(root = catalog,")
        and has(
            host,
            "panels",
            r"pluginCatalog = pluginsScreen\(settingsState, pluginWalk\)",
            r"if \(section == QuickSection.PLUGINS\) pluginCatalog",
        )
        and has(
            host, "plugins", r"val answer = state.connection.call \{ getAllPlugins\(\) \}", r"PluginFeatureCard.row\("
        )
    )
    if quick:
        result["quick-menu-plugins"] = "both shell routes open existing Pythia plugin catalog / shared navigator"
    if (
        quick
        and has(
            host,
            "plugins",
            r"panel = pluginDetail\(",
            r"private fun pluginDetail\(",
            r"connection.call \{ getAllPlugins\(\) \}",
        )
        and has(shared, "feature", r"inline = panel,")
    ):
        result["quick-menu-plugin-detail"] = "shared PluginFeatureCard inline panel / actual Pythia plugin detail"

    if has(
        host, "settings", r'NestedScreenItem\("pref-gaming-accounts-and-sources".*?inline = sourcesScreen\(state\)'
    ) and has(
        host,
        "accounts",
        r"inline = sourceScreen\(state, id, name\)",
        r"fun sourceScreen\(",
        r"connection.call \{ getAccountPlugins\(\) \}",
        r'source\["connected"\].flag\(\) == true',
        r"connection.call \{ syncAccount\(id\) \}",
    ):
        result["accounts-connected-detail"] = "Settings sourcesScreen -> sourceScreen / connected provider actions"
    # No permissions-review: the present Pythia runtime does not enforce individual plugin grants.
    return result


def route_sources(shared_root: Path = SHARED_UI) -> tuple[dict[str, str], dict[str, str]]:
    host = {key: (HOST_UI / name).read_text(encoding="utf-8") for key, name in HOST_ROUTE_FILES.items()}
    shared = {key: (shared_root / name).read_text(encoding="utf-8") for key, name in SHARED_ROUTE_FILES.items()}
    return host, shared


def section_id(name: str) -> str:
    return SECTION_IDS.get(name, name.lower().replace("_", "-"))


def pythia_screens(shared_root: Path = SHARED_UI) -> tuple[dict[str, str], list[str]]:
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

    if "settings" in screens:
        catalog = SETTINGS.read_text(encoding="utf-8")
        root = re.search(r"fun pythiaSettingsCatalog\(.*?\n\)\n", catalog, re.S)
        if root is None:
            raise SystemExit(f"No pythiaSettingsCatalog (the Settings root) in {SETTINGS.relative_to(ROOT)}")
        categories = re.findall(r'\bNestedScreenItem\(\s*"([^"]+)"', root.group(0))
        if not categories:
            raise SystemExit(f"Pythia's Settings root in {SETTINGS.relative_to(ROOT)} opens no category")
        for category in categories:
            screens[f"settings/{category}"] = f"PythiaSettingsCatalog.kt Settings root ({category})"
    try:
        host_routes, shared_routes = route_sources(shared_root)
    except FileNotFoundError as exc:
        notes.append(f"Pinned shared nested-route evidence unavailable: {exc.filename}")
    else:
        screens.update(nested_screens(host_routes, shared_routes))
        notes.append(
            "Nested routes are source-linked evidence from Pythia and the pinned mytop-ui renderer, "
            "not a native screen walk."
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
    lines.append(
        "Pythia's list is read from actual source route declarations and the pinned shared renderer; "
        "see packaging/ci/screen_parity.py."
    )
    summary = "\n".join(lines) + "\n"
    (out / "summary.md").write_text(summary, encoding="utf-8")
    print(summary)
    return 1 if missing else 0


if __name__ == "__main__":
    sys.exit(main())
