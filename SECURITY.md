# Security Policy

## Scope

Lens is a development tool with access to application state, local files, databases, logs, and network metadata. It must not be enabled in production builds.

## Reporting

Do not report vulnerabilities in public issues or pull requests. Check
[PhonePe's disclosure policy](https://www.phonepe.com/report-vulnerability/)
and use the [private reporting form](https://www.phonepe.com/report-vulnerability/report/)
for in-scope reports. Include the Lens version or commit, Android version,
impact and minimal reproduction with synthetic data. Never attach credentials,
session tokens, customer information or a real application's data.

## Security expectations

- Use debug-only dependencies and initialization.
- Starting Lens listens on all IPv4 interfaces, including when using ADB.
  Only run it on trusted development networks. Stop the server with `Lens.stop()`
  or stop the debug app when finished.
- Set a PIN in **Browser security** before using Wi-Fi. Without one,
  non-loopback clients cannot open the inspector. Login resources and health
  checks remain public. The PIN controls access but does not encrypt HTTP.
- Loopback requests, including ADB forwarding, skip the PIN by default.
  Use `LensOptions(requirePinForAdb = true)` to require it there too.
- Treat all Lens features as available to the debug host by default; disable tools the host does not need.
- Do not distribute APKs containing bundled application source.
- Redact credentials and personal information before sharing exports or traffic captures.
- Rotate any credential committed to the repository and remove it from history before publication.

## Public-release requirements

A public release must pass dependency review, secret scanning, static analysis, unit tests, Android lint, and a consumer-application smoke test. The release process must also verify that Lens is absent from release variants.
