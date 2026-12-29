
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
