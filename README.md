# <img src="./docs/images/lens.svg" width="40" alt=""> Lens

Inspect a running Android app from your browser. Lens serves its dashboard
from the **debug app itself**. You don't need a desktop companion or a
separate web server.

**New to Lens?** Open the [developer guide](./docs/index.html) from your
checkout. In the [interactive diagram](./docs/index.html#inside), switch Lens
on or off and try changing a theme, editing a ViewModel field or removing a
cached image. The diagram uses sample data and never connects to a device.
Then trace a stale value with real Lens screenshots. Hover to magnify them or
open **Product tour** and use the arrow keys. The guide includes a sample app
walkthrough, Gradle steps and a coding agent prompt. It works offline without
a build step.

![Lens dashboard showing Android tools and the demo's Sample Counter](./docs/images/dashboard.png)

- Explore UI, Compose state, logs and crashes while the app is running.
- Inspect databases, preferences, files, cached images and network requests.
- Try resource changes or add a browser tool that calls your own Kotlin code.

## Quick start

**Try the demo:** open this project in Android Studio and run **app**.
Follow the [connection instructions](#run-the-lens-app) on your device.

**Use Lens in your app:** [add the public JitPack 1.0.0 dependency](#use-jitpack-100).
Then call this in your debug application's `onCreate()` after `super.onCreate()`:

```kotlin
Lens.start(this)
```

The same call provides ADB and Wi-Fi. No connection mode or extra activity
is required. **Use only on trusted networks:** the server listens on all
IPv4 interfaces over HTTP. Wi-Fi clients need a PIN; loopback clients
(including ADB) don't by default. See [security](./SECURITY.md).

### Compatibility

| Component | Requirements or versions used here |
| --- | --- |
| Android | Minimum API 23; compile SDK 35. Set `ANDROID_HOME` or `sdk.dir` in an untracked `local.properties`. |
| Build | JDK 17 or 21, Gradle wrapper 9.4.1, Android Gradle Plugin 9.2.1, Kotlin 2.3.21 |
| Browser development only | Node.js 22 LTS recommended and the [Playwright browser](./lens-web/README.md#develop-and-test) |
| Compose live editing | Optional [Gradle plugin](./lens/plugin/README.md) matching the runtime version |

## Find the command and URL in Logcat

When Lens starts, one in-app banner shows the port and Logcat filter for
about 6-7 seconds. In **Android Studio > Logcat**, search for `tag:LensConnect`.
You don't need to open the Lens activity first. Each successful server start
prints one multi-line entry containing the app-specific activity deep link,
ADB forward command and browser URL:

```text
Lens connection instructions for com.phonepe.appandroid.lens.demo
1. Open the Lens activity on the device:
adb shell am start -a android.intent.action.VIEW -d "lens://com.phonepe.appandroid.lens.demo/connect"
2. Forward the device port to your computer:
adb forward tcp:8081 tcp:8081
3. Open this URL on your computer:
http://localhost:8081
Wi-Fi (PIN required): http://192.168.1.42:8081
```

Run both ADB commands in your computer's terminal, then open the URL in its
browser. The first command is optional; it opens the connection screen on the
device. Ports and the deep-link package are filled in for the
current host. From a terminal, `adb logcat -s LensConnect:I` follows these entries.

## Run the Lens app

1. Start an emulator or connect an Android device (API 23+).
2. Open this checkout in Android Studio, select **app** and press **Run**.
   Or run `./gradlew :app:installDebug` from the repository root and tap **Lens**.
3. Keep Lens open. Run the ADB command shown on its screen or in [Logcat](#find-the-command-and-url-in-logcat), then open the
   displayed address **on your computer**. For the default port:

   ```sh
   adb forward --no-rebind tcp:8081 tcp:8081
   ```

   Open [http://localhost:8081](http://localhost:8081/). If the port is busy,
   see [port selection](./lens/README.md#port-selection).
4. In **App Features**, open **Sample Counter** and press **Count a click**.
   Refresh the page. The new count stays because it lives in Android, not in
   the browser. Stopping the app process resets it.

The demo opens the library's [shared connection screen](./lens/README.md#on-device-screen).
To use **Wi-Fi instead of ADB**, connect both devices to
the same trusted network. On the Android device, go to **Browser security**
and tap **Set PIN**. Scan the QR code or open the displayed Wi-Fi URL on the
other device, then enter the PIN. For an emulator, use ADB if its network
address isn't reachable from your computer.

The demo is debug-only. It builds Lens directly from source, so just rerun the
app after changing Kotlin, HTML, CSS or JavaScript. No Maven publish or separate
web server is needed. The demo does not apply the optional Compose editing plugin.

## Add a tool

For an app-specific tool, start with [SampleCounterFeature](./app/src/debug/java/com/phonepe/appandroid/lens/demo/SampleCounterFeature.kt).
It defines a page and a POST route. [LensApplication](./app/src/debug/java/com/phonepe/appandroid/lens/demo/LensApplication.kt)
registers it **before** starting Lens. Lens adds the card and sidebar link for
you. The sample belongs to the app and is not shipped in the library.

<details>
<summary>See Sample Counter in the browser</summary>

![Sample Counter with a button that updates Android state](./docs/images/sample-counter.png)

</details>

For a richer page, [package HTML, CSS and JavaScript in your app](./lens-web/README.md#bundle-and-android-integration).
Only tools meant for every host belong in the library under **Android Tools**.

These repository skills also work as step-by-step guides. Example prompts:

- [integrate-lens](./.github/skills/integrate-lens/SKILL.md): "Add Lens 1.0.0
  from JitPack to my Android debug build. Verify App Info and keep it out of release."
- [add-lens-feature](./.github/skills/add-lens-feature/SKILL.md): "Add a read-only
  Build Info page to my app's Lens tools. Show the version and test it in the browser."

## Use JitPack 1.0.0

Add JitPack to the host project's `dependencyResolutionManagement.repositories`
in `settings.gradle.kts`, keeping its existing repositories:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

In the host application's Gradle module, add Lens only to debug builds:

```kotlin
dependencies {
    debugImplementation("com.github.PhonePe.lens:lens:1.0.0")
}
```

The optional [Compose editing plugin](./lens/plugin/README.md) is published
alongside the runtime. Its setup includes a plugin-resolution mapping for
JitPack. Keep both versions at `1.0.0`.

## Build and publish locally

For local development in another project, run from the root of this checkout:

```sh
./gradlew :lens:testDebugUnitTest :lens:lintDebug :lens-plugin:validatePlugins
./gradlew publishToMavenLocal
```

This publishes `com.phonepe.app-android:lens:0.0.1-local` (AAR with browser
assets), `com.phonepe.app-android:lens-plugin:0.0.1-local` and the Gradle plugin
marker for `com.phonepe.lens.source` to your local Maven repository. It does not
upload a release. Re-run the publish command after changing Lens, then rebuild
the host app. No Node.js installation is needed to package the AAR.

## Use the local artifacts

Add these Maven Local entries to the corresponding repositories in the **host**
`settings.gradle.kts`. Keep the host's existing repositories. The plugin entry
is only needed for Compose instrumentation.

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

In the host's Android application module (minimum SDK 23):

```kotlin
plugins {
    id("com.android.application")
    id("com.phonepe.lens.source") version "0.0.1-local" // Optional Compose editing
}

dependencies {
    debugImplementation("com.phonepe.app-android:lens:0.0.1-local")
}
```

In the host's **debug** `Application.onCreate()`, after `super.onCreate()`, call:

```kotlin
com.phonepe.appandroid.lens.core.api.Lens.start(this)
```

Use the host's existing debug startup hook or select the debug application in
`src/debug/AndroidManifest.xml`. Keep Lens imports and calls out of `src/main`.
Start the host app and use its [Logcat instructions](#find-the-command-and-url-in-logcat).
For example, with port 8081:

```sh
adb forward --no-rebind tcp:8081 tcp:8081
curl http://127.0.0.1:8081/api/ping
```

Open [Lens](http://127.0.0.1:8081/) and check that **App Info** shows your
host's package, not the Lens demo. If the app shows
a different port, use that as the second port in `adb forward`. The first port
is the one to open in the browser.

Keep the debug app in the foreground during testing. Android can freeze a
cached app, which also pauses its Lens server. If requests time out after
switching apps, bring the debug app back to the foreground and reload Lens.

## Architecture

```text
Debug Application -> feature registry -> embedded HTTP server
                                           |
Browser via ADB or Wi-Fi -> PIN/session check -> feature routes -> Android state
                                           |
                                    packaged HTML, CSS and JS
```

The runtime serves `/api/lens/features` from the registry. The dashboard
and sidebar use that list, so adding a tool doesn't require editing either.
The [connection activity](./lens/README.md#on-device-screen) shows how to reach
the server; it doesn't have to stay open. See the [source map](./lens/README.md#source-layout)
for the runtime, routing, authentication and feature packages.

- [Developer app](./app/) (`:app`): installable debug app and Sample Counter.
- [Android library](./lens/README.md) (`:lens`): runtime, configuration, built-in features and host extensions.
- [Web client](./lens-web/README.md) (`:lens-web`): HTML, CSS, JavaScript, local preview and Playwright tests.
- [Compose plugin](./lens/plugin/README.md) (`:lens-plugin`): debug-only bytecode instrumentation for live editing and State Watcher.

## Project information

The PhonePe Lens maintainers review contributions in this repository.
See [Contributing](./CONTRIBUTING.md), [Code of conduct](./CODE_OF_CONDUCT.md),
[Security](./SECURITY.md) and [Changelog](./CHANGELOG.md). Lens is licensed
under [Apache 2.0](./LICENSE). See [third-party dependencies](./THIRD_PARTY.md).
