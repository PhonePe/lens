# Lens library

`:lens` is the Android library. It embeds an HTTP server in the host app's
process and serves the browser dashboard from it. It is for debuggable builds
only.

This page is the reference for using the library. To add it to an app, follow
the [install steps in the root README](../README.md#add-lens-to-your-app).

- [Connect to Lens](#connect-to-lens)
- [Configuration](#configuration)
- [Hide built-in tools](#hide-built-in-tools)
- [Add your own tool](#add-your-own-tool)
- [Compose live editing](#compose-live-editing)
- [Notes on specific tools](#notes-on-specific-tools)
- [Dashboard behavior](#dashboard-behavior)
- [Lifecycle and release builds](#lifecycle-and-release-builds)
- [Source layout](#source-layout)

## Connect to Lens

`Lens.start()` starts the server and writes one multi-line entry to Logcat. In
**Android Studio > Logcat** search for `tag:LensConnect`, or follow it from a
terminal with `adb logcat -s LensConnect:I`. You don't need to open any
activity first. The entry contains the activity deep link, the ADB forward
command and the URLs, with the host's package and port filled in:

```text
Lens connection instructions for com.example.myapp
1. Open the Lens activity on the device:
adb shell am start -a android.intent.action.VIEW -d "lens://com.example.myapp/connect"
2. Forward the device port to your computer:
adb forward tcp:8081 tcp:8081
3. Open this URL on your computer:
http://localhost:8081
Wi-Fi (PIN required): http://192.168.1.42:8081
```

Run the commands in your computer's terminal. Step 1 is optional; it opens the
on-device [connection screen](#on-device-screen). A single in-app banner also
shows the port and the `tag:LensConnect` filter for about 6-7 seconds.

### Over ADB

```sh
adb forward tcp:8081 tcp:8081
```

Open `http://localhost:8081`. The first port is on your computer and the second
is on the device. If 8081 is already taken on your computer, change only the
first one, for example `adb forward tcp:8082 tcp:8081`, and open
`http://localhost:8082`. The connection screen learns that port from the first
browser request and updates its commands. You can also set it with **Computer
port > Change**.

For scripts, `GET /api/ping` returns JSON (`{"status": "ok", ...}`). `GET
/health` returns plain text. Both skip the PIN check. A ping alone can reach
the wrong app, so also confirm that **App Info** shows your package.

### Over Wi-Fi

The server binds to `0.0.0.0` (all IPv4 interfaces), even when you use ADB.

1. Put the phone and the other device on the same trusted network.
2. On the phone, open the connection screen, go to **Browser security** and tap
   **Set PIN** (4-16 digits).
3. Scan the QR code or open the Wi-Fi URL on the other device and enter the PIN.
   The QR code contains the address, not the PIN.

Until a PIN is set, Wi-Fi visitors see a "set a PIN" page instead of Lens.
After 5 wrong PINs a client is locked out for 60 seconds, and a login lasts 8
hours. Lens uses plain HTTP, so the PIN controls access but does not encrypt
traffic. For an emulator, use ADB if its network address isn't reachable from
your computer. Loopback clients (including ADB) skip the PIN unless you require
it:

```kotlin
Lens.start(application, LensOptions(requirePinForAdb = true))
```

See [Security](../SECURITY.md) for the full model.

### Port selection

Lens listens on `8081`, or on the port saved from the connection screen. If it
is taken (for example by another debug app on the same device that embeds Lens),
Lens tries the next ports, up to 20 in a row, and uses the first free one.

- The Logcat entry, the banner and the connection screen all show the port in
  use, and the screen says which port was busy.
- Use that port as the **second** number in `adb forward`.
- The saved port is left unchanged, so the next launch tries it first again.
- If every port in the range is taken, the connection screen says so instead of
  waiting forever. Free a port, or pick another one with **Change**, then tap
  **Retry**.

### On-device screen

`LensConnectActivity` belongs to the library and runs inside the host app, not
in a separate Lens install. An integrating app keeps its own launcher and can
open the screen from a debug menu, or with the deep link above:

```kotlin
com.phonepe.appandroid.lens.connect.LensConnectActivity.start(context)
```

```sh
adb shell am start -a android.intent.action.VIEW -d "lens://<applicationId>/connect"
```

The deep link uses the host's application id, so apps embedding Lens on the
same device don't clash. The screen shows ADB instructions first, then the Wi-Fi
card and **Browser security**. If there is no local address, use ADB or join a
trusted network and restart the app to refresh the QR code. The screen starts
Lens if it isn't running; opening it again does not duplicate the Logcat entry.

### Troubleshooting

| Symptom | Likely cause |
| --- | --- |
| Requests time out after switching apps | Android froze the cached app and paused its server. Bring the debug app to the foreground and reload. |
| `/api/ping` works but the page shows another app | Another debug app owns that port. Check the port in Logcat and the package in **App Info**. |
| Wi-Fi shows "set a PIN" | No PIN is set yet. Set one on the connection screen. |
| Nothing in Logcat | The app isn't debuggable, or `Lens.start()` isn't reached. Lens refuses to start in non-debuggable apps. |

## Configuration

`LensOptions` is passed to `Lens.start`. Calling `start()` while the server is
running does not replace its options.

| Option | Purpose |
| --- | --- |
| `requirePinForAdb` | Also ask ADB (localhost) clients for the PIN. Wi-Fi clients always need it. |
| `analyticsCallback` | Receives section and action events. |

Lens keeps a strong reference to `analyticsCallback` until it is started again
with other options. Pass an application-scoped object rather than an Activity,
Fragment or View. Events arrive on Lens server threads.

## Hide built-in tools

All built-in tools are registered by default. Built-in ids are the constants in
`com.phonepe.appandroid.lens.feature.BuiltInFeatureIds`. Disable the ones your
app doesn't need before starting Lens:

```kotlin
LensFeatureRegistry.disableBuiltInFeatures(
    BuiltInFeatureIds.STRESS_LAB,
    BuiltInFeatureIds.IMAGE_CACHE
)
Lens.start(application)
```

An id that matches no feature is logged as a warning when Lens starts. Custom
tools are registered separately.

## Add your own tool

App-specific tools belong in the **app's debug sources**, not in this library.
Lens adds a card and a sidebar link under **App Features**; you don't edit the
dashboard. Only tools useful to every Android app belong here as built-ins (see
the [add-lens-feature](../.github/skills/add-lens-feature/SKILL.md) guide).

**1. Implement `LensFeature`.** This is the demo's
[SampleCounterFeature](../app/src/debug/java/com/phonepe/appandroid/lens/demo/SampleCounterFeature.kt),
slightly shortened. It has a page and one POST route:

```kotlin
internal class SampleCounterFeature : LensFeature {
    override val id = "sample-counter"
    override val displayName = "Sample Counter"
    override val icon = "🔢"
    override val description = "Count clicks in the Android app from your browser."

    private val clicks = AtomicInteger()

    override fun Route.configureRoutes(context: Context) {
        post("/api/$id/increment") {
            clicks.incrementAndGet()
            call.respondRedirect("/section/$id")
        }
    }

    override fun FlowContent.renderPage() {
        h1 { +displayName }
        p { +"Clicks: ${clicks.get()}" }
        form(action = "/api/$id/increment", method = FormMethod.post) {
            button(type = ButtonType.submit) { +"Count a click" }
        }
    }
}
```

**2. Register it before starting Lens**, as the demo's
[LensApplication](../app/src/debug/java/com/phonepe/appandroid/lens/demo/LensApplication.kt) does:

```kotlin
LensFeatureRegistry.register(SampleCounterFeature())
Lens.start(this)
```

Rules for a feature:

- `id` must match `[a-z0-9_-]+`; registration throws otherwise. Duplicate ids
  are skipped.
- `displayName` is plain text. Put the emoji in `icon`.
- `description` is a short plain-English summary used by the homepage card and
  search. It is optional.
- The registry assigns the group (**App Features**). Tools appear in
  registration order within their group.
- Use GET for reads and POST for changes under `/api/<id>/`.

**3. For a richer page, ship HTML, CSS and JavaScript from your app** instead of
`renderPage`:

1. Put `index.html` and its assets under `src/debug/assets/<unique-dir>/` in
   your application module. Host assets replace library assets with the same
   path, so pick a unique directory. Include `/assets/core/lens.css` and
   `/assets/core/navigation.js` to reuse the Lens theme and sidebar.
2. Set `override val webBundle = AssetLensWebBundle("<unique-dir>")` in the
   feature, keep `configureRoutes` for its APIs, and register it before
   `Lens.start`. The page is served at `/section/<id>`.
3. For Compose Multiplatform, package the generated `index.html`, JavaScript and
   Wasm under a separate directory, for example `cmpsample/`, and register
   `AssetLensWebBundle("cmpsample")`. The host builds that bundle, not Lens. The
   canvas sample needs WebAssembly GC and WebGL 2.

Custom features can also implement `LensWebBundle.open` to load a bundle from
another source without changing routing. How bundles are built and served is in
the [web client guide](../lens-web/README.md#how-bundles-are-built-and-served).

Verify a new tool by checking that `/api/lens/features` lists its id exactly
once as `CUSTOM`, then open it from the homepage.

## Compose live editing

The optional `com.phonepe.lens.source` Gradle plugin instruments debuggable
application variants so Layout Inspector can edit supported Compose values at
runtime. It does not package application source files. Setup, the build-time
and runtime flow, and limitations are in the [plugin guide](./plugin/README.md).

## Notes on specific tools

- **Network Interceptor.** The dashboard and `NetworkMockInterceptor(context)`
  share the manager owned by Lens, also available as
  `Lens.networkInterceptorManager`. Install the interceptor as an OkHttp
  *application* interceptor. To supply a workflow handler, pass it as
  `NetworkMockInterceptor(context, workflowInterceptor = handler)` rather than
  setting it globally.
- **Database.** Supports Room/SQLite files in the host's private `databases`
  directory; not DataStore, preferences or other backends. Requests identify
  databases by `dbName`, never by a client-supplied path. Responses use
  `{ success, data, errorCode, message }` with appropriate HTTP error statuses.
  Read-only SQL is limited to `SELECT`. Raw writes and batches that may alter
  data or schema need an explicit confirmation flag, and the browser asks before
  submitting a write batch.
- **Cache Browser.** Lists, searches, views and deletes files in the app's
  internal cache directory. Paths outside it are rejected and symbolic links are
  not traversed. Use File Browser for other app storage.
- **Crash Logs.** Storage is initialized even when automatic capture is
  disabled; disabling capture does not register an exception handler.
- **Browser JSON APIs.** Built-in APIs use Kotlin `@Serializable` models. When
  changing a model, keep field names, top-level arrays, HTTP statuses and the
  difference between an omitted field and an explicit JSON `null`. Dynamic
  SQLite column names still travel as JSON keys.

## Dashboard behavior

The homepage is a searchable guide grouped into **Android Tools** and **App
Features**. Cards explain each tool and open its page. Search matches names and
descriptions, and category filters also narrow the sidebar. Only registered,
non-disabled features are listed, from `/api/lens/features`, so adding a tool
needs no dashboard change. Features without a description still work and show a
generic label. Connection instructions stay in the Android connection screen;
session controls are collapsed below the guide. Features that use `renderPage`
are wrapped in the same page shell and `navigation.js` sidebar as web bundles.

All built-in HTML, CSS and JavaScript lives in the [web client](../lens-web/README.md);
Gradle packages it into the library as generated assets.

## Lifecycle and release builds

`Lens.start()` is idempotent for an active server. `Lens.stop()` stops the
server, revokes browser sessions, cancels the server scope, stops log capture and
performance monitoring, and unregisters lifecycle callbacks.

Lens checks the host's debuggable flag and refuses to start in a non-debuggable
app. Still keep the dependency and the start call in debug source sets so Lens
code and permissions are absent from release artifacts. A `BuildConfig.DEBUG`
check in shared source does not remove the compile-time reference.

## Source layout

Code under `com.phonepe.appandroid.lens`:

| Package | Contents |
| --- | --- |
| `core.api` | Public setup API: `Lens`, `LensOptions`, `LensFeature`, `LensWebBundle`, `LensFeatureRegistry` |
| `core.runtime` | Server lifecycle: `LensRuntime`, port selection and the connection banner |
| `core.routing` | HTTP server module, core routes and the page shell for `renderPage` features |
| `core.auth`, `core.logging`, `core.analytics` | PIN sessions, logging and analytics hooks |
| `core.model` | Models shared by several features |
| `core.files` | Helpers that keep file access inside an allowed root |
| `feature` | `BuiltInFeatureIds` and `BuiltInFeatureCatalog`, plus one package per built-in feature, split into `routes`, `service` and `model` |
| `connect` | `LensConnectActivity` and its `viewmodel`, `ui`, `ui.components`, `ui.theme` and `util` packages |

Browser code is not in this module; it lives in [lens-web](../lens-web/README.md).
The `plugin/` directory is the separate `:lens-plugin` Gradle subproject. It
instruments Compose at build time and is not packaged into the library or app.
