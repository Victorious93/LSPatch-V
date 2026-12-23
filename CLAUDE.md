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
