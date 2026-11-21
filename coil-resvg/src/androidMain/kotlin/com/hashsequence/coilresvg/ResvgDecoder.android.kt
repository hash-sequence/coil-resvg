package com.hashsequence.coilresvg

import android.graphics.BitmapFactory
import androidx.core.graphics.createBitmap
import coil3.Image
import coil3.PlatformContext
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal actual val PlatformContext.density: Float
    get() = resources.displayMetrics.density

internal actual fun decodeCachedBitmap(bytes: ByteArray): Image? =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImage()

actual suspend fun renderSvgImage(svgBytes: ByteArray, options: Options): DecodeResult =
    renderSvgImageWithCache(svgBytes, options, false).decodeResult

internal actual suspend fun renderSvgImageWithCache(
    svgBytes: ByteArray,
    options: Options,
    encodePng: Boolean,
): RenderedSvgImage =
    withContext(Dispatchers.Default) {
        SvgRenderer.fromData(svgBytes).use { renderer ->
            val svgSize = renderer.getSize()
            val renderSize = computeSvgRenderSize(svgSize.width, svgSize.height, options)

            val rendered = renderer.renderWithCache(
                renderSize.width.toUInt(), renderSize.height.toUInt(), encodePng,
            )
            val result = rendered.image

            val pixelCount = renderSize.width * renderSize.height
            val pixels = IntArray(pixelCount)
            for (i in 0 until pixelCount) {
                val baseIdx = i * 4
                val r = result.pixels[baseIdx].toInt() and 0xFF
                val g = result.pixels[baseIdx + 1].toInt() and 0xFF
                val b = result.pixels[baseIdx + 2].toInt() and 0xFF
                val a = result.pixels[baseIdx + 3].toInt() and 0xFF
                pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }

            val bitmap = createBitmap(renderSize.width, renderSize.height)
            bitmap.isPremultiplied = false
            bitmap.setPixels(pixels, 0, renderSize.width, 0, 0, renderSize.width, renderSize.height)
            bitmap.isPremultiplied = true

            RenderedSvgImage(
                decodeResult = DecodeResult(image = bitmap.asImage(), isSampled = true),
                pngBytes = rendered.png,
            )
        }
    }
