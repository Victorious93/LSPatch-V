# LSPatch-V roadmap

## Modification Center integration

Coordinate with [VictorRoot’s implementation plan](https://github.com/Victorious93/VictorRoot/pull/23). These milestones describe planned work. Keep the existing standalone behavior available.

1. Pin the Vector dependency, document API 28 minimum and record artifact digests, license notices and corresponding source for releases.
2. Accept an explicitly selected owned test APK and sample module. Inspect signer, version, ABI and split requirements. Reject unsupported inputs before writing. Keep the original unchanged.
3. Preview signature and update consequences. Export a separate signed artifact without exposing key material. Require separate installation confirmation. Keep manual installation available when ShizukuV is absent or revoked.
4. Test on an unrooted device. Verify module behavior only in the selected app, cancellation, update conflict handling, backup and restoration. Share only a user-approved summary with VictorRoot. VictorFiles handles file selection and export.
