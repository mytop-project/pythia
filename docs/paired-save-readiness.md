# Paired-copy save readiness

Receiving a game from a paired device returns an authenticated native copy
receipt. `accepted.json` keeps its exact game key, source peer, destination
folder, version and the person's `keep_in_step` option. That option expresses
intent; it is not proof that saves are current.

Pythia checks both its receipt ledger and the separate agent's ledger when
starting a PC game. Identical receipts are deduplicated, conflicting records
remain visible to the check, and a missing or changed game folder cannot
turn a previously managed copy into an unmanaged launch. Neither ledger is
rewritten by admission. The ordinary Pythia Play state and handoff, folder
launch, runner launch and delegated non-Steam launch refuse an opted-in copy
until there is a supported prelaunch sync result. Older unmanaged games retain
their existing behavior. An unreadable ledger is not treated as empty.

The admitted agent currently provides save lookup, backups, restore and
server-side sync. It does not expose an outgoing PC prelaunch sync call.
There is consequently no successful paired prelaunch path yet; manually
copying saves or seeing a previous completion does not clear this gate.
Standalone native agent launches and Steam launches initiated outside Pythia
are not covered by this Pythia check.

The next implementation must negotiate the exact paired peer and game key,
admit an explicitly approved existing local save root and literal save names,
then use the shared Sync v0.5 checked sync operation with the device/game
baseline, not a title-based lookup or broad wildcard. Only a fresh verified
up-to-date or completed copy result may allow a managed launch; conflict,
unavailable storage, identity/spec changes, no spec or interrupted sync must
not. Add end-to-end synthetic host/client and actual UI/device qualification
before enabling that path.
