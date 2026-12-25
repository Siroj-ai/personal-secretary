package com.personalsecretary.app.mail

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.personalsecretary.app.data.SecretaryDatabase
import com.personalsecretary.app.music.OnePlusMusicSessionTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Listens strictly to allowlisted email apps (Gmail, Outlook, etc.) locally on-device,
 * strips OTP/security codes via [EmailNotificationClassifier], and stores alerts in private SQLite.
 */
class EmailNotificationListenerService : NotificationListenerService() {

    private val serviceJob = SupervisorJob()
    private val scope = CoroutineScope(serviceJob + Dispatchers.IO)
    private lateinit var database: SecretaryDatabase
    private var musicSessionTracker: OnePlusMusicSessionTracker? = null

    override fun onCreate() {
        super.onCreate()
        database = SecretaryDatabase(applicationContext)
        musicSessionTracker = OnePlusMusicSessionTracker(
            context = applicationContext,
            listenerComponent = ComponentName(applicationContext, EmailNotificationListenerService::class.java),
            database = database,
            scope = scope
        )
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        musicSessionTracker?.start()
        // Sweep any active email notifications already sitting in the tray when access is granted
        runCatching {
            activeNotifications?.forEach { sbn ->
                processStatusBarNotification(sbn)
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBar = sbn ?: return
        processStatusBarNotification(statusBar)
    }

    private fun processStatusBarNotification(statusBar: StatusBarNotification) {
        val pkg = statusBar.packageName ?: return
        val notification = statusBar.notification ?: return
        // Skip grouped summary headers and ongoing syncing/call notifications
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val postTime = statusBar.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()

        if (WhatsAppMessageParser.isWhatsAppPackage(pkg)) {
            val messagingStyle = runCatching {
                NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
            }.getOrNull()
            val conversationTitle = messagingStyle?.conversationTitle?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty()
            val isGroup = messagingStyle?.isGroupConversation
                ?: extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
            val styleLines = messagingStyle?.messages.orEmpty().mapNotNull { m ->
                val body = m.text?.toString()?.trim().orEmpty()
                if (body.isEmpty()) null else RawMessagingLine(
                    sender = m.person?.name?.toString().orEmpty(),
                    text = body,
                    timestampMillis = m.timestamp.takeIf { it > 0L } ?: postTime
                )
            }

            scope.launch {
                runCatching {
                    val profile = database.loadProfile()
                    if (!profile.whatsappCaptureEnabled) return@runCatching
                    val items = WhatsAppMessageParser.parseNotificationMessages(
                        conversationTitle = conversationTitle,
                        fallbackTitle = title,
                        fallbackText = text,
                        fallbackBigText = bigText,
                        styleMessages = styleLines,
                        isGroupConversation = isGroup,
                        postTimeMillis = postTime,
                        ignoredChatsRaw = profile.whatsappIgnoredChats
                    )
                    if (items.isNotEmpty()) {
                        database.upsertWhatsAppMessages(items)
                        WhatsAppNotificationEvents.notifyUpdated()
                    }
                }
            }
            return
        }

        if (!EmailNotificationClassifier.isAllowedEmailPackage(pkg)) return

        val parsed = EmailNotificationClassifier.parseEmailNotification(
            packageName = pkg,
            title = title,
            text = text,
            bigText = bigText,
            subText = subText,
            postTimeMillis = postTime
        ) ?: return

        scope.launch {
            runCatching {
                database.upsertEmailAlert(parsed)
                EmailNotificationEvents.notifyUpdated()
            }
        }
    }

    override fun onDestroy() {
        musicSessionTracker?.stop()
        musicSessionTracker = null
        scope.cancel()
        if (::database.isInitialized) {
            val databaseToClose = database
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                closeAfterJobsFinish(serviceJob) { databaseToClose.close() }
            }
        }
        super.onDestroy()
    }
}
