# Lens web client

Every built-in Lens feature is a standalone web feature. Its HTML, CSS and
JavaScript live in `src/<feature id>` and have no Android build/runtime dependency.
The homepage (`src/core`), login pages (`src/auth`) and the shared stylesheet are
owned here too, so the `lens` module has no source assets of its own.

## Develop and test

Use Node.js 22 LTS and the Playwright version pinned in the lockfile.

```sh
cd lens-web
npm ci
npx playwright install chromium --only-shell
npm run build
npm run dev
```

Open `http://127.0.0.1:4173`. The loopback-only preview serves synthetic data;
it never connects to or mutates a device. To preview without typing commands,
drag `run-local.sh` into a terminal and press Enter; it runs `npm run build` and
`npm run dev` in this folder, first stopping an older preview that is still
running. Press Ctrl+C to stop.

```sh
npm test
# Run against an Android app after starting it and forwarding its port:
LENS_URL=http://127.0.0.1:8081 npm test
# Quick check for the included Lens app:
LENS_URL=http://127.0.0.1:8081 npm test -- --grep 'homepage lists|Lens demo increments'
```

For an existing Chrome or Edge installation, set `LENS_BROWSER_CHANNEL=chrome`
or `LENS_BROWSER_CHANNEL=msedge` instead of downloading Playwright's Chromium.
For an external Compose Multiplatform sample, use a browser with WebAssembly GC
and WebGL 2. Some headless Chromium installs lack WebGL 2. To run that test
with Edge against a host that registers `cmpsample`:

```sh
LENS_BROWSER_CHANNEL=msedge LENS_URL=http://127.0.0.1:8081 npm test -- --grep 'CMP Sample canvas'
```

For Android tests, [run the included Lens app](../README.md#run-the-lens-app)
or use a [separate debug host](../README.md#use-the-local-artifacts). Set
`LENS_URL` to the URL you open on your computer. The included app registers
Sample Counter. Tests for other host features, instrumented Compose edits and
optional fixtures skip unless the host and test configuration support them.
Use a disposable debug installation for live tests; some tests change app data.

Export downloads and deletions use the recorded export filename, not a local
file path supplied by the browser. The server verifies that the file is in its
cache and present in export history. If a component cannot be collected, export
creation fails rather than presenting an incomplete archive as successful.

Cached Images scans only the app's internal and external cache directories;
regular app files are not included. Pagination accepts a non-negative page
and a page size from 1 to 100.

The Android Cache Browser file test requires `LENS_CACHE_TEST_DIR` to name a
disposable cache directory containing `review-file.txt` with the exact text
`Cache browser review test`; the test deletes that file. Cached Images tests require
the feature to be enabled, `LENS_IMAGE_CACHE_FIXTURE` to be the exact `path`
returned by `/api/imagecache/search` for a disposable, valid cached image
(Android's canonical path can differ from `adb shell run-as`), and `LENS_IMAGE_FILES_FIXTURE` to be the
canonical path of a disposable file outside the cache. The image test deletes
the cached image. Never point either fixture at data you want to keep.

Database write tests are opt-in through `LENS_TEST_DB`, the name of a disposable
SQLite database in the app's database directory. It must contain
`contacts(id INTEGER PRIMARY KEY, name TEXT NOT NULL, note TEXT)` and a row
`(1, 'Seed', NULL)`. The tests write and remove their own rows, but they also
add database and batch history entries, which can evict older entries. Run them
only in a disposable app installation with no history you need to keep.
The Screen Mirror test requires the app to have a foreground activity.
Sample-page tests run only when the corresponding app features are registered.
The registration-order test expects Web Sample before CMP Sample on hosts
that provide those two examples.
State Watcher can also be tested without Android using synthetic preview data.
Set `LENS_STATE_TEST_FIELD=requestCount` only against a host exposing that editable field to exercise
a real live-state edit; the test restores the counter afterwards.
Layout Inspector's preview uses a synthetic hierarchy and image. Set
`LENS_LAYOUT_TEST_TEXT` to a unique editable heading in an instrumented host to test
real Compose text editing, Undo, Redo and Reset. Use a disposable app session
with no layout edits you need to keep, because Undo/Redo reset and replay edits.
SharedPreferences has read-only synthetic preview data. For Android write tests,
set `LENS_PREFS_TEST_FILE=lens_migration_e2e_<unique_suffix>` to an empty disposable
file. Tests create all six supported value types, edit/restore a string, inspect
change details, export and delete their keys. They leave the empty file and
change history; never run them in an app installation with history you need to keep.
New preference creation waits for the file to be persisted before returning
success, so the immediate page refresh can discover a newly created file.
DataStore has read-only synthetic preview data. For Android write tests, create
an empty disposable file, for example
`adb shell run-as <package> touch files/datastore/lens_migration_e2e_<suffix>.preferences_pb`,
and set `LENS_DATASTORE_TEST_FILE=lens_migration_e2e_<suffix>`. The test adds all
six value types, edits, deletes and clears that file. It leaves the empty file
and DataStore change history, so delete them afterwards.
Resources has synthetic preview strings, colors and dimensions. Its Android
override test is opt-in through `LENS_RESOURCES_TEST_STRING`, the name of an app
string that has no override. The test overrides that string, checks the export,
and then removes only that override, including on failure if it still matches
the test value. Saving or removing an override recreates the app's activities,
so run this test on its own, after the State Watcher and Layout Inspector tests.
Export and Log Viewer have synthetic preview data. Their Android tests create a
real export and a saved log session, then delete both. The Log Viewer test
returns capture to the state it found and does not clear the log buffer.
Stress Lab's preview uses a synthetic back stack. Its Android test only opens
activity details and sends `running_low` memory pressure; it never finishes,
recreates, crashes or kills the app.
Network Traffic's preview uses synthetic HTTP, HTTPS and DNS entries. Its Android
check is read-only; it does not start the VPN or clear captured traffic.
Cached Images' preview serves three synthetic Coil and Glide images. Its tests skip
on hosts where the feature is disabled.
JSON Tools runs entirely in the browser, so the same spec covers the preview and
Android; it also skips when the feature is disabled.
Session Recorder's Android test creates and deletes one recording, and skips if
an existing session is recording or paused. Workflow tests create and delete a
uniquely named disabled workflow.
The Contracts live test requires a host-configured contract callback and
`LENS_CONTRACT_TEST_URL` pointing to the sample Web Sample `/api/websample/info`
endpoint. It checks matching and mismatched contracts and a bulk run; its
browser-local history is isolated to the test.
Screen Mirror's preview serves a synthetic two-colour screenshot so the grid,
zoom and colour picker can be checked without a device.
Database's preview serves two synthetic SQLite databases with tables, rows and
recent changes; queries, writes and batches are mocked per test. Its Android
checks only write when `LENS_TEST_DB` names a disposable database.
Network Interceptor's preview serves three mock rules and two history hits;
rule and history changes are mocked per test. Its Android check creates one
disabled rule and deletes it again, leaving mock mode unchanged.
File Browser's preview serves synthetic app-storage folders and a locked device
storage location; downloads, uploads, deletes and the permission prompt are
mocked per test. Its Android check uploads one file to app storage and deletes it.
Crash Logs' preview serves two synthetic crashes, one from today; clearing is
mocked per test. Cache Browser's preview serves a small cache tree; viewing,
deleting and clearing are mocked per test.

The homepage HTML, styles and script live in `src/core`.
The shared navigation fetches the enabled feature list for its sidebar and guide.
Its integration tests cover
feature descriptions, search, category filters, navigation, responsive layout
and collapsed session controls. These tests are skipped in the standalone App Info preview.

## Bundle and Android integration

`npm run build` produces `build/bundle` from `src`. The equivalent Gradle
`:lens-web:bundle` task produces the same files without requiring Node on Android
build machines. There is deliberately no transpilation or framework dependency.
`:lens:prepareWebAssets` consumes that task's published directory and adds it to
generated Android assets. Neither generated files nor duplicate source assets
are checked in.

`LensFeature.webBundle` opts into standalone rendering. `/section/{id}` redirects
to `/web/{id}/index.html`; relative links resolve within the bundle.
`AssetLensWebBundle("appinfo")` reads the built-in bundle. Custom features can
implement `LensWebBundle.open` to provide another source without changing routing.
Only enabled, registered features are served, under existing authentication.
Paths must be relative and cannot contain traversal segments.

A host app can ship its own page without modifying Lens:

1. Put `index.html`, CSS and JavaScript under `src/debug/assets/websample/`
   in the host application module. Use a unique directory: host assets replace
   library assets with the same path. Include `/assets/core/lens.css` and
   `/assets/core/navigation.js` to reuse the Lens theme and sidebar.
2. Implement `LensFeature` with `id = "websample"`,
   `webBundle = AssetLensWebBundle("websample")` and the page's API routes in
   `configureRoutes`. Register the feature with `LensFeatureRegistry.register`
   before `Lens.start`. The page is now available at `/section/websample`.
3. For Compose Multiplatform, package the host's generated `index.html`,
   JavaScript and Wasm files under a separate directory, for example
   `cmpsample/`, and register `AssetLensWebBundle("cmpsample")`. The host
   builds that bundle, not Lens. The canvas sample needs WebAssembly GC and WebGL 2.

A feature still implements `configureRoutes` for its platform APIs, but no
longer needs `renderPage`. Existing Kotlin-rendered features remain supported.
Remote downloading, an iOS backend, and migration of the remaining Kotlin-rendered
features are not implemented.

## HTTP contract (version 1)

- `GET /api/lens/features`: `{version: 1, features: [...], appName: "Lens"}`, in navigation order.
  `appName` is the host's Android label, used to distinguish browser tabs.
  Clients also support older responses without this field.
  Each entry has `id`, plain-text `displayName`, `icon`, `description`, `category`
  (`BUILT_IN` or `CUSTOM`, assigned by the registry), and `href`. Disabled
  features are excluded.
- `GET /api/appinfo/full`: existing App Info report with `app`, `device`,
  `memory`, `permissions`, `components`, `libraries`, `nativeLibraries`, and
  `timestamp`. See the native [models](../lens/src/main/java/com/phonepe/appandroid/lens/feature/appinfo/model/AppInfoModels.kt)
  and executable [fixture](test/fixture.mjs) for field names.
- `GET /api/appinfo/memory`: the report's `memory` object.

App Info's `minSdk` and `compileSdk` are numbers or `null` when unavailable on the device.
Permission `isDangerous` is `null` if Android cannot resolve its protection metadata.
- HTTP errors or `{error: "message"}` are displayed explicitly, including the
  existing backend's HTTP-200 error responses.
- `/assets/core/` serves shared shell resources. `/web/{id}/` serves feature
  resources. All API requests are same-origin and use the existing Lens session.

The fixture and browser tests make UI development independent; the same tests
against Android check the real producer contract. Android-specific fields remain
Android-specific: an iOS adapter requires an agreed report mapping/capability
contract rather than silently pretending to implement Android data.
