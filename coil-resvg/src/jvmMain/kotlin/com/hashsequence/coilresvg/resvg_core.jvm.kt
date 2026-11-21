package com.hashsequence.coilresvg

@Throws(SvgException::class)
actual fun renderSvg(svgData: ByteArray, width: UInt, height: UInt): SvgRenderResult =
    SvgRenderer.fromData(svgData).use { it.render(width, height) }
