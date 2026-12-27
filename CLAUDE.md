# LSPatch-V

Victorious fork of [JingMatrix/LSPatch](https://github.com/JingMatrix/LSPatch), itself a fork of the
archived [LSPosed/LSPatch](https://github.com/LSPosed/LSPatch). Rootless Xposed: patches an APK so
modules load without root. VictorLaunch downloads the manager APK from here.

## Rules
- License is GPL-3.0. Keep `LICENSE`, upstream copyright headers and credits intact. Never copy this
  code into VictorLaunch or any non-GPL app; they talk to it only as a separate install.
- `core` is a submodule of JingMatrix/LSPosed (now JingMatrix/Vector). Our framework fork is
  Victorious93/Vector-V; switch the submodule there only when Vector-V carries changes LSPatch needs.
- Releases are gated: `.github/workflows/main.yml` publishes canaries and tagged releases only when
  the repository variable `PUBLISH_RELEASES` is `true`. It stays unset until the owner says yes.
- Signing: with no `KEY_STORE` secret, CI signs with a throwaway debug key, so a manager APK from one
  run cannot update one from another without uninstalling. A fixed key needs a repo secret the owner
  adds.
- Sync upstream regularly (merge `JingMatrix/LSPatch` master); keep fork changes small.
- Build: `./gradlew buildAll` (JDK 21, Android SDK, ninja, submodules recursive). Output: `out/release`
  and `out/debug` (manager APK and `lspatch.jar`).

## Standing documentation rule

Whenever you add a feature, add new code, or merge a PR that changes behavior in this repo, you MUST:

1. Update this repo's README to mirror the change, so a reader knows what the project does now.
2. Record the change for the Fleet Guide handbook (the offline fleet to-do manual maintained by the Fleet Guide bot), so the handbook stays current.

Shared fleet standard: [victorious-fleet CLAUDE.md](https://github.com/Victorious93/victorious-fleet/blob/main/CLAUDE.md) and [fleet-manifest ROADMAP.md](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md).
