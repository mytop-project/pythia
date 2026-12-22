"""Retro games: ROMs of game consoles and old computers, next to the PC games (tracker #1002, Design B).

A ROM is an ordinary library record (pythia.datadir) whose variant has ``kind: "rom"``, the ROM file as its
``path`` and the droidtop-platforms id of its console as ``system``, so it gets a card, favourites, collections
and activity like every other game. The modules:

- ``systems``: which droidtop-platforms systems are retro, and whether a game is retro or PC (OniiDroid's rule).
- ``esde``: ES-DE's ROM folders (``~/ES-DE/ROMs/<system>``) and the ROMs in them, listed ES-DE's way.
- ``gamelist``: ES-DE's and EmulationStation's ``gamelist.xml``, and ES-DE's downloaded media.
- ``library``: a system folder's ROMs recorded as library records (what a scan does).
- ``bios``: which BIOS files each system needs, and whether they are here with the right checksum.
- ``emulators``: the ways each system can run (libretro cores, standalone emulators) and the one chosen.
"""
