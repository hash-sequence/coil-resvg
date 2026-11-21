package com.hashsequence.coilresvg

// Keep the original JVM facade name for callers compiled against the generated API.
@OptIn(kotlin.contracts.ExperimentalContracts::class)
inline fun <T : Disposable?, R> T.use(block: (T) -> R): R {
    kotlin.contracts.contract {
        callsInPlace(block, kotlin.contracts.InvocationKind.EXACTLY_ONCE)
    }
    return try {
        block(this)
    } finally {
        try {
            this?.destroy()
        } catch (_: Throwable) {
            // Preserve the disposal helper's existing behavior.
        }
    }
}
