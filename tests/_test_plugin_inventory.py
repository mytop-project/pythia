"""Real backend settings methods: inventory is not a permission decision."""

import threading
import unittest
from unittest.mock import Mock, patch

from pythia.plugins import PluginMeta
from pythia.ui.backend import Backend


class PluginInventoryTests(unittest.TestCase):
    def setUp(self):
        self.backend = Backend.__new__(Backend)
        self.backend._plugin_enable_lock = threading.Lock()
        self.a = PluginMeta()
        self.a.id, self.a.display_name = "a", "One"
        self.dupe = PluginMeta()
        self.dupe.id, self.dupe.display_name = "a", "Two"
        self.b = PluginMeta()
        self.b.id, self.b.display_name = "b", "Three"

    def test_inventory_reports_real_instances_and_identity_conflict(self):
        with (
            patch("pythia.plugins.registry.all_plugins", return_value=[self.a, self.dupe, self.b]),
            patch("pythia.plugins.registry.discover_external", return_value=[self.dupe]),
            patch("pythia.plugins.registry.discover_folder_plugins", return_value=[self.b]),
            patch("pythia.plugins.registry.get_enabled_plugin_ids", return_value=None),
        ):
            rows = self.backend.get_all_plugins()
        by_name = {row["display_name"]: row for row in rows}
        self.assertEqual(by_name["One"]["origin"], "Built-in")
        self.assertEqual(by_name["Two"]["origin"], "Python package")
        self.assertEqual(by_name["Three"]["origin"], "Drop-in folder")
        self.assertTrue(by_name["One"]["identity_conflict"])
        self.assertTrue(by_name["Two"]["identity_conflict"])
        self.assertFalse(by_name["One"]["enabled"])
        self.assertFalse(by_name["Two"]["enabled"])
        self.assertTrue(by_name["Three"]["enabled"])
        self.assertFalse(by_name["Three"]["identity_conflict"])

    def test_duplicate_unknown_and_last_disable_do_not_mutate(self):
        save = Mock()
        with (
            patch("pythia.plugins.registry.all_plugins", return_value=[self.a, self.dupe, self.b]),
            patch("pythia.plugins.registry.get_enabled_plugin_ids", return_value=["b"]),
            patch("pythia.plugins.registry.set_enabled_plugin_ids", save),
        ):
            self.assertEqual(self.backend.set_plugin_enabled("a", False)["status"], "unavailable")
            self.assertEqual(self.backend.set_plugin_enabled("missing", True)["status"], "unavailable")
            self.assertEqual(self.backend.set_plugin_enabled("b", False)["status"], "unavailable")
        save.assert_not_called()

    def test_last_operational_plugin_cannot_be_disabled_with_only_conflicts_remaining(self):
        save = Mock()
        with (
            patch("pythia.plugins.registry.all_plugins", return_value=[self.a, self.dupe, self.b]),
            patch("pythia.plugins.registry.get_enabled_plugin_ids", return_value=None),
            patch("pythia.plugins.registry.set_enabled_plugin_ids", save),
        ):
            self.assertEqual(self.backend.set_plugin_enabled("b", False)["status"], "unavailable")
        save.assert_not_called()

    def test_one_multi_category_instance_is_not_a_conflict(self):
        from pythia.plugins import EnginePlugin, LibraryPlugin, engine, library

        class Multi(LibraryPlugin, EnginePlugin):
            id = "multi"

        instance = Multi()
        with (
            patch("pythia.plugins.registry.all_plugins", return_value=[instance]),
            patch("pythia.plugins.registry.get_enabled_plugin_ids", return_value=None),
        ):
            self.assertEqual(library.enabled_plugins(), [instance])
            self.assertEqual(engine.enabled_plugins(), [instance])

    def test_unique_enabled_setting_retains_existing_peers(self):
        save = Mock()
        with (
            patch("pythia.plugins.registry.all_plugins", return_value=[self.a, self.b]),
            patch("pythia.plugins.registry.get_enabled_plugin_ids", return_value=None),
            patch("pythia.plugins.registry.set_enabled_plugin_ids", save),
        ):
            self.assertEqual(self.backend.set_plugin_enabled("a", False)["status"], "ok")
        save.assert_called_once_with(["b"])
