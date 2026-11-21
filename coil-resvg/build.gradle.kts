import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.vanniktechPublish)
    alias(libs.plugins.kotlinAtomicfu)
}

val hostOs = System.getProperty("os.name").lowercase()
val hostArm64 = System.getProperty("os.arch") in setOf("aarch64", "arm64")
val hostRustTarget = when {
    hostOs.contains("mac") -> if (hostArm64) "aarch64-apple-darwin" else "x86_64-apple-darwin"
    hostOs.contains("linux") -> if (hostArm64) "aarch64-unknown-linux-gnu" else "x86_64-unknown-linux-gnu"
    hostOs.contains("windows") -> "x86_64-pc-windows-msvc"
    else -> error("Unsupported Rust build host: $hostOs")
}
val desktopRustTargets = if (providers.gradleProperty("rust.allDesktopTargets").orNull == "true") {
    listOf("aarch64-apple-darwin", "x86_64-apple-darwin", "x86_64-unknown-linux-gnu",
        "aarch64-unknown-linux-gnu", "x86_64-pc-windows-gnu")
} else listOf(hostRustTarget)

fun registerRustBuild(name: String, rustTargets: List<String>, outputLayout: String) =
    tasks.register<BuildRustLibrary>(name) {
        targets.set(rustTargets)
        libraryLayout.set(outputLayout)
        rustDirectory.set(layout.projectDirectory.dir("src/commonMain/rust"))
        cargoTargetDirectory.set(layout.buildDirectory.dir("rust/target"))
        outputDirectory.set(layout.buildDirectory.dir("generated/rust/$name"))
    }

val buildJvmRust = registerRustBuild("buildJvmRust", desktopRustTargets, "jna")
val buildAndroidRust = registerRustBuild("buildAndroidRust", listOf(
    "armv7-linux-androideabi", "aarch64-linux-android", "x86_64-linux-android",
), "android")
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
val sdkDirectory = localProperties.getProperty("sdk.dir")?.takeIf { it.isNotBlank() }
    ?: providers.environmentVariable("ANDROID_HOME").filter { it.isNotBlank() }.orNull
    ?: providers.environmentVariable("ANDROID_SDK_ROOT").filter { it.isNotBlank() }.orNull
buildAndroidRust.configure {
    androidApi.set(libs.versions.android.library.minSdk.get().toInt())
    androidNdkVersion.set(libs.versions.android.ndk)
    // Prefer the pinned SDK installation over a runner's default ANDROID_NDK_HOME.
    if (sdkDirectory != null) {
        androidNdk.set(rootProject.file(sdkDirectory).resolve("ndk/${libs.versions.android.ndk.get()}").absolutePath)
    } else {
        androidNdk.set(providers.environmentVariable("ANDROID_NDK_HOME").filter { it.isNotBlank() })
    }
}

kotlin {
    android {
        namespace = "com.hashsequence.coilresvg"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.library.minSdk.get().toInt()
        compilerOptions.jvmTarget.set(JvmTarget.JVM_11)
        optimization.consumerKeepRules.apply {
            publish = true
            file("consumer-rules.pro")
        }
    }

    if (hostOs.contains("mac")) {
        listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
            val rustTarget = when (iosTarget.name) {
                "iosArm64" -> "aarch64-apple-ios"
                else -> "aarch64-apple-ios-sim"
            }
            val rustBuild = registerRustBuild("buildRust" + iosTarget.name.replaceFirstChar(Char::uppercase),
                listOf(rustTarget), "static")
            val interopDefinition = tasks.register<GenerateRustInteropDefinition>(
                "generate" + iosTarget.name.replaceFirstChar(Char::uppercase) + "RustInterop",
            ) {
                libraryDirectory.set(rustBuild.flatMap { it.outputDirectory })
                definitionFile.set(layout.buildDirectory.file("generated/interop/${iosTarget.name}/resvg.def"))
            }
            iosTarget.compilations.getByName("main").cinterops.create("resvg") {
                definitionFile.set(interopDefinition.flatMap { it.definitionFile })
                includeDirs("src/nativeInterop/headers")
                tasks.named(interopProcessingTaskName).configure {
                    dependsOn(interopDefinition)
                    inputs.file(rustBuild.flatMap { it.outputDirectory.file("libresvg_core.a") })
                        .withPropertyName("rustStaticLibrary")
                        .withPathSensitivity(PathSensitivity.NONE)
                }
            }
            iosTarget.binaries.framework {
                baseName = "CoilResvg"
                isStatic = true
            }
        }
    }

    jvm()
    js { browser() }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }
    applyDefaultHierarchyTemplate()

    sourceSets {
        commonMain.dependencies {
            implementation(libs.coil.compose)
            implementation(libs.atomicfu)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        val rustMain = create("rustMain") { dependsOn(commonMain.get()) }
        val jnaMain = create("jnaMain") {
            dependsOn(rustMain)
            dependencies { compileOnly(libs.jna) }
        }
        androidMain {
            dependsOn(jnaMain)
            dependencies {
                implementation(libs.androidx.core.ktx)
                implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")
            }
        }
        jvmMain {
            dependsOn(jnaMain)
            resources.srcDir(buildJvmRust.flatMap { it.outputDirectory })
            dependencies { implementation(libs.jna) }
        }
        if (hostOs.contains("mac")) {
            iosMain { dependsOn(rustMain) }
        }
        jvmTest.dependencies { implementation(compose.desktop.currentOs) }
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(buildAndroidRust, BuildRustLibrary::outputDirectory)
    }
}

mavenPublishing {
    publishToMavenCentral()

    if (System.getenv("CI") != null) {
        signAllPublications()
    }

    val tag = System.getenv("GITHUB_REF")
        ?.substringAfterLast("/")
        ?.removePrefix("v")
        ?: property("lib.version") as String

    coordinates(
        groupId = "com.hashsequence",
        artifactId = "coil-resvg",
        version = tag
    )

    pom {
        name = "Coil Resvg Decoder"
        description = "A Kotlin Multiplatform SVG decoder for Coil, powered by resvg (Rust)."
        url = "https://github.com/hash-sequence/coil-resvg"

        licenses {
            license {
                name = "The Apache License, Version 2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
            }
        }

        developers {
            developer {
                id = "hash-sequence"
                name = "HashSequence"
            }
        }

        scm {
            connection = "scm:git:git://github.com/hash-sequence/coil-resvg.git"
            developerConnection = "scm:git:ssh://github.com/hash-sequence/coil-resvg.git"
            url = "https://github.com/hash-sequence/coil-resvg"
        }
    }
}
