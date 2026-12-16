Installing Pythia
=================

Release packages
----------------

Download the installer for your system from the
`Pythia releases <https://github.com/mytop-project/pythia/releases>`_.
The Windows installer and Linux DEB and RPM packages include the shared UI.
Choose the macOS image for Apple silicon or Intel as appropriate. Images built
without a shared frontend bundle use the HTML frontend hosted by Qt. To use
a separately built shared frontend with one of those images, set
``PYTHIA_NATIVE_UI`` to its executable path before launching Pythia.

Launch Pythia from the application menu after installation. The Linux
packages also provide the ``pythia`` command. Windows and Linux release
packages support ``pythia --ui native`` to require the shared UI.

To use the colors from an unpacked ES-DE theme on Linux, set
``PYTHIA_GAMING_THEME`` to the absolute path of its ``theme.xml`` before
starting Pythia. Keep the theme's other files beside it so its includes can
resolve. If Pythia is already running in the tray, quit it before changing
this setting.

In a standalone release using the shared UI, open **Settings → Pythia
updates** to choose a channel, check for updates, and install an available
version. **Activity** shows progress and lets you cancel before the
installer starts. Pythia closes when it hands off the verified installer.

Source installation
-------------------

The Python backend requires Python 3.10 or later and Rust 1.85 or later with
Cargo to compile ``pythia._native``. Linux also requires libudev headers and
pkg-config. Cargo fetches the droidtop-agent crates pinned in
``native/Cargo.toml``.

Clone the repository and install the backend into an activated virtual
environment::

    git clone https://github.com/mytop-project/pythia
    cd pythia
    git submodule update --init pythia/data/droidtop-platforms
    python -m pip install .

Set ``PYTHIA_NATIVE_UI`` to the absolute path of a shared frontend executable
built for your system, then run ``pythia --ui native``. Keep the executable
with the companion libraries from its distribution.

To use the HTML test frontend from source, install the optional dependencies
with ``python -m pip install ".[legacy-qt]"`` and run ``pythia --ui web``.

See `packaging/README.md <packaging/README.md>`_ for build and preview details.
