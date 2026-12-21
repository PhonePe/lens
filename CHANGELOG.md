# Changelog

## Unreleased

- Standalone Android library, browser dashboard and debug demo with a
  Sample Counter feature.
- One `Lens.start(this)` call for ADB and PIN-protected network access.
  The server now listens on all IPv4 interfaces, not just localhost.
  Remove the former connection mode argument when updating an integration.
- Shared connection screen with QR code, port selection, session controls
  and `LensConnect` instructions in Logcat.
- Optional Gradle plugin for supported Compose edits in debuggable apps.
- Section and preference analytics events use the `lens_` prefix. Existing
  local history storage keys are retained so updates preserve history.

The documented `0.0.1-local` artifacts are for Maven Local testing, not
a public binary release.
