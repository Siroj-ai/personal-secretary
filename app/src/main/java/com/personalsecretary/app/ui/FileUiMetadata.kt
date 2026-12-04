package com.personalsecretary.app.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal data class FileUiMetadata(val exists: Boolean, val lengthBytes: Long)

internal suspend fun inspectFilesForUi(paths: Set<String>): Map<String, FileUiMetadata> =
    withContext(Dispatchers.IO) {
        paths.associateWith { path ->
            val file = File(path)
            FileUiMetadata(exists = file.exists() && file.isFile, lengthBytes = file.length())
        }
    }
