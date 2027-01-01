"""What Pythia says when its droidtop module cannot load because of a shared library it links (tracker #1035, #1041)."""

from unittest import TestCase

from pythia.droidtop import native


class NativeLibraryMessageTest(TestCase):
    def test_missing_library_names_the_library_to_update(self):
        ex = ImportError("libonii-windowcast.so.0.41: cannot open shared object file: No such file or directory")
        self.assertEqual(native._why_not_loaded(ex), native.LIBRARY_HINT)

    def test_missing_sync_or_net_library_names_that_library(self):
        cases = {
            "libonii-sync.so.0.6: cannot open shared object file: No such file or directory": "sync library 0.6",
            "libonii-net.so.0.2: cannot open shared object file: No such file or directory": "net library 0.2",
            "DLL load failed while importing _native: onii_sync.dll was not found": "sync library 0.6",
            "dlopen: Library not loaded: @rpath/libonii_net.dylib": "net library 0.2",
        }
        for error, words in cases.items():
            message = native._why_not_loaded(ImportError(error))
            self.assertIn(words, message)
            self.assertTrue(message.endswith("Update Onii Rainbow libraries."))

    def test_too_old_library_passes_the_module_own_words_on(self):
        words = (
            "Pythia needs the Onii Rainbow Windowcast library 0.41 or newer, and this device has 0.40.0. "
            "Update Onii Rainbow libraries."
        )
        self.assertEqual(native._why_not_loaded(ImportError(words)), words)

    def test_unbuilt_module_keeps_the_build_hint(self):
        self.assertIn(native.BUILD_HINT, native._why_not_loaded(ImportError("No module named 'pythia._native'")))
