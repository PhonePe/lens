---
name: add-lens-feature
description: Implement and test an app-specific Lens feature or a reusable Android tool, including Kotlin routes, browser UI and feature registration.
---

# Add a Lens feature

Decide who owns the tool before editing. A build label specific to one app
belongs in that app's debug sources, not in the Lens library. A tool useful
across Android apps can be a built-in. Check [contribution and capability
rules](../../../CONTRIBUTING.md) before adding sensitive or mutating behavior.

## App feature

1. Follow [SampleCounterFeature](../../../app/src/debug/java/com/phonepe/appandroid/lens/demo/SampleCounterFeature.kt).
   Implement `LensFeature` with a unique ID matching `[a-z0-9_-]+`, a plain
   display name, icon and short description. Check existing IDs first: duplicate
   registrations are skipped. Use `Route.configureRoutes(context)` for Android
   APIs under `/api/<id>/`. Use GET for reads and POST for changes.
2. Choose one UI:
   - For a small page, implement `FlowContent.renderPage()`. Lens provides the
     surrounding page and navigation. The counter posts to
     `/api/sample-counter/increment`, updates Android state and redirects to
     `/section/sample-counter`.
   - For HTML/CSS/JS, put `index.html` and relative assets in a unique host
     directory, e.g. `src/debug/assets/build-info/`. Set
     `override val webBundle = AssetLensWebBundle("build-info")`. Follow the
     [App Info shell](../../../lens-web/src/appinfo/index.html) for `data-feature`,
     `lensSidebar` and shared assets. Render dynamic text safely and show API errors.
3. Register the instance before the existing `Lens.start` call in debug startup.
   Keep existing PIN and analytics options intact. The
   [demo](../../../app/src/debug/java/com/phonepe/appandroid/lens/demo/LensApplication.kt)
   uses one call for both ADB and Wi-Fi:

   ```kotlin
   LensFeatureRegistry.register(SampleCounterFeature())
   Lens.start(this)
   ```

## Built-in tool

Use a package under `lens/src/main/java/com/phonepe/appandroid/lens/feature/`.
Add the ID constant to [BuiltInFeatureIds](../../../lens/src/main/java/com/phonepe/appandroid/lens/feature/BuiltInFeatureIds.kt)
and the instance to [BuiltInFeatureCatalog](../../../lens/src/main/java/com/phonepe/appandroid/lens/feature/BuiltInFeatureCatalog.kt).
`ALL` is derived. Put the bundle under `lens-web/src/<id>/`; Gradle packages
it into the library. Do not edit generated assets or register the tool again
in the app.

## Verify

- Rebuild and run the owning app. Check `/api/lens/features` contains the ID
  exactly once as `CUSTOM` (App Features) or `BUILT_IN` (Android Tools).
  The homepage and sidebar use this API; do not hardcode links in JavaScript.
- Open `/section/<id>` from the homepage. A bundle should redirect to
  `/web/<id>/index.html`. Verify the selected sidebar item, an actual action
  and its result after refresh. Use disposable data and restore any changes.
- Add a focused [browser test](../../../lens-web/test/samples.spec.js) that
  skips when the host doesn't register the feature. Follow the
  [web test setup](../../../lens-web/README.md#develop-and-test). For example,
  from `lens-web` with the demo running:

  ```sh
  LENS_URL=http://127.0.0.1:8081 npm test -- --grep 'Lens demo increments'
  ```

- For library changes, run `./gradlew :lens:testDebugUnitTest :app:assembleDebug`
  from the Lens root. [Republish](../integrate-lens/SKILL.md) only when
  checking a separate consumer.
