# Pythia native Linux review build

## Exact inputs

The GitHub-verified Develop baseline is
`6512e1a7d3ce6e7df7c8320e4fff15870b326390`. It pins Mytop UI
`967ae5617a2fcd25aa207fe002bbc38694015d7b` and still has the two Kotlin
expressions that failed the last Unstable native build. The local proof
candidate is a separate review snapshot with the corrected expressions.

| Input | Intended review ref | Exact commit |
| --- | --- | --- |
| Mytop UI producer | `review/gaming-mode-project-identity` | `faa75a769a4e9a15dbfb9393465dcb2ed9513398` |
| Pythia proof consumer | `review/gaming-mode-project-identity` | `d5769d95447fe3f09b3bf4fb30a48add5c68a1f2` |

Pythia's `ui-native/vendor/mytop-ui` gitlink must match the exact producer
commit. The droidtop-platforms pin
`0396130177f70ed5d0a37026562f5bbcf5698369`, the Compose Native
`v1.13.0-beta01-mytop.1` asset and its workflow SHA-256, and SDL
`release-3.2.30` resolved on GitHub at preflight.

## Gate and dispatch order

1. After publication is authorized, publish the exact Mytop UI review ref.
   Verify the GitHub ref SHA and run `components.yml` at that ref if CI is authorized.
2. After the producer commit resolves from the submodule URL, publish the Pythia
   review ref. Verify the ref SHA and use the Contents API to verify the gitlink.
3. With CI authorization, dispatch Pythia `build.yml` on the exact review ref.
   Use a manual review run for this development snapshot. A manual dispatch on
   literal `develop` skips both the native workflow and the Linux packaging job
   because their conditions exclude that ref. The review run skips Release
   Publish, whose condition requires a push to `unstable`.

The read-only checks and the separately authorized dispatch are:

```sh
ref=review/gaming-mode-project-identity
producer=faa75a769a4e9a15dbfb9393465dcb2ed9513398
consumer=d5769d95447fe3f09b3bf4fb30a48add5c68a1f2

test "$(gh api "repos/mytop-project/mytop-ui/git/ref/heads/$ref" --jq .object.sha)" = "$producer" || exit 1
test "$(gh api "repos/mytop-project/pythia/git/ref/heads/$ref" --jq .object.sha)" = "$consumer" || exit 1
test "$(gh api -X GET repos/mytop-project/pythia/contents/ui-native/vendor/mytop-ui -f "ref=$consumer" --jq .sha)" = "$producer" || exit 1

# Run only after separate CI authorization.
gh workflow run build.yml -R mytop-project/pythia --ref "$ref" -f qt_free=true -f native_macos=false
```

At preflight GitHub returned HTTP 422 for both exact candidate commits.
Dispatch cannot select the unpublished consumer. If only Pythia is published,
the native job's submodule checkout still cannot resolve its Mytop UI pin.

## Package acceptance

Require a completed, successful run at the exact Pythia SHA. Collect
`pythia-linux-packages` with the x86-64 `pythia_*.deb` and `pythia-*.rpm`,
plus `integration-linuxX64`. The packaging job installs both formats.
For the DEB, it exercises the installed native launcher, authenticated IPC,
and clean quit. For the RPM, it checks installation, library listing, and
native shared-library resolution in Fedora. Use the attended environment
to verify the installed RPM window and desktop entry if the RPM is selected
for acceptance. The integration job uploads diagnostic files even on failure,
so check the job result as well as artifact existence. Keep arm64 cross-link and
runner smoke separate from x64 package evidence. Record the package hash
before attended testing.

The last [failed build](https://github.com/mytop-project/pythia/actions/runs/46672545037)
stopped before linking. The proof candidate has the corrected
`.isNullOrBlank().not()` expression in `DeviceLibrary.kt` and
`detail.value.fields.saveKeys` in `DevicesPage.kt`. Exact-revision
compilation and packaging remain unverified. The attended case uses one
installed, owned Steam title to verify launch, Running, exit, and restored Play.
