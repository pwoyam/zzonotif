package com.zzonotif.data

data class AppSettings(
    val baleEnabled: Boolean = true,
    val baleToken: String = "",
    val baleChatId: String = "",
    val ignoreOngoingSilent: Boolean = true,
    val smsOnly: Boolean = false,
    val otpOnlySms: Boolean = false,
    val redactHistory: Boolean = true,
    val allowlistMode: Boolean = false,
    val filterApps: Set<String> = emptySet()
)
