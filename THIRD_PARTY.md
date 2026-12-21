# Third-party dependencies

Lens uses the [Apache License 2.0](./LICENSE). Dependencies remain under
their own licenses. The entries below identify the principal direct
dependencies; they do not replace the notices for a distributed binary.

| Component | Used for | Upstream license |
| --- | --- | --- |
| [AndroidX and Compose](https://developer.android.com/jetpack/androidx) | UI, lifecycle and DataStore | Apache-2.0 |
| [Kotlin](https://github.com/JetBrains/kotlin), [coroutines](https://github.com/Kotlin/kotlinx.coroutines), [serialization](https://github.com/Kotlin/kotlinx.serialization) | Kotlin runtime and data exchange | Apache-2.0 |
| [Ktor](https://github.com/ktorio/ktor) | Embedded server and HTML | Apache-2.0 |
| [Gson](https://github.com/google/gson) and [OkHttp](https://github.com/square/okhttp) | JSON and networking | Apache-2.0 |
| [ZXing](https://github.com/zxing/zxing) | QR codes | Apache-2.0 |
| [ASM](https://asm.ow2.io/license.html) | Optional Gradle plugin | BSD-3-Clause |
| [Gradle](https://github.com/gradle/gradle) and [Android Gradle Plugin](https://android.googlesource.com/platform/tools/base/) | Wrapper and build tooling | Apache-2.0 |
| [JUnit 4](https://github.com/junit-team/junit4) | JVM tests | EPL-1.0 |
| [Playwright](https://github.com/microsoft/playwright) | Browser tests | Apache-2.0 |

Versions are declared in the [catalog](./gradle/libs.versions.toml),
[library build](./lens/build.gradle.kts), [plugin build](./lens/plugin/build.gradle.kts)
and [web lockfile](./lens-web/package-lock.json). Before distributing artifacts,
review the actual resolved dependencies, including transitive dependencies:

```sh
./gradlew :lens:dependencies --configuration releaseRuntimeClasspath
./gradlew :lens-plugin:dependencies --configuration runtimeClasspath
npm --prefix lens-web ls --all
```

Check the license and notice files in the specific artifacts being shipped.
Retain applicable copyright notices, license texts and attribution in any
redistribution. Do not include local browser installations or dependency caches.
