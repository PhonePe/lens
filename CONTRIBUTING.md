# Contributing

Keep changes focused and preserve the separation between core runtime behavior and feature-specific code.
Please follow the [code of conduct](./CODE_OF_CONDUCT.md). Discuss changes to
public APIs or access to app data with maintainers before implementation.
Report security issues [privately](./SECURITY.md), not in a public issue.

[Run the Lens demo](./README.md#run-the-lens-app) to try changes without publishing.
For a new tool, follow [add-lens-feature](./.github/skills/add-lens-feature/SKILL.md).
To check the published library in a separate Android project, follow
[integrate-lens](./.github/skills/integrate-lens/SKILL.md).

Before submitting a change:

1. Add or update tests for behavior changes.
2. Run `./gradlew :app:assembleDebug :app:lintDebug :lens:testDebugUnitTest :lens:lintDebug :lens-plugin:validatePlugins`. For browser changes, also run the [web tests](./lens-web/README.md#develop-and-test).
3. For server or authentication changes, check both connection paths from a single `Lens.start(this)`. Verify ADB works, Wi-Fi requires a PIN, and no QR code is shown without a local address.
4. Do not commit credentials, keystores, local properties, generated output, captured traffic, application data, or source bundles.
5. Document new public APIs and capability requirements.

New features should be disabled by default when they read sensitive information, mutate application state, access files, capture network traffic, use reflection, or create resource pressure.

## Testing a consumer

Use the [integration guide](./.github/skills/integrate-lens/SKILL.md) with a
separate Android project that builds debug and release variants. The included
demo is debug-only, so it cannot establish release exclusion. Inspect the
release classpath **and** the final APK. A non-debuggable runtime check is
not a substitute for removing the dependency.

## Before a public release

Review the [security requirements](./SECURITY.md#public-release-requirements)
and [dependency inventory](./THIRD_PARTY.md). Verify the wrapper JAR and
distribution against [Gradle's checksums](https://gradle.org/release-checksums/).
Check the exact files to be published, including previously untracked
files, screenshots and fixtures. Test a fresh checkout without local build
outputs or IDE settings. Record user-facing changes in the [changelog](./CHANGELOG.md).

## Publishing a release

[JitPack](https://jitpack.io/#PhonePe/lens) builds releases from Git tags. It
runs the build with `-Pgroup=com.github.PhonePe -Pversion=<tag>`, so keep the
defaults in `gradle.properties` and do not hard-code a version elsewhere.

1. Reproduce the JitPack build from a clean checkout of `main`:
   `./gradlew clean -Pgroup=com.github.PhonePe -Pversion=1.0.0 -xtest -xlint assemble publishToMavenLocal`
2. Move the changelog notes under the new version and merge to `main`.
3. Create a GitHub release on `main` with a plain tag such as `1.0.0` (no `v`).
4. Open [jitpack.io/#PhonePe/lens](https://jitpack.io/#PhonePe/lens), select
   **Get it** for the tag and check that the log lists `lens` and `lens-plugin`.
5. Add `com.github.PhonePe.lens:lens:<tag>` with the `https://jitpack.io`
   repository to a separate app and confirm it works before updating the README.
