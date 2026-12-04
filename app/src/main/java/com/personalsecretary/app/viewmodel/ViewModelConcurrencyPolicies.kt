package com.personalsecretary.app.viewmodel

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun <T> loadOnIoThenApply(
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    load: suspend () -> T,
    applyOnCaller: suspend (T) -> Unit
) {
    val value = withContext(ioDispatcher) { load() }
    applyOnCaller(value)
}

internal suspend fun <T> runWithBusyFlag(
    setBusy: (Boolean) -> Unit,
    block: suspend () -> T
): T {
    setBusy(true)
    try {
        return block()
    } finally {
        setBusy(false)
    }
}

internal suspend fun handleVideoImportFailure(
    error: Throwable,
    cleanup: suspend () -> Unit
) {
    if (error is CancellationException) throw error
    cleanup()
}

internal suspend fun shutdownViewModelResources(
    stopAndDrainSteps: suspend () -> Unit,
    releaseVoice: suspend () -> Unit,
    unloadGemma: suspend () -> Unit,
    closeDatabase: () -> Unit
) {
    try {
        stopAndDrainSteps()
    } finally {
        try {
            releaseVoice()
        } finally {
            try {
                unloadGemma()
            } finally {
                closeDatabase()
            }
        }
    }
}
