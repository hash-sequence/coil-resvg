@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package com.hashsequence.coilresvg

import cnames.structs.CoilResvgRenderer
import cnames.structs.CoilResvgResult
import com.hashsequence.coilresvg.ffi.*
import kotlinx.cinterop.*
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.native.ref.createCleaner

actual open class SvgRenderer private constructor(private val resource: RendererResource) : Disposable, SvgRendererInterface {
    constructor(pointer: CPointer<out CPointed>) : this(RendererResource(pointer.reinterpret()))
    actual constructor(noPointer: NoPointer) : this(RendererResource(null))

    @Suppress("unused")
    private val cleaner = createCleaner(resource, RendererResource::close)
    protected val pointer: CPointer<out CPointed>? get() = resource.handle

    actual override fun getSize(): SvgSize = synchronized(resource.lock) {
        memScoped {
            val width = alloc<FloatVar>()
            val height = alloc<FloatVar>()
            coil_resvg_renderer_size(requireOpen(), width.ptr, height.ptr)
            SvgSize(width.value, height.value)
        }
    }

    @Throws(SvgException::class)
    actual override fun render(width: UInt, height: UInt): SvgRenderResult = renderWithCache(width, height, false).image

    @Throws(SvgException::class)
    actual override fun renderWithCache(width: UInt, height: UInt, encodePng: Boolean): SvgRenderResultWithCache = synchronized(resource.lock) {
        memScoped {
            val error = alloc<CPointerVar<ByteVar>>()
            error.value = null
            val result = coil_resvg_renderer_render(requireOpen(), width, height, if (encodePng) 1u else 0u, error.ptr)
                ?: throw SvgException.RenderException(nativeError(error.value).removePrefix("Render failed: "))
            try {
                val resultWidth = alloc<UIntVar>()
                val resultHeight = alloc<UIntVar>()
                coil_resvg_result_size(result, resultWidth.ptr, resultHeight.ptr)
                SvgRenderResultWithCache(
                    SvgRenderResult(resultWidth.value, resultHeight.value, checkNotNull(readBuffer(result, 0u))),
                    readBuffer(result, 1u),
                )
            } finally {
                coil_resvg_result_free(result)
            }
        }
    }

    actual override fun destroy() = resource.close()
    actual override fun close() = destroy()

    private fun requireOpen(): CPointer<CoilResvgRenderer> = checkNotNull(resource.handle) { "Renderer is closed" }

    actual companion object {
        @Throws(SvgException::class)
        actual fun fromData(svgData: ByteArray): SvgRenderer = memScoped {
            val error = alloc<CPointerVar<ByteVar>>()
            error.value = null
            val renderer = svgData.usePinned { pinned ->
                coil_resvg_renderer_new(
                    if (svgData.isEmpty()) null else pinned.addressOf(0).reinterpret(),
                    svgData.size.toULong(), error.ptr,
                )
            } ?: throw SvgException.ParseException(nativeError(error.value).removePrefix("Failed to parse SVG: "))
            SvgRenderer(renderer)
        }
    }
}

private class RendererResource(var handle: CPointer<CoilResvgRenderer>?) {
    val lock = SynchronizedObject()

    fun close() = synchronized(lock) {
        handle?.let(::coil_resvg_renderer_free)
        handle = null
    }
}

@Throws(SvgException::class)
actual fun renderSvg(svgData: ByteArray, width: UInt, height: UInt): SvgRenderResult =
    SvgRenderer.fromData(svgData).use { it.render(width, height) }

private fun readBuffer(result: CPointer<CoilResvgResult>, kind: UByte): ByteArray? = memScoped {
    val length = alloc<ULongVar>()
    val pointer = coil_resvg_result_data(result, kind, length.ptr) ?: return null
    check(length.value <= Int.MAX_VALUE.toULong()) { "Rendered buffer is too large" }
    pointer.reinterpret<ByteVar>().readBytes(length.value.toInt())
}

private fun nativeError(error: CPointer<ByteVar>?): String {
    if (error == null) return "Rust renderer failed without an error message"
    return try {
        error.toKString()
    } finally {
        coil_resvg_error_free(error)
    }
}
