package com.hashsequence.coilresvg

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.Locale

internal actual fun loadResvgNativeLibrary() {
    val os = System.getProperty("os.name").lowercase(Locale.ROOT)
    val arch = when (System.getProperty("os.arch").lowercase(Locale.ROOT)) {
        "aarch64", "arm64" -> "aarch64"
        "amd64", "x86_64", "x86-64" -> "x86-64"
        else -> throw UnsatisfiedLinkError("Unsupported resvg CPU: ${System.getProperty("os.arch")}")
    }
    val platform = when {
        os.contains("mac") || os.contains("darwin") -> "darwin-$arch"
        os.contains("windows") -> "win32-$arch"
        os.contains("linux") -> "linux-$arch"
        else -> throw UnsatisfiedLinkError("Unsupported resvg operating system: $os")
    }
    val filename = System.mapLibraryName("resvg_core")
    val resource = "/$platform/$filename"
    val stream = SvgRenderer::class.java.getResourceAsStream(resource)
        ?: throw UnsatisfiedLinkError("Missing resvg native library: $resource")
    NativeLibraryLoader(File(System.getProperty("java.io.tmpdir"))).load(filename, stream)
}

internal class NativeLibraryLoader(
    private val directory: File,
    private val delete: (File) -> Boolean = File::delete,
) {
    fun load(filename: String, stream: InputStream, loadLibrary: (String) -> Unit = System::load) {
        stream.use { input ->
            removeMarkedLibraries(filename)
            // Each class loader gets a separate file, even for identical library bytes.
            val library = Files.createTempFile(directory.toPath(), PREFIX, "-$filename").toFile()
            try {
                library.outputStream().use { input.copyTo(it) }
                loadLibrary(library.absolutePath)
            } finally {
                // Windows keeps loaded DLLs locked. Retry their deletion on a later load.
                if (!tryDelete(library)) {
                    try {
                        library.deleteOnExit()
                    } catch (_: SecurityException) {
                        // Still attempt startup cleanup if shutdown cleanup is denied.
                    }
                    try {
                        File(library.path + MARKER_SUFFIX).createNewFile()
                    } catch (_: IOException) {
                        // Cleanup must not replace a loading error or prevent rendering.
                    } catch (_: SecurityException) {
                        // A restricted filesystem can deny creation of the cleanup marker.
                    }
                }
            }
        }
    }

    private fun removeMarkedLibraries(filename: String) {
        val markers = try {
            directory.listFiles { _, name -> name.startsWith(PREFIX) && name.endsWith("-$filename$MARKER_SUFFIX") }
        } catch (_: SecurityException) {
            null
        }
        for (marker in markers.orEmpty()) {
            val library = File(directory, marker.name.removeSuffix(MARKER_SUFFIX))
            if (tryDelete(library)) tryDelete(marker)
        }
    }

    private fun tryDelete(file: File): Boolean = try {
        delete(file) || !file.exists()
    } catch (_: SecurityException) {
        false
    }

    private companion object {
        const val PREFIX = "coil-resvg-"
        const val MARKER_SUFFIX = ".x"
    }
}
