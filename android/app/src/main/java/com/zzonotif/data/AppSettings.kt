package com.zzonotif.data

data class AppSettings(
    val baleEnabled: Boolean = false,
    val baleToken: String = "",
    val baleChatId: String = "",
    val telegramEnabled: Boolean = false,
    val workerUrl: String = "",
    val relaySecret: String = "",
    val fallbackToBale: Boolean = true,
    val ignoreOngoingSilent: Boolean = true,
    val smsOnly: Boolean = false,
    val otpOnlySms: Boolean = false,
    val redactHistory: Boolean = true,
    val allowlistMode: Boolean = false,
    val filterApps: Set<String> = emptySet()
)
