# IntelliJ IDEA compatibility / IDEA 兼容性

1.0.5 is built against Community 2024.2.1 (build 242.21829.142, Java 21), and targets IDE builds 242 through 263.* (2024.2–2026.3). No Java analysis feature is intentionally removed. The upper limit is the latest release line verified, not a claim about future builds.

## Local verification / 本地验证

- Windows IC-242.21829.142: 94 automated tests passed; 0 failures, 0 errors, 0 skipped. JetBrains Plugin Verifier 1.411: Compatible.
- Windows IU-263.9005.84 (IDEA 2026.3.2, JBR 25): production Java source compilation passed against the installed SDK. The initial verifier identified one deprecated DynamicBundle(String) constructor. The upgrade uses DynamicBundle(Class, String), available at both endpoints. The final rebuilt archive passed Plugin Verifier 1.411 with a plain Compatible verdict at both IC-242.21829.142 and IU-263.9005.84. All 94 Windows regression tests passed again after that change.
- Binary verification cannot replace hands-on testing of every hierarchy interaction on each OS and IDE patch.

## CI matrix

The workflow [Verify IDEA compatibility](https://github.com/zhangyida0816/EnhancedCallHierarchy/actions/workflows/idea-compatibility.yml) builds the ZIP once on the minimum SDK, then uses JetBrains Plugin Verifier 1.411 and each official IDE's bundled runtime. It checks the IDE download SHA-256, exact build and explicit Compatible verdict. The [completed GitHub Actions run #1](https://github.com/zhangyida0816/EnhancedCallHierarchy/actions/runs/52460919200) was successful on 2026-12-29: Linux build and all 94 regression tests passed, and all 13 IDE verifier jobs returned a plain Compatible verdict. The initial IU 2025.2.6.6 job's verifier download returned HTTP 404; retrying only the failed job verified the original artifact and passed.

| Edition | IDE version | Build | Binary verifier |
| --- | --- | --- | --- |
| IC | 2024.2 | 242.20224.300 | Compatible |
| IC | 2024.2.6 | 242.26775.15 | Compatible |
| IU | 2024.2.6 | 242.26775.15 | Compatible |
| IC | 2024.3.7.1 | 243.28141.41 | Compatible |
| IU | 2024.3.7.1 | 243.28141.41 | Compatible |
| IC | 2025.1.7.2 | 251.29188.72 | Compatible |
| IU | 2025.1.7.2 | 251.29188.72 | Compatible |
| IC | 2025.2.6.6 | 252.28539.187 | Compatible |
| IU | 2025.2.6.6 | 252.28539.187 | Compatible |
| IU | 2025.3.6.4 | 253.33813.136 | Compatible |
| IU | 2026.1.5.3 | 261.27258.209 | Compatible |
| IU | 2026.2.7 | 262.13339.17 | Compatible |
| IU | 2026.3.2 | 263.9005.84 | Compatible |

Community and Ultimate are separate through 2025.2; a unified IDEA distribution starts in 2025.3. Each release line is sampled at the listed patches (and original 242 GA); this is not an exhaustive test of every patch or operating system.

## Verified release artifact / 已验证安装包

- Source commit: `f6196c21f4eb397ad9dd557e16da957547490d13`.
- CI artifact: [`plugin-zip`](https://github.com/zhangyida0816/EnhancedCallHierarchy/actions/runs/52460919200/artifacts/18119242270), outer archive SHA-256 `3e3f1bcdb7f8fd49c433c4a7778d5f6e264aec52d1e99212ccdbbe62fb528cdd`.
- Inner installation package `EnhancedCallHierarchy-1.0.5.zip`: 60,927 bytes, SHA-256 `a95954af4ababedfce232fd9675722f36962d1dead54c3a9d990649a1614d2c9`. Install this inner ZIP, not the CI wrapper.
- Descriptor: plugin ID `local.enhanced.call.hierarchy`, version `1.0.5`, since-build `242`, until-build `263.*`. ZIP/JAR CRC checks passed.

The documentation-only commit recording this evidence does not modify the verified plugin source or package. Latest-IDE verification is binary compatibility plus compilation; a manual GUI walkthrough on every release line was not performed.
