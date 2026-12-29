# Native UI migration: source review

The owner asked on 2026-11-27 to move Pythia to the shared UI and review user-facing
surfaces. Live application and device testing is paused; this is a code review,
not a claim that the screens work on hardware. The existing Python backend stays.

`python utils/audit_native_ui.py` inventories every schema operation and references
from native screen sources separately from transport/probe references. A call in
that report is evidence of wiring, not evidence that the complete task is usable.
Use this list and SPEC decisions 13–16 before making the native UI the packaged
default or deleting the current front ends.

| Surface | Native source path | Remaining before replacement |
|---|---|---|
| Library | `LibraryScreen.kt`, `GameCover.kt`, `GameCollections.kt` | Browse by system, sort, filter, view covers, and manage collections. Large-library performance and native image rendering need verification. |
| Search and filters | `LibraryScreen.kt` | Keyboard and controller focus verification for search and platform, store, and runner filters |
| Game details and running | `LibraryScreen.kt`, `GameActions.kt` | Choose a version, find backups, inspect recent history, and edit local game-level store links. Per-folder store-link editing and automatic game update installation remain open. |
| How it runs | `LibraryScreen.kt`, `GameActions.kt` | Launch choices sit beside Play and identify the executable and launch method. Runner setup and full launch-path parity still need review. |
| Library folders | `LibraryScreen.kt`, `LibraryReview.kt`, `DownloadsPage.kt` | Choose folders, scan and review detected games, and watch for downloads. The backend currently offers no scan cadence settings. |
| Review queue | `LibraryReview.kt`, `DuplicateReview.kt`, Activity in `LibraryScreen.kt` | Review folder scan proposals, resolve ambiguous matches, and combine duplicate records into a chosen entry. Similar names are shown as pairs only. |
| Activity | `LibraryScreen.kt` | Job detail/log/progress, per-job busy state and event replay review |
| Accounts | `IntegrationsPages.kt` | Disconnect/clear credential route where the backend supports it; sign-in feedback and capability review |
| Plugins | `IntegrationsPages.kt` | Inspect reported account, launcher, engine tooling, and downloader status. Repositories and input/mode integrations remain open. |
| Devices and pairing | `DevicesPage.kt`, `DeviceLibrary.kt` | Pair, browse and copy shared games, request remote launches, and see what syncs. Transfer, streaming, expiry, and reconnect need verification. |
| Saves and backups | `DevicesPage.kt` | Per-game save locations, backup outcomes and complete history review |
| Settings and modes | `SettingsPage.kt` | Sync consent, agent handover, and actual serving status are wired. Verify handover and startup, and review library/data location controls. |
| Error console | Diagnostics place | Semantic event/log presentation, bounded text, copy/export diagnostics |
| Tray and single instance | Existing Python owner | Native window show/hide/close lifecycle, flags still reaching the running process |
| Updater and packaging | Existing Python packages | Bundle native executable, preserve update lanes and auto-start; macOS window support |
| Input and accessibility | Shared components + Compose controls | Initial detail focus and fallback when the game disappears are wired. Verify controller actions, touch targets, contrast, and text size. |

The native window now gives Library, Activity and Devices primary tabs. Folders,
Accounts, Plugins, Save backups and Diagnostics live in More, with the current
secondary page named below the tabs. This separates frequent tasks from setup
instead of presenting eight equally prominent filter chips as navigation.

Settings provides manager mode, Windows service mode and Normal/Debug log detail.
It keeps backend lock/unavailable reasons visible, refreshes state after writes,
and prevents duplicate writes. Service actions retain the existing desktop consent
and confirmation flow; no helper action runs before confirmation. Missing consent
or incomplete backend state leaves controls disabled. This is source wiring;
elevated helper prompts and native keyboard/pad operation remain unverified.

Game notes have a separate editor for this computer's record. Cancel discards the
draft; a failed save retains it with the backend's reason. The dialog closes and
the game details refresh only after a successful answer.
The library retains its scroll position and requests focus on the opened game
when returning from its page. Runtime keyboard/pad verification remains open.

For each surface, source review must follow a press to the backend, distinguish
loading/empty/unavailable/error states, retain failure feedback, prevent duplicate
mutations, and verify cancellation/reconnection does not retain stale state. The
native screens use the shared library's palette, focus selection, switches and
loading components; Pythia does not fork their implementation.

Pairing offer ownership is serialized through withdrawal and bound to its
original backend connection. Leaving during startup waits for the backend start
to settle before cleanup. Core coroutine tests cover rapid mode replacement,
reconnection during cleanup, cancelled queued starts and caller cancellation.
These are source/CI contracts; expiry presentation and device pairing still need
runtime review. Transport cancellation is not rendered as an ordinary failure.
First-use pairing explains network access with the existing desktop copy before
any of its three entry actions can start. Cancel makes no mutation; failed or
malformed explanation-state reads and failed consent writes block startup.

The backend now retains the actual pairing-offer owner. IPC disconnect schedules
withdrawal for that owner, while a shared lock serializes native listener starts
and stops from both Qt and IPC. A disconnected startup checks the connection again
before returning and withdraws its late listener. Ownership replacement prevents
old cleanup from stopping a newer Qt or other-client offer. Python tests cover
real-transport disconnect and ownership races; this is not a device-test result.
Reservations are captured before scheduling workers, so a timed-out old Stop
cannot cancel a newer same-connection listener and a stopped queued start cannot
open a late listener. A disconnected pending replacement releases its reservation,
so it cannot indefinitely block the still-active owner; an accepted replacement
permanently retires older queued starts.

Comparison picks and confirmations use native prepared operations. Preparation
checks the owning generation under the shared lock; the remote exchange runs
outside it so Stop and disconnect can cancel its native handle. Confirmation
requires the exact code observed by that owner and the native binding checks it
again before taking the comparison. A completed local trust commit remains a
successful result if it wins the cancellation race. While a pick is reserved but
has not begun, status reports finishing; its subsequent native network phase can
report idle until the comparison arrives. These source contracts still require
the coherent shared-family pins and full native CI before landing.

The shared game-details action menu reads ROM emulator candidates from the existing
`get_launch_choices` result. Installed choices can be selected or reset to the system
default using `set_launch` with the ROM path guard. Missing emulator options retain
the backend's installation hints without representing a download or launch.
Per-plugin permission review remains unavailable: Python plugins run under Pythia's
account/process and no individual runtime grant/revoke contract is available.
The existing quick-menu plugin screen and connected-account detail are source-wired;
rendered screen parity has not been established by source review alone.

The same global registration identity now controls all eight category feature
selections and the existing Accounts & Credentials actions. Conflicting IDs
remain visible but their feature selection, account status, and credential
mutations are unavailable; a separate uniquely registered provider is unaffected.
This is application-level identity consistency, not import isolation, artifact
generation admission, or Rainbow permission enforcement.

The native Settings Library screen exposes Scan tracked folders and the shared
library rescan now uses the same backend operation. It scans the present
registered PC and ROM/ES-DE roots using the existing jobs and the scheduled-pass
lock. A busy scan, absent roots, unavailable native module or failed scan does
not report a successful discovery; absent individual roots are counted and
reported. Unknown discovery dates map to the shared unindexed sentinel (zero),
rather than fabricating an "added" date for legacy imports.

The native keyboard smoke uses the shared exclusive shell menu contract: opening
Main Menu replaces Quick Menu, and one Back dismisses that active menu while
remaining on the game detail. Startup-failure fixture restoration runs even if
the keyboard driver fails; a failed startup check stops the smoke instead of
carrying the exit-7 fixture into the normal launch. A held Back must still be
consumed without closing the game detail; all launch/quit/activity checks remain.
Routine gamesChanged notifications can refresh a confirmed game detail without
temporarily removing its focused controls. Initial/failed reads and explicit
retry keep controls blocked; every launch still revalidates the displayed action
and target in the backend.
