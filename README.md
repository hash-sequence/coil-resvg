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

The library uses [resvg](https://github.com/linebender/resvg) + [tiny-skia](https://github.com/linebender/tiny-skia) compiled as a native Rust library. usvg parses the SVG into a reusable render tree, and resvg produces premultiplied RGBA pixels and an optional PNG. JNI connects Android/JVM to Rust; iOS uses a small C ABI through Kotlin/Native cinterop. Rust owns native renderers and render buffers, and the Kotlin adapters copy returned bytes before releasing the native results. JS and Wasm continue to use the browser's SVG renderer.

Native-pointer constructors and getters are no longer public; create renderers with `SvgRenderer.fromData(svgData)` and release them with `use` or `close`.

## Building

Building from source requires JDK 21 and Rust stable. Android builds also require the Android SDK/NDK; iOS builds require macOS with Xcode. Toolchain versions are configured in the [version catalog](gradle/libs.versions.toml), [Gradle wrapper](gradle/wrapper/gradle-wrapper.properties), and [publishing workflow](.github/workflows/publish.yml).

```sh
./gradlew :coil-resvg:jvmTest
./gradlew :coil-resvg:bundleAndroidMainAar
./gradlew :coil-resvg:publishToMavenLocal
```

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
