# <img src="./docs/images/lens.svg" width="40" alt=""> Lens

Inspect a running Android app from your browser. Lens runs **inside your debug
app** and serves its dashboard over HTTP, so there is no desktop companion or
separate server to install.

![Lens dashboard showing Android tools and the demo's Sample Counter](./docs/images/dashboard.png)

- Explore UI, Compose state, logs and crashes while the app is running.
- Inspect databases, preferences, files, cached images and network traffic.
- Change resources and supported Compose values live, or add a browser tool
  that calls your own Kotlin code.

> **Debug builds only.** Lens refuses to start in a non-debuggable app, listens
> on all IPv4 interfaces over plain HTTP, and exposes app data. Use it on
> trusted networks. See [Security](./SECURITY.md).

## Add Lens to your app

Lens `1.0.0` is published on [JitPack](https://jitpack.io/#PhonePe/lens).
Your app needs minimum SDK 23.

**1. Add JitPack** to `dependencyResolutionManagement.repositories` in
`settings.gradle.kts`, keeping your existing repositories:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

**2. Add the library to debug builds only** in your application module:

```kotlin
dependencies {
    debugImplementation("com.github.PhonePe.lens:lens:1.0.0")
}
```

**3. Start Lens from a debug source set.** Call this in `onCreate()` after
`super.onCreate()`:

```kotlin
com.phonepe.appandroid.lens.core.api.Lens.start(this)
```

The same call enables ADB and PIN-protected Wi-Fi. No connection mode or extra
activity is needed.

<details>
<summary>My Application class is in <code>src/main</code></summary>

`src/main` must not reference Lens, because release builds don't have it. Put a
tiny helper in each build type and call it from your Application:

```kotlin
// src/debug/kotlin/com/example/LensInit.kt
object LensInit {
    fun start(app: android.app.Application) =
        com.phonepe.appandroid.lens.core.api.Lens.start(app)
}
```

```kotlin
// src/release/kotlin/com/example/LensInit.kt
object LensInit {
    fun start(@Suppress("UNUSED_PARAMETER") app: android.app.Application) = Unit
}
```

```kotlin
// src/main: your existing Application
override fun onCreate() {
    super.onCreate()
    LensInit.start(this)
}
```

</details>

**4. Connect.** Run the debug app, then on your computer:

```sh
adb forward tcp:8081 tcp:8081
```

Open <http://localhost:8081>. If Lens picked another port, or you want the
Wi-Fi address, copy the exact commands from Logcat (`tag:LensConnect`). See
[Connect to Lens](./lens/README.md#connect-to-lens).

**5. Check it.** **App Info** should show *your* package. Then confirm release
builds are clean: the release APK must contain no Lens classes and no
`INTERNET` permission added by Lens.

### Optional: edit Compose live

The `com.phonepe.lens.source` Gradle plugin lets Layout Inspector edit
supported Compose values at runtime. It needs a plugin-resolution mapping for
JitPack, so follow the [plugin guide](./lens/plugin/README.md#1-enable-the-plugin-and-layout-inspector).
Keep the plugin and runtime on the same version.

## What you get

Everything below is registered by default and can be disabled per app.

| Tool | Use it to |
| --- | --- |
| App Info | Check app version, device, permissions and memory. |
| State Watcher | Inspect live Activities, Fragments and ViewModels and change supported values. |
| Layout Inspector | Inspect the UI tree and try layout, style and Compose text edits. |
| SharedPreferences, DataStore | Browse and edit persisted settings. |
| Database | Browse Room/SQLite files, edit rows and run confirmed SQL. |
| Crash Logs, Log Viewer | Review captured crashes and follow logcat live. |
| Export Info | Package databases, preferences and logs into a debug ZIP. |
| Resources | Override strings, colors and dimensions in the running app. |
| Network Interceptor, Network Traffic | Mock responses and inspect captured traffic. |
| File Browser, Cache Browser, Cached Images | Explore app files, caches and cached images. |
| Screen Mirror | View the device screen and take screenshots. |
| Stress Lab | Test process death, memory pressure and back-stack changes. |
| JSON Tools | Format, validate and minify JSON in the browser. |

Apps can add their own tools next to these. See
[Add your own tool](./lens/README.md#add-your-own-tool).

## Documentation

Each topic has one home. Start here and follow the link.

| I want to… | Read |
| --- | --- |
| Learn how Lens works with an interactive tour | [Developer guide](https://phonepe.github.io/lens/) (source: [docs/](./docs/index.html)) |
| Connect over ADB or Wi-Fi, change ports, set a PIN | [Connect to Lens](./lens/README.md#connect-to-lens) |
| Configure Lens, hide tools or stop the server | [Configuration](./lens/README.md#configuration) |
| Add my own tool to the dashboard | [Add your own tool](./lens/README.md#add-your-own-tool) |
| Edit Compose values live | [Compose plugin](./lens/plugin/README.md) |
| Understand the security model | [Security](./SECURITY.md) |
| Work on the browser UI or run browser tests | [Web client](./lens-web/README.md) |
| Build, test or release Lens itself | [Contributing](./CONTRIBUTING.md) |
| Use a locally built Lens in another project | [Test a local build](./CONTRIBUTING.md#test-a-local-build-in-another-project) |
| Let a coding agent do the integration | [integrate-lens](./.github/skills/integrate-lens/SKILL.md), [add-lens-feature](./.github/skills/add-lens-feature/SKILL.md) |

## Try the demo

Open this project in Android Studio and run **app**, or run
`./gradlew :app:installDebug` and open **Lens** on the device. Forward the port
shown on its screen, open the URL, then use **Sample Counter** under **App
Features**. The demo is debug-only and builds Lens from source.

## Repository layout

| Module | Contents |
| --- | --- |
| [`:app`](./app/) | Installable demo app and the Sample Counter tool. |
| [`:lens`](./lens/README.md) | The Android library: runtime, built-in tools and connection screen. |
| [`:lens-web`](./lens-web/README.md) | HTML, CSS and JavaScript for the dashboard and tools, plus browser tests. |
| [`:lens-plugin`](./lens/plugin/README.md) | Gradle plugin that instruments Compose for live editing. |

```text
Debug app -> Lens.start() -> embedded HTTP server -> tool routes -> Android state
Browser (ADB or Wi-Fi + PIN) -> packaged HTML, CSS and JS served by the app
```

## Compatibility

| Component | Version |
| --- | --- |
| Android | Minimum API 23, compile SDK 35 |
| Build | JDK 17 or 21, Gradle wrapper 9.4.1, Android Gradle Plugin 9.2.1, Kotlin 2.3.21 |
| Browser development | Node.js 22 LTS and Playwright (see [Web client](./lens-web/README.md#develop-and-preview)) |

## Project information

The PhonePe Lens maintainers review contributions in this repository. See
[Contributing](./CONTRIBUTING.md), [Code of conduct](./CODE_OF_CONDUCT.md),
[Security](./SECURITY.md) and [Changelog](./CHANGELOG.md). Lens is licensed
under [Apache 2.0](./LICENSE). See [third-party dependencies](./THIRD_PARTY.md).
