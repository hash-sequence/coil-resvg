package com.hashsequence.coilresvg

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.internal.Cleaner
import com.sun.jna.ptr.FloatByReference
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.LongByReference
import com.sun.jna.ptr.PointerByReference

// Fixed-width scalars and opaque pointers avoid struct layout differences
// between Android's 32-bit ABI and the 64-bit desktop/mobile ABIs.
internal interface ResvgLibrary : Library {
    fun coil_resvg_renderer_new(data: ByteArray, len: Long, error: PointerByReference): Pointer?
    fun coil_resvg_renderer_size(renderer: Pointer, width: FloatByReference, height: FloatByReference)
    fun coil_resvg_renderer_render(renderer: Pointer, width: Int, height: Int, encodePng: Byte, error: PointerByReference): Pointer?
    fun coil_resvg_renderer_free(renderer: Pointer)
    fun coil_resvg_result_size(result: Pointer, width: IntByReference, height: IntByReference)
    fun coil_resvg_result_data(result: Pointer, kind: Byte, len: LongByReference): Pointer?
    fun coil_resvg_result_free(result: Pointer)
    fun coil_resvg_error_free(error: Pointer)
}

private val nativeLibrary: ResvgLibrary by lazy {
    Native.load("resvg_core", ResvgLibrary::class.java)
}

actual open class SvgRenderer private constructor(private val resource: RendererResource) : Disposable, SvgRendererInterface {
    constructor(pointer: Pointer) : this(RendererResource(pointer))
    actual constructor(noPointer: NoPointer) : this(RendererResource(null))

    private val cleanable = Cleaner.getCleaner().register(this, resource)
    protected val pointer: Pointer? get() = resource.handle

    actual override fun getSize(): SvgSize = synchronized(resource) {
        val width = FloatByReference()
        val height = FloatByReference()
        nativeLibrary.coil_resvg_renderer_size(requireOpen(), width, height)
        SvgSize(width.value, height.value)
    }

    @Throws(SvgException::class)
    actual override fun render(width: UInt, height: UInt): SvgRenderResult = renderWithCache(width, height, false).image

    @Throws(SvgException::class)
    actual override fun renderWithCache(width: UInt, height: UInt, encodePng: Boolean): SvgRenderResultWithCache = synchronized(resource) {
        val error = PointerByReference()
        val result = nativeLibrary.coil_resvg_renderer_render(
            requireOpen(), width.toInt(), height.toInt(), if (encodePng) 1 else 0, error,
        ) ?: throw SvgException.RenderException(nativeError(error).removePrefix("Render failed: "))
        try {
            val resultWidth = IntByReference()
            val resultHeight = IntByReference()
            nativeLibrary.coil_resvg_result_size(result, resultWidth, resultHeight)
            SvgRenderResultWithCache(
                SvgRenderResult(resultWidth.value.toUInt(), resultHeight.value.toUInt(), checkNotNull(readBuffer(result, 0))),
                readBuffer(result, 1),
            )
        } finally {
            nativeLibrary.coil_resvg_result_free(result)
        }
    }

    actual override fun destroy() = cleanable.clean()
    actual override fun close() = destroy()

    private fun requireOpen(): Pointer = checkNotNull(resource.handle) { "Renderer is closed" }

    actual companion object {
        @Throws(SvgException::class)
        actual fun fromData(svgData: ByteArray): SvgRenderer {
            val error = PointerByReference()
            val renderer = nativeLibrary.coil_resvg_renderer_new(svgData, svgData.size.toLong(), error)
                ?: throw SvgException.ParseException(nativeError(error).removePrefix("Failed to parse SVG: "))
            return SvgRenderer(renderer)
        }
    }
}

// The cleanup action must not retain its owner. It also serializes destruction with native calls.
private class RendererResource(var handle: Pointer?) : Runnable {
    override fun run() = synchronized(this) {
        handle?.let(nativeLibrary::coil_resvg_renderer_free)
        handle = null
    }
}

private fun readBuffer(result: Pointer, kind: Byte): ByteArray? {
    val length = LongByReference()
    val pointer = nativeLibrary.coil_resvg_result_data(result, kind, length) ?: return null
    check(length.value in 0..Int.MAX_VALUE.toLong()) { "Rendered buffer is too large" }
    return pointer.getByteArray(0, length.value.toInt())
}

private fun nativeError(error: PointerByReference): String {
    val pointer = error.value ?: return "Rust renderer failed without an error message"
    return try {
        pointer.getString(0, "UTF-8")
    } finally {
        nativeLibrary.coil_resvg_error_free(pointer)
    }
}
