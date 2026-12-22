# <img src="./docs/images/lens.svg" width="40" alt=""> Lens

**See and change what is inside your Android app, from your web browser, while
the app is running.**

Add Lens to your debug build, open `http://localhost:8081` on your computer and
you can read and edit saved data, look at screens, follow logs and fake API
responses. There is nothing to install on your computer.

![Lens dashboard in the browser](./docs/images/dashboard.png)

**Guide and interactive tour:** <https://phonepe.github.io/lens/>

## What you can do

| I want to… | Open in Lens |
| --- | --- |
| See and edit SharedPreferences | SharedPreferences |
| See and edit DataStore values | DataStore |
| Browse database tables, edit rows and run SQL | Database |
| Look at the screen's View or Compose tree and check accessibility | Layout Inspector |
| See live Activities, Fragments and ViewModels and change their values | State Watcher |
| Read Logcat and crash reports | Log Viewer, Crash Logs |
| Try other strings, colors and sizes without rebuilding | Resources |
| Return a fake API response or error | Network Interceptor ([one extra step](#fake-api-responses-and-errors)) |
| See the app's network connections | Network Traffic |
| Browse, download or upload app files and caches | File Browser, Cache Browser, Cached Images |
| Watch the device screen and take screenshots | Screen Mirror |
| Test low memory and process death | Stress Lab |
| Check the app version, device, permissions and memory | App Info |
| Share databases, preferences and logs as one ZIP | Export Info |
| Format and check JSON | JSON Tools |
| Add a page for my own app, like feature flags or test accounts | [Your own tool](#add-your-own-tool) |

## Add Lens to your app

You need **minSdk 23+**, **compileSdk 35+** and **Kotlin 2.2+**.

### 1. Add the JitPack repository

In `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") // add this line
    }
}
```

### 2. Add Lens to debug builds

In `app/build.gradle.kts`:

```kotlin
dependencies {
    debugImplementation("com.github.PhonePe.lens:lens:1.0.0")
}
```

`debugImplementation` keeps Lens out of your release app.

### 3. Start Lens when the app starts

Lens exists only in debug builds, so start it from a file in `src/debug`. Add an
empty file with the same name in `src/release`, so release builds still compile.
Use your own package name.

```kotlin
// app/src/debug/java/com/example/app/LensStarter.kt
package com.example.app

import android.app.Application
import com.phonepe.appandroid.lens.core.api.Lens

object LensStarter {
    fun start(app: Application) {
        Lens.start(app)
    }
}
```

```kotlin
// app/src/release/java/com/example/app/LensStarter.kt
package com.example.app

import android.app.Application

object LensStarter {
    fun start(app: Application) = Unit
}
```

Call it from your `Application` class:

```kotlin
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LensStarter.start(this)
    }
}
```

- **No `Application` class yet?** Create `MyApp` in `src/main` and add
  `android:name=".MyApp"` to the `<application>` tag in `AndroidManifest.xml`.
- **More build types, such as `staging`?** Add the empty `LensStarter` to each
  non-debug build type, for example `src/staging`.

### 4. Open Lens in your browser

Run the debug app on a device or emulator. Then, on your computer:

```sh
adb forward tcp:8081 tcp:8081
```

Open <http://localhost:8081> and choose **App Info**. It should show your app's
package name.

If 8081 is busy, Lens uses another port. In Android Studio's Logcat, search for
`tag:LensConnect` to see the exact commands for your app, including the Wi-Fi
address. Wi-Fi needs a PIN that you set on the device. See
[Connect to Lens](./lens/README.md#connect-to-lens).

## Optional extras

Lens works without these. Add only the ones you need. The examples show the whole
`LensStarter` file from [step 3](#3-start-lens-when-the-app-starts). If you add
more than one, combine them in that file.

### Fake API responses and errors

Add the Lens interceptor to your OkHttp client. Add an `interceptors` function to
both `LensStarter` files, so release builds don't reference Lens:

```kotlin
// app/src/debug/java/com/example/app/LensStarter.kt
package com.example.app

import android.app.Application
import android.content.Context
import com.phonepe.appandroid.lens.core.api.Lens
import com.phonepe.appandroid.lens.feature.interceptor.NetworkMockInterceptor
import okhttp3.Interceptor

object LensStarter {
    fun start(app: Application) {
        Lens.start(app)
    }

    fun interceptors(context: Context): List<Interceptor> =
        listOf(NetworkMockInterceptor(context))
}
```

```kotlin
// app/src/release/java/com/example/app/LensStarter.kt
package com.example.app

import android.app.Application
import android.content.Context
import okhttp3.Interceptor

object LensStarter {
    fun start(app: Application) = Unit

    fun interceptors(context: Context): List<Interceptor> = emptyList()
}
```

Then add them where you build your OkHttp client:

```kotlin
val client = OkHttpClient.Builder()
    .apply { LensStarter.interceptors(context).forEach { addInterceptor(it) } }
    .build()
```

Use `addInterceptor`, not `addNetworkInterceptor`. In Lens, open **Network
Interceptor**, add a rule and turn on **Mock Mode**.

### Add your own tool

Show your app's own data or actions as a page in Lens. Put the class in
`src/debug`:

```kotlin
// app/src/debug/java/com/example/app/HelloFeature.kt
package com.example.app

import android.content.Context
import com.phonepe.appandroid.lens.core.api.LensFeature
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.html.FlowContent
import kotlinx.html.h1
import kotlinx.html.p

class HelloFeature : LensFeature {
    override val id = "hello" // lowercase letters, numbers, - and _
    override val displayName = "Hello"
    override val icon = "👋"
    override val description = "My first Lens tool."

    // Optional endpoints for your page or scripts
    override fun Route.configureRoutes(context: Context) {
        get("/api/hello") { call.respondText("Hello from ${context.packageName}") }
    }

    // The page shown in Lens
    override fun FlowContent.renderPage() {
        h1 { +"Hello" }
        p { +"This page is served by my app." }
    }
}
```

Register it in the debug `LensStarter`, before `Lens.start`:

```kotlin
// app/src/debug/java/com/example/app/LensStarter.kt
package com.example.app

import android.app.Application
import com.phonepe.appandroid.lens.core.api.Lens
import com.phonepe.appandroid.lens.core.api.LensFeatureRegistry

object LensStarter {
    fun start(app: Application) {
        LensFeatureRegistry.register(HelloFeature())
        Lens.start(app)
    }
}
```

It appears under **App Features**. To build the page with your own HTML, CSS
and JavaScript instead, see [Add your own tool](./lens/README.md#add-your-own-tool).

### Hide tools you don't need

All built-in tools are on by default. To hide one, disable it in the debug
`LensStarter`, before `Lens.start`:

```kotlin
// app/src/debug/java/com/example/app/LensStarter.kt
package com.example.app

import android.app.Application
import com.phonepe.appandroid.lens.core.api.Lens
import com.phonepe.appandroid.lens.core.api.LensFeatureRegistry
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds

object LensStarter {
    fun start(app: Application) {
        LensFeatureRegistry.disableBuiltInFeatures(BuiltInFeatureIds.STRESS_LAB)
        Lens.start(app)
    }
}
```

`BuiltInFeatureIds` has an ID for every built-in tool.

### Edit Compose text live

The Lens Gradle plugin lets Layout Inspector change supported Compose values,
such as `Text`, while the app runs. Your source files don't change.

In `settings.gradle.kts`:

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        maven("https://jitpack.io") // add this line
    }
    // add this block: JitPack needs it to find the plugin
    resolutionStrategy.eachPlugin {
        if (requested.id.id == "com.phonepe.lens.source") {
            useModule("com.github.PhonePe.lens:lens-plugin:1.0.0")
        }
    }
}
```

In `app/build.gradle.kts`:

```kotlin
plugins {
    // your existing plugins
    id("com.phonepe.lens.source") version "1.0.0" // add this line
}
```

Keep the plugin and library on the same version. See the
[plugin guide](./lens/plugin/README.md) for what it can edit.

## Safety

- Lens is for **debug builds only**. It refuses to start in an app that is not
  debuggable.
- It serves plain HTTP on the device's network interfaces. Browsers on Wi-Fi
  must enter a PIN, but traffic is not encrypted, so use a trusted network.
- To check that release builds don't contain Lens, run the command below. It
  should find no match.

```sh
./gradlew :app:dependencyInsight --configuration releaseRuntimeClasspath --dependency com.github.PhonePe.lens:lens
```

See [Security](./SECURITY.md) for details.

## Learn more

- [Developer guide](https://phonepe.github.io/lens/): interactive tour, sample
  app, debugging walkthroughs and a prompt for coding agents.
- [Library reference](./lens/README.md): connecting, Wi-Fi and ports, options
  and custom tools.
- [Compose plugin](./lens/plugin/README.md): how live Compose editing works.

## Contributing

To build Lens, run the demo app or try a local build in your project, see
[Contributing](./CONTRIBUTING.md). The browser UI is described in
[lens-web](./lens-web/README.md). Please follow the
[Code of conduct](./CODE_OF_CONDUCT.md). Changes are listed in the
[Changelog](./CHANGELOG.md).

## License

Lens is licensed under the [Apache License 2.0](./LICENSE). Third-party
libraries and their licenses are listed in [THIRD_PARTY.md](./THIRD_PARTY.md).
