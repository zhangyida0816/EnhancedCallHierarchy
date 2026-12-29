# IntelliJ IDEA compatibility / IDEA 兼容性

1.0.5 is built against Community 2024.2.1 (build 242.21829.142, Java 21), and targets IDE builds 242 through 263.* (2024.2–2026.3). No Java analysis feature is intentionally removed. The upper limit is the latest release line tested, not a claim about future builds.

## Local verification / 本地验证

- Windows IC-242.21829.142: 94 automated tests passed; 0 failures, 0 errors, 0 skipped. JetBrains Plugin Verifier 1.411: Compatible.
- Windows IU-263.9005.84 (IDEA 2026.3.2, JBR 25): all production Java sources compiled successfully against the installed SDK. A preflight binary verifier pass found no compatibility problems and one deprecation; the release candidate replaces the deprecated DynamicBundle(String) constructor with DynamicBundle(Class, String), available in both checked SDKs. The final archive and the intermediate versions are checked by the CI matrix below; compilation alone is not a runtime guarantee.
- Binary verification cannot replace hands-on testing of every hierarchy interaction on each OS and IDE patch.

## CI matrix

The workflow [Verify IDEA compatibility](https://github.com/zhangyida0816/EnhancedCallHierarchy/actions/workflows/idea-compatibility.yml) builds the ZIP once on the minimum SDK, then uses JetBrains Plugin Verifier 1.411 and each official IDE's bundled runtime. It checks the IDE download SHA-256, exact build and explicit Compatible verdict. Before release, all required jobs must pass.

| Edition | IDE version | Build |
| --- | --- | --- |
| IC | 2024.2 | 242.20224.300 |
| IC | 2024.2.6 | 242.26775.15 |
| IU | 2024.2.6 | 242.26775.15 |
| IC | 2024.3.7.1 | 243.28141.41 |
| IU | 2024.3.7.1 | 243.28141.41 |
| IC | 2025.1.7.2 | 251.29188.72 |
| IU | 2025.1.7.2 | 251.29188.72 |
| IC | 2025.2.6.6 | 252.28539.187 |
| IU | 2025.2.6.6 | 252.28539.187 |
| IU | 2025.3.6.4 | 253.33813.136 |
| IU | 2026.1.5.3 | 261.27258.209 |
| IU | 2026.2.7 | 262.13339.17 |
| IU | 2026.3.2 | 263.9005.84 |

Community and Ultimate are separate through 2025.2; a unified IDEA distribution starts in 2025.3. Each release line is sampled at the listed patches (and original 242 GA); this is not an exhaustive test of every patch or operating system.
