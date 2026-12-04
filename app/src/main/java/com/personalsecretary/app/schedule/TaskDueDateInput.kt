package com.personalsecretary.app.schedule

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

internal sealed interface TaskDueDateInput {
    data class Valid(val epochMillis: Long) : TaskDueDateInput
    data object NoTime : TaskDueDateInput
    data object Invalid : TaskDueDateInput
}

internal fun parseTaskDueDateInput(
    raw: String,
    formatter: DateTimeFormatter,
    zone: ZoneId
): TaskDueDateInput {
    if (raw.isBlank()) return TaskDueDateInput.NoTime
    val strictFormatter = formatter.withResolverStyle(ResolverStyle.STRICT)
    val parsed = runCatching { LocalDateTime.parse(raw.trim(), strictFormatter) }.getOrNull()
        ?: return TaskDueDateInput.Invalid
    return TaskDueDateInput.Valid(parsed.atZone(zone).toInstant().toEpochMilli())
}
