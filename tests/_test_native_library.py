"""What Pythia says when its droidtop module cannot load because of the shared library it links (tracker #1035)."""

from unittest import TestCase

from pythia.droidtop import native


class NativeLibraryMessageTest(TestCase):
    def test_missing_library_names_the_library_to_update(self):
        ex = ImportError("libonii-windowcast.so.0.41: cannot open shared object file: No such file or directory")
        self.assertEqual(native._why_not_loaded(ex), native.LIBRARY_HINT)

    def test_too_old_library_passes_the_module_own_words_on(self):
        words = (
            "Pythia needs the Onii Rainbow Windowcast library 0.41 or newer, and this device has 0.40.0. "
            "Update Onii Rainbow libraries."
        )
        self.assertEqual(native._why_not_loaded(ImportError(words)), words)

    def test_unbuilt_module_keeps_the_build_hint(self):
        self.assertIn(native.BUILD_HINT, native._why_not_loaded(ImportError("No module named 'pythia._native'")))
