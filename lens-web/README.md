# Lens web client

`:lens-web` holds the browser side of Lens. Every built-in Lens tool is a
standalone web feature: its HTML, CSS and JavaScript live in `src/<feature id>`
and have no Android build or runtime dependency. The homepage (`src/core`), the
login pages (`src/auth`) and the shared stylesheet live here too, so the
[`lens` library](../lens/README.md) has no source assets of its own.

Use this page to change the browser UI or run the browser tests. To add a tool
to a host app, see [Add your own tool](../lens/README.md#add-your-own-tool).

- [Develop and preview](#develop-and-preview)
- [Test](#test)
- [How bundles are built and served](#how-bundles-are-built-and-served)
- [HTTP contract](#http-contract-version-1)

## Develop and preview

Use Node.js 22 LTS and the Playwright version pinned in the lockfile.

```sh
cd lens-web
npm ci
npx playwright install chromium --only-shell
npm run build
npm run dev
```

Open `http://127.0.0.1:4173`. The loopback-only preview serves synthetic data
and never connects to or changes a device. To preview without typing commands,
drag `run-local.sh` into a terminal and press Enter. It runs `npm run build` and
`npm run dev`, first stopping an older preview that is still running. Press
Ctrl+C to stop.

The homepage HTML, styles and script are in `src/core`. The shared navigation
fetches the enabled feature list for its sidebar and guide.

## Test

```sh
npm test                                   # against the synthetic preview
LENS_URL=http://127.0.0.1:8081 npm test    # against a running Android app
```

For the Android run, start a debug app (the
[demo](../CONTRIBUTING.md#run-the-demo-app) or your own host), forward its port with
`adb forward`, and set `LENS_URL` to the URL you open on your computer. A quick
check for the demo:

```sh
LENS_URL=http://127.0.0.1:8081 npm test -- --grep 'homepage lists|Lens demo increments'
```

To use an existing Chrome or Edge instead of downloading Chromium, set
`LENS_BROWSER_CHANNEL=chrome` or `LENS_BROWSER_CHANNEL=msedge`. The
Compose Multiplatform sample needs a browser with WebAssembly GC and WebGL 2,
which some headless Chromium installs lack:

```sh
LENS_BROWSER_CHANNEL=msedge LENS_URL=http://127.0.0.1:8081 npm test -- --grep 'CMP Sample canvas'
```

Tests for features the host doesn't register, instrumented Compose edits and
optional fixtures skip. The demo registers Sample Counter. Sample-page tests run
only when their features are registered, and the registration-order test expects
Web Sample before CMP Sample on hosts that provide both. The homepage tests
cover descriptions, search, category filters, navigation, responsive layout and
collapsed session controls, and are skipped in the standalone App Info preview.

> **Use a disposable debug install for live tests.** Several tests change app
> data, and some leave history entries behind. Never point a fixture variable at
> data you want to keep.

### What each tool's tests do

| Tool | Synthetic preview | On Android |
| --- | --- | --- |
| Layout Inspector | Synthetic hierarchy and image. | Real Compose text edit, Undo, Redo and Reset (needs `LENS_LAYOUT_TEST_TEXT`). |
| State Watcher | Synthetic data. | Live-state edit only with `LENS_STATE_TEST_FIELD`; restores the value afterwards. |
| SharedPreferences | Read-only synthetic data. | Write tests only with `LENS_PREFS_TEST_FILE`. |
| DataStore | Read-only synthetic data. | Write tests only with `LENS_DATASTORE_TEST_FILE`. |
| Resources | Synthetic strings, colors and dimensions. | Override test only with `LENS_RESOURCES_TEST_STRING`. |
| Database | Two synthetic SQLite databases; queries, writes and batches mocked per test. | Writes only with `LENS_TEST_DB`. |
| Cached Images | Three synthetic Coil and Glide images. | Needs the feature enabled and both image fixtures. |
| Cache Browser | A small cache tree; view, delete and clear mocked. | File test needs `LENS_CACHE_TEST_DIR`. |
| File Browser | Synthetic app-storage folders and a locked device-storage location; downloads, uploads, deletes and the permission prompt mocked. | Uploads one file to app storage and deletes it. |
| Crash Logs | Two synthetic crashes, one from today; clearing mocked. | Read-only. |
| Export, Log Viewer | Synthetic data. | Creates a real export and a saved log session, then deletes both. Log Viewer restores its capture state and doesn't clear the log buffer. |
| Network Interceptor | Three mock rules and two history hits; changes mocked. | Creates one disabled rule and deletes it, leaving mock mode unchanged. |
| Network Traffic | Synthetic HTTP, HTTPS and DNS entries. | Read-only; doesn't start the VPN or clear traffic. |
| Stress Lab | Synthetic back stack. | Opens activity details and sends `running_low` memory pressure only. It never finishes, recreates, crashes or kills the app. |
| Screen Mirror | A synthetic two-colour screenshot for the grid, zoom and colour picker. | Needs a foreground activity. |
| JSON Tools | Runs entirely in the browser, so one spec covers both. | Skips if the feature is disabled. |
| Session Recorder | n/a | Creates and deletes one recording; skips if a session is recording or paused. |
| Workflows | n/a | Creates and deletes a uniquely named disabled workflow. |
| Contracts | n/a | Needs a host-configured contract callback and `LENS_CONTRACT_TEST_URL` (see below). |

### Live-test settings

| Variable | Set it to | Effect and cleanup |
| --- | --- | --- |
| `LENS_URL` | The URL you open on your computer, e.g. `http://127.0.0.1:8081` | Runs the suite against Android instead of the preview. |
| `LENS_BROWSER_CHANNEL` | `chrome` or `msedge` | Uses that installed browser. |
| `LENS_LAYOUT_TEST_TEXT` | A unique editable Compose heading in an instrumented host | Edits it, then Undo, Redo and Reset. Undo/Redo reset and replay edits, so use a session with no layout edits you need. |
| `LENS_STATE_TEST_FIELD` | `requestCount`, an editable field in the host | Edits and restores the counter. |
| `LENS_PREFS_TEST_FILE` | `lens_migration_e2e_<unique_suffix>`, an empty disposable file | Creates all six value types, edits and restores a string, inspects change details, exports and deletes its keys. Leaves the empty file and change history. |
| `LENS_DATASTORE_TEST_FILE` | `lens_migration_e2e_<suffix>`; create it first with `adb shell run-as <package> touch files/datastore/lens_migration_e2e_<suffix>.preferences_pb` | Adds all six value types, edits, deletes and clears. Leaves the empty file and change history, so delete them afterwards. |
| `LENS_RESOURCES_TEST_STRING` | The name of an app string that has no override | Overrides it, checks the export, then removes only that override (also on failure, if it still matches). Saving or removing recreates the app's activities, so run it alone, after the State Watcher and Layout Inspector tests. |
| `LENS_TEST_DB` | A disposable SQLite database in the app's database directory containing `contacts(id INTEGER PRIMARY KEY, name TEXT NOT NULL, note TEXT)` and the row `(1, 'Seed', NULL)` | Writes and removes its own rows, but adds database and batch history entries that can evict older ones. |
| `LENS_CACHE_TEST_DIR` | A disposable cache directory containing `review-file.txt` with exactly `Cache browser review test` | The test deletes that file. |
| `LENS_IMAGE_CACHE_FIXTURE` | The exact `path` returned by `/api/imagecache/search` for a disposable, valid cached image (Android's canonical path can differ from `adb shell run-as`) | The test deletes the image. Needs the feature enabled. |
| `LENS_IMAGE_FILES_FIXTURE` | The canonical path of a disposable file outside the cache | Used by the Cached Images tests. |
| `LENS_CONTRACT_TEST_URL` | The Web Sample's `/api/websample/info` endpoint | Checks matching and mismatched contracts and a bulk run. Its browser-local history is isolated to the test. |

Behavior the tests rely on: export downloads and deletions use the recorded
export filename, never a local file path from the browser, and the server checks
that the file is in its cache and in the export history. If an export component
can't be collected, creation fails rather than presenting an incomplete archive
as successful. Cached Images scans only the internal and external cache
directories, and pagination takes a non-negative page and a page size from 1 to
100. New preference creation waits for the file to be persisted before
returning, so an immediate refresh can discover it.

## How bundles are built and served

`npm run build` produces `build/bundle` from `src`. The equivalent Gradle task
`:lens-web:bundle` produces the same files without Node on Android build
machines. There is deliberately no transpilation or framework dependency.
`:lens:prepareWebAssets` consumes that task's published directory and adds it to
the library's generated assets. Neither generated files nor duplicate source
assets are checked in.

`LensFeature.webBundle` opts a feature into standalone rendering. `/section/{id}`
redirects to `/web/{id}/index.html`, and relative links resolve within the
bundle. `AssetLensWebBundle("appinfo")` reads the built-in bundle. A custom
feature can implement `LensWebBundle.open` to read another source without
changing routing. Only enabled, registered features are served, under existing
authentication. Paths must be relative and cannot contain traversal segments. A
feature still implements `configureRoutes` for its platform APIs but doesn't
need `renderPage`; existing Kotlin-rendered features keep working.

A host app ships its own page without modifying Lens by following the steps in
[Add your own tool](../lens/README.md#add-your-own-tool). Remote downloading, an
iOS backend and migration of the remaining Kotlin-rendered features are not
implemented.

## HTTP contract (version 1)

- `GET /api/lens/features`: `{version: 1, features: [...], appName: "Lens"}`, in
  navigation order. `appName` is the host's Android label, used to tell browser
  tabs apart; clients also accept older responses without it. Each entry has
  `id`, plain-text `displayName`, `icon`, `description`, `category` (`BUILT_IN`
  or `CUSTOM`, assigned by the registry) and `href`. Disabled features are
  excluded.
- `GET /api/appinfo/full`: the App Info report with `app`, `device`, `memory`,
  `permissions`, `components`, `libraries`, `nativeLibraries` and `timestamp`.
  See the native [models](../lens/src/main/java/com/phonepe/appandroid/lens/feature/appinfo/model/AppInfoModels.kt)
  and the executable [fixture](test/fixture.mjs) for field names. `minSdk` and
  `compileSdk` are numbers, or `null` when unavailable on the device.
  Permission `isDangerous` is `null` if Android cannot resolve its protection
  metadata.
- `GET /api/appinfo/memory`: the report's `memory` object.
- HTTP errors or `{error: "message"}` are shown explicitly, including the
  existing backend's HTTP-200 error responses.
- `/assets/core/` serves shared shell resources and `/web/{id}/` serves feature
  resources. All API requests are same-origin and use the existing Lens session.

The fixture and browser tests make UI development independent of a device; the
same tests against Android check the real producer contract. Android-specific
fields stay Android-specific: an iOS adapter would need an agreed report mapping
or capability contract rather than pretending to implement Android data.
