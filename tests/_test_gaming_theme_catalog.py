import io
import json
from unittest import TestCase, mock

from pythia import gaming_theme_catalog
from pythia.ui.backend import Backend


class ThemeCatalogTest(TestCase):
    def setUp(self):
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
        self.assertEqual(answer["themes"], [{
            "id": "example",
            "name": "Example",
            "url": "https://example.org/theme.git",
            "author": "Theme author",
            "deprecated": True,
            "preview_url": gaming_theme_catalog._INDEX_ROOT + "screens/first%20preview.png",
        }])

    def test_a_failed_catalog_read_is_retryable(self):
        with mock.patch.object(gaming_theme_catalog, "urlopen", side_effect=OSError("offline")):
            answer = self.backend.get_gaming_theme_catalog()
        self.assertEqual(answer["status"], "error")
        self.assertIn("try again", answer["message"])
