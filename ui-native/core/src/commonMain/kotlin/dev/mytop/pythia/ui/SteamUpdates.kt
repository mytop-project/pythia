package dev.mytop.pythia.ui

/** What one library card says about a pending Steam update, as typed evidence (no download or progress is implied). */
data class SteamUpdateEvidence(
    val gameId: String,
    val title: String,
    val installed: Boolean,
    val appid: String?,
    val version: String?,
)

/** A Steam update Pythia can hand back to Steam. A null [version] is an unknown target, never a guess. */
data class SteamUpdate(val gameId: String, val title: String, val appid: String, val version: String?)

private fun validAppid(appid: String) =
    appid.isNotEmpty() && appid.all { it in '0'..'9' } && appid[0] != '0'

/** The installed cards with one unambiguous identity and an exact positive AppID; a repeated game ID drops every copy. */
fun steamUpdateCandidates(cards: List<SteamUpdateEvidence>): List<SteamUpdate> {
    val seen = cards.groupingBy { it.gameId }.eachCount()
    return cards.mapNotNull { card ->
        val appid = card.appid ?: return@mapNotNull null
        val version = card.version
        when {
            !card.installed || card.gameId.isBlank() || seen[card.gameId] != 1 -> null
            !validAppid(appid) -> null
            version != null && !validAppid(version) -> null
            else -> SteamUpdate(card.gameId, card.title.ifBlank { card.gameId }, appid, version)
        }
    }
}

/** The typed local Steam evidence can only activate its exact source/record/version row. */
fun SteamUpdate.matchesOffer(source: String?, record: String?, version: String?, evidence: String?): Boolean =
    source == "steam" && record == appid && version == this.version && evidence == "local_manifest"

/** Keep separate provider records and copy/folder scopes even if they report the same version. */
fun versionOfferIdentity(source: String?, record: String?, version: String?, folder: String?): String =
    listOf(source, record, version, folder).joinToString("|") { value -> "${value.orEmpty().length}:${value.orEmpty()}" }

/** A refresh failure or in-flight replacement is not a current snapshot. */
fun currentSteamEvidence(cards: List<SteamUpdateEvidence>?, refreshing: Boolean, failed: Boolean): List<SteamUpdateEvidence>? =
    cards.takeUnless { refreshing || failed }
