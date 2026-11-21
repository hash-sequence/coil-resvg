import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Properties
import javax.inject.Inject

@DisableCachingByDefault(because = "Rust, Xcode and NDK toolchains are installed outside Gradle")
abstract class BuildRustLibrary : DefaultTask() {
    @get:Input abstract val targets: ListProperty<String>
    @get:Input abstract val libraryLayout: Property<String>
    @get:Internal abstract val rustDirectory: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustSources: ConfigurableFileCollection
    @get:Input @get:Optional abstract val androidNdk: Property<String>
    @get:Input @get:Optional abstract val androidNdkVersion: Property<String>
    @get:Input abstract val androidApi: Property<Int>
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty
    @get:LocalState abstract val cargoTargetDirectory: DirectoryProperty
    @get:Inject abstract val execOperations: ExecOperations
    @get:Inject abstract val fileSystemOperations: FileSystemOperations

    init {
        androidApi.convention(23)
        // Cargo tracks rustc, RUSTFLAGS, Cargo configuration and build-script inputs.
        // Always consult it instead of reusing a Gradle snapshot that omits those inputs.
        outputs.upToDateWhen { false }
        rustSources.from(rustDirectory.map { directory ->
            directory.asFileTree.matching { include("src/**", "Cargo.toml", "Cargo.lock") }
        })
    }

    @TaskAction
    fun build() {
        val ndk = if (libraryLayout.get() == "android") androidNdkDirectory() else null
        val installed = ByteArrayOutputStream()
        execOperations.exec {
            workingDir(rustDirectory.get().asFile)
            commandLine("rustup", "target", "list", "--installed")
            standardOutput = installed
        }
        val missing = targets.get() - installed.toString(Charsets.UTF_8).lineSequence().toSet()
        if (missing.isNotEmpty()) {
            execOperations.exec {
                workingDir(rustDirectory.get().asFile)
                commandLine(listOf("rustup", "target", "add") + missing)
            }
        }

        val output = outputDirectory.get().asFile
        val cargoTarget = cargoTargetDirectory.get().asFile
        // A local build must not repackage stale artifacts from a previous fat JAR build.
        fileSystemOperations.delete { delete(output) }
        for (target in targets.get()) {
            val environment = mutableMapOf("CARGO_TARGET_DIR" to cargoTarget.absolutePath)
            val (prefix, filename) = when (libraryLayout.get()) {
                "android" -> {
                    val host = when {
                        System.getProperty("os.name").startsWith("Mac") -> "darwin-x86_64"
                        System.getProperty("os.name").startsWith("Windows") -> "windows-x86_64"
                        else -> "linux-x86_64"
                    }
                    val tools = checkNotNull(ndk).resolve("toolchains/llvm/prebuilt/$host/bin")
                    val (abi, clangTarget) = androidTargets.getValue(target)
                    val windows = host == "windows-x86_64"
                    val compiler = tools.resolve("$clangTarget${androidApi.get()}-clang${if (windows) ".cmd" else ""}")
                    val archiver = tools.resolve(if (windows) "llvm-ar.exe" else "llvm-ar")
                    require(compiler.isFile && archiver.isFile) {
                        "Android NDK toolchain is incomplete: expected $compiler and $archiver"
                    }
                    environment["CARGO_TARGET_${target.uppercase().replace('-', '_')}_LINKER"] = compiler.absolutePath
                    environment["CC_${target.replace('-', '_')}"] = compiler.absolutePath
                    environment["AR_${target.replace('-', '_')}"] = archiver.absolutePath
                    environment["RUSTFLAGS"] = (System.getenv("RUSTFLAGS") ?: "") + " -C link-arg=-Wl,-z,max-page-size=16384"
                    abi to "libresvg_core.so"
                }
                "jna" -> jnaTargets.getValue(target)
                "static" -> {
                    environment["IPHONEOS_DEPLOYMENT_TARGET"] = "15.0"
                    "" to "libresvg_core.a"
                }
                else -> error("Unknown Rust library layout: ${libraryLayout.get()}")
            }
            execOperations.exec {
                workingDir(rustDirectory.get().asFile)
                commandLine("cargo", "build", "--release", "--manifest-path",
                    rustDirectory.file("Cargo.toml").get().asFile.absolutePath, "--target", target)
                environment(environment)
            }
            val artifact = cargoTarget.resolve("$target/release/$filename")
            check(artifact.isFile) { "Cargo did not produce $artifact" }
            fileSystemOperations.copy {
                from(artifact)
                into(output.resolve(prefix))
            }
        }
    }

    private fun androidNdkDirectory(): File {
        val expectedVersion = androidNdkVersion.get()
        val directory = androidNdk.orNull?.takeIf { it.isNotBlank() }?.let(::File)
        require(directory != null && directory.isDirectory) {
            "Install Android NDK $expectedVersion with sdkmanager \"ndk;$expectedVersion\" " +
                "and set sdk.dir or ANDROID_HOME (or ANDROID_NDK_HOME for a standalone NDK)."
        }
        val propertiesFile = directory.resolve("source.properties")
        require(propertiesFile.isFile) { "Android NDK installation is incomplete: missing $propertiesFile" }
        val actualVersion = Properties().apply {
            propertiesFile.inputStream().use { load(it) }
        }.getProperty("Pkg.Revision")?.trim()
        require(actualVersion == expectedVersion) {
            "Expected Android NDK $expectedVersion, found $actualVersion at $directory"
        }
        logger.info("Using Android NDK $expectedVersion at $directory")
        return directory
    }

    private companion object {
        val androidTargets = mapOf(
            "armv7-linux-androideabi" to ("armeabi-v7a" to "armv7a-linux-androideabi"),
            "aarch64-linux-android" to ("arm64-v8a" to "aarch64-linux-android"),
            "x86_64-linux-android" to ("x86_64" to "x86_64-linux-android"),
        )
        val jnaTargets = mapOf(
            "aarch64-apple-darwin" to ("darwin-aarch64" to "libresvg_core.dylib"),
            "x86_64-apple-darwin" to ("darwin-x86-64" to "libresvg_core.dylib"),
            "x86_64-unknown-linux-gnu" to ("linux-x86-64" to "libresvg_core.so"),
            "aarch64-unknown-linux-gnu" to ("linux-aarch64" to "libresvg_core.so"),
            "x86_64-pc-windows-gnu" to ("win32-x86-64" to "resvg_core.dll"),
            "x86_64-pc-windows-msvc" to ("win32-x86-64" to "resvg_core.dll"),
        )
    }
}

@DisableCachingByDefault(because = "The definition contains a local static library search path")
abstract class GenerateRustInteropDefinition : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.ABSOLUTE)
    abstract val libraryDirectory: DirectoryProperty
    @get:OutputFile abstract val definitionFile: RegularFileProperty

    @TaskAction
    fun generate() {
        val output = definitionFile.get().asFile
        output.parentFile.mkdirs()
        output.writeText("""
            headers = coil_resvg.h
            package = com.hashsequence.coilresvg.ffi
            staticLibraries = libresvg_core.a
            libraryPaths = ${libraryDirectory.get().asFile.invariantSeparatorsPath}
            linkerOpts = -liconv
        """.trimIndent() + "\n")
    }
}
