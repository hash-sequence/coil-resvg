package com.hashsequence.coilresvg

import kotlin.concurrent.Volatile

actual open class SvgRenderer private constructor(private val resource: RendererResource) : Disposable, SvgRendererInterface {
    actual constructor(noPointer: NoPointer) : this(RendererResource(null))

    private val cleanable = if (resource.handle != null) {
        try {
            NativeCleaner.register(this, resource)
        } catch (failure: Throwable) {
            resource.run()
            throw failure
        }
    } else null

    actual override fun getSize(): SvgSize = synchronized(resource) {
        val size = ResvgNative.rendererSize(this, requireOpen())
        SvgSize(size[0], size[1])
    }

    @Throws(SvgException::class)
    actual override fun render(width: UInt, height: UInt): SvgRenderResult = renderWithCache(width, height, false).image

    @Throws(SvgException::class)
    actual override fun renderWithCache(width: UInt, height: UInt, encodePng: Boolean): SvgRenderResultWithCache = synchronized(resource) {
        val result = try {
            ResvgNative.rendererRender(this, requireOpen(), width.toInt(), height.toInt(), encodePng)
        } catch (failure: IllegalArgumentException) {
            throw SvgException.RenderException(failure.message.orEmpty())
        }
        check(result != 0L) { "Rust renderer returned an empty result" }
        try {
            val size = ResvgNative.resultSize(result)
            SvgRenderResultWithCache(
                SvgRenderResult(size[0].toUInt(), size[1].toUInt(), checkNotNull(ResvgNative.resultData(result, 0))),
                ResvgNative.resultData(result, 1),
            )
        } finally {
            ResvgNative.resultFree(result)
        }
    }

    actual override fun destroy() {
        cleanable?.clean()
    }
    actual override fun close() = destroy()

    private fun requireOpen(): Long = checkNotNull(resource.handle) { "Renderer is closed" }

    actual companion object {
        @Throws(SvgException::class)
        actual fun fromData(svgData: ByteArray): SvgRenderer {
            val handle = try {
                ResvgNative.rendererNew(svgData)
            } catch (failure: IllegalArgumentException) {
                throw SvgException.ParseException(failure.message.orEmpty())
            }
            check(handle != 0L) { "Rust renderer returned an empty handle" }
            return SvgRenderer(RendererResource(handle))
        }
    }
}

// Keep raw JNI handles out of both Kotlin and Java consumer APIs.
private object ResvgNative {
    init { loadResvgNativeLibrary() }

    @JvmStatic external fun rendererNew(data: ByteArray): Long
    // JNI keeps owner reachable until the native call returns, including on Android API 23.
    @JvmStatic external fun rendererSize(owner: Any, renderer: Long): FloatArray
    @JvmStatic external fun rendererRender(owner: Any, renderer: Long, width: Int, height: Int, encodePng: Boolean): Long
    @JvmStatic external fun rendererFree(renderer: Long)
    @JvmStatic external fun resultSize(result: Long): IntArray
    @JvmStatic external fun resultData(result: Long, kind: Int): ByteArray?
    @JvmStatic external fun resultFree(result: Long)
}

internal expect fun loadResvgNativeLibrary()

// This cleanup state never retains its owner and serializes destruction with native calls.
private class RendererResource(@Volatile var handle: Long?) : Runnable {
    override fun run(): Unit = synchronized(this) {
        val owned = handle
        handle = null
        owned?.let(ResvgNative::rendererFree)
    }
}
