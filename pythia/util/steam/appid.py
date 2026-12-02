"""Steam app selection for a game represented by multiple library records."""


def steam_appid(entries: list[dict], own: dict | None = None) -> str | None:
    """Prefer a valid app ID from this computer's record."""
    sources = entries if own is None else [own, *entries]
    for entry in sources:
        for platform_id in entry.get("platform_ids") or []:
            if platform_id.get("platform") == "steam":
                appid = str(platform_id.get("id") or "")
                if appid.isascii() and appid.isdecimal():
                    return appid
    return None
