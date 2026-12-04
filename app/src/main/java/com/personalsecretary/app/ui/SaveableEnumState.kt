package com.personalsecretary.app.ui

import androidx.compose.runtime.saveable.Saver

internal fun <T : Enum<T>> enumStateName(value: T): String = value.name

internal fun <T : Enum<T>> enumStateSaver(values: Array<T>, defaultValue: T): Saver<T, String> = Saver(
    save = { enumStateName(it) },
    restore = { savedName -> values.firstOrNull { it.name == savedName } ?: defaultValue }
)

internal fun <T : Enum<T>> enumValueOrNull(values: Array<T>, savedName: String?): T? =
    savedName?.let { name -> values.firstOrNull { it.name == name } }
