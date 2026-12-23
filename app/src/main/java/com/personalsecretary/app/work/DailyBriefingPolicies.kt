package com.personalsecretary.app.work

import androidx.work.Constraints
import androidx.work.NetworkType
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime

internal fun isDailyBriefingQuietHours(time: LocalTime): Boolean =
    time >= LocalTime.of(22, 0) || time < LocalTime.of(7, 0)

internal fun isMorningDigestWindow(time: LocalTime): Boolean =
    time >= LocalTime.of(7, 30) && time < LocalTime.of(11, 30)

internal fun isEveningWindDownWindow(time: LocalTime): Boolean =
    time >= LocalTime.of(20, 0) && time < LocalTime.of(21, 55)

internal fun dailyBriefingAlertFingerprint(
    title: String,
    body: String,
    localDay: LocalDate = LocalDate.now()
): String {
    val normalized = "$localDay\n$title\n$body".trim().replace(Regex("\\s+"), " ")
    val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

internal fun shouldPostDailyBriefingAlert(
    time: LocalTime,
    fingerprint: String,
    previousFingerprint: String?
): Boolean = !isDailyBriefingQuietHours(time) && fingerprint != previousFingerprint

internal fun dailyBriefingNetworkConstraints(): Constraints = Constraints.Builder()
    .setRequiredNetworkType(NetworkType.CONNECTED)
    .build()

internal fun acceptsReminderRescheduleAction(action: String?): Boolean =
    action == android.content.Intent.ACTION_BOOT_COMPLETED ||
        action == android.content.Intent.ACTION_MY_PACKAGE_REPLACED ||
        action == android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED

internal suspend fun <T, R> withResourceCleanup(
    resource: T,
    close: suspend (T) -> Unit,
    block: suspend (T) -> R
): R = try {
    block(resource)
} finally {
    close(resource)
}
