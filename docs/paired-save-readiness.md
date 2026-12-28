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


## Local approval contract

`pythia.droidtop.save_approval` provides local-only registration, preparation
and revocation for a future confirmation UI. It is not registered as a remote
operation. The exact currently trusted peer, managed receipt key/acceptance
time/version and existing canonical copied game folder must match. The first
supported scope is one to 32 literal `<base>/...` regular save files, with
existing canonical parent directories on the same mount. It rejects wildcards,
other root tokens, linked files, traversal and conflicting receipts. A missing
file is allowed for a new save only if its parent already exists. Approval
metadata binds the root device/inode and derives a unique scope-bound identity
for its baseline; reapproval cannot reuse a previous baseline. Revocation
retains the old metadata and does not remove saves.

The request is only a native-client input, not a successful sync or launch
receipt. The native adapter must authenticate the exact selected peer and
verify its current offered save specification, revalidate the approved root and
files under native no-follow handles, serialize per-approval sessions, validate
existing baseline state, and call Sync v0.5 `sync_expected` with those literal
names and no automatic conflict choice. It must report a fresh result separately
and preserve the existing blocked launch until one is verified.

At inspected OniiDroid revision `ed1108fbe`, its native `HandheldHost` in
`native/src/api.rs` offers `Offer::NONE` and returns no save specification.
That is the actual missing peer producer: an outbound Pythia request cannot
negotiate an authorized save set from that implementation. OniiDroid must first
supply a permission-scoped, stopped-game save host with exact local game key,
approved roots and literal names. Existing handheld-to-computer sync is not
proof of the reverse path. No outgoing sync or production launch enablement
is added by this approval contract.
