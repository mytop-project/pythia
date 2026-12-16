import os
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import TestCase, skipUnless
from unittest.mock import patch

from pythia.exceptions import MissingExecutableError
from pythia.util.wine import proton


class TestProtonWinePath(TestCase):
    def setUp(self):
        self.version = "Fixture-Proton"
        fixture_dir = TemporaryDirectory(prefix="Pythia Proton ")
        self.addCleanup(fixture_dir.cleanup)
        self.root = Path(fixture_dir.name)
        self.dist = self.root / "dist" / "bin" / "wine"
        self.files = self.root / "files" / "bin" / "wine"
        self.dist.parent.mkdir(parents=True)
        self.files.parent.mkdir(parents=True)
        versions = patch.object(proton, "get_proton_versions", return_value={self.version: str(self.root)})
        versions.start()
        self.addCleanup(versions.stop)

    def test_prefers_usable_dist_layout(self):
        self.dist.touch(mode=0o755)
        self.files.touch(mode=0o755)

        self.assertEqual(proton.get_proton_wine_path(self.version), str(self.dist))

    def test_skips_directory_at_dist_wine_path(self):
        self.dist.mkdir()
        self.files.touch(mode=0o755)

        self.assertEqual(proton.get_proton_wine_path(self.version), str(self.files))

    @skipUnless(os.name == "posix", "requires POSIX executable permissions")
    def test_skips_non_executable_dist_wine_file(self):
        self.dist.touch(mode=0o644)
        self.files.touch(mode=0o755)

        self.assertEqual(proton.get_proton_wine_path(self.version), str(self.files))

    def test_reports_missing_executable_when_no_layout_is_usable(self):
        self.dist.mkdir()

        with self.assertRaisesRegex(MissingExecutableError, self.version):
            proton.get_proton_wine_path(self.version)
