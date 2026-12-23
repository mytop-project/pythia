"""Settings > Controls (tracker #1002): which face button confirms, the stick's dead zone and each controller's
button labels, kept in a pythia.conf of the test's own and given back by get_ui_config."""

import os
from tempfile import TemporaryDirectory
from unittest import TestCase, mock

from pythia import autostart, settings
from pythia.ui.backend import Backend
from pythia.util.settings import SettingsIO


class ControllerSettingsTest(TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = os.path.join(directory.name, "pythia.conf")
        config = SettingsIO(self.path)
        patch = mock.patch.multiple(
            settings, sio=config, read_setting=config.read_setting, write_setting=config.write_setting
        )
        patch.start()
        self.addCleanup(patch.stop)
        sign_in = mock.patch.object(autostart, "enabled", return_value=False)
        sign_in.start()
        self.addCleanup(sign_in.stop)
        self.backend = Backend.__new__(Backend)
        self.backend._error_console = False

    def config(self):
        answer = self.backend.get_ui_config()
        self.assertEqual(answer["status"], "ok")
        return answer

    def test_nothing_set_reads_as_pythia_always_behaved(self):
        config = self.config()
        self.assertEqual(config["controller_confirm"], "south")
        self.assertEqual(config["controller_dead_zone"], 55)
        self.assertEqual(config["controller_labels"], {})

    def test_the_confirm_button_is_kept(self):
        self.assertEqual(self.backend.set_controller_confirm("east")["status"], "ok")
        self.assertEqual(self.config()["controller_confirm"], "east")
        self.assertEqual(SettingsIO(self.path).read_setting("controller_confirm"), "east")
        self.assertEqual(self.backend.set_controller_confirm("north")["status"], "error")
        self.assertEqual(self.config()["controller_confirm"], "east")

    def test_the_dead_zone_is_kept_within_its_range(self):
        self.assertEqual(self.backend.set_controller_dead_zone(30)["status"], "ok")
        self.assertEqual(self.config()["controller_dead_zone"], 30)
        for wrong in (5, 95, True, "40"):
            self.assertEqual(self.backend.set_controller_dead_zone(wrong)["status"], "error")
        self.assertEqual(self.config()["controller_dead_zone"], 30)

    def test_labels_are_per_controller_and_automatic_removes_them(self):
        self.assertEqual(self.backend.set_controller_labels("8BitDo Pro 2", "nintendo")["status"], "ok")
        self.assertEqual(
            self.backend.set_controller_labels("DualSense Wireless Controller", "playstation")["status"], "ok"
        )
        self.assertEqual(
            self.config()["controller_labels"],
            {"8BitDo Pro 2": "nintendo", "DualSense Wireless Controller": "playstation"},
        )
        self.assertEqual(self.backend.set_controller_labels("8BitDo Pro 2", "")["status"], "ok")
        self.assertEqual(self.config()["controller_labels"], {"DualSense Wireless Controller": "playstation"})
        self.assertEqual(self.backend.set_controller_labels("8BitDo Pro 2", "sega")["status"], "error")
        self.assertEqual(self.backend.set_controller_labels("  ", "xbox")["status"], "error")

    def test_a_hand_edited_file_cannot_give_the_screens_what_they_do_not_draw(self):
        settings.write_setting("controller_confirm", "north")
        settings.write_setting("controller_dead_zone", "lots")
        settings.write_setting("controller_labels", '{"Pad": "sega", "Other": "xbox"}')
        config = self.config()
        self.assertEqual(config["controller_confirm"], "south")
        self.assertEqual(config["controller_dead_zone"], 55)
        self.assertEqual(config["controller_labels"], {"Other": "xbox"})
        settings.write_setting("controller_dead_zone", "200")
        settings.write_setting("controller_labels", "[1, 2]")
        config = self.config()
        self.assertEqual(config["controller_dead_zone"], 90)
        self.assertEqual(config["controller_labels"], {})
