# Contributing

Keep changes focused and preserve the separation between core runtime behavior and feature-specific code.
Please follow the [code of conduct](./CODE_OF_CONDUCT.md). Discuss changes to
public APIs or access to app data with maintainers before implementation.
Report security issues [privately](./SECURITY.md), not in a public issue.

[Run the demo app](#run-the-demo-app) to try changes without publishing.
For a new tool, follow [add-lens-feature](./.github/skills/add-lens-feature/SKILL.md).
To check the published library in a separate Android project, follow
[integrate-lens](./.github/skills/integrate-lens/SKILL.md). To check your
own changes in another project before a release, see
[Test a local build](#test-a-local-build-in-another-project).

Before submitting a change:

1. Add or update tests for behavior changes.
2. Run `./gradlew :app:assembleDebug :app:lintDebug :lens:testDebugUnitTest :lens:lintDebug :lens-plugin:validatePlugins`. For browser changes, also run the [web tests](./lens-web/README.md#test). [CI](./.github/workflows/ci.yml) runs both on every pull request.
3. For server or authentication changes, check both connection paths from a single `Lens.start(this)`. Verify ADB works, Wi-Fi requires a PIN, and no QR code is shown without a local address.
4. Do not commit credentials, keystores, local properties, generated output, captured traffic, application data, or source bundles.
5. Document new public APIs and capability requirements.

New features should be disabled by default when they read sensitive information, mutate application state, access files, capture network traffic, use reflection, or create resource pressure.

## Run the demo app

You need Android SDK 35 and JDK 17 or 21. Open this project in Android Studio
and run **app** on an Android 6.0+ device or emulator, or run:

```sh
./gradlew :app:installDebug
```

Open **Lens** on the device, forward the port it shows (for example
`adb forward tcp:8081 tcp:8081`) and open the URL. Under **App Features**, use
**Sample Counter**. The demo is debug-only and builds Lens from source with
`project(":lens")`.

| Module | Contents |
| --- | --- |
| [`:app`](./app/) | Installable demo app and the Sample Counter tool. |
| [`:lens`](./lens/README.md) | The Android library: runtime, built-in tools and connection screen. |
| [`:lens-web`](./lens-web/README.md) | HTML, CSS and JavaScript for the dashboard and tools, plus browser tests. |
| [`:lens-plugin`](./lens/plugin/README.md) | Gradle plugin that instruments Compose for live editing. |

Lens is built with the Gradle wrapper (9.4.1), Android Gradle Plugin 9.2.1 and
Kotlin 2.3.21. Browser development needs Node.js 22 LTS and Playwright (see
[Web client](./lens-web/README.md#develop-and-preview)).

## Test a local build in another project

The demo is debug-only and builds Lens from source. To try your changes in a
separate Android app, publish Lens to your local Maven repository from the root
of this checkout (JDK 17):

```sh
./gradlew :lens:testDebugUnitTest :lens:lintDebug :lens-plugin:validatePlugins
./gradlew publishToMavenLocal
```

This publishes `com.phonepe.app-android:lens:0.0.1-local` (the AAR with browser
assets), `com.phonepe.app-android:lens-plugin:0.0.1-local` and the Gradle plugin
marker for `com.phonepe.lens.source`. It does not upload a release. Re-run it
after changing Lens, then rebuild the host app. Node.js isn't needed to package
the AAR.

Add these entries to the **host's** `settings.gradle.kts`, keeping its existing
repositories. The plugin entry is only needed for Compose instrumentation:

```kotlin
pluginManagement {
    repositories {
        mavenLocal {
            content {
                includeModule("com.phonepe.lens.source", "com.phonepe.lens.source.gradle.plugin")
                includeModule("com.phonepe.app-android", "lens-plugin")
            }
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenLocal {
            content { includeModule("com.phonepe.app-android", "lens") }
            metadataSources { gradleMetadata() }
        }
        google()
        mavenCentral()
    }
}
```

In the host's application module:

```kotlin
plugins {
    id("com.android.application")
    id("com.phonepe.lens.source") version "0.0.1-local" // Optional Compose editing
}

dependencies {
    debugImplementation("com.phonepe.app-android:lens:0.0.1-local")
}
```

Start Lens from the host's debug source set exactly as in the
[root README](./README.md#add-lens-to-your-app), then connect as described in
[Connect to Lens](./lens/README.md#connect-to-lens) and check that **App Info**
shows the host's package, not the demo's. A `curl` of `/api/ping` alone can
reach the wrong app.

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
5. Update the version in the [README](./README.md), the
   [developer guide](./docs/index.html), the [plugin guide](./lens/plugin/README.md)
   and the [integrate-lens skill](./.github/skills/integrate-lens/SKILL.md).
   To list every place, run this with the previous version:
   `git grep -nF '1.0.0' -- README.md docs lens/plugin/README.md .github/skills`.
   Merge to `main`. The [Pages workflow](./.github/workflows/pages.yml)
   republishes the guide when `docs/` changes, so **Settings > Pages > Source**
   must stay **GitHub Actions**. Check
   [the deployed guide](https://phonepe.github.io/lens/) while signed out.
