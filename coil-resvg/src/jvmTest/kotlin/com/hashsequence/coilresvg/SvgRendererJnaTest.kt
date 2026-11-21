package com.hashsequence.coilresvg

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.jetbrains.skia.Image as SkiaImage

class SvgRendererJnaTest {
    @Test
    fun `JNA loads the packaged library and copies pixels before freeing the native result`() {
        val rendered = SvgRenderer.fromData(SVG).use { renderer ->
            assertEquals(SvgSize(2f, 1f), renderer.getSize())
            renderer.renderWithCache(0u, 0u, true)
        }
        assertEquals(2u, rendered.image.width)
        assertEquals(1u, rendered.image.height)
        assertContentEquals(byteArrayOf(-128, 0, 0, -128, 0, 0, 0, 0), rendered.image.pixels)
        // Both allocations have been freed by now; Kotlin's copies stay usable.
        val png = assertNotNull(rendered.png)
        SkiaImage.makeFromEncoded(png).use { decoded ->
            assertEquals(2, decoded.width)
            assertEquals(1, decoded.height)
        }
    }

    @Test
    fun `PNG can be disabled and close is idempotent`() {
        val renderer = SvgRenderer.fromData(SVG)
        try {
            assertNull(renderer.renderWithCache(2u, 1u, false).png)
        } finally {
            renderer.close()
        }
        renderer.close()
        assertFailsWith<IllegalStateException> { renderer.getSize() }
        assertFailsWith<IllegalStateException> { renderer.renderWithCache(2u, 1u, false) }
    }

    @Test
    fun `native errors are returned without poisoning later calls`() {
        assertFailsWith<SvgException.ParseException> { SvgRenderer.fromData(byteArrayOf()) }
        assertFailsWith<SvgException.ParseException> { SvgRenderer.fromData("invalid SVG".encodeToByteArray()) }
        SvgRenderer.fromData(SVG).use { renderer ->
            assertFailsWith<SvgException.RenderException> { renderer.renderWithCache(UInt.MAX_VALUE, 2u, false) }
            assertEquals(8, renderer.renderWithCache(2u, 1u, false).image.pixels.size)
        }
    }

    @Test
    fun `published render entry points return independent mutable records`() {
        val image = renderSvg(SVG, 0u, 0u)
        val expected = SvgRenderer.fromData(SVG).use { it.render(2u, 1u) }
        assertEquals(expected, image)
        assertEquals(expected.hashCode(), image.hashCode())
        image.width = 1u
        image.height = 2u
        image.pixels = byteArrayOf(1, 2, 3, 4)
        assertEquals(SvgRenderResult(1u, 2u, byteArrayOf(1, 2, 3, 4)), image)
        assertEquals(2u, expected.width)
        val size = SvgSize(1f, 2f)
        size.width = 3f
        size.height = 4f
        assertEquals(SvgSize(3f, 4f), size)
        assertFailsWith<SvgException.ParseException> { renderSvg(byteArrayOf(), 0u, 0u) }
    }

    @Test
    fun `published renderer interface supports subclasses and explicit destroy`() {
        val fake: SvgRendererInterface = object : SvgRenderer(NoPointer) {
            override fun getSize() = SvgSize(4f, 2f)
            override fun render(width: UInt, height: UInt) = SvgRenderResult(width, height, byteArrayOf())
        }
        assertEquals(SvgSize(4f, 2f), fake.getSize())
        assertEquals(3u, fake.render(3u, 2u).width)
        (fake as Disposable).destroy()

        val renderer = SvgRenderer.fromData(SVG)
        renderer.destroy()
        renderer.close()
        assertFailsWith<IllegalStateException> { renderer.render(2u, 1u) }
    }

    private companion object {
        val SVG = """<svg xmlns="http://www.w3.org/2000/svg" width="2" height="1"><rect width="1" height="1" fill="#ff0000" fill-opacity="0.5"/></svg>""".encodeToByteArray()
    }
}
