package com.hashsequence.coilresvg

data class SvgSize(var width: Float, var height: Float) {
    companion object
}

data class SvgRenderResult(var width: UInt, var height: UInt, var pixels: ByteArray) {
    override fun equals(other: Any?): Boolean = this === other ||
        (other is SvgRenderResult && width == other.width && height == other.height && pixels.contentEquals(other.pixels))

    override fun hashCode(): Int = 31 * (31 * width.hashCode() + height.hashCode()) + pixels.contentHashCode()

    companion object
}

data class SvgRenderResultWithCache(var image: SvgRenderResult, var png: ByteArray?) {
    override fun equals(other: Any?): Boolean = this === other ||
        (other is SvgRenderResultWithCache && image == other.image && png.contentEquals(other.png))

    override fun hashCode(): Int = 31 * image.hashCode() + (png?.contentHashCode() ?: 0)

    companion object
}

sealed class SvgException : Exception() {
    class ParseException(val msg: String) : SvgException() {
        override val message: String get() = "msg=$msg"
    }

    class RenderException(val msg: String) : SvgException() {
        override val message: String get() = "msg=$msg"
    }
}

/** Allows renderer subclasses to provide a fake implementation without a native allocation. */
object NoPointer

interface Disposable : AutoCloseable {
    fun destroy()
    override fun close() = destroy()

    companion object
}

interface SvgRendererInterface {
    fun getSize(): SvgSize
    @Throws(SvgException::class)
    fun render(width: UInt, height: UInt): SvgRenderResult
    @Throws(SvgException::class)
    fun renderWithCache(width: UInt, height: UInt, encodePng: Boolean): SvgRenderResultWithCache =
        SvgRenderResultWithCache(render(width, height), null)

    companion object
}

expect open class SvgRenderer : Disposable, SvgRendererInterface {
    constructor(noPointer: NoPointer)

    override fun getSize(): SvgSize
    @Throws(SvgException::class)
    override fun render(width: UInt, height: UInt): SvgRenderResult
    @Throws(SvgException::class)
    override fun renderWithCache(width: UInt, height: UInt, encodePng: Boolean): SvgRenderResultWithCache
    override fun destroy()
    override fun close()

    companion object {
        @Throws(SvgException::class)
        fun fromData(svgData: ByteArray): SvgRenderer
    }
}

@Throws(SvgException::class)
expect fun renderSvg(svgData: ByteArray, width: UInt, height: UInt): SvgRenderResult
