package com.personalsecretary.app.ui

internal fun isMessageCurrentlySpeaking(messageId: String, activeMessageId: String?): Boolean =
    activeMessageId != null && messageId == activeMessageId
