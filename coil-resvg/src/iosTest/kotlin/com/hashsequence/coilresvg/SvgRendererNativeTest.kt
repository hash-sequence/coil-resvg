package com.hashsequence.coilresvg

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SvgRendererNativeTest {
    @Test
    fun nativeBuffersAndErrorsHaveIndependentLifetimes() {
        assertFailsWith<SvgException.ParseException> { SvgRenderer.fromData(byteArrayOf()) }
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="2" height="1"><rect width="1" height="1" fill="#ff0000" fill-opacity="0.5"/></svg>""".encodeToByteArray()
        val renderer = SvgRenderer.fromData(svg)
        val result = renderer.use {
            assertEquals(SvgSize(2f, 1f), it.getSize())
            assertNull(it.renderWithCache(2u, 1u, false).png)
            it.renderWithCache(2u, 1u, true)
        }
        assertContentEquals(byteArrayOf(-128, 0, 0, -128, 0, 0, 0, 0), result.image.pixels)
        assertNotNull(result.png)
        renderer.close()
        assertFailsWith<IllegalStateException> { renderer.getSize() }
    }

    @Test
    fun publishedRenderApiAndExceptionTypesRemainAvailable() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="2" height="1"/>""".encodeToByteArray()
        val image = renderSvg(svg, 0u, 0u)
        assertEquals(2u, image.width)
        assertEquals(1u, image.height)
        image.width = 3u
        SvgRenderer.fromData(svg).use {
            assertEquals(2u, it.render(0u, 0u).width)
            assertFailsWith<SvgException.RenderException> { it.render(UInt.MAX_VALUE, 2u) }
        }
        val fake: SvgRendererInterface = object : SvgRenderer(NoPointer) {
            override fun getSize() = SvgSize(3f, 1f)
        }
        assertEquals(SvgSize(3f, 1f), fake.getSize())
        (fake as Disposable).apply {
            destroy()
            close()
            destroy()
        }
    }
}
