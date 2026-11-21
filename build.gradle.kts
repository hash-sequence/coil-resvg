import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    // this is necessary to avoid the plugins to be loaded multiple times
    // in each subproject's classloader
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidMultiplatformLibrary) apply false
    alias(libs.plugins.composeHotReload) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
}

// Match Coil's workaround for R8 rejecting ':' in Kotlin module metadata filenames.
allprojects {
    tasks.withType<KotlinJvmCompile>().configureEach {
        compilerOptions.moduleName.set(compilerOptions.moduleName.get().replace(':', '_'))
    }
}
