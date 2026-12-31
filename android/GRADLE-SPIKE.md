# Phase 0 Gradle/AGP spike

Parallel Gradle path for the existing Android app, now also used by the default `android/build.ps1` entry point. The old manual AAPT/Javac path remains available only through the explicit `build.ps1 -LegacyManual` emergency fallback.

## Toolchain

| Item | Value |
|---|---|
| Gradle | 8.11.1 (`DSH_GRADLE_8_11_1_BIN`, local `~/.gradle/wrapper/dists/gradle-8.11.1-bin` cache, or PATH; every candidate is version-checked) |
| JDK | Android Studio JBR 21 on Windows (`C:\Program Files\Android\Android Studio\jbr`), or `JAVA_HOME` / `-JavaHome` |
| AGP | 8.10.1 (stable, supports `compileSdk 36`, paired with Gradle 8.11.1) |
| Kotlin | 2.1.21 (`org.jetbrains.kotlin.android`), production Native UI in release/debug plus the WebView-only control |
| SDK | `compileSdk 36`, `minSdk 24`, `targetSdk 35` |

## Files added

- `android/settings.gradle.kts`, `android/build.gradle.kts`, `android/gradle.properties`
- `android/app/build.gradle.kts`
- `android/app/src/main/kotlin/top/d1studio/dshremote/GradleSpikeProbe.kt` (minimal Kotlin compile probe; no UI rewrite)
- `android/app/src/main/kotlin/top/d1studio/dshremote/nativeui/` (production Native implementation shared by release and independent debug)
- `android/app/src/debug/AndroidManifest.xml` (independent debug package and explicit Native test Activity overlay)
- `android/app/src/testDebug/kotlin/top/d1studio/dshremote/nativeui/` (contract/config JVM tests)
- `android/build-gradle-spike.ps1` (isolated wrapper)

## Variants

| Variant | Gradle task | applicationId | versionName | debuggable | Label | FileProvider authority |
|---|---|---|---|---|---|---|
| release | `:app:assembleRelease` | `top.d1studio.dshremote` | `<appVersion>` | false | `DSH Remote` | `top.d1studio.dshremote.choosercache` |
| debug (independent) | `:app:assembleDebug` | `top.d1studio.dshremote.debug` | `<appVersion>+debug` | true | `DSH Remote Debug` | `top.d1studio.dshremote.debug.choosercache` |
| debugSamePackage | `:app:assembleDebugSamePackage` | `top.d1studio.dshremote` | `<appVersion>+debug` | true | `DSH Remote` | `top.d1studio.dshremote.choosercache` |

`versionName` / `versionCode` are injected from `node scripts/version.mjs check` (root `package.json`).
Production Native sources live in `src/main/kotlin` and ship in both release and independent debug. The
`debugSamePackage` control deliberately excludes `nativeui/**`, sets `NATIVE_UI_ENABLED=false`, and has only
`compileOnly` Compose Runtime to satisfy the project-wide compiler; no Native UI, Compose runtime or OkHttp
classes are packaged into that WebView-only APK. See `docs/kotlin-native-readonly-slice.md` for the original
security and device-test boundary.
The release `res/raw` paths are kept un-obfuscated with `android.enableResourceOptimizations=false`
(AGP 8.10 logs a deprecation warning for the property; spike accepts it to match legacy `build.ps1` output).

## frpc and raw web assets

- `android/build.ps1` runs `android/ensure-frpc.mjs` before Gradle. Existing non-empty arm64 `libfrpc.so`
  is reused unchanged; a missing binary is downloaded from the official frp Release at the root
  `package.json` version, checked against official `frp_sha256_checksums.txt`, then atomically installed.
- `android/jniLibs` is wired into `sourceSets.main.jniLibs`, producing `lib/arm64-v8a/libfrpc.so`.
- `packaging.jniLibs.useLegacyPackaging = true` => manifest `android:extractNativeLibs="true"` and compressed lib entry.
- `preBuild` runs `syncMobileJs` (byte copy `packages/gateway/assets/mobile-web.js` -> `res/raw/mobile.js`)
  and `syncDshSw` (`node android/sync-sw-asset.mjs` -> `res/raw/dsh_sw.js`).

## Signing continuity (no real-key access in the spike)

- Default `-SigningMode unsigned` / `-PdshSigningMode=unsigned`: all variants are unsigned (`*-unsigned.apk`).
  Debug variants never fall back to `~/.android/debug.keystore`.
- **Fixed device-test mode:** `pwsh -File android\build-gradle-spike.ps1 -Variant debug -SigningMode isolated`
  - applicationId is always `top.d1studio.dshremote.debug`; Native and Glass test Activities share this package.
  - reuses `scratch/android-test-signing/dsh-remote-test.jks` + adjacent private test password file; never the user's real keys.
  - restricted to `-Variant debug`, so release and same-package artifacts cannot be signed with the test certificate.
  - repeated builds were verified to reuse certificate SHA-256 `ad5f5d954398526d5c24389c141551e7c176b7367eb2d5b27c63c5dd88346ebb` without regenerating the keystore.
  - `scratch/` is ignored; back up this test key only if preserving the same local test certificate across workspace deletion matters.
- `-SigningMode legacy` / `-PdshSigningMode=legacy` mirrors `android/build.ps1`:
  - dev mode retains `~/.android/dsh-remote.jks` + `dsh-remote.pass` (auto-create / password recovery);
  - `DSH_RELEASE=1` requires the existing keystore and `DSH_KEYSTORE_PASS` / `DSH_KEY_PASS` / `DSH_KEY_ALIAS`
    (alias is discovered from the keystore when `DSH_KEY_ALIAS` is unset).
- Do not run `-SigningMode legacy` against the real user keystore during Phase 0 experiments.

## Usage

Official signed entry point (uses the original development/release keystore semantics):

```powershell
pwsh -File android\build.ps1                    # release + Native -> android\dist\dsh-remote.apk
pwsh -File android\build.ps1 -Debug             # independent debug + Native -> dsh-remote-debug.apk
pwsh -File android\build.ps1 -DebugSamePackage  # WebView-only control -> dsh-remote-debug-samepkg.apk
pwsh -File android\build.ps1 -LegacyManual      # emergency old AAPT/Javac path only
```

`DSHR_ANDROID_DIST_DIR` still overrides `android\dist`. The default entry point always selects
`-SigningMode legacy`; the isolated test key is never used. Standalone spike builds remain unsigned by default:

```powershell
pwsh -File android\build-gradle-spike.ps1 -Variant all
# outputs:
#   android\build\gradle-spike\dist\dsh-remote-release-unsigned.apk
#   android\build\gradle-spike\dist\dsh-remote-debug-unsigned.apk
#   android\build\gradle-spike\dist\dsh-remote-debug-samepkg-unsigned.apk
```

The wrapper:

- sets `GRADLE_USER_HOME` to `%TEMP%\dsh-remote-gradle-spike\gradle-home` (isolated, repo-external);
- prefers Android Studio JBR 21 on Windows; elsewhere uses `JAVA_HOME` (or an explicit `-JavaHome`);
- resolves Gradle from `DSH_GRADLE_8_11_1_BIN`, the wrapper cache, then PATH, and rejects anything other than 8.11.1;
- optionally sets `GRADLE_RO_DEP_CACHE=~/.gradle/caches` (read-only reuse);
- passes `--project-cache-dir android\build\gradle-spike\project-cache`;
- keeps all artifacts under `android\build\gradle-spike\` and never writes `android\dist\`.

## Phase 0 verification notes (2026-12-27)

- `assembleRelease`, `assembleDebug`, `assembleDebugSamePackage` all succeeded with existing Java sources
  plus `GradleSpikeProbe` (verified `Ltop/d1studio/dshremote/GradleSpikeProbe;` in each `classes.dex`).
- APK metadata matched the table above (versionCode `9050203`, compileSdk 36, targetSdk 35, native-code `arm64-v8a`).
- Every APK contains `lib/arm64-v8a/libfrpc.so` (15401281 bytes, compressed) and manifest `extractNativeLibs=true`.
- `res/raw/mobile.js` hash equals `packages/gateway/assets/mobile-web.js`; `dsh_sw.js` regenerated by sync task.
- Outputs are unsigned (`apksigner verify`: `DOES NOT VERIFY / Missing META-INF/MANIFEST.MF`), proving no user key was touched.
- Optional legacy-signing path was smoke-tested only against a synthetic temp keystore
  (`-PdshKeystorePath=%TEMP%\...\fake-signing\dsh-remote.jks`, `-PdshSigningMode=legacy`):
  debug produced a signed APK with `CN=DSH Remote Dev`, not `CN=Android Debug`; the real
  `~/.android/dsh-remote.jks` timestamp stayed unchanged (`2026-12-06`).
