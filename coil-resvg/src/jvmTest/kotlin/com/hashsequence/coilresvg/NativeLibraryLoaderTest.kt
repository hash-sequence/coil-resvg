package com.hashsequence.coilresvg

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NativeLibraryLoaderTest {
    @Test
    fun `separate loads extract distinct files and delete them when possible`() = withTempDirectory { directory ->
        val paths = mutableListOf<String>()
        val bytes = byteArrayOf(1, 2, 3)
        repeat(2) {
            NativeLibraryLoader(directory).load(DLL, bytes.inputStream()) { path ->
                assertContentEquals(bytes, File(path).readBytes())
                paths += path
            }
        }
        assertNotEquals(paths[0], paths[1])
        assertTrue(directory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `later loads delete unlocked DLLs and retain DLLs still in use`() = withTempDirectory { directory ->
        // Simulate Windows denying deletion while another class loader or process uses a DLL.
        val locked = mutableSetOf<File>()
        val loader = NativeLibraryLoader(directory) { file -> file !in locked && file.delete() }
        val libraries = mutableListOf<File>()
        repeat(2) {
            loader.load(DLL, byteArrayOf(1).inputStream()) { path ->
                libraries += File(path)
                locked += File(path)
            }
        }
        val first = libraries[0]
        val second = libraries[1]
        assertTrue(first.exists())
        assertTrue(File(first.path + ".x").exists())
        assertTrue(second.exists())
        assertTrue(File(second.path + ".x").exists())

        locked -= first
        loader.load(DLL, byteArrayOf(1).inputStream()) { }
        assertFalse(first.exists())
        assertFalse(File(first.path + ".x").exists())
        assertTrue(second.exists())
        assertTrue(File(second.path + ".x").exists())
    }

    @Test
    fun `cleanup ignores unrelated and unmarked files and removes orphaned markers`() = withTempDirectory { directory ->
        val untouched = listOf(
            "another-resvg_core.dll", "another-resvg_core.dll.x", "coil-resvg-unmarked-$DLL",
            "coil-resvg-other-library.dll", "coil-resvg-other-library.dll.x",
        ).map { File(directory, it) }
        untouched.forEach { it.writeText("keep") }
        val orphanedMarker = File(directory, "coil-resvg-missing-$DLL.x").apply { createNewFile() }
        NativeLibraryLoader(directory).load(DLL, byteArrayOf(1).inputStream()) { }
        untouched.forEach { assertEquals("keep", it.readText()) }
        assertFalse(orphanedMarker.exists())
    }

    @Test
    fun `failed native loading preserves the error and schedules cleanup if deletion is denied`() = withTempDirectory { directory ->
        val failure = UnsatisfiedLinkError("Invalid native library")
        val loader = NativeLibraryLoader(directory) { false }
        val actual = assertFailsWith<UnsatisfiedLinkError> {
            loader.load(DLL, byteArrayOf(1).inputStream()) { throw failure }
        }
        assertSame(failure, actual)
        assertEquals(2, directory.listFiles().orEmpty().size)
        NativeLibraryLoader(directory).load(DLL, byteArrayOf(1).inputStream()) { }
        assertTrue(directory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `interrupted extraction closes the stream and removes partial files`() = withTempDirectory { directory ->
        var closed = false
        val input = object : InputStream() {
            override fun read(): Int = throw IOException("Interrupted read")
            override fun close() { closed = true }
        }
        assertFailsWith<IOException> {
            NativeLibraryLoader(directory).load(DLL, input) { error("Must not load an incomplete library") }
        }
        assertTrue(closed)
        assertTrue(directory.listFiles().orEmpty().isEmpty())
    }

    private fun withTempDirectory(test: (File) -> Unit) {
        val directory = Files.createTempDirectory("coil-resvg-loader-test-").toFile()
        try {
            test(directory)
        } finally {
            directory.deleteRecursively()
        }
    }

    private companion object {
        const val DLL = "resvg_core.dll"
    }
}
