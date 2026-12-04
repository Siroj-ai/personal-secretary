package com.personalsecretary.app.schedule

internal fun taskReminderNotificationTitle(secretaryName: String, taskTitle: String): String {
    val name = secretaryName.trim().ifBlank { "Your Secretary" }
    return "$name · $taskTitle"
}
