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
supported scope is one literal `<base>/...` regular save file, with
an existing canonical parent directory on the same mount. It rejects wildcards,
other root tokens, linked files, traversal and conflicting receipts. A missing
file is allowed for a new save only if its parent already exists. Approval
metadata binds both the root and the selected file's parent device/inode and
derives a unique scope-bound identity for its baseline. Reapproval cannot
reuse a previous baseline. Schema-one metadata lacked the parent identity and
may permit multiple files; it is retained and revocable, but must be explicitly
reapproved before preparation. Revocation
retains the old metadata and does not remove saves.

The request is only a native-client input, not a successful sync or launch
receipt. The native adapter must authenticate the exact selected peer and
verify its current offered save specification, revalidate the approved root and
files under native no-follow handles, serialize per-approval sessions, validate
existing baseline state, and call Sync v0.5 `sync_expected` with those literal
names and no automatic conflict choice. It must report a fresh result separately
and preserve the existing blocked launch until one is verified.

## Current production boundary (2026-12-28)

Audited the actual private Pythia `develop` at
`bd9f2b37b9199732a56a3e889f4f6e029acd24ae` and OniiDroid `develop` at
`dfd942552317e9c16acaf6d86aa03b906de57f11`. No new permission was enabled.

- Pythia's `save_approval.register_local`, `prepare_local` and `revoke_local`
  have no production callers. These are local metadata preparations, not an
  incoming offer, a native transfer lease or a launch-readiness result. At that
  audit their former up-to-32-literal-name contract predated the single-file
  managed transport. Schema-two approval preparation now accepts one literal
  filename and root/parent identity only, not a broader transfer.
- `native/src/lib.rs` embeds the agent's existing `store`, `pair`, `scan`,
  `saves`, `remote` and `service` bindings. The pinned `saves` module exposes
  lookup, restore, backup and the separate native Linux GBA profile; it does
  not expose an outgoing managed PC prelaunch sync operation. The GBA profile
  is not a generic PC save grant.
- The existing Devices `set_device_offer` action delegates to the agent's
  `set_offer` (`library` / `saves`) per peer. That is a broader sharing
  setting, not an exact game/root/file grant or stopped-game lease. Do not
  toggle it to try to make this path work.
- OniiDroid's current `serve_start` calls `start_handheld_listener` with
  `ManagedOffers::default()`, which has no pending grant. The native listener
  has the authenticated claim/expiry/cancellation machinery, but `stage`,
  `LaunchGate` admission and launch/transfer constructors are compiled only
  with `#[cfg(test)]`. No production owner UI or managed engine attaches
  the required receipt/lease. The native tests can stage a synthetic grant;
  ordinary startup cannot.
- Pythia's opted-in launch preflight still refuses a managed copy until a
  fresh verified native result exists. An earlier copy or approval, a UI
  "not running" flag, or an empty offer cannot satisfy it. Unmanaged legacy
  launch behavior remains unchanged.

### Dependency closure, not just the version number

The earlier audit found both trees called their family "Sync 0.5", but the exact sources differed:

| Component | Pythia at earlier audit | OniiDroid at earlier audit |
| --- | --- | --- |
| droidtop-agent Python/service family | `e840357494a5d3f4b98fe7dba2bfb8a114ae7a96` | `874b696c53dd57de2e9ceff9c0d1fa4bb3c4027f` |
| shared Sync core/store/pair/apps | `1a32588fb5ece83c1d7b43766820b7297377395b` | `c7b12ac2c79bd91fb87ec264ce72278ff7213197` |
| games-scan | `be1bfb0cd3e8aa97de83cac5a317201df48b2f75` | `900971aa7aeb7eb508b68a94af180650a6b8a6f4` |
| saves-locate | `9f70675c268c0836d76ca4ec47a3140154b02815` | `35b1592a868cd748b4b3f6f89fbf26566d6d71a6` |
| plugins-contexts | `f5ecf8d83fb98a012fec614a830069e8c5ad8d91` | `f0279b0b9ae96b8e1b6b7900fa80b0330f4acf01` |
| net-remote | `v0.2.6` | `v0.2.7` |

The old Sync revision has `sync_expected_file`, but lacks the newer managed
file/root-identity authority module (`managed_save.rs`). A matching wire
operation alone is not the required local filesystem or peer authorization.
Any native repin must change Pythia's directly linked Python/service and
core/store together, resolve their complete dependency closure, and check
that no duplicate incompatible Rust crate is linked. Maintain the actual
Windowcast identity and coordinate its separate streaming qualification;
this audit did not change native pins or select a release.

The subsequent Windowcast integration aligns the agent family to
`ac0d6d1afc7a32a77c5ef5f7ea162702c7f7c201` and Sync to
`c7b12ac2c79bd91fb87ec264ce72278ff7213197`, including the corresponding
games, saves and plugin crates. The direct Windowcast identity pin matches
the agent at `bb77a93ecef49d50a333482ca961d6294b59d554`. This is a dependency
alignment, not an outgoing managed prelaunch operation or a production
peer-save qualification. The existing fail-closed launch gate remains required.

### Required implementation and verification

1. A local owner-confirmed UI must select the exact authenticated peer and
   current copied-game key/version/receipt, the existing real local root,
   and **one** literal save file. Never accept a peer-provided path or a
   wildcard. The approval must be separately revocable, scoped to existing
   root/parent/mount identities and a fresh baseline. Existing preparation
   metadata alone must not allow a transfer.
2. Supply the actual native managed-engine launch/stop authority on both
   sides. Lease admission requires an authoritative stopped-game receipt
   and excludes launches until the session is completed, revoked, expires
   or aborts; an unconfirmed process stop does not qualify. Never reuse the
   test injection or peer-wide Saves toggle to enable production incoming
   access.
3. Wire the checked Pythia outbound client using the coherent native family
   and exact peer/game/version/scope. Revalidate native no-follow handles,
   mount/root/parent identity and baseline before and during the session;
   preserve atomic file verification and fail closed on mismatch, conflict,
   cancellation or unavailable storage. A ready result is a separate fresh
   receipt, not a UI flag or the registration itself.
4. Qualify through a real synthetic disposable Pythia/OniiDroid pair **using
   the production owner-consent entry points**, not a test-only offer. Verify
   the no-grant default, wrong peer/key/version, revocation, mount loss and
   path replacement, launch exclusion, interruption and exact one-file final
   hash; no implicit sibling/descriptor transfer or internal storage fallback.
   Only then separately qualify physical devices and a normal release.

### Verified existing coverage (not end-to-end production sync)

- Current Pythia offline fixture: 13 approval tests, 11 launch-preflight
  tests and 2 scoped GBA-profile tests passed. They cover explicit
  confirmation, wrong peer/game/root, invalid literal paths, root replacement,
  revocation/unpair and retained blocked launch. The preparation tests are
  local synthetic metadata/filesystem tests, not a native peer transaction.
- OniiDroid's full `native/` tree at the audited revision is byte-identical to
  `dcd5f4d70a20e04513d0f158e02c849e20966dd5`, which passed original Rust
  formatter, strict all-target Clippy, and 30 native tests. Seven real
  encrypted/loopback managed-save tests exercise exact peer and approved file,
  wrong peer/missing mount, exclusive launch/transfer lease, one-shot claim,
  expiry, interruption and deadline. These use the expressly test-only
  admission path; they do not evidence an enabled production grant.

No Pythia↔OniiDroid production paired-save transfer has been qualified.

### Local execution and scope verification (2026-12-29)

Linux folder/runner launches now share one in-process exact game reservation
until the owned child is recorded. A current external observation also
refuses duplicate starts. This prevents a delegated handset runner from
bypassing the desktop folder reservation. The existing supervised descendant
termination result still distinguishes a confirmed local stop from loss of
the process supervisor. No external process ownership or peer lease is
inferred from absence of a tracked game.

Schema-two scope preparation rejects multi-file grants and replaced parent
directories even if the same root and mount are still present. Existing
schema-one metadata can be revoked but cannot be prepared; a new explicit
approval is necessary. There is no path that uses these records as permission
to start a managed game.

At the developing source revision based on `d9e92079edf40f162288a59b8e0745f436f00857`,
74 native Python tests passed using synthetic data and real Linux child
processes in an isolated headless workstation environment. The four new
regressions reproduced duplicate runner admission, external start admission,
multi-file approval and replaced-parent approval on the preceding revision.
The focused suite also verifies runner/folder mutual exclusion while a start
is pending, a failed spawn releases its reservation, old metadata cannot be
prepared, an approved missing file has an exact existing parent, and managed
preflight remains blocked.

This is source-level and local lifecycle qualification only. Native
authenticated peer stop/lease ownership, remote verified sync results,
external-process exclusion, production UI and physical device testing remain
outstanding.

### PC library copy receipt validation (2026-12-29)

The pinned native agent's existing `remote.accept` result includes the exact
peer, game key, local new folder and version. The existing adapter now checks
the full currently trusted peer and first configured game folder before the
call, and validates the returned identity and actual child directory against
the same selected filesystem root after it. A changed root or settings,
disconnected drive, mismatch or a linked child no longer goes to the PC
importer. Existing configured library aliases are supported when unchanged.
A rejected returned receipt is reported as not added, not retried or deleted.

This is local receipt/import validation, not a guarantee that a changed
destination could not have received bytes inside the native transfer. No
managed-save lease or ready result is introduced. Nine adapter tests with
real disposable directories and synthetic native receipts, plus existing
ROM, agent and transfer-job tests, ran on the host (67 tests: 66 passed,
one existing environment-gated skip). The native peer transport itself and
the rendered UI were not exercised.

### Approval bound to the current pairing (2026-12-31)

Owner, 2026-12-31: "the production pairing/consent path still lacks an
authoritative per-peer, per-game, per-root binding ... Integrate the existing
durable pairing-generation mechanism into the actual production path ...
Preserve revocation, reject mismatched roots and stale generations, and prove
no transfer occurs without valid consent."

The durable pairing generation is the agent store's per-device `paired_ms`
(`mytop-sync` `crates/store` `Device::paired_ms`, set by `add_device` on every
pairing and returned by `pythia._native.store.devices()`). Reviewed desktop
sharing already keys its consent by it (`set_desktop_watch_for_pair`).
Forgetting a device and pairing it again keeps its ID and gives it a new
`paired_ms`.

Schema-three save approvals record the reviewed `pairing_ms` beside the peer,
game receipt, root and parent identities, and the request carries it.
`register` and `prepare` take each trusted peer's current generation (the
production `_local_inputs` reads it from `store.devices()`: trusted, a
positive integer `paired_ms`, listed once). Preparation refuses a forgotten
device, a device paired again since approval (newer or older generation), a
trust list without a generation, and a schema-two approval, which recorded
only the device ID. Those stay revocable and need a new explicit approval.
Two synthetic devices with separate copies keep separate consent: one
device's re-pairing or removal leaves only its own approval unusable.

This binds the local approval contract; it does not add a consent UI, an
outgoing native sync call or a transfer. `register_local`, `prepare_local`
and `revoke_local` still have no production caller, and the launch preflight
remains blocked for managed copies. Before this change the same peer ID
paired again could prepare an approval from its earlier pairing; the new
regression `test_pairing_again_with_the_same_device_invalidates_earlier_approval`
fails on the previous revision. OniiDroid's handheld save lease is still
compiled only for its tests, so it has no production grant to bind; when its
managed backend stages one, it should carry the computer's `pairedAtMs` the
same way.

### Wine sessions own their prefix's server (2026-12-31)

The wineserver that serves a prefix writes it (registry files, and the saves
some games keep there) until it exits, seconds after the game's last process.
Folder Wine games and handheld-started Wine runner games now name their prefix
to the session supervisor (`pythia.runner_owner`). Before starting, it looks
for a server already serving the prefix, by the kernel's hold on Wine's server
lock (upstream `/tmp/.wine-<uid>` and the Debian/Ubuntu `$TMPDIR/wine-XXXXXX`
layout named by the prefix's `wineserver` file) and by a live `wineserver`
process holding the prefix directory open. Such a server is not the session's,
so the start is refused and nothing runs. The session's own server is started
by its `wine` and, as a descendant, is waited for like any other. A server that
starts serving the prefix from outside the tree during the session keeps it
open until that server has exited. A PID left in a file is never trusted.

Standalone builds (the deb and rpm) now run the same supervisor, as the
program's own `--pythia-module pythia.runner_owner` request; before this the
supervisor ran only from a source checkout. `packaging/check_standalone.py`
checks it inside the built program.

Not covered: a Wine game on Wine's default prefix (not one game's to hold),
Steam/Proton launches, runners other than Lutris's `wine`, servers in another
PID namespace that hold no lock Pythia knows, and writers that are neither in
the session's tree nor a wineserver. No outgoing save sync uses this yet; the
managed launch gate above is unchanged.
