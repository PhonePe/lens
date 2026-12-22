# Lens

Lens is an embedded Android debug inspector. It serves a browser interface from the application process and is intended only for debuggable builds.

To try the library from source, [run the included debug app](../README.md#run-the-lens-app).
The setup below is for a separate Android project.

## Debug setup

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

Add the published library only to debug builds:

```kotlin
debugImplementation("com.github.PhonePe.lens:lens:1.0.0")
```

For local source development, see [Build and publish locally](../README.md#build-and-publish-locally).

Start Lens in your debug application. This registers every built-in feature and
provides both ADB and [PIN-protected network access](#local-network-access):

```kotlin
Lens.start(application)
```

Connect through ADB using the command and URL in [Logcat](../README.md#find-the-command-and-url-in-logcat)
(`tag:LensConnect`). For example:

```shell
adb forward tcp:8081 tcp:8081
```

Then open `http://localhost:8081`. If port 8081 is busy, Lens picks another port; see [Port selection](#port-selection).

The first port in `adb forward` is on your computer. If 8081 is already taken there, use another one,
for example `adb forward tcp:8082 tcp:8081`, then open `http://localhost:8082`. The Lens connect screen
learns this port from the first browser request and updates its command and URL. You can also set it
with **Computer port → Change**.

### On-device screen

The **Lens library** owns [LensConnectActivity](./src/main/java/com/phonepe/appandroid/lens/connect/LensConnectActivity.kt).
It runs inside the host app, not in a separate Lens installation. The demo uses
it as its launcher. An integrating app keeps its own launcher and can open it
from a debug menu or the app-specific deep-link command printed in Logcat.
`Lens.start()` prints one multi-line `LensConnect` entry with this command,
the ADB forward command and computer URL without opening the activity; opening
the screen again does not duplicate the startup entry. A single in-app banner
shows the port and `tag:LensConnect` for about 6-7 seconds. Changing screens
does not restart the timer.

The screen identifies the host and shows ADB instructions first, followed by
the Wi-Fi card and **Browser security**. If there is no local address, use
ADB or connect to a trusted network and restart the app to refresh the QR code.
The screen starts Lens if it isn't running. To open it from a debug menu:

```kotlin
com.phonepe.appandroid.lens.connect.LensConnectActivity.start(context)
```

or with its deep link, which uses the host app's application id so apps embedding Lens on the same device don't clash:

```shell
adb shell am start -a android.intent.action.VIEW -d "lens://<applicationId>/connect"
```

## Port selection

Lens listens on port `8081`, or on the port saved from the Lens connect screen. When that port is
already taken (for example by another debug app on the same device that also embeds Lens), Lens
tries the next ports, up to 20 in a row, and uses the first free one.

- The startup banner shows the port and points to `tag:LensConnect`. That single multi-line
  Logcat entry gives the exact activity deep link, ADB forward command and URL.
  The Lens connect screen also says which port was busy.
- Forward the port from the Logcat instructions, e.g.
  `adb forward tcp:8082 tcp:8082`. The Lens connect screen and the
  `/health` endpoint report the same port.
- `GET /health` returns plain text for people and `curl`; scripts should use `GET /api/ping`, which
  returns JSON (`{"status": "ok", ...}`). Both skip the PIN check.
- The saved port is left unchanged, so the next launch tries it first again.
- If every port in the range is taken, the Lens connect screen says so instead of waiting forever.
  Free a port, or pick another one with **Change**, then tap **Retry**.

## Configuration

`LensOptions` configures the ADB PIN requirement and analytics callback.
Pass it when starting Lens. Calling `start()` while the server is running
does not replace its options.

| Option | Purpose |
| --- | --- |
| `requirePinForAdb` | Also ask ADB (localhost) clients for the PIN. Wi-Fi clients always need it. |
| `analyticsCallback` | Receives section and action events. |

Lens keeps a strong reference to `analyticsCallback` until it is started again with other options,
so pass an application-scoped object rather than an Activity, Fragment or View. Events arrive on
Lens server threads.

## Local-network access

The server binds to `0.0.0.0` (all IPv4 interfaces), even when you connect
through ADB. Set a PIN in **Browser security** and scan the QR code or open
the displayed network URL on a device on the same trusted network. The QR
code contains the address, not the PIN. To require a PIN for loopback too:

```kotlin
Lens.start(application, LensOptions(requirePinForAdb = true))
```

The PIN is 4–16 digits and is set in the Lens connect screen. Until one is set, Wi-Fi visitors see
a "set a PIN" page instead of Lens. After 5 wrong PINs a client is locked out for 60 seconds, and a
login lasts 8 hours. Lens uses plain HTTP and should only be used on a trusted
development network.

## Built-in features

Built-in feature ids are the constants in `com.phonepe.appandroid.lens.feature.BuiltInFeatureIds`.
All built-in features are registered by default. To hide tools a host app does not need, disable
them before starting Lens:

```kotlin
LensFeatureRegistry.disableBuiltInFeatures(
    BuiltInFeatureIds.STRESS_LAB,
    BuiltInFeatureIds.IMAGE_CACHE
)
Lens.start(application)
```

An id passed to `disableBuiltInFeatures` that matches no feature is logged as a warning when Lens
starts. Custom features remain registered separately with `LensFeatureRegistry.register`.

The Network Interceptor dashboard and `NetworkMockInterceptor(context)` share the manager owned
by Lens. Install the interceptor as an OkHttp application interceptor. To supply a workflow
handler, pass it as `NetworkMockInterceptor(context, workflowInterceptor = handler)` rather
than setting it globally. The shared manager is also available as `Lens.networkInterceptorManager`.

### Browser JSON APIs

Built-in browser APIs use Kotlin `@Serializable` request and response models. Keep existing
field names, top-level arrays, HTTP statuses, and the distinction between omitted fields
and explicit JSON `null` values when updating a model. JSON models do not change how pages
submit forms or download files, and dynamic SQLite column names still travel as JSON keys.

## Compose live editing

The `com.phonepe.lens.source` Gradle plugin instruments debuggable application
variants so Layout Inspector can edit supported Compose values at runtime. It
does not package application source files. See the [plugin walkthrough](./plugin/README.md)
for the build-time interception, runtime edit flow and limitations.

## Cache Browser

Cache Browser lists, searches, views and deletes files in the app's internal cache directory.
Paths outside that directory are rejected; symbolic links are not traversed when listing,
searching or clearing the cache. Use File Browser for other app storage.
Its HTML, CSS and JavaScript are served as a feature web bundle, like App Info.

Crash Logger also uses an asset-based feature bundle. Its storage is initialized even when
automatic crash capture is disabled; disabling capture does not register an exception handler.

## Database

The Database tool supports Room/SQLite files in the host app's private
`databases` directory; it does not inspect DataStore, preferences, or other
persistence backends. API requests identify databases by `dbName`, never by a
client-supplied path. Database responses use
`{ success, data, errorCode, message }`; failures use appropriate HTTP error
statuses. Read-only SQL is limited to `SELECT`. Raw write queries and batches
that may alter data or schema require an explicit confirmation flag, and the
browser asks for confirmation before submitting a write batch.

## Web client

The homepage is a searchable feature guide, grouped into **Android Tools** and
**App Features**. Cards explain what each tool does and open its existing page.
Search matches names and descriptions, and category filters also narrow the sidebar.
Only registered and non-disabled features are listed. Connection instructions remain in the Android
Lens connect screen; authenticated session controls are collapsed below the guide.

Custom features are registered with `LensFeatureRegistry.register(feature)`, which lists
them under **App Features**; the registry assigns the group, not the feature. A feature
`id` must match `[a-z0-9_-]+` (registration throws otherwise), `displayName` is plain text,
and the emoji goes in `icon`. Features appear in registration order within their group.

Custom features can override `LensFeature.description` with a short, plain-English
summary for their homepage card and search results. Existing features without a
description still work and show a generic app-provided label.

Every built-in feature's HTML, CSS and JavaScript lives in the independent [Lens web module](../lens-web/README.md).
Gradle builds the web bundles and includes them as generated library assets. Custom
features can provide `LensFeature.webBundle`, including [bundles shipped by the host
app](../lens-web/README.md#bundle-and-android-integration).
Existing `renderPage` features continue to work unchanged: Lens wraps them in the same
page shell and `navigation.js` sidebar that the web bundles use.

## Source layout

Code under `com.phonepe.appandroid.lens`:

| Package | Contents |
|---|---|
| `core.api` | Public setup API: `Lens`, `LensOptions`, `LensFeature`, `LensWebBundle`, `LensFeatureRegistry` |
| `core.runtime` | Server lifecycle: `LensRuntime`, port selection and the connection banner |
| `core.routing` | HTTP server module, core routes and the page shell for `renderPage` features |
| `core.auth`, `core.logging`, `core.analytics` | PIN sessions, logging and analytics hooks |
| `core.model` | Models shared by several features |
| `core.files` | Helpers that keep file access inside an allowed root |
| `feature` | `BuiltInFeatureIds` and `BuiltInFeatureCatalog`, plus one package per built-in feature, split into `routes`, `service` and `model` |
| `connect` | `LensConnectActivity` (deep link `lens://<applicationId>/connect`), the on-device screen that starts Lens and shows connection, PIN and session controls. `viewmodel` holds its state, `ui` the screen, `ui.components` its cards and dialogs, `ui.theme` its colours, `util` the clipboard helper |

Browser code (HTML, CSS, JavaScript) is not in this module; it lives in [lens-web](../lens-web/README.md).

The `plugin/` directory is the `:lens-plugin` Gradle subproject. It instruments Compose at build time and is not packaged into the Lens Android library or app.

## Lifecycle

`Lens.start()` is idempotent for an active server. Call `Lens.stop()` to stop the server, revoke browser sessions, cancel the server scope, stop log capture and performance monitoring, and unregister installed lifecycle callbacks.

## Release use

Lens verifies the host application's debuggable flag and refuses to start in non-debuggable applications. Keep the dependency and initialization in debug source sets so Lens code and permissions are absent from release artifacts.
