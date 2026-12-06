import io
import json
import os
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import TestCase, mock

from pythia import gaming_theme_catalog, settings
from pythia.ui.backend import Backend


class ThemeCatalogTest(TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        cache = mock.patch.object(settings, "CACHE_DIR", directory.name)
        cache.start()
        self.addCleanup(cache.stop)
        self.backend = Backend.__new__(Backend)
        self.backend._answer_later = lambda _slot, work: work()

    def test_the_backend_reads_desktop_entries_and_preview_urls(self):
        theme = {
            "name": "Example",
            "reponame": "example",
            "author": "Theme author",
            "url": "https://example.org/theme.git",
            "deprecated": True,
            "screenshots": [{"image": "screens/first preview.png"}],
        }
        index = {"themes": [theme, theme, {**theme, "url": "file:///tmp/theme"}], "themesAndroid": [theme]}
        with mock.patch.object(gaming_theme_catalog, "urlopen", return_value=io.BytesIO(json.dumps(index).encode())):
            answer = self.backend.get_gaming_theme_catalog()
        self.assertEqual(answer["status"], "ok")
        self.assertEqual(
            answer["themes"],
            [
                {
                    "id": "example",
                    "name": "Example",
                    "url": "https://example.org/theme.git",
                    "author": "Theme author",
                    "deprecated": True,
                    "preview_url": gaming_theme_catalog._INDEX_ROOT + "screens/first%20preview.png",
                    "installed_path": None,
                }
            ],
        )

    def test_a_failed_catalog_read_is_retryable(self):
        with mock.patch.object(gaming_theme_catalog, "urlopen", side_effect=OSError("offline")):
            answer = self.backend.get_gaming_theme_catalog()
        self.assertEqual(answer["status"], "error")
        self.assertIn("try again", answer["message"])

    def test_install_publishes_a_complete_theme_and_reuses_its_path(self):
        entry = {"id": "example", "url": "https://example.org/theme.git"}

        def clone(command, **kwargs):
            directory = Path(command[-1])
            directory.mkdir()
            (directory / "theme.xml").write_text("<theme/>", encoding="utf-8")

        with (
            TemporaryDirectory() as directory,
            mock.patch.object(gaming_theme_catalog, "read", return_value=[entry]) as read,
            mock.patch.object(gaming_theme_catalog.subprocess, "run", side_effect=clone) as run,
        ):
            target = Path(directory)
            theme = gaming_theme_catalog.install("example", target)
            self.assertEqual(theme.read_text(encoding="utf-8"), "<theme/>")
            self.assertEqual(gaming_theme_catalog.install("example", target), theme)
            self.assertEqual(list(target.iterdir()), [theme.parent])
            run.assert_called_once()
            read.assert_called_once()

    def test_invalid_download_leaves_no_installed_theme(self):
        entry = {"id": "example", "url": "https://example.org/theme.git"}
        with (
            TemporaryDirectory() as directory,
            mock.patch.object(gaming_theme_catalog, "read", return_value=[entry]),
            mock.patch.object(gaming_theme_catalog.subprocess, "run"),
        ):
            with self.assertRaisesRegex(ValueError, "does not contain"):
                gaming_theme_catalog.install("example", Path(directory))
            self.assertEqual(list(Path(directory).iterdir()), [])

    def test_cached_catalog_can_be_reopened_and_survives_an_offline_refresh(self):
        index = {"themes": [{"name": "Example", "reponame": "example", "url": "https://example.org/theme.git"}]}
        cache = Path(settings.CACHE_DIR) / "catalog.json"
        with mock.patch.object(gaming_theme_catalog, "urlopen", return_value=io.BytesIO(json.dumps(index).encode())):
            self.assertEqual(gaming_theme_catalog.read(cache=cache)[0]["id"], "example")

        with mock.patch.object(gaming_theme_catalog, "urlopen", side_effect=OSError("offline")) as request:
            self.assertEqual(gaming_theme_catalog.read(cache=cache)[0]["id"], "example")
            request.assert_not_called()
            os.utime(cache, (0, 0))
            self.assertEqual(gaming_theme_catalog.read(cache=cache)[0]["id"], "example")
            request.assert_called_once()

    def test_theme_preview_is_cached_and_returned_as_a_local_image(self):
        entry = {"id": "example", "preview_url": "https://example.org/example.jpg"}
        image = bytes.fromhex("ffd8ff") + b"fixture"
        with (
            mock.patch.object(gaming_theme_catalog, "read", return_value=[entry]),
            mock.patch.object(gaming_theme_catalog, "urlopen", return_value=io.BytesIO(image)) as request,
        ):
            result = self.backend.get_gaming_theme_preview("example")
            self.assertEqual(result["status"], "ok", result)
            path = Path(result["path"])
            self.assertEqual((path.suffix, path.read_bytes()), (".jpg", image))
            self.assertEqual(self.backend.get_gaming_theme_preview("example"), result)
            self.assertEqual(self.backend.get_gaming_theme_preview("missing")["status"], "unavailable")
            request.assert_called_once_with(entry["preview_url"], timeout=15)

    def test_concurrent_install_reuses_the_copy_published_by_the_other_request(self):
        entry = {"id": "example", "url": "https://example.org/theme.git"}

        def clone(command, **kwargs):
            checkout = Path(command[-1])
            checkout.mkdir()
            (checkout / "theme.xml").write_text("<theme/>", encoding="utf-8")
            installed.parent.mkdir()
            installed.write_text("<theme><!-- first request --></theme>", encoding="utf-8")

        with (
            TemporaryDirectory() as directory,
            mock.patch.object(gaming_theme_catalog, "read", return_value=[entry]),
            mock.patch.object(gaming_theme_catalog.subprocess, "run", side_effect=clone),
        ):
            target = Path(directory)
            installed = gaming_theme_catalog._theme_file(target, "example")
            self.assertEqual(gaming_theme_catalog.install("example", target), installed)
            self.assertIn("first request", installed.read_text(encoding="utf-8"))
            self.assertEqual(list(target.iterdir()), [installed.parent])

    def test_malformed_xml_is_not_published(self):
        entry = {"id": "example", "url": "https://example.org/theme.git"}

        def clone(command, **kwargs):
            checkout = Path(command[-1])
            checkout.mkdir()
            (checkout / "theme.xml").write_text("<theme>", encoding="utf-8")

        with (
            TemporaryDirectory() as directory,
            mock.patch.object(gaming_theme_catalog, "read", return_value=[entry]),
            mock.patch.object(gaming_theme_catalog.subprocess, "run", side_effect=clone),
        ):
            target = Path(directory)
            with self.assertRaisesRegex(ValueError, "not valid XML"):
                gaming_theme_catalog.install("example", target)
            self.assertEqual(list(target.iterdir()), [])
