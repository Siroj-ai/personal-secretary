package com.personalsecretary.app.mail

import kotlinx.coroutines.Job
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

internal fun stableEmailAlertId(
    packageName: String,
    sender: String,
    subject: String,
    postTimeMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault()
): String {
    fun normalize(value: String) = value.trim().lowercase(Locale.US).replace(Regex("\\s+"), " ")

    val localDay = Instant.ofEpochMilli(postTimeMillis).atZone(zoneId).toLocalDate()
    val identity = listOf(packageName, normalize(sender), normalize(subject), localDay.toString()).joinToString("|")
    val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
    return "mail_" + digest.take(12).joinToString("") { "%02x".format(it) }
}

internal fun preserveEmailReadState(existingIsRead: Boolean?, incomingIsRead: Boolean): Boolean =
    existingIsRead ?: incomingIsRead

internal suspend fun closeAfterJobsFinish(job: Job, close: () -> Unit) {
    job.join()
    close()
}
