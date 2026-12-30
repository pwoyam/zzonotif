package com.zzonotif.core

/**
 * One relayable event: either an SMS or a posted notification.
 * [source] is "sms" or "notification".
 */
data class RelayEvent(
    val source: String,
    val appName: String,
    val title: String,
    val text: String,
    val otp: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val fallback: Boolean = false
)
