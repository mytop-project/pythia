"""A nested source route is present only when its actual shared-renderer edge is present."""

import os
import runpy
from pathlib import Path
from unittest import SkipTest, TestCase

source = runpy.run_path(str(Path(__file__).resolve().parents[1] / "packaging/ci/screen_parity.py"))
SHARED_UI = source["SHARED_UI"]
nested_screens = source["nested_screens"]
pythia_screens = source["pythia_screens"]
route_sources = source["route_sources"]


class ScreenParityTest(TestCase):
    @classmethod
    def setUpClass(cls):
        shared = Path(os.environ.get("PYTHIA_PARITY_SHARED_SOURCE", str(SHARED_UI)))
        try:
            cls.host, cls.shared = route_sources(shared)
        except FileNotFoundError:
            if "PYTHIA_PARITY_SHARED_SOURCE" in os.environ:
                raise
            raise SkipTest(
                "Pinned mytop-ui sources are not checked out; Screen parity CI checks them explicitly."
            ) from None
        cls.screens, _ = pythia_screens(shared)

    def test_real_nested_routes_do_not_masquerade_as_permission_support(self):
        self.assertTrue(
            {
                "pc-games-all",
                "game-compatibility-pc",
                "game-compatibility-rom",
                "quick-menu-plugins",
                "quick-menu-plugin-detail",
                "accounts-connected-detail",
            }
            <= self.screens.keys()
        )
        self.assertNotIn("permissions-review", self.screens)

    def test_disconnected_source_edges_are_not_present(self):
        for scope, name, edge, route in (
            ("shared", "shell", "GamingPcGamesScreen(", "pc-games-all"),
            ("host", "details", "getPlatformStatus(id)", "game-compatibility-pc"),
            ("host", "details", "return emulatorMenu(id, rom)", "game-compatibility-rom"),
            ("host", "fallback", "panels = quickPanels,", "quick-menu-plugins"),
            ("host", "quick", "CatalogNavigator(root = catalog,", "quick-menu-plugins"),
            ("shared", "feature", "inline = panel,", "quick-menu-plugin-detail"),
            ("host", "accounts", "inline = sourceScreen(state, id, name)", "accounts-connected-detail"),
        ):
            with self.subTest(route=route, edge=edge):
                host, shared = dict(self.host), dict(self.shared)
                sources = host if scope == "host" else shared
                self.assertIn(edge, sources[name])
                sources[name] = sources[name].replace(edge, "DISCONNECTED")
                self.assertNotIn(route, nested_screens(host, shared))
