
AppState
--------
::

    StateInvalid         0
    StateUninstalled     1
    StateUpdateRequired  2
    StateFullyInstalled  4
    StateEncrypted       8
    StateLocked          16
    StateFilesMissing    32
    StateAppRunning      64
    StateFilesCorrupt    128
    StateUpdateRunning   256
    StateUpdatePaused    512
    StateUpdateStarted   1024
    StateUninstalling    2048
    StateBackupRunning   4096
    StateReconfiguring   65536
    StateValidating      131072
    StateAddingFiles     262144
    StatePreallocating   524288
    StateDownloading     1048576
    StateStaging         2097152
    StateCommitting      4194304
    StateUpdateStopping  8388608

Local update checks
-------------------

The existing Check for updates job checks F95zone's index and then observes
Steam's local app manifests. Steam's exact AppID and existing installed
directory must match one unique manifest. StateUpdateRequired is evidence
of a pending Steam update; TargetBuildID is shown only when known and
different from the installed build. A settled fully installed state clears
only that source's prior evidence; missing, ambiguous or unsettled state
keeps previous evidence and reports the failed check. Other devices and
uninstalled ownership records are not checked. Steam owns the update
download; this is not an online latest-version check.

Verified on disposable ACF files and the existing real host jobs/local
library persistence: nine focused tests pass, including pending and cleared
state, missing/ambiguous manifest, unknown build, cancellation and failed
job outcome retaining the existing row. Broader update/card/running-state
suite ran 57 tests (42 passed, 15 existing Qt-dependent skips). No actual
Steam launch, online check, or game download was performed.

Review in Steam
---------------

A pending Steam row on the existing Downloads and game update surfaces
can be opened in Steam. The existing update action verifies the selected
local record and exact AppID/version against a current matching manifest.
It then requests the installed Steam client's own View in Library
navigation (steam://nav/games/details/<AppID>). The installed client
program code uses that URI for its own action. Valve's Steam Support
"Managing Steam Downloads & Updates" describes managing updates from the
Steam Download Manager:

https://help.steampowered.com/en/faqs/view/71AB-698D-57EB-178C

The desktop handler's success means handoff only, not a download start,
progress, verified update or completed job. Pythia does not launch the
game, install, validate, or clear the pending evidence. The next ordinary
update check checks the manifest again. Ambiguous version/identity, stale
manifest evidence and failed desktop handlers are reported without a
handoff. Synthetic IPC/native manifest tests verify the exact URI and that
no download job or completion is created. The Steam desktop process was
never launched during qualification.

Native Gaming Mode Downloads
----------------------------

The native Compose Downloads catalog consumes the existing typed library
card snapshot, with optional `steam_pending_update` evidence only for one
unambiguous local installed game and its exact Steam AppID. A version which
Steam has not reported stays null. Remote-only rows and other source or
ambiguous updates remain ordinary library review evidence, not actionable
local Steam rows. While the library reconnects, refreshes or fails, stale
actions are not presented. The Steam rows are ordinary catalog actions,
outside the transfer header, active counts, progress and history. The action
calls the existing asynchronous `apply_update` operation; the backend checks
the manifest again.

Verified by real synthetic backend IPC and typed schema generation, 20 Python
tests, and six actual Kotlin 2.4.20 model tests compiled and run with JRE21.
The production Compose catalog wiring uses the existing shared renderer for
plain catalog groups; a full Compose Native build or rendered device session
has not yet been qualified.
