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

[JitPack](https://docs.jitpack.io/android/) builds the Android library with
JDK 17 (see [jitpack.yml](./jitpack.yml)). Its `-Pgroup` and `-Pversion`
arguments override the local defaults in `gradle.properties`.

1. Review the release changes, including the changelog, and merge to `main`.
2. From a clean checkout of the intended commit, test the release locally
   with JDK 17, substituting the planned version:
   `./gradlew clean -Pgroup=com.github.PhonePe -Pversion=1.0.0 -xtest -xlint assemble publishToMavenLocal`.
   Check the AAR, plugin JAR and publication metadata for the same version.
   This does not upload anything or replace the checks above.
3. After approval for public distribution and once the repository is public,
   create a GitHub release at that tested commit with a plain tag such as
   `1.0.0` (no `v`).
4. Open [JitPack](https://jitpack.io/#PhonePe/lens), select **Get it** for
   the tag and check the build log. In a separate Android app without Maven
   Local, verify the hosted `lens` and `lens-plugin` artifacts using the
   [multi-module coordinates](https://docs.jitpack.io/building/#multi-module-projects)
   shown for the tag. Repeat the debug and release checks above.
5. Update the README and [developer guide](./docs/index.html) with the verified
   install instructions. For GitHub Pages, select **Deploy from a branch**,
   `main`, `/docs` in **Settings > Pages** after publication approval. Check
   [the deployed guide](https://phonepe.github.io/lens/) while signed out.
