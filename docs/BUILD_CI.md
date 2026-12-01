# Build and CI

The `.github/workflows/android.yml` workflow runs on pushes to `main`, pull requests targeting `main`, and manual dispatch. It uses JDK 17 and the repository's Gradle Wrapper (Gradle 8.11.1), runs JVM unit tests with `./gradlew test`, builds the debug APK with `./gradlew assembleDebug`, and uploads the APK as the `orbitforge-debug-apk` artifact. The `build-and-test` job has a 20-minute timeout to prevent a stalled test or build from consuming a runner indefinitely; timeout failures must be investigated and are not passing checks.

The Wrapper distribution URL is restricted to the official Gradle service and its SHA-256 is pinned in `gradle/wrapper/gradle-wrapper.properties`. The wrapper JAR is sourced from the official Gradle 8.11.1 tag; `gradle/actions/setup-gradle@v6` validates wrapper JAR checksums automatically before the build. The workflow uses Node 24-compatible maintained action majors: checkout v7, setup-java v6, setup-gradle v6, and upload-artifact v7. Gradle caching is configured with the open-source `basic` provider.

The current workflow does not run Android instrumentation or emulator UI tests. A successful CI run verifies the configured JVM tests and debug APK build, not Android Studio sync, installation, or behavior on a physical device.

For a local build, install JDK 17 and Android SDK Platform 35, then run `./gradlew test` and `./gradlew assembleDebug`. Do not mark Android Studio sync or on-device tests as complete unless they were actually run.


## Starter archive checks

Android CI runs the Python standard-library tests for `scripts/validate_starter_archive.py` and lints all GitHub Actions workflows with actionlint. The starter-unpack workflow is triggered only when `OrbitForge-starter.zip` is pushed to `main`, or manually. A manual run without the archive skips extraction. The archive is validated before `unzip`: entries must stay under `OrbitForge/`, and traversal, backslash/control-character paths, duplicate/case-colliding entries, symlinks, special files, `.git`/`.github`, and common credential paths are rejected. Limits are 50 MiB compressed, 100 MiB total uncompressed, 25 MiB per file, and 5,000 entries; CRC is checked. The commit step excludes `.github/**`. The validator is path-based and does not inspect file contents for secrets, so inspect starter files before uploading the archive.
