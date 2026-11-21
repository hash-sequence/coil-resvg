# coil-resvg

A Kotlin Multiplatform SVG decoder for [Coil 3](https://coil-kt.github.io/coil/), powered by [resvg](https://github.com/linebender/resvg) (Rust).

Renders SVG images to pixel-perfect bitmaps using the resvg engine via Rust FFI, with text/font support on every platform.

## Screenshot Comparison

| Android | iOS |
|---|---|
| ![Android](images/Android.jpg) | ![iOS](images/iOS.jpg) |

## SVG Examples

<details>
  <summary>Click to expand SVG previews</summary>
  <table>
    <tr>
      <td>
        <img src="composeApp/src/commonMain/composeResources/drawable/test_text.svg?raw=1" width="320" /></td>
      <td>
        <img src="composeApp/src/commonMain/composeResources/drawable/flower_mandala.svg?raw=1" width="320" /></td>
    </tr>
    <tr>
      <td>
        <img src="composeApp/src/commonMain/composeResources/drawable/test_shadow_blur.svg?raw=1" width="320" /></td>
      <td>
        <img src="composeApp/src/commonMain/composeResources/drawable/test_inner_image.svg?raw=1" width="320" /></td>
    </tr>
    <tr>
      <td>
        <img src="composeApp/src/commonMain/composeResources/drawable/blend_paintorder_marker.svg?raw=1" width="320" /></td>
      <td></td>
    </tr>
  </table>
</details>

## Supported Platforms

| Platform | Status |
|----------|--------|
| Android  | ✅     |
| iOS      | ✅     |
| JVM (Desktop) | ✅ |
| JS (Browser)  | ✅ |
| Wasm (Browser) | ✅ |

> Note: The JS / Wasm (Browser) targets currently use the browser's native SVG rendering pipeline, not resvg FFI.

## Installation

Android consumers require `compileSdk >= 37`, matching the Coil 3.6.3 dependency baseline. The minimum supported Android runtime remains API **23** (`minSdk = 23`).

Add the dependency to your `build.gradle.kts`:

```kotlin
// build.gradle.kts
dependencies {
    implementation("com.hashsequence:coil-resvg:1.2.0")
}
```

For Kotlin Multiplatform projects, add it to `commonMain`:

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("com.hashsequence:coil-resvg:1.2.0")
        }
    }
}
```

## Usage

Register `ResvgDecoder` as a component in your Coil `ImageLoader`:

```kotlin
setSingletonImageLoaderFactory { context ->
    ImageLoader.Builder(context)
        .components {
            add(ResvgDecoder.Factory())
        }
        .build()
}
```

Then load SVG images as usual with Coil:

```kotlin
AsyncImage(
    model = "https://example.com/image.svg",
    contentDescription = null,
)
```

That's it — SVG files will be automatically detected and rendered by resvg.

### Rendered bitmap disk cache

`ResvgDecoder.Factory()` caches rendered bitmaps as PNGs in Coil's disk cache by default on Android,
iOS, and JVM. When the SVG content and rendering options match a cached entry, later requests decode
the PNG instead of parsing and rendering the SVG again, speeding up repeated loads.

These entries share Coil's cache size limit and automatic eviction, and respect each request's
`diskCachePolicy`.

To disable it, use `ResvgDecoder.Factory(diskCacheEnabled = false)`.

## Why resvg?

- **Pixel-perfect rendering** — resvg is one of the most accurate SVG renderers available, passing the SVG static rendering test suite.
- **Text & font support** — Loads system fonts on each platform (Android/iOS/Desktop).
- **No browser dependency** — Unlike AndroidSVG or WebView-based approaches, resvg is a standalone renderer with zero platform UI dependencies.
- **Consistent cross-platform output** — The same Rust engine runs on all platforms, producing identical rendering results everywhere.

### Fonts: fallback behavior & performance

- Because resvg is platform-independent, its font behavior may be less polished than each platform's native text stack (e.g., weaker fallback selection, and emoji may not render correctly on iOS 26).
- SVGs with text:
  - First render may be slower because it scans the system font database to find usable fonts.
  - Subsequent renders hit a cache and won't rescan system fonts.
- SVGs without text: rendering is not affected by the font scan on first render.

## How It Works

The library uses [resvg](https://github.com/linebender/resvg) + [tiny-skia](https://github.com/linebender/tiny-skia) compiled as a native Rust library. usvg parses the SVG into a reusable render tree, and resvg produces premultiplied RGBA pixels and an optional PNG. A small C ABI connects it to Kotlin through JNA on Android/JVM and Kotlin/Native cinterop on iOS. Rust owns and frees the renderer, pixel buffers, PNG buffers, and error messages; the Kotlin adapters copy returned bytes before releasing the native results. JS and Wasm continue to use the browser's SVG renderer.

## Building

The toolchain follows the Coil **3.6.3** release: Kotlin **2.4.10**, AGP **9.4.0**, Gradle **9.7.1**, and Compose Multiplatform **1.12.0**. The sample uses the stable Material3 **1.9.0** release. Use JDK **21** (as in Coil's CI), Rust stable, and Android NDK **28.0.13004108**. Android compile SDK is **37**; the minimum Android version remains API **23**.

Coil does not pin an Xcode minor version; its CI uses `macos-26`. This project pins **Xcode 26.6** in CI, matching that runner image's current default. Select that installation with `DEVELOPER_DIR` when building locally. iOS supports device ARM64 and simulator ARM64; `iosX64` was removed upstream in Coil 3.5.0.

```sh
./gradlew :coil-resvg:jvmTest :androidApp:assembleDebug
./gradlew :composeApp:linkDebugFrameworkIosSimulatorArm64
```

The standalone `androidApp` module contains the Android application entry point; `composeApp` contains shared sample UI. The library and shared sample use the Android KMP library plugin without legacy AGP compatibility flags.

The `BuildRustLibrary` Gradle task invokes Cargo, installs missing Rust targets, and copies the artifacts without a Python dependency. Android libraries are packaged under AAR `jni/<abi>`, iOS static libraries are embedded in the cinterop KLIB, and desktop libraries use JNA's platform resource directories inside the JVM JAR. JVM builds include only the host platform by default; publishing CI uses `-Prust.allDesktopTargets=true` to include macOS ARM64/x64, Linux ARM64/x64, and Windows x64. Cross linkers for Linux and Windows are configured by the publishing workflow.

Rust tasks always consult Cargo, whose incremental build tracks the Rust toolchain, `RUSTFLAGS`, and Cargo configuration. Unchanged native code is reused; iOS cinterop reruns when the embedded static library changes. The NDK version is defined in `gradle/libs.versions.toml` and shared by the Android sample, Rust tasks, and publishing workflow. Rust tasks prefer that version under the configured Android SDK; `ANDROID_NDK_HOME` is a fallback for a standalone NDK and must match the pinned version.

## License

```
Copyright 2026 HashSequence

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    https://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```
