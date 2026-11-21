package com.hashsequence.coilresvg

internal actual fun loadResvgNativeLibrary() {
    System.loadLibrary("resvg_core")
}
