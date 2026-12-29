"""Projection from installed library providers to existing native account UI.

No plugin-provided credentials, URLs or arbitrary methods are part of this
read-only projection. Pythia's legacy registry has no admitted artifact
generation identity: do not synthesize a Rainbow LoginOwner.Plugin for it.
"""

import re

SECRET_ARGUMENTS = {"set_account_credential": {2}, "finish_account_connect": {1}}
SENSITIVE_SLOTS = {
    "get_account_plugins",
    "open_account_login",
    "finish_account_connect",
    "set_account_credential",
    "clear_local_account_credentials",
    "sync_account",
    "sync_all_accounts",
}


def safe_failure(slot, logger):
    """Never include a provider exception or its potentially secret traceback."""
    logger.warning("%s failed during account management", slot, extra={"ui_slot": slot})
    return {"status": "error", "slot": slot, "message": "The account request could not be completed. Try again."}


def has_account(plugin) -> bool:
    return bool(plugin.credential_fields or plugin.browser_connect)


def account_registrations(plugins, registered=None):
    """Keep exact IDs, refuse conflicting instances instead of choosing first."""
    from pythia.plugins.registry import identity_counts

    counts = identity_counts(plugins if registered is None else registered)
    by_id = {}
    for plugin in plugins:
        by_id.setdefault(plugin.id, []).append(plugin)
    return [
        (pid, group[0] if pid and len(group) == 1 and counts.get(pid) == 1 else None)
        for pid, group in by_id.items()
        if any(has_account(plugin) for plugin in group)
    ]


def unique_provider(plugins, plugin_id, registered=None):
    from pythia.plugins.registry import identity_counts

    counts = identity_counts(plugins if registered is None else registered)
    if not plugin_id or counts.get(plugin_id) != 1:
        return None
    matches = [plugin for plugin in plugins if plugin.id == plugin_id]
    return matches[0] if len(matches) == 1 else None


def provider_enabled(provider, enabled_plugins) -> bool:
    """Same admitted instance, not just a matching ID; this is feature state, not isolation."""
    return provider is not None and any(provider is candidate for candidate in enabled_plugins)


def account_provider(plugins, plugin_id, registered=None):
    plugin = unique_provider(plugins, plugin_id, registered)
    return plugin if plugin is not None and has_account(plugin) else None


def registered_libraries():
    """One host registry snapshot; a non-library identity can still collide."""
    from pythia.plugins import LibraryPlugin
    from pythia.plugins.registry import all_plugins

    registered = all_plugins()
    return [p for p in registered if isinstance(p, LibraryPlugin)], registered


def registered_account_provider(plugin_id):
    libraries, registered = registered_libraries()
    return account_provider(libraries, plugin_id, registered)


def registered_library_provider(plugin_id):
    libraries, registered = registered_libraries()
    return unique_provider(libraries, plugin_id, registered)


def credential_fields(plugin) -> tuple[dict, ...]:
    """Existing declaration only. Reject duplicate keys and undocumented fields."""
    found = {}
    conflicting = set()
    for field in plugin.credential_fields or ():
        if not isinstance(field, dict):
            continue
        key = field.get("key")
        if not isinstance(key, str) or not re.fullmatch(r"[A-Za-z0-9_.-]{1,64}", key):
            continue
        label = field.get("label")
        value = {
            "key": key,
            "label": label[:160] if isinstance(label, str) and label else key,
            "secret": field.get("secret") is not False,
        }
        if key in found:
            conflicting.add(key)
        found[key] = value
    return tuple(field for key, field in found.items() if key not in conflicting)


def browser_prompt(plugin):
    declaration = plugin.browser_connect
    if not isinstance(declaration, dict):
        return None
    paste = declaration.get("paste")
    if not isinstance(paste, str) or not paste or len(paste) > 512:
        return None
    return {"paste": paste}


def provider_storage(plugin, *, provider_managed, pythia_synced):
    """Trust the exact host-admitted built-in object, never id equality."""
    if plugin is provider_managed:
        return "provider-managed"
    if any(plugin is candidate for candidate in pythia_synced):
        return "pythia-synced"
    return "not-described"


def account_row(pid, plugin, copies, connected, *, bulk_sync, provider_managed, pythia_synced):
    if plugin is None:
        return {
            "id": pid,
            "display_name": pid,
            "connected": None,
            "identity_conflict": True,
            "has_local_credentials": None,
            "credential_copies": None,
            "credential_storage": "not-described",
            "bulk_sync": False,
            "fields": [],
            "browser": None,
        }
    browser = browser_prompt(plugin)
    return {
        "id": pid,
        "display_name": plugin.display_name,
        "connected": connected if isinstance(connected, bool) else None,
        "identity_conflict": False,
        "has_local_credentials": copies["local_copy"],
        "credential_copies": copies,
        "credential_storage": provider_storage(
            plugin,
            provider_managed=provider_managed,
            pythia_synced=pythia_synced,
        ),
        "bulk_sync": bulk_sync,
        "fields": [] if plugin.browser_connect else list(credential_fields(plugin)),
        "browser": browser,
    }
