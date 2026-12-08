# Building from source

## Repository layout

```
app/        Android client (Kotlin, Compose)
server/     Python FastAPI backend
extension/  Manifest-V3 browser extension
docs/       this documentation
gradle/     version catalog (libs.versions.toml) + wrapper
```

## Android app

**Toolchain:** AGP 9 with built-in Kotlin 2.2 (no separate `kotlin-android` plugin), Compose
compiler + KSP pinned to the Kotlin version, Hilt ≥ 2.59, Java 17. `minSdk 30`, `targetSdk 36`,
`compileSdk 36`. Dependencies are declared in the version catalog `gradle/libs.versions.toml`
(referenced as `libs.*`) — never hardcode versions.

You need a JDK 17–21 on `JAVA_HOME` (for example the JBR bundled with Android Studio).

```bash
./gradlew assembleDebug              # build the debug APK
./gradlew testDebugUnitTest          # JVM unit tests
./gradlew testDebugUnitTest --tests "com.food.opencook.SharedVectorsTest"
./gradlew connectedAndroidTest       # instrumented tests (device/emulator)
./gradlew lint
```

The SDK location goes in `local.properties` (`sdk.dir=…`), which is git-ignored.

## Releasing

Releases go out via this fork's GitHub releases; F-Droid is not involved, because it builds the
original openCook under its own application id (`com.food.opencook`). The app also ships its own
updater, which reads `update.json` from the latest release (see below).

**Versioning.** `versionName` is `MAJOR.MINOR.PATCH`; `versionCode` is derived from it in
`app/build.gradle.kts` (`versionCodeFromName`: `1.0.2` → 1_000_002), the same scheme iptvs
uses. A release therefore always upgrades every earlier install, and a counter can never drift
below a shipped code.

**The version is already the next patch.** Right after publishing a release the patch is bumped
once (`1.0.0` → `1.0.1`) and every iteration build carries it; the next release publishes
**that** version without bumping again. Bump only if the current name equals the last published
release. A published version is never reused.

1. **Full gate.** `./gradlew assembleDebug assembleRelease testDebugUnitTest lintDebug`.

2. **Signing.** Signing is wired in `app/build.gradle.kts` from a git-ignored
   `keystore.properties` at the repo root (`storeFile=secrets/opencook-release.jks`,
   `storePassword`, `keyAlias`, `keyPassword`; same layout as iptvs and tremotesf). Debug builds
   use the same key when the file is present, so an iteration build installs over the release one.
   Without it the release build is unsigned and the release workflow refuses to run.

3. **Tag and publish.** Use the Release workflow (`.github/workflows/release.yml`): push a
   `v<versionName>` tag, or run it manually with the version as input (it creates the tag). The
   workflow builds the signed `openCook-<versionName>-release.apk`, fails if Gradle's
   `versionName` does not match the tag, and attaches the APK plus `update.json`
   (`version`, `versionCode`, `url`, `sha256`) to the release. Repository secrets:
   `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`,
   `ANDROID_KEY_PASSWORD`.

4. **Bump the patch immediately after publishing** and commit it (`appVersionName = "1.0.1"`),
   so the next iteration build is already the next release.

**In-app updates.** `data/update/UpdateChecker.kt` reads
`https://github.com/SNBogdanov/openCook/releases/latest/download/update.json`, compares
`versionCode`, downloads the APK and verifies its SHA-256 before handing it to Android's
installer through a `FileProvider`. A `debug` build also offers "Return to release" when the
published version is equal (same application id, same signing key).

F-Droid is not involved: it builds the *original* openCook under its own application id
(`com.food.opencook`) from the upstream recipe
([fdroiddata/metadata/com.food.opencook.yml](https://gitlab.com/fdroid/fdroiddata/-/blob/master/metadata/com.food.opencook.yml)),
and its builds neither install nor update this fork (`io.github.snbogdanov.opencook`).

(A CI workflow also publishes a rolling debug APK as the `dev-build` prerelease on every push to
`main`; see `.github/workflows/ci.yml`.)

## Server

Requires Python 3.12+ and (for extraction) a vision model — by default Ollama on the host with
`qwen2.5vl:7b` pulled; see [Self-hosting → Vision model](self-hosting.md#vision-model).

```bash
cd server
python -m venv .venv && source .venv/bin/activate
pip install -e ".[dev]"
uvicorn app.main:app --reload    # http://localhost:8000/docs
pytest -q                         # tests
```

Dependencies (`pyproject.toml`): FastAPI, Uvicorn, SQLAlchemy 2, pydantic-settings,
python-multipart, httpx, Pillow, zeroconf. Dev extra: pytest.

## Browser extension

Pure vanilla JS, no build step. Load it unpacked from `extension/` in a Chromium browser
(`chrome://extensions` → developer mode → "Load unpacked"). Details: `extension/README.md`.

## Conventions

- **Source comments in English** (product/design docs are German).
- Add app dependencies via the version catalog, not inline versions.
- Server config is environment-variable driven (`OPENCOOK_*`) for trivial Docker packaging.
- App identifiers: code package/namespace `com.food.opencook` (upstream, unchanged);
  `applicationId` `io.github.snbogdanov.opencook` (this fork's install identity, same
  scheme as iptvs and tremotesf).

## A note on the shared sync fixture

`server/tests/fixtures/sync-vectors.json` is consumed by **both** the Python tests
(`server/tests/test_sync.py`) and the Kotlin test (`app/.../SharedVectorsTest.kt`). If you touch the
sync engine on either side, keep both test suites green. See [Sync engine](sync.md).
