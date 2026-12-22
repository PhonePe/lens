---
name: integrate-lens
description: Add the published Lens library to another Android app, verify the running debug host over ADB, and keep Lens out of release builds.
---

# Integrate Lens into an Android app

If the goal is only to develop Lens, [run the demo](../../../CONTRIBUTING.md#run-the-demo-app)
instead. The demo uses `project(":lens")`. An independent host should use the
published library, not a copy of the demo, library or web sources.

1. Identify the host application module, build variants, minimum SDK (23+),
   compileSdk (35+), Kotlin version (2.2+), repository management and
   existing `Application` class. Preserve the host's normal application
   initialization.
2. Use the public JitPack release by default. Add `maven("https://jitpack.io")`
   to the host's `dependencyResolutionManagement.repositories`, preserving its
   existing repositories. If repositories are filtered by group, allow
   `com.github.PhonePe.lens` from JitPack. For local Lens source development, follow the
   [Maven Local setup](../../../CONTRIBUTING.md#test-a-local-build-in-another-project) instead.
3. Add `debugImplementation("com.github.PhonePe.lens:lens:1.0.0")`.
   Only apply [the Compose plugin](../../../lens/plugin/README.md) for supported
   live editing; its JitPack plugin mapping is documented there.
4. Start Lens from debug-only code as in the
   [root README](../../../README.md#3-start-lens-when-the-app-starts): a
   `LensStarter` object in `src/debug` registers any
   [app features](../add-lens-feature/SKILL.md) and then calls
   `com.phonepe.appandroid.lens.core.api.Lens.start(app)`. An empty
   `LensStarter` with the same signature goes in `src/release` and every other
   non-debug build type. The existing `Application.onCreate()` calls
   `LensStarter.start(this)` after `super.onCreate()`. A `BuildConfig.DEBUG`
   check in shared source does not remove compile-time references from release.
   No mode selection is needed: the server listens on all IPv4 interfaces. Use
   only a trusted network.

## Check the actual host

For a host module named `app` (adapt names for flavors), run in the host:

```sh
./gradlew :app:dependencyInsight --configuration debugRuntimeClasspath --dependency com.github.PhonePe.lens:lens
./gradlew :app:installDebug
```

Launch that app, not the demo. The startup banner points to `tag:LensConnect`.
Use the latest complete multi-line entry for the host package. Run the ADB
commands in your computer's terminal, then open the printed browser URL.
The first command optionally opens the activity on the device. The host can
also open the [library's connection screen](../../../lens/README.md#on-device-screen)
from its debug menu. Do not copy the activity or replace the host's launcher.
For example,
if the demo already occupies 8081 and the host chose 8082:

```sh
adb forward --no-rebind tcp:8082 tcp:8082
curl -fsS http://127.0.0.1:8082/api/ping
```

Open that URL without `/api/ping`. Verify **App Info** shows the host package
and the expected app features are listed. A ping alone can hit the wrong app.
Keep the host foregrounded. If the computer port is taken, change only the
first port in the ADB command and open that port in the browser.

Open the shared screen, verify the Wi-Fi card and **Browser security**,
and set a PIN on the device before testing Wi-Fi. ADB works without a PIN
unless the host sets `requirePinForAdb`.

Check `releaseRuntimeClasspath` with the same `dependencyInsight` command:
there should be no Lens runtime, including via another module. Build the
release variant when available. Inspect the APK with Android Studio's APK
Analyzer for Lens DEX classes, web assets, activities and services. Check
that host-owned debug bundles and instrumentation are also absent.
After changing Lens, publish again, rebuild and reinstall the host before testing.
