# Lens Gradle plugin: Compose text interception

The `com.phonepe.lens.source` plugin makes supported Compose values editable in
Lens Layout Inspector. It inserts calls into **compiled bytecode** for
debuggable application variants; it does not change the app's Kotlin source.
This is interception of a Compose function argument, not interception of a
network request.

This walkthrough follows a Material 3 `Text("Hello")` as a user changes it to
`"Hi"` in Lens.

## End-to-end overview

```text
BUILD TIME

  Greeting.kt: Text("Hello")
                |
                v
  Kotlin/Compose compiler produces class bytecode
                |
                v
  Lens Gradle plugin + ASM instrument the Text call
                |
                v
  Debug APK calls resolveString(key, composer, "Hello") before Text

RUNTIME

  First composition                 Browser opens Layout Inspector
  resolveString registers the value          |
  and returns "Hello"                        v
               |                    GET /api/layoutinspector/snapshot
               |                           |
               +--------------------------> UI shows the Text and its edit key
                                           |
                               User enters "Hi" and clicks Apply
                                           |
                                           v
                                POST /api/layoutinspector/edit
                                           |
                                           v
                              Registry stores key -> "Hi" in memory
                                           |
                                           v
                              Lens requests Compose recomposition
                                           |
                                           v
                        resolveString now returns "Hi" to Text
                                           |
                                           v
                              The running app displays "Hi"
```

## 1. Enable the plugin and Layout Inspector

The plugin is the `:lens-plugin` subproject in
[`settings.gradle.kts`](../../settings.gradle.kts). Add JitPack to both
`pluginManagement.repositories` and `dependencyResolutionManagement.repositories`
in the host's `settings.gradle.kts`. JitPack serves the plugin module but not
its standard plugin marker, so map the plugin ID to the module:

```kotlin
pluginManagement {
    repositories {
        maven("https://jitpack.io")
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "com.phonepe.lens.source") {
                useModule("com.github.PhonePe.lens:lens-plugin:${requested.version}")
            }
        }
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

Apply the plugin and add the runtime in the host's application module:

```kotlin
plugins {
    id("com.android.application")
    id("com.phonepe.lens.source") version "1.0.0"
}

dependencies {
    debugImplementation("com.github.PhonePe.lens:lens:1.0.0")
}
```

Keep the plugin and runtime versions aligned. The plugin waits for the Android
application plugin and instruments variants whose `debuggable` flag is true.
The usual non-debuggable release variant is not instrumented; a release variant
explicitly marked debuggable would be.

All built-in features, including Layout Inspector, are registered by default.
Start Lens in the debug application on a trusted network. Both ADB and
PIN-protected Wi-Fi are available:

```kotlin
import com.phonepe.appandroid.lens.core.api.Lens

// For example, in the debug application's onCreate():
Lens.start(this)
```

Start the debug app, connect to Lens, and open **Layout Inspector** while the activity
containing the Compose UI is in the foreground.

## 2. Intercept the compiled Text call

Suppose `Greeting.kt` contains:

```kotlin
@Composable
fun Greeting() {
    Text(text = "Hello")
}
```

The original source remains exactly like this. Conceptually, the instrumented
call behaves as follows:

```text
resolved = ComposeLiveValueRegistry.resolveString(
    baseKey = "Greeting.kt#3:Text:text",
    composer = <Compose's generated composer>,
    original = "Hello"
)
Text(text = resolved)
```

This is pseudocode, not Kotlin generated into a source file. The file name and
line number are illustrative; the real values come from the compiled class.

At build time:

1. [`LensSourcePlugin`](./src/main/kotlin/com/phonepe/lens/gradle/LensSourcePlugin.kt)
   registers an Android Gradle Plugin bytecode transform with
   `InstrumentationScope.ALL` for each debuggable application variant. This
   can include eligible classes from app modules and dependencies. Lens's own
   classes are excluded from instrumentation.
2. [`LensComposeClassVisitorFactory`](./src/main/kotlin/com/phonepe/lens/gradle/LensComposeClassVisitorFactory.kt)
   reads each eligible class's source-file and line information and finds
   supported Material 3 `Text` calls. For text, it requires the `String`
   overload and a Compose `Composer` argument.
3. Before the original `Text` invocation, the visitor stores the invocation
   arguments in new local slots, calls `resolveString` with a base key, the
   composer and the original text, and stores the result in the text slot.
   It then reloads the arguments and invokes the original `Text` method.
4. Other supported arguments use typed resolvers. The visitor also handles
   relevant default-argument and Compose change flags, and asks AGP to
   recompute stack frames for instrumented methods.

For the text argument, the bytecode flow is approximately:

```text
Before:
  ... load the Text arguments ...
  INVOKESTATIC androidx/compose/material3/TextKt.Text-...

After, simplified:
  ... store the Text arguments in local slots ...
  LDC          "Greeting.kt#3:Text:text"
  ALOAD        <composer slot>
  ALOAD        <text slot>
  INVOKESTATIC ComposeLiveValueRegistry.resolveString
  ASTORE       <text slot>
  ... reload the Text arguments ...
  INVOKESTATIC androidx/compose/material3/TextKt.Text-...
```

The actual transformation also handles other supported arguments and masks.
The argument expression still runs normally. Lens changes the value passed to
the instrumented call; it does not replace the app's ViewModel, Compose state,
resource file or `Text` implementation.

## 3. Register the value and identify its instance

On the first composition,
[`ComposeLiveValueRegistry.resolveString`](../src/main/java/com/phonepe/appandroid/lens/feature/layoutinspector/ComposeLiveValueRegistry.kt)
delegates to the running Layout Inspector's value store to register the text parameter
and its current value. If the feature is not running or there is no override,
the resolver returns the original argument, so the app displays `"Hello"`.

The base key contains the source file, line, call category and parameter. At
runtime the registry adds the composer's `compoundKeyHash` to distinguish
composition invocations. For example:

```text
Build-time base key:  Greeting.kt#3:Text:text
Runtime parameter:    Greeting.kt#3:Text@12345:text
Snapshot edit key:    Greeting.kt#3:Text@12345
Parameter name:       text
```

These are illustrative runtime identifiers, not durable IDs to hard-code.
Matching depends on source information, Compose tooling data and composition
identity; a hash is not guaranteed to be globally unique.

## 4. Show the editable node in the browser

The [Layout Inspector client](../../lens-web/src/layoutinspector/js/layoutinspector.js)
requests `GET /api/layoutinspector/snapshot`. The
[snapshot route](../src/main/java/com/phonepe/appandroid/lens/feature/layoutinspector/routes/LayoutInspectorRoutes.kt)
inspects the foreground activity. The
[Compose hierarchy inspector](../src/main/java/com/phonepe/appandroid/lens/feature/layoutinspector/service/ComposeHierarchyInspector.kt)
matches tooling groups to registered invocations using source information and
invocation order.

For a matched node, the snapshot contains its node ID, bounds, `composeEditKey`
and parameters such as `text`, including their values and edit types. The
browser uses these to show the editable field. The IDs and key below are only
examples; the browser obtains the actual ones from the current snapshot.

For example, a node in the snapshot can contain:

```json
{
  "id": "c:12345",
  "bounds": { "left": 0, "top": 0, "right": 100, "bottom": 30 },
  "composeEditKey": "Greeting.kt#3:Text@12345",
  "parameters": [
    { "name": "text", "value": "Hello", "editType": "string", "edited": false }
  ]
}
```

Other snapshot fields are omitted here.

## 5. Apply an edit and recompose

When the user enters `"Hi"` and clicks **Apply**, the client sends the changed
values to the Lens server inside the app:

```json
{
  "kind": "layout",
  "nodeId": "c:12345",
  "bounds": { "left": 0, "top": 0, "right": 100, "bottom": 30 },
  "composeEditKey": "Greeting.kt#3:Text@12345",
  "values": { "text": "Hi" }
}
```

The endpoint is `POST /api/layoutinspector/edit`. The route parses the request
and passes it to
[`LayoutLiveEditManager`](../src/main/java/com/phonepe/appandroid/lens/feature/layoutinspector/liveedit/LayoutLiveEditManager.kt):

1. On the main thread, it validates the node, bounds, edit key and values.
   For example, the bounds must be visible and each edit value is limited to
   2,000 characters.
2. For a Compose node, it calls the feature's `ComposeLiveValues.set(editKey, "text",
   "Hi")`. The registry checks that the parameter was registered and that the
   value matches its type, then stores the override in a Compose state map.
3. The manager requests recomposition using Compose's
   `HotReloader.simulateHotReload` through reflection.
4. During recomposition the instrumented call executes again. `resolveString`
   sees the override and returns `"Hi"` rather than the current original
   argument. The original `Text` call receives `"Hi"` and the app renders it.
5. The client refreshes the snapshot and preview to show the new value.

The request changes the running UI, not the underlying application state. If
the original text comes from a ViewModel or `stringResource`, Lens does not
write `"Hi"` back to that ViewModel or resource.

## 6. Reset and lifetime

**Reset** sends `POST /api/layoutinspector/reset` with the selected node and
edit key. The registry removes the overrides for that invocation and Lens
requests recomposition. The resolver then returns the value currently supplied
by the app, which may have changed since the edit was made.

**Reset all** clears both Compose and View live edits. Undo/Redo also reset and
replay the browser's edit history. Overrides are in memory, are not saved to
source files, and are cleared when Lens stops. The manager can also clear them
when an edit or reset is made against a different activity.

## Scope and limitations

- Direct Text-call interception currently targets the Material 3 `Text`
  `String` overload. It does not directly instrument Material 2 `Text`,
  `BasicText` or the `AnnotatedString` overload. Other instrumented composable
  parameters may still be exposed separately.
- Instrumentation requires usable class source information; the Text call also
  needs a source line, composer argument and compatible JVM argument types.
  The inspector must be able to match the invocation to a Compose tooling
  group. Consequently, not every displayed text is necessarily editable.
- The visitor also instruments selected Text style arguments, supported
  composable function parameters and certain Modifier calls. Supported
  properties and overloads depend on the signatures the visitor recognizes.
  Separately, it tags eligible remembered objects with local names for State
  Watcher; that naming hook is not what applies a Text override.
- Applying the plugin does not itself start Lens or enable Layout Inspector.
  A foreground activity and the running feature are required. Start Lens in
  the debug application's `onCreate()` to collect values from the first
  composition. The plugin's
  historical `source` ID does not mean it packages application source files.

## Test with a host app

Use an instrumented debug host with a unique editable Compose heading.
With the activity in the foreground, replace `Hello` with the exact text
and use the displayed port. Run from the repository root to exercise a real
text edit, Undo, Redo and Reset:

```sh
adb forward tcp:8081 tcp:8081
LENS_URL=http://127.0.0.1:8081 \
LENS_LAYOUT_TEST_TEXT='Hello' \
npm --prefix lens-web test -- test/layoutinspector.spec.js --grep 'edits the sample heading'
```

Use a disposable app session with no live edits you need to keep: Undo/Redo
reset and replay edits. See the [web test instructions](../../lens-web/README.md)
for browser setup and fixture details.
