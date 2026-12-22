"""Which droidtop-platforms systems are retro, and whether a game is retro or PC.

The rule is OniiDroid's (``SourceDestinations.isPcResult``): a game is retro when its platforms name a known
system that is not a PC one and none of them is a PC one. A PC system is the PC itself (``pc``, ``windows``), a
launcher's list (``desktop``, ``lutris``) or a store's own list (``ownedBy: store``: Steam's, Epic's). A platform
droidtop-platforms does not know says nothing, so a game with only unknown platforms stays a PC game.
"""

from typing import Any

from pythia import platform_systems

PC_IDS = frozenset({"pc", "windows", "desktop", "lutris"})


def is_pc_system(system: dict[str, Any]) -> bool:
    return system["id"] in PC_IDS or system.get("owned_by") == "store"


def retro_systems(systems: platform_systems.Systems | None = None) -> list[dict[str, Any]]:
    """Every retro system of the data that a ROM can be told by (it names its file extensions)."""
    systems = systems if systems is not None else platform_systems.load()
    return [s for s in systems.by_id.values() if not is_pc_system(s) and s.get("extensions")]


def retro_system(ident: str, systems: platform_systems.Systems | None = None) -> dict[str, Any] | None:
    """The retro system with this id (ES-DE's folder names; case ignored), or None."""
    systems = systems if systems is not None else platform_systems.load()
    found = systems.get(ident) or systems.get(ident.casefold())
    if found is None or is_pc_system(found) or not found.get("extensions"):
        return None
    return found


def is_retro(system_ids: list[str], systems: platform_systems.Systems | None = None) -> bool:
    """Whether a game on these droidtop-platforms systems (a card's ``systems``) is a retro game."""
    systems = systems if systems is not None else platform_systems.load()
    known = [found for found in (systems.get(i) for i in system_ids) if found is not None]
    if any(is_pc_system(s) for s in known):
        return False
    return bool(known)
